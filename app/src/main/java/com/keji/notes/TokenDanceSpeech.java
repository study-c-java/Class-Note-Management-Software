package com.keji.notes;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;
import org.json.JSONObject;

final class TokenDanceSpeech {
    static final String QWEN_MODEL = "qwen-audio-3.0-asr-flash-streaming";
    static final String FILE_MODEL = "qwen3-asr-flash";
    private static final String SOCKET = "wss://tokendance.space/gateway/alibaba/api-ws/v1/inference";
    private static final int FRAME_BYTES = 3200; // 100 ms of 16 kHz, 16-bit mono PCM.
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(12, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
        .pingInterval(15, TimeUnit.SECONDS).build();

    static String alternateModel(String model) {
        return QWEN_MODEL.equals(model) ? FILE_MODEL : QWEN_MODEL;
    }

    static String modelName(String model) {
        return FILE_MODEL.equals(model) ? "千问文件转写" : "千问实时转写";
    }

    static String transcribe(String key, byte[] wav) throws Exception {
        WorkCancellation.checkpoint();
        String taskId = UUID.randomUUID().toString();
        Session session = new Session(taskId);
        Request request = new Request.Builder().url(SOCKET).header("Authorization", "Bearer " + key).build();
        WebSocket socket = CLIENT.newWebSocket(request, session);
        try (var registration = WorkCancellation.trackNetwork(socket::cancel)) {
            if (!session.started.await(25, TimeUnit.SECONDS)) throw new IOException("等待 Qwen 语音模型启动超时");
            session.checkFailure();
            for (int start = 0; start < wav.length; start += FRAME_BYTES) {
                WorkCancellation.checkpoint();
                session.checkFailure();
                int count = Math.min(FRAME_BYTES, wav.length - start);
                if (!socket.send(ByteString.of(wav, start, count))) throw new IOException("录音发送中断");
                if (start + count < wav.length) Thread.sleep(100);
            }
            if (!socket.send(command(taskId, false).toString())) throw new IOException("录音发送中断");
            if (!session.finished.await(35, TimeUnit.SECONDS)) throw new IOException("等待语音识别结果超时");
            session.checkFailure();
            socket.close(1000, null);
            return session.text();
        } finally {
            if (!session.completed) socket.cancel();
        }
    }

    static JSONObject command(String taskId, boolean start) throws Exception {
        JSONObject header = new JSONObject().put("action", start ? "run-task" : "finish-task")
            .put("task_id", taskId).put("streaming", "duplex");
        JSONObject payload = new JSONObject().put("input", new JSONObject());
        if (start) {
            payload.put("task_group", "audio").put("task", "asr").put("function", "recognition")
                .put("model", QWEN_MODEL).put("parameters", new JSONObject().put("format", "wav").put("sample_rate", 16000));
        }
        return new JSONObject().put("header", header).put("payload", payload);
    }

    static String connectionError(Throwable error, int status, boolean opened) {
        if (status != 0) {
            String detail;
            switch (status) {
                case 401: detail = "语音接口未通过密钥验证"; break;
                case 402: detail = "账户额度不足"; break;
                case 403: detail = "账户无权访问 Qwen 语音接口"; break;
                case 404: case 405: case 426: detail = "网关未接受 Qwen 实时语音连接"; break;
                case 429: detail = "语音接口限流，请稍后重试"; break;
                default: detail = status >= 500 ? "TokenDance 语音网关暂时不可用" : "语音握手被网关拒绝";
            }
            return detail + "（HTTP " + status + "）";
        }
        if (error instanceof java.net.UnknownHostException) return "无法解析 TokenDance 域名，请检查网络或 DNS";
        if (error instanceof javax.net.ssl.SSLException) return "无法建立语音安全连接，请检查设备时间或网络代理";
        if (error instanceof java.io.InterruptedIOException) {
            return opened ? "等待 Qwen 语音响应超时" : "连接 Qwen 语音接口超时";
        }
        if (opened) return "Qwen 实时语音连接在结果返回前中断";
        if (error instanceof java.net.ConnectException || error instanceof java.net.NoRouteToHostException) {
            return "当前网络无法连接 TokenDance 语音接口";
        }
        return "未能建立 Qwen 实时语音连接";
    }

    static final class Session extends WebSocketListener {
        private final String taskId;
        private final CountDownLatch started = new CountDownLatch(1);
        private final CountDownLatch finished = new CountDownLatch(1);
        private final Map<String, String> sentences = new LinkedHashMap<>();
        private volatile IOException failure;
        private volatile boolean completed;
        private volatile boolean opened;

        Session(String taskId) { this.taskId = taskId; }

        @Override public void onOpen(WebSocket socket, Response response) {
            opened = true;
            try {
                if (!socket.send(command(taskId, true).toString())) fail("无法启动语音识别");
            } catch (Exception error) { fail("无法启动语音识别"); }
        }

        @Override public void onMessage(WebSocket socket, String message) {
            try { accept(new JSONObject(message)); }
            catch (Exception error) { fail("语音服务返回了无法读取的结果"); }
        }

        void accept(JSONObject message) {
            JSONObject header = message.optJSONObject("header");
            if (header == null) return;
            String event = header.optString("event");
            String receivedId = header.optString("task_id");
            if (!taskId.equals(receivedId) && !(receivedId.isEmpty() && "task-failed".equals(event))) return;
            switch (event) {
                case "task-started": started.countDown(); break;
                case "result-generated":
                    JSONObject payload = message.optJSONObject("payload");
                    JSONObject output = payload == null ? null : payload.optJSONObject("output");
                    JSONObject sentence = output == null ? null : output.optJSONObject("sentence");
                    if (sentence != null && sentence.optBoolean("sentence_end") && !sentence.optBoolean("heartbeat")) {
                        String text = sentence.optString("text").trim();
                        String position = sentence.optString("sentence_id", sentence.optString("begin_time"));
                        if (!text.isEmpty()) sentences.put(position.isEmpty() ? "chunk-" + sentences.size() : position, text);
                    }
                    break;
                case "task-finished":
                    completed = true;
                    finished.countDown();
                    break;
                case "task-failed":
                    String code = header.optString("error_code");
                    fail("TokenDance 拒绝语音识别任务" + (code.matches("[A-Za-z0-9_.-]{1,64}") ? "（" + code + "）" : ""));
                    break;
            }
        }

        String text() { return String.join("\n", sentences.values()); }

        void checkFailure() throws IOException { if (failure != null) throw failure; }

        @Override public void onClosing(WebSocket socket, int code, String reason) {
            if (!completed) fail("语音连接在转写完成前关闭");
            socket.close(1000, null);
        }

        @Override public void onFailure(WebSocket socket, Throwable error, Response response) {
            if (!completed) fail(connectionError(error, response == null ? 0 : response.code(), opened));
        }

        private void fail(String message) {
            failure = new IOException(message);
            started.countDown();
            finished.countDown();
        }
    }
}

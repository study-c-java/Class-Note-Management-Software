package com.keji.notes;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.net.URI;
import java.util.concurrent.TimeUnit;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.json.JSONObject;

final class Qwen3Asr {
    static final String SMALL = "Qwen/Qwen3-ASR-0.6B";
    static final String LARGE = "Qwen/Qwen3-ASR-1.7B";
    private static final String ENDPOINT = "qwen3_asr_endpoint";
    private static final String KEY = "qwen3_asr_secret";
    private static final String TRANSCRIPTIONS = "/audio/transcriptions";
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false).connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(150, TimeUnit.SECONDS).callTimeout(180, TimeUnit.SECONDS).build();

    record Connection(String endpoint, String key) {}

    static boolean isModel(String model) { return SMALL.equals(model) || LARGE.equals(model); }

    static String endpoint(Context context) {
        return TokenDanceClient.prefs(context).getString(ENDPOINT, "");
    }

    static boolean hasKey(Context context) {
        return !SecretStore.decrypt(TokenDanceClient.prefs(context).getString(KEY, "")).isEmpty();
    }

    static Connection connection(Context context) throws IOException {
        SharedPreferences prefs = TokenDanceClient.prefs(context);
        String address = prefs.getString(ENDPOINT, "");
        if (address.isEmpty()) throw new IOException("请先设置 Qwen3-ASR 服务地址");
        return new Connection(normalize(address), SecretStore.decrypt(prefs.getString(KEY, "")));
    }

    static Connection draftConnection(Context context, String address, String key, boolean clearKey) throws Exception {
        String endpoint = normalize(address);
        if (key.chars().anyMatch(c -> c <= 32 || c >= 127)) throw new IllegalArgumentException("API Key 含有无效字符");
        if (clearKey) key = "";
        else if (key.isEmpty() && endpoint.equals(endpoint(context))) key = connection(context).key();
        return new Connection(endpoint, key);
    }

    static String testConnection(Connection connection, String expectedModel) throws Exception {
        Request.Builder request = new Request.Builder().url(connection.endpoint() + "/models");
        if (!connection.key().isEmpty()) request.header("Authorization", "Bearer " + connection.key());
        var call = CLIENT.newCall(request.build());
        call.timeout().timeout(12, TimeUnit.SECONDS);
        try (Response response = call.execute()) {
            if (response.code() == 503) throw new IOException(preparationStatus(response));
            if (response.code() == 401 || response.code() == 403) {
                throw new IOException("已连接到电脑，请核对启动窗口里的 API Key");
            }
            if (!response.isSuccessful() || response.body() == null) {
                throw new IOException("服务已响应，请核对地址是否指向 Qwen3-ASR 的 /v1（HTTP " + response.code() + "）");
            }
            var models = new JSONObject(response.body().string()).getJSONArray("data");
            String available = "";
            for (int index = 0; index < models.length(); index++) {
                String id = models.getJSONObject(index).optString("id");
                if (!isModel(id)) continue;
                if (id.equals(expectedModel)) return "连接成功 · " + id;
                available = id;
            }
            if (!available.isEmpty()) {
                return isModel(expectedModel) ? "连接成功，请把转写模型切换为 " + available : "连接成功 · " + available;
            }
            throw new IOException("服务已连接，但模型列表中没有 Qwen3-ASR");
        }
    }

    static String connectionError(Exception error) {
        if (error instanceof java.net.UnknownHostException) return "无法解析电脑地址，请核对服务地址";
        if (error instanceof java.net.ConnectException || error instanceof java.net.NoRouteToHostException) {
            return "连不上电脑的 Qwen3-ASR。请确认电脑服务已启动，手机与电脑处于同一网络，并检查端口转发和防火墙";
        }
        if (error instanceof java.io.InterruptedIOException) return "Qwen3-ASR 响应超时，请检查电脑启动窗口和网络";
        if (error instanceof javax.net.ssl.SSLException) return "安全连接失败。局域网内使用电脑启动窗口显示的 http:// 地址";
        if (error instanceof org.json.JSONException) return "地址已响应，但返回内容与 Qwen3-ASR 接口格式不符";
        return error instanceof IOException || error instanceof IllegalArgumentException
            ? error.getMessage() : "Qwen3-ASR 请求失败，请检查电脑服务";
    }

    private static String preparationStatus(Response response) throws IOException {
        if (response.body() != null) {
            try {
                String detail = new JSONObject(response.body().string()).optString("detail");
                if ("model_loading".equals(detail)) return "电脑服务已连通，模型正在下载或加载，请等待电脑窗口提示就绪";
                if ("model_preparation_failed".equals(detail)) return "电脑服务已连通，模型准备失败，请查看电脑启动窗口";
            } catch (org.json.JSONException ignored) {
                // Other server implementations can return a plain-text 503 response.
            }
        }
        return "Qwen3-ASR 服务暂时不可用（HTTP 503）";
    }

    static String normalize(String input) {
        try {
            URI uri = new URI(input.trim());
            boolean http = "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
            if (!http || uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                    || uri.getRawFragment() != null || uri.getPort() == 0 || uri.getPort() > 65535) {
                throw new IllegalArgumentException();
            }
            String address = uri.normalize().toASCIIString().replaceAll("/+$", "");
            if (address.endsWith(TRANSCRIPTIONS)) address = address.substring(0, address.length() - TRANSCRIPTIONS.length());
            return address.endsWith("/v1") ? address : address + "/v1";
        } catch (Exception invalid) {
            throw new IllegalArgumentException("请输入有效的 Qwen3-ASR HTTP 或 HTTPS 服务地址");
        }
    }

    static void save(Context context, String endpoint, String key, boolean clearKey) throws Exception {
        String address = normalize(endpoint);
        if (key.chars().anyMatch(c -> c <= 32 || c >= 127)) throw new IllegalArgumentException("API Key 含有无效字符");
        SharedPreferences prefs = TokenDanceClient.prefs(context);
        SharedPreferences.Editor editor = prefs.edit().putString(ENDPOINT, address);
        if (clearKey || !address.equals(prefs.getString(ENDPOINT, ""))) editor.remove(KEY);
        if (!clearKey && !key.isEmpty()) editor.putString(KEY, SecretStore.encrypt(key));
        editor.apply();
    }

    static Request request(Connection connection, String model, byte[] wav) {
        if (!isModel(model)) throw new IllegalArgumentException("请选用 Qwen3-ASR 0.6B 或 1.7B");
        MultipartBody body = new MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("model", model)
            .addFormDataPart("response_format", "json")
            .addFormDataPart("file", "recording.wav", RequestBody.create(wav, MediaType.get("audio/wav")))
            .build();
        Request.Builder request = new Request.Builder().url(connection.endpoint() + TRANSCRIPTIONS).post(body);
        if (!connection.key().isEmpty()) request.header("Authorization", "Bearer " + connection.key());
        return request.build();
    }

    static String transcribe(Connection connection, String model, byte[] wav) throws Exception {
        var call = CLIENT.newCall(request(connection, model, wav));
        try (var registration = WorkCancellation.trackNetwork(call::cancel);
             Response response = call.execute()) {
            if (response.code() == 503) throw new IOException(preparationStatus(response));
            if (!response.isSuccessful()) {
                String hint = switch (response.code()) {
                    case 401, 403 -> "请检查 Qwen3-ASR 服务的 API Key 和访问权限";
                    case 400, 404, 422 -> "请核对服务地址和已部署的 Qwen3-ASR 模型 ID";
                    case 429 -> "Qwen3-ASR 服务繁忙，请稍后重试";
                    default -> "Qwen3-ASR 请求失败，请检查服务状态";
                };
                throw new IOException(hint + "（HTTP " + response.code() + "）");
            }
            if (response.body() == null) throw new IOException("Qwen3-ASR 服务返回空结果");
            return new JSONObject(response.body().string()).optString("text").trim();
        }
    }
}

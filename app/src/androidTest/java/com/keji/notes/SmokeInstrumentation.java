package com.keji.notes;

import android.app.Instrumentation;
import android.app.Activity;
import android.content.Context;
import android.graphics.pdf.PdfRenderer;
import android.os.*;
import java.io.*;
import java.time.LocalDate;
import java.util.Arrays;
import org.json.JSONObject;

/** Runs against Android framework APIs with isolated stores and a temporary editor document. */
public class SmokeInstrumentation extends Instrumentation {
    private String imageFixture;
    private String sherpaFixture;
    private String farFieldFixture;
    private String farFieldReference;
    private boolean transcriptOnly;
    private boolean backgroundOnly;
    private boolean cancellationOnly;
    private boolean imageExtractionOnly;
    @Override public void onCreate(Bundle args){
        super.onCreate(args);
        imageFixture = args == null ? null : args.getString("image_fixture");
        sherpaFixture = args == null ? null : args.getString("sherpa_fixture");
        farFieldFixture = args == null ? null : args.getString("far_field_fixture");
        farFieldReference = args == null ? null : args.getString("far_field_reference");
        transcriptOnly = args != null && "true".equals(args.getString("transcript_only"));
        backgroundOnly = args != null && "true".equals(args.getString("background_only"));
        cancellationOnly = args != null && "true".equals(args.getString("cancellation_only"));
        imageExtractionOnly = args != null && "true".equals(args.getString("image_extraction_only"));
        start();
    }
    @Override public void onStart(){
        Bundle result=new Bundle();String namespace="test_"+System.nanoTime();Context context=getTargetContext();File pdfFile=new File(context.getCacheDir(),"smoke-export.pdf");
        try{
            if (cancellationOnly) {
                checkWorkCancellation(context);
                result.putString("stream", "PASS: cancel stops background work and skips queued results.\n");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (imageExtractionOnly) {
                File fixture = File.createTempFile("local_ocr_", ".png", context.getCacheDir());
                try {
                    writeOcrFixture(fixture, "数据模型");
                    checkLocalImageExtraction(context, fixture, "Tesseract 提取文字", "数据模型");
                } finally {
                    fixture.delete();
                }
                result.putString("stream", "PASS: Tesseract extracts Chinese from the image detail and saves a local document.\n");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (backgroundOnly) {
                checkBackgroundExport(context);
                result.putString("stream", "PASS: foreground service keeps export running after Home\n");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (transcriptOnly) {
                checkRecordingTranscript(context, namespace);
                checkQwen3AsrRequest();
                result.putString("stream", "PASS: transcript formatting, quality, and migration\n");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (farFieldFixture != null) {
                result.putString("stream", farFieldReport(context, farFieldFixture, farFieldReference));
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (sherpaFixture != null) {
                checkSherpaAudio(context, sherpaFixture);
                result.putString("stream", "PASS: sherpa-onnx audio processing with installed models.\n");
                finish(Activity.RESULT_OK, result);
                return;
            }
            context.getSharedPreferences(namespace,Context.MODE_PRIVATE).edit().putBoolean("initialized",true)
                .putString("courses","[{\"id\":\"legacy-course\",\"name\":\"历史课程\",\"time\":\"周一 08:00\",\"place\":\"302\",\"teacher\":\"老师\"}]")
                .putString("materials","[{\"id\":\"legacy-note\",\"course\":\"legacy-course\",\"type\":\"思维导图\",\"title\":\"历史笔记\",\"content\":\"原有知识内容\"}]").commit();
            DataStore store=new DataStore(context,namespace);
            check(store.courses.length()==1&&store.materials.length()==1,"Upgrade changed record count");
            check(store.material("legacy-note").optString("type").equals("文档"),"Legacy note was not converted");
            check(store.material("legacy-note").optString("content").equals("原有知识内容"),"Legacy content lost");
            check(store.courses.optJSONObject(0).optString("semester").equals("default"),"Legacy course missing semester");
            check(new DataStore(context,namespace).materials.length()==1,"Upgrade not idempotent");
            store.add("legacy-course","文档","追加文档","新内容","");
            check(new DataStore(context,namespace).count("legacy-course")==2,"Document persistence failed");
            check("A302".equals(TimetablePage.roomLabel("教学楼 A · 302", false)), "Room code lost the building letter");
            check("403\n白综".equals(TimetablePage.roomLabel("白综403机房", true)), "Large course tile did not retain building");
            check("多媒体教室".equals(TimetablePage.roomLabel("多媒体教室", false)), "Room without a number was truncated");
            boolean[] fit = {false};
            runOnMainSync(() -> {
                float previousScale = Ui.scale;
                try {
                    Ui.scale = 1.4f;
                    int width = Ui.dp(context, 36);
                    int height = Ui.dp(context, 64);
                    android.widget.LinearLayout block = TimetablePage.courseBlock(context,
                        DataStore.object("name", "程序设计基础", "place", "教学楼 A · 302", "teacher", "王老师"), 1, height);
                    int exact = android.view.View.MeasureSpec.EXACTLY;
                    block.measure(android.view.View.MeasureSpec.makeMeasureSpec(width, exact),
                        android.view.View.MeasureSpec.makeMeasureSpec(height, exact));
                    block.layout(0, 0, width, height);
                    android.widget.TextView name = (android.widget.TextView) block.getChildAt(0);
                    android.widget.TextView room = (android.widget.TextView) block.getChildAt(1);
                    fit[0] = fitsCourseTile(name) && fitsCourseTile(room) && room.getBottom() <= height;
                } finally {
                    Ui.scale = previousScale;
                }
            });
            check(fit[0], "Compact timetable clipped a class name or room at large font size");
            check(TimetablePage.week(DataStore.object("start","2026-09-07"),LocalDate.of(2026,11,12))==10,"Wrong teaching week");
            check(TimetablePage.monday(LocalDate.of(2026,11,15)).equals(LocalDate.of(2026,11,9)),"Wrong Monday");
            StringBuilder longText=new StringBuilder("课堂文档\n");for(int i=0;i<220;i++)longText.append("第 ").append(i).append(" 行：课堂知识点，验证分页与中文文档输出。\n");
            try(OutputStream out=new FileOutputStream(pdfFile)){DocumentActivity.writePdf(out,longText.toString());}
            try(ParcelFileDescriptor descriptor=ParcelFileDescriptor.open(pdfFile,ParcelFileDescriptor.MODE_READ_ONLY);PdfRenderer renderer=new PdfRenderer(descriptor)){
                check(renderer.getPageCount()>1,"Long document did not paginate");
            }
            checkTokenDanceResponses();
            checkChatLimitActions(context);
            checkClassroomAi(context, getContext(), namespace);
            checkRecordingTranscript(context, namespace);
            checkBackupAndChatRetry(context, namespace);
            checkCourseDeletion(context, namespace);
            checkDocumentEditor(context);
            checkImageSummaryRefresh(context, namespace);
            if (imageFixture != null) {
                String recognized = OfflineImage.readText(new File(context.getCacheDir(), imageFixture));
                check(recognized.contains("软件测试准则") && recognized.replaceAll("\\s+", "").contains("用户需求"),
                    "Classroom image OCR did not preserve the expected Chinese text");
            }
            checkShortSpeechQuality();
            checkLongTranscriptPreview(context);
            checkRecordingControls();
            checkSpeechProtocol();
            checkOfflineTranscriptionDefault(store.prefs);
            result.putString("stream","PASS: migration, PDF, AI responses, media, review progress, transcript deletion, chat retry, backup restore, course deletion, document editor, image summary copy, short speech quality, and offline transcription defaults.\n");finish(Activity.RESULT_OK,result);
        }catch(Throwable error){result.putString("stream","FAIL: "+error);finish(Activity.RESULT_CANCELED,result);}
        finally{context.getSharedPreferences(namespace,Context.MODE_PRIVATE).edit().clear().commit();pdfFile.delete();}
    }

    private void checkWorkCancellation(Context context) throws Exception {
        var registered = new java.util.concurrent.CountDownLatch(1);
        var networkAborted = new java.util.concurrent.CountDownLatch(1);
        var workerExited = new java.util.concurrent.CountDownLatch(1);
        var resultSaved = new java.util.concurrent.atomic.AtomicBoolean();
        WorkCancellation cancellation = new WorkCancellation();
        Activity screen = startActivitySync(new android.content.Intent(context, MainActivity.class)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            runOnMainSync(() -> BackgroundWork.run(context, "测试转写", cancellation, () -> {
                try (var request = WorkCancellation.trackNetwork(networkAborted::countDown)) {
                    registered.countDown();
                    try {
                        networkAborted.await(10, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        WorkCancellation.checkpoint();
                    }
                } finally {
                    workerExited.countDown();
                }
            }));
            check(registered.await(10, java.util.concurrent.TimeUnit.SECONDS), "Worker did not start");
            runOnMainSync(() -> {
                android.app.Dialog progress = AiDialogs.loading(screen, "正在转写录音", "正在处理录音资料", cancellation, () -> {});
                cancellation.post(new Handler(Looper.getMainLooper()), () -> resultSaved.set(true));
                findEditorText(progress.getWindow().getDecorView(), "取消").performClick();
                check(!progress.isShowing(), "Cancel did not close the progress dialog");
            });
            waitForIdleSync();
            check(networkAborted.await(10, java.util.concurrent.TimeUnit.SECONDS), "Active request was not cancelled");
            check(workerExited.await(10, java.util.concurrent.TimeUnit.SECONDS), "Worker did not stop");
            check(!resultSaved.get(), "A cancelled result was still delivered");
        } finally {
            cancellation.cancel();
            runOnMainSync(screen::finish);
        }
    }

    private void checkBackgroundExport(Context context) throws Exception {
        Activity screen = startActivitySync(new android.content.Intent(context, MainActivity.class)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        File file = File.createTempFile("background-export-", ".pdf", context.getCacheDir());
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch completed = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicReference<Exception> failure = new java.util.concurrent.atomic.AtomicReference<>();
        try {
            runOnMainSync(() -> BackgroundWork.run(screen, "导出文档", () -> {
                try {
                    if (!release.await(20, java.util.concurrent.TimeUnit.SECONDS)) throw new IOException("Home not confirmed");
                    try (FileOutputStream output = new FileOutputStream(file)) {
                        DocumentActivity.writePdf(output, "离开课拾后仍可导出");
                    }
                } catch (Exception error) {
                    failure.set(error);
                } finally {
                    completed.countDown();
                }
            }));
            check(waitForBackgroundService(context, true), "Background service did not start");
            try (ParcelFileDescriptor command = getUiAutomation().executeShellCommand("input keyevent KEYCODE_HOME");
                 InputStream stream = new ParcelFileDescriptor.AutoCloseInputStream(command)) {
                while (stream.read() != -1) { }
            }
            waitForIdleSync();
            check(waitForBackgroundService(context, true), "Background service stopped after Home");
            release.countDown();
            check(completed.await(10, java.util.concurrent.TimeUnit.SECONDS), "Export did not finish");
            check(failure.get() == null && file.length() > 0, "Background export failed");
            check(waitForBackgroundService(context, false), "Idle background service remained active");
        } finally {
            release.countDown();
            runOnMainSync(screen::finish);
            file.delete();
        }
    }

    @SuppressWarnings("deprecation")
    private static boolean waitForBackgroundService(Context context, boolean expected) {
        android.app.ActivityManager manager = context.getSystemService(android.app.ActivityManager.class);
        for (int attempt = 0; attempt < 40; attempt++) {
            boolean active = manager.getRunningServices(20).stream().anyMatch(item ->
                item.foreground && BackgroundWork.class.getName().equals(item.service.getClassName()));
            if (active == expected) return true;
            SystemClock.sleep(100);
        }
        return false;
    }

    private static String farFieldReport(Context context, String fixture, String reference) throws Exception {
        check(reference != null && !reference.isEmpty() && reference.length() <= 300, "A short reference transcript is required");
        File recording = new File(context.getCacheDir(), fixture);
        SherpaModels models = new SherpaModels(context);
        StringBuilder report = new StringBuilder("\n");
        for (SherpaAudio.Trial trial : SherpaAudio.Trial.values()) {
            if (trial.usesDenoiser() && !models.has(SherpaModels.DENOISE)) {
                report.append(trial.name()).append(" SKIPPED: GTCRN unavailable\n");
                continue;
            }
            long start = SystemClock.elapsedRealtime();
            OfflineSpeech.Transcript result = OfflineSpeech.transcribe(context, recording, stage -> {}, part -> {}, trial);
            int[] errors = transcriptErrors(reference, result.text);
            report.append(trial.name()).append(" duration_ms=").append(SystemClock.elapsedRealtime() - start)
                .append(" pss_kb=").append(Debug.getPss()).append(" substitutions=").append(errors[0])
                .append(" deletions=").append(errors[1]).append(" insertions=").append(errors[2])
                .append(" reference_chars=").append(errors[3])
                .append(" review=").append(result.needsReview)
                .append(" text=").append(result.text.replace('\n', ' ')).append('\n');
        }
        return report.toString();
    }

    private static int[] transcriptErrors(String expected, String actual) {
        int[] reference = expected.replaceAll("[^\\p{L}\\p{N}]", "").codePoints().toArray();
        int[] transcript = actual.replaceAll("[^\\p{L}\\p{N}]", "").codePoints().toArray();
        int[][] cost = new int[reference.length + 1][transcript.length + 1];
        for (int i = 0; i <= reference.length; i++) cost[i][0] = i;
        for (int j = 0; j <= transcript.length; j++) cost[0][j] = j;
        for (int i = 1; i <= reference.length; i++) {
            for (int j = 1; j <= transcript.length; j++) {
                int substitute = cost[i - 1][j - 1] + (reference[i - 1] == transcript[j - 1] ? 0 : 1);
                cost[i][j] = Math.min(substitute, 1 + Math.min(cost[i][j - 1], cost[i - 1][j]));
            }
        }
        int[] counts = {0, 0, 0, reference.length};
        int i = reference.length;
        int j = transcript.length;
        while (i > 0 || j > 0) {
            if (i > 0 && j > 0 && cost[i][j] == cost[i - 1][j - 1] + (reference[i - 1] == transcript[j - 1] ? 0 : 1)) {
                if (reference[--i] != transcript[--j]) counts[0]++;
            } else if (i > 0 && cost[i][j] == cost[i - 1][j] + 1) {
                i--;
                counts[1]++;
            } else {
                j--;
                counts[2]++;
            }
        }
        return counts;
    }

    private static void checkSherpaAudio(Context context, String fixture) throws Exception {
        File recording = new File(context.getCacheDir(), fixture);
        SherpaModels models = new SherpaModels(context);
        SherpaAudio engine = new SherpaAudio(models);
        String timeline = engine.analyze(recording, SherpaAudio.Mode.DETECT, part -> {});
        check(timeline.contains("检测到人声") && timeline.contains("00:"), "Sherpa VAD produced no speech timeline");
        if (FunAsrModel.available(context)) {
            String text = engine.transcribeWithFunAsr(context, recording, status -> {}, part -> {});
            check(RecordingTranscript.contentLength(text) > 2, "Bundled Fun-ASR produced an empty transcript");
        }
        if (models.canTranscribe()) {
            String text = engine.analyze(recording, SherpaAudio.Mode.TRANSCRIBE, part -> {});
            check(RecordingTranscript.contentLength(text) > 2, "SenseVoice produced an empty transcript");
        }
        if (models.has(SherpaModels.SPEAKER)) {
            String speakers = engine.analyze(recording, SherpaAudio.Mode.SPEAKERS, part -> {});
            check(speakers.contains("说话人 1"), "3D-Speaker produced no speaker label");
        }
        if (models.has(SherpaModels.DENOISE)) {
            File voice = File.createTempFile("sherpa-voice-", ".wav", context.getCacheDir());
            File background = File.createTempFile("sherpa-background-", ".wav", context.getCacheDir());
            try {
                engine.audioTracks(recording, voice, background, part -> {});
                check(voice.length() > 44 && voice.length() == background.length(), "Sherpa output tracks were empty or misaligned");
            } finally {
                voice.delete();
                background.delete();
            }
        }
    }

    private static boolean fitsCourseTile(android.widget.TextView text) {
        android.text.Layout layout = text.getLayout();
        if (layout == null || layout.getLineCount() == 0 || layout.getHeight() > text.getHeight()) return false;
        int lastLine = layout.getLineCount() - 1;
        return layout.getLineEnd(lastLine) == text.length() && layout.getEllipsisCount(lastLine) == 0;
    }

    private static void checkShortSpeechQuality() {
        byte[] quiet = new byte[32000];
        java.nio.ByteBuffer pcm = java.nio.ByteBuffer.wrap(quiet).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 16000; i++) pcm.putShort((short) (i % 20 < 10 ? 75 : -75));
        SpeechAudio adjusted = SpeechAudio.prepare(quiet);
        check(adjusted.activeSeconds > 0.9 && pcm.getShort(0) > 400, "Quiet audio was not raised to a usable level");
        byte[] changing = new byte[64000];
        java.nio.ByteBuffer mixed = java.nio.ByteBuffer.wrap(changing).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 32000; i++) {
            int amplitude = i < 16000 ? 16000 : 75;
            mixed.putShort((short) (i % 20 < 10 ? amplitude : -amplitude));
        }
        SpeechAudio.prepare(changing);
        check(Math.abs(mixed.getShort(36000)) > 400 && Math.abs(mixed.getShort(1000)) <= 28000,
            "Loud sections prevented enhancement of quiet speech");
        byte[] offset = new byte[32000];
        java.nio.ByteBuffer baseline = java.nio.ByteBuffer.wrap(offset).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 16000; i++) baseline.putShort((short) 250);
        check(SpeechAudio.prepare(offset).activeSeconds < 0.1 && baseline.getShort(offset.length - 2) == 0,
            "Constant microphone offset was treated as speech");
        check(SpeechAudio.prepare(new byte[96000]).activeSeconds == 0, "Silence was treated as active audio");
        check(OfflineSpeech.needsReview("很了", 1.7, 0.48, 0.9), "Tiny fragment of longer speech was accepted");
        check(!OfflineSpeech.needsReview("好的", 0.54, 0.51, 0.94), "A genuine short utterance was rejected");
        check(!OfflineSpeech.needsReview("12345", 1.6, 1.36, 0.91), "A clear digit sequence was rejected");
        check("12345".equals(OfflineSpeech.chooseDigitTranscript("一啊\n345", "12345")),
            "A verified middle digit could not repair a short sequence");
        check("一啊\n345".equals(OfflineSpeech.chooseDigitTranscript("一啊\n345", "12395")),
            "Numeric retry changed an already recognized digit");
        check(OfflineSpeech.needsReview("一啊\n345", 2.0, 1.8, 0.95),
            "An unresolved digit gap was accepted as verified text");
    }

    private void checkLongTranscriptPreview(Context context) {
        MainActivity activity = (MainActivity) startActivitySync(new android.content.Intent(context, MainActivity.class)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        android.app.AlertDialog[] dialog = new android.app.AlertDialog[1];
        String[] materialId = new String[1];
        try {
            StringBuilder fragment = new StringBuilder();
            for (int index = 0; index < 250; index++) fragment.append("这是一段较长的录音转写正文\n");
            fragment.append("末尾转写测试");
            runOnMainSync(() -> {
                DataStore store = new DataStore(activity);
                JSONObject source = store.add("", "录音", "长转写测试录音", "", "");
                materialId[0] = source.optString("id");
                dialog[0] = activity.showUnclearTranscript(source, fragment.toString());
                check(dialog[0] != null, "Long transcription dialog did not open");
            });
            waitForIdleSync();
            runOnMainSync(() -> {
                android.widget.TextView text = findEditorText(dialog[0].getWindow().getDecorView(), "末尾转写测试", false);
                check(text != null && text.getParent() instanceof android.widget.ScrollView,
                    "Long transcription was truncated or not put in a scrollable view");
                android.widget.ScrollView scroller = (android.widget.ScrollView) text.getParent();
                scroller.scrollTo(0, text.getHeight());
                check(scroller.getScrollY() > 0 && scroller.getScrollY() + scroller.getHeight() >= text.getHeight()
                    && dialog[0].getButton(android.app.AlertDialog.BUTTON_NEGATIVE).isShown(),
                    "Long transcription cannot scroll to the end with the Close button available");
            });
        } finally {
            runOnMainSync(() -> {
                if (dialog[0] != null) dialog[0].dismiss();
                DataStore store = new DataStore(activity);
                for (int i = 0; i < store.materials.length(); i++) {
                    if (store.materials.optJSONObject(i).optString("id").equals(materialId[0])) {
                        store.removeMaterial(i);
                        store.save();
                        break;
                    }
                }
                activity.finish();
            });
        }
    }

    private static void checkOfflineTranscriptionDefault(android.content.SharedPreferences preferences) {
        preferences.edit().putBoolean("reviewTranscriptWithAi", true).apply();
        check(!TokenDanceClient.allowsOnlineTranscription(preferences), "Transcription must start offline");
        check(!TokenDanceClient.allowsTranscriptCopyedit(preferences), "Legacy AI copyediting must not send transcription text");
        preferences.edit().putBoolean(TokenDanceClient.ALLOW_ONLINE_TRANSCRIPTION, true).apply();
        check(TokenDanceClient.allowsOnlineTranscription(preferences), "Explicit online transcription opt-in was ignored");
        check(!TokenDanceClient.allowsTranscriptCopyedit(preferences), "Online transcription opt-in must not enable AI copyediting");
        preferences.edit().putBoolean(TokenDanceClient.REVIEW_TRANSCRIPT_WITH_AI, true).apply();
        check(TokenDanceClient.allowsTranscriptCopyedit(preferences), "Explicit AI copyediting opt-in was ignored");
        preferences.edit().putBoolean(TokenDanceClient.ALLOW_ONLINE_TRANSCRIPTION, false).apply();
        check(!TokenDanceClient.allowsTranscriptCopyedit(preferences), "Disabling online transcription must block AI copyediting");
    }

    private static void checkSpeechProtocol() throws Exception {
        check(TokenDanceSpeech.connectionError(new java.net.SocketTimeoutException(), 0, false).contains("超时"),
            "Speech handshake timeout was reported as an unknown failure");
        check(TokenDanceSpeech.connectionError(new java.net.UnknownHostException(), 0, false).contains("DNS"),
            "Speech lookup failure did not show a DNS diagnosis");
        check(TokenDanceSpeech.connectionError(new javax.net.ssl.SSLHandshakeException("test"), 0, false).contains("安全连接"),
            "TLS negotiation failure was not distinguished");
        check(TokenDanceSpeech.connectionError(null, 403, false).contains("无权")
            && TokenDanceSpeech.connectionError(null, 503, false).contains("暂时不可用"),
            "Speech permissions and service failure were not distinguished");
        check(TokenDanceSpeech.FILE_MODEL.equals(TokenDanceSpeech.alternateModel(TokenDanceSpeech.QWEN_MODEL))
            && TokenDanceSpeech.QWEN_MODEL.equals(TokenDanceSpeech.alternateModel(TokenDanceSpeech.FILE_MODEL)),
            "Speech fallback did not select the alternate transport");
        TokenDanceSpeech.Session rejection = new TokenDanceSpeech.Session("test");
        rejection.accept(new JSONObject().put("header", new JSONObject()
            .put("event", "task-failed").put("error_code", "Forbidden")));
        try {
            rejection.checkFailure();
            throw new AssertionError("Gateway rejection without a task ID was ignored");
        } catch (IOException expected) {
            check(expected.getMessage().contains("Forbidden"), "Speech failure code was lost");
        }
        JSONObject start = TokenDanceSpeech.command("test", true);
        JSONObject payload = start.getJSONObject("payload");
        check(payload.getString("task").equals("asr") && payload.getString("function").equals("recognition")
            && payload.getString("model").equals(TokenDanceSpeech.QWEN_MODEL)
            && payload.getJSONObject("parameters").getInt("sample_rate") == 16000, "Invalid Qwen ASR start command");
        check("finish-task".equals(TokenDanceSpeech.command("test", false).getJSONObject("header").getString("action")),
            "Invalid Qwen ASR finish command");
        TokenDanceSpeech.Session session = new TokenDanceSpeech.Session("test");
        for (boolean complete : new boolean[]{false, true, true}) {
            JSONObject sentence = new JSONObject().put("sentence_id", 1).put("text", complete ? "12345" : "12")
                .put("sentence_end", complete);
            session.accept(new JSONObject()
                .put("header", new JSONObject().put("task_id", "test").put("event", "result-generated"))
                .put("payload", new JSONObject().put("output", new JSONObject().put("sentence", sentence))));
        }
        check("12345".equals(session.text()), "Partial or duplicate Qwen sentences leaked into the document");
    }

    private static void checkCourseDeletion(Context context, String namespace) {
        DataStore store = new DataStore(context, namespace);
        store.course("临时测试课程", "", "", "");
        String course = store.courses.optJSONObject(store.courses.length() - 1).optString("id");
        String attached = store.add(course, "文档", "课程资料", "应保留的正文", "").optString("id");
        check(store.removeCourse(course), "Course removal failed");
        DataStore reopened = new DataStore(context, namespace);
        JSONObject material = reopened.material(attached);
        check(reopened.courseForId(course) == null && material != null && material.optString("course").isEmpty()
            && "应保留的正文".equals(material.optString("content")), "Removing a course lost its linked materials");
    }

    private void checkDocumentEditor(Context context) {
        String body = "例子：函数 \\(f(x)=x^2\\)，求导数。\n\n**用导数定义计算：**\n\n"
            + "\\[\nf'(2)=\\lim_{\\Delta x\\to 0}\\frac{f(2+\\Delta x)-f(2)}{\\Delta x}\n\\]";
        String summary = "会议决定周五提交。\n\n| 项目 | 日期 |\n| --- | --- |\n| 测试结果 | 周五 |";
        String imageDocument = "原始资料：白板照片\n\n" + summary + "\n\n图片识别原文\n识别到的照片原文";
        check(summary.equals(DocumentActivity.imageSummaryText(imageDocument)), "Existing image summary was not extracted");
        check(DocumentActivity.imageSummaryText("原始资料：录音\n\n" + summary + "\n\n原始转写\n录音正文").isEmpty(),
            "Audio transcript was mistaken for an image summary");
        check(AiRichText.hasFormatting("只有行内公式 \\(x^2\\)"), "Inline LaTeX did not enable preview");
        check(!AiRichText.hasFormatting("普通课堂笔记\n原样保留这一行。"), "Plain text was misclassified");
        android.content.Intent intent = new android.content.Intent(context, DocumentActivity.class)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        DocumentActivity activity = (DocumentActivity) startActivitySync(intent);
        try {
            waitForIdleSync();
            runOnMainSync(() -> {
                activity.titleInput.setText("公式排版测试");
                activity.bodyInput.setText(body);
                android.view.View root = activity.getWindow().getDecorView();
                findEditorText(root, "排版预览").performClick();
                check(activity.bodyInput == null && findEditorText(root, "Δ x") != null,
                    "Block formula was not rendered in the editor preview");
                String headingText = "用导数定义计算：";
                android.widget.TextView heading = findEditorText(root, headingText, false);
                int headingStart = heading == null ? -1 : heading.getText().toString().indexOf(headingText);
                check(heading != null && heading.getText() instanceof android.text.Spanned
                    && ((android.text.Spanned) heading.getText()).getSpans(headingStart, headingStart + headingText.length(),
                        android.text.style.StyleSpan.class).length > 0, "Markdown bold was not rendered");
                findEditorText(root, "编辑正文").performClick();
                check(body.equals(activity.bodyInput.getText().toString()), "Preview modified the editable source");
                activity.bodyInput.append("\n\n计算结果为 4。");
                findEditorText(root, "排版预览").performClick();
                findEditorText(root, "保存").performClick();
                JSONObject saved = new DataStore(context).material(activity.id);
                check(saved != null && (body + "\n\n计算结果为 4。").equals(saved.optString("content")),
                    "Saving from preview lost the draft or original formula");
                findEditorText(root, "编辑全文").performClick();
                check(activity.bodyInput == null && findEditorText(root, "排版预览").isSelected(),
                    "An existing formatted document did not open in preview");
                findEditorText(root, "编辑正文").performClick();
                activity.bodyInput.setText(imageDocument);
                findEditorText(root, "保存").performClick();
                check(findEditorText(root, "测试结果") != null && findEditorText(root, "项目") != null,
                    "Markdown table was not laid out in separate cells");
                android.content.ClipboardManager clipboard = activity.getSystemService(android.content.ClipboardManager.class);
                android.content.ClipData original = clipboard.getPrimaryClip();
                try {
                    findEditorText(root, "复制总结").performClick();
                    android.content.ClipData copied = clipboard.getPrimaryClip();
                    check(copied != null && summary.contentEquals(copied.getItemAt(0).getText()),
                        "Copy included source metadata or image OCR text");
                } finally {
                    if (original != null) clipboard.setPrimaryClip(original);
                    else if (Build.VERSION.SDK_INT >= 28) clipboard.clearPrimaryClip();
                }
            });
        } finally {
            runOnMainSync(() -> {
                if (activity.id != null) {
                    DataStore cleanup = new DataStore(context);
                    for (int i = 0; i < cleanup.materials.length(); i++) {
                        if (!activity.id.equals(cleanup.materials.optJSONObject(i).optString("id"))) continue;
                        cleanup.removeMaterial(i);
                        cleanup.prefs.edit().putString("materials", cleanup.materials.toString()).commit();
                        break;
                    }
                }
                activity.finish();
            });
        }
    }

    private static void checkImageSummaryRefresh(Context context, String namespace) {
        DataStore store = new DataStore(context, namespace);
        JSONObject image = store.add("", "图片", "课堂照片", "", "");
        JSONObject other = store.add("", "图片", "课堂照片", "", "");
        DataStore.put(image, "recognized_text", "軟件測試準則");
        DataStore.put(other, "recognized_text", "另一张图");
        JSONObject previous = store.add("", "文档", "课堂照片 · 总结",
            "原始资料：课堂照片\n\n旧总结\n\n图片识别原文\n軟件測試準則", "");
        check(ImageSummary.source(store, previous) == image, "Legacy image summary did not find its original image");
        String statusTail = "\n\nPCL\n\n回\n\n100%\n\n19:03\n\n2026/12/l";
        String sourceText = "二、需求分析方法\n正文日期为 2026/12/7，完成率为 100%。";
        check(DocumentText.imageSourceText("体中文(中国大陆)\n\n" + sourceText + statusTail).equals(sourceText),
            "Image source retained screen status or dropped substantive date");
        String fragmentedStatus = "\n\n回\n\n圆豆\n\n中\n\n• 口批注白共享\n\n令x\n\n104% ：\n\n2026\n\n20:05";
        String bodyWithOverlay = "鼓据楼型中色含含3种相互美联的信息：\n\n安升级计划\n\n数据对象。";
        String cleanedOcr = ImageText.correctOcrPhrases(DocumentText.imageSourceText(bodyWithOverlay + fragmentedStatus));
        check(cleanedOcr.equals("数据模型中包含3种相互关联的信息：\n\n数据对象。"),
            "Local OCR retained fragmented taskbar or missed known wrong-word patterns");
        check(DocumentText.imageSourceText(sourceText + "\n\n• 口批 注 / 共 享\n\n104 % ： 20 : 05\n2026").equals(sourceText),
            "Combined zoom and clock should not enter the image document");
        check(DocumentText.imageSourceText(sourceText + "\n104%\n20:05 2026/12/7").equals(sourceText),
            "Combined date and clock should not enter the image document");
        String legitimate = "升级计划\n正文介绍批注与共享。\n\n2026\n20:05";
        check(DocumentText.imageSourceText(legitimate).equals(legitimate), "Date and year without toolbar evidence must survive");
        String captured = "文(中国大陆\n\n" + sourceText + "\n\nPCL\n\n104%\n\n20:26-\n2026/12/7";
        check(DocumentText.imageSourceText(captured).equals(sourceText), "Clipped toolbar and clock remained in the OCR result");
        String schedule = "晚课安排\n\n20:26–21:10\n2026/12/7";
        check(DocumentText.imageSourceText(schedule).equals(schedule), "Lesson time range and date were dropped");
        JSONObject extracted = store.add("", "文档", "课堂照片 · 提取文字", captured, "");
        DataStore.put(other, "image_text_doc", extracted.optString("id"));
        check(ImageSummary.displayContent(store, extracted).equals(sourceText), "Existing local text document retained toolbar text");
        check(ImageSummary.extractionSource(store, extracted) == other, "Existing extraction did not find the original image");
        check(ImageSummary.displayContent(store, DataStore.object("content", captured)).equals(captured),
            "Image cleanup changed an unrelated manual document");
        String summaryWithNotes = "数据模型（原文作“代化”，含义不确定）包含关联信息。"
            + "原文末尾的界面状态及时间信息不属于正文内容。\n生成日期：2026/12/7";
        check(DocumentText.imageSummaryBody(summaryWithNotes).equals("数据模型包含关联信息。"),
            "Image summary retained model commentary or generated date");
        JSONObject legacy = new JSONObject();
        String heading = "\n\n图片识别原文\n";
        DataStore.put(legacy, "content", "原始资料：课堂照片\n\n<think>校对过程</think>" + summaryWithNotes + heading
            + captured);
        check(ImageSummary.displayContent(store, legacy).equals("原始资料：课堂照片\n\n数据模型包含关联信息。" + heading + sourceText),
            "Old image summary still displays AI notes or screen status");
        int count = store.materials.length();
        JSONObject refreshed = ImageSummary.save(store, image, previous, "新总结\n\n图片识别原文\n软件测试准则");
        check(refreshed == previous && store.materials.length() == count && ImageSummary.source(store, refreshed) == image,
            "Refreshing an image summary duplicated the original document or lost the image link");
        String normalized = ImageText.normalize("軟件測試\uFFFD\r\nAPI x²");
        var ocrLines = java.util.List.of(
            new ImageText.Line("文(中国大陆", 40, 65, 160, 88, 0),
            new ImageText.Line("E-R图是用来建立敷 据模", 40, 100, 430, 122, 0),
            new ImageText.Line("型的工具。", 40, 128, 150, 150, 0),
            new ImageText.Line("■数据模型包含三种信息：", 40, 175, 400, 197, 1),
            new ImageText.Line("|教据对象的属性", 40, 211, 270, 233, 1),
            new ImageText.Line("完成率 100%", 40, 850, 180, 869, 2),
            new ImageText.Line("PCL", 560, 902, 600, 920, 3),
            new ImageText.Line("100% <", 560, 923, 620, 941, 3),
            new ImageText.Line("20:26-", 560, 947, 620, 965, 3),
            new ImageText.Line("2026/12/7", 560, 969, 650, 987, 3));
        String local = ImageText.formatLocal(ocrLines, 700, 1000);
        check(local.equals("E-R图是用来建立数据模型的工具。\n\n• 数据模型包含三种信息：\n"
            + "• 数据对象的属性\n\n完成率 100%"), "Local OCR lost paragraph, list, or footer boundaries");
        check(ImageText.formatLocal(ocrLines.subList(ocrLines.size() - 2, ocrLines.size()), 700, 1000).contains("2026/12/7"),
            "Local OCR discarded dates without adjacent status indicators");
        String vocabulary = "=break down:\n以简体中文(中国大陆)辅助功能：调查\n样式\n辅助功能设计与测试\n";
        check("=break down:\n辅助功能设计与测试\n".equals(DocumentText.withoutStatusText(vocabulary)),
            "Document cleanup removed genuine vocabulary or kept the wrapped status line");
        check("Give=offer=provide".equals(ImageText.normalize(
            "Give=offer=provide\n简体中文（中国大陆）辅助功能：调查样式")),
            "Image cleanup left an editor status line at the end");
        check(normalized.endsWith("[字迹不清]\nAPI x²"), "Image cleanup lost punctuation or math");
        if (Build.VERSION.SDK_INT >= 29) check(normalized.startsWith("软件测试"), "Chinese script was not normalized");
    }

    private static android.widget.TextView findEditorText(android.view.View view, String text) {
        return findEditorText(view, text, true);
    }

    private static android.widget.TextView findEditorText(android.view.View view, String text, boolean exact) {
        if (view instanceof android.widget.TextView) {
            android.widget.TextView label = (android.widget.TextView) view;
            if (exact ? text.contentEquals(label.getText()) : label.getText().toString().contains(text)) return label;
        }
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                android.widget.TextView child = findEditorText(group.getChildAt(i), text, exact);
                if (child != null) return child;
            }
        }
        return null;
    }

    private static void checkRecordingTranscript(Context context, String namespace) {
        check(TokenDanceClient.acceptsTranscriptSupplement("今天下午开灰，3点到",
            "今天下午开会，请于3点到。"), "Context-supported supplement was rejected");
        check(!TokenDanceClient.acceptsTranscriptSupplement("今天下午3点开会",
            "今天下午8点开会"), "Supplement changed an explicit number");
        check("今天下课，记得交作业。明天见".equals(
            RecordingTranscript.paragraph("今天下课\n记得交作业。\n明天见")), "Chinese transcript did not reflow");
        check("Please hand this in. See you tomorrow.".equals(
            RecordingTranscript.paragraph("Please hand this in.\r\nSee you tomorrow.")), "English transcript did not reflow");
        check(RecordingTranscript.fragmented("让着汗\n这个也是着的工业是二基本往\n其中稍微不能拖了\n更高级的的让女儿\n"
            + "交费落在的期盼也政府啊无重大好玩改变\n满脸的这是马肉会员往\n是\n而告诉\n而不是将一遍\n机场可以\n机器之间让人\n二的可以了\n是面"),
            "Long fragmented transcript passed the quality check");
        DataStore store = new DataStore(context, namespace);
        JSONObject audio = store.add("", "录音", "测试录音", "", "");
        JSONObject legacy = store.add("", "文档", "测试录音 · 转写原文",
            "AI 校订稿\n第一节讲解导数定义\n\n本机转写原文\n第一节讲解导数顶义", "");
        DataStore.put(audio, "transcript_doc", legacy.optString("id"));
        DataStore.put(audio, "transcript", "第一节讲解导数顶义");
        store.save();
        store = new DataStore(context, namespace);
        audio = store.material(audio.optString("id"));
        legacy = store.material(legacy.optString("id"));
        check("第一节讲解导数定义".equals(legacy.optString("content")), "Legacy transcript still shows both versions");
        int count = store.materials.length();
        RecordingTranscript.save(store, audio, "导数", RecordingTranscript.CLOUD);
        RecordingTranscript.save(store, audio, "第一节讲解导数顶义", RecordingTranscript.LOCAL);
        check("第一节讲解导数定义".equals(legacy.optString("content")), "An incomplete or weaker result replaced the transcript");
        RecordingTranscript.save(store, audio, "第一节课讲解导数的定义", RecordingTranscript.CLOUD);
        check("第一节课讲解导数的定义".equals(legacy.optString("content")) && store.materials.length() == count,
            "Re-transcribing created a duplicate document");
        DataStore.put(legacy, "content", "人工确认的一节课笔记");
        RecordingTranscript.save(store, audio, "第一节课讲解导数的定义和例子", RecordingTranscript.CLOUD);
        check("人工确认的一节课笔记".equals(legacy.optString("content")), "A retry overwrote edited text");
        check("67389".equals(OfflineSpeech.chooseDigitTranscript("呢\n7389", "67389")), "Digit decoder did not recover leading digit");
        JSONObject numberRecording = store.add("", "录音", "数字录音", "", "");
        JSONObject numberDoc = RecordingTranscript.save(store, numberRecording, "呢\n7389", RecordingTranscript.REVIEWED);
        RecordingTranscript.save(store, numberRecording, "67389", RecordingTranscript.LOCAL);
        check("67389".equals(numberDoc.optString("content")), "Verified digit recovery did not update existing text");
        store.removeMaterial(store.materials.length() - 1);
        store.save();
        JSONObject surviving = new DataStore(context, namespace).material(numberRecording.optString("id"));
        check(surviving != null && !surviving.has("transcript") && !surviving.has("transcript_doc"),
            "Deleting a transcript left a cached document association");
        store = new DataStore(context, namespace);
        surviving = store.material(numberRecording.optString("id"));
        DataStore.put(surviving, "transcript_doc", numberDoc.optString("id"));
        DataStore.put(surviving, "transcript", "旧版本留下的缓存");
        store.save();
        check(!new DataStore(context, namespace).material(numberRecording.optString("id")).has("transcript"),
            "An existing orphaned transcript could be recreated");
        JSONObject shortRecording = store.add("", "录音", "短句录音", "", "");
        JSONObject shortDoc = RecordingTranscript.save(store, shortRecording, "很了", RecordingTranscript.REVIEWED);
        RecordingTranscript.save(store, shortRecording, "明天下午三点见", RecordingTranscript.LOCAL);
        check("明天下午三点见".equals(shortDoc.optString("content")), "A complete re-transcription could not replace a short fragment");
        check("呢\n7389".equals(OfflineSpeech.chooseDigitTranscript("呢\n7389", "67489")), "Digit decoder accepted contradictory digits");
        check("今天做二三四五题".equals(OfflineSpeech.chooseDigitTranscript("今天做二三四五题", "12345")), "Digit decoder discarded a sentence");
        check(!TokenDanceClient.acceptsTranscriptReview("在 302 教室讲完了今天的例题", "在 302 教室", false),
            "AI copyedit was allowed to truncate a sentence");
    }

    private static void checkQwen3AsrRequest() throws Exception {
        String endpoint = Qwen3Asr.normalize("http://192.168.1.10:8000/v1/audio/transcriptions/");
        check(endpoint.equals("http://192.168.1.10:8000/v1"), "Qwen3-ASR base address added an extra path");
        for (String model : new String[]{Qwen3Asr.SMALL, Qwen3Asr.LARGE}) {
            okhttp3.Request request = Qwen3Asr.request(new Qwen3Asr.Connection(endpoint, "test-key"),
                model, TokenDanceClient.waveBytes(new byte[0]));
            okio.Buffer bytes = new okio.Buffer();
            request.body().writeTo(bytes);
            String payload = bytes.readUtf8();
            check(request.method().equals("POST") && request.url().encodedPath().equals("/v1/audio/transcriptions")
                && "Bearer test-key".equals(request.header("Authorization"))
                && payload.contains(model) && payload.contains("name=\"response_format\"")
                && payload.contains("filename=\"recording.wav\"") && payload.contains("RIFF"),
                "Qwen3-ASR multipart request did not contain the selected model and WAV file");
        }
    }

    private static void checkBackupAndChatRetry(Context context, String namespace) throws Exception {
        String targetName = namespace + "_restore";
        DataStore source = new DataStore(context, namespace);
        DataStore target = new DataStore(context, targetName);
        ChatHistoryStore chats = new ChatHistoryStore(context, namespace);
        String sessionId = chats.createSession("能解释这道题吗").getString("id");
        String messageId = chats.recordQuestion(sessionId, "能解释这道题吗", "参考笔记", "");
        check(messageId.equals(chats.recordQuestion(sessionId, "能解释这道题吗", "参考笔记", messageId)),
            "Retry did not reuse the original message");
        check(chats.getSession(sessionId).getJSONArray("messages").length() == 1, "Retry saved a duplicate question");
        chats.appendMessage(sessionId, "assistant", "最终回答", "");
        check(chats.recordQuestion(sessionId, "能解释这道题吗", "参考笔记", messageId).isEmpty(),
            "Already answered question could be retried");

        File media = new File(context.getCacheDir(), namespace + "-media");
        File original = new File(media, "audio.m4a");
        File photo = new File(media, "photo.jpg");
        File restoredAudio = null;
        File restoredPhoto = null;
        check(media.mkdir(), "Could not create the media test directory");
        try {
            byte[] audioBytes = new byte[32 * 1024];
            new java.util.Random(27).nextBytes(audioBytes);
            byte[] photoBytes = {5, 8, 13};
            java.nio.file.Files.write(original.toPath(), audioBytes);
            java.nio.file.Files.write(photo.toPath(), photoBytes);
            String courseId = source.courses.getJSONObject(0).getString("id");
            String audioId = source.add(courseId, "录音", "需要迁移的录音", "", original.getPath()).getString("id");
            String photoId = source.add(courseId, "图片", "需要迁移的图片", "", photo.getPath()).getString("id");
            String documentId = source.add(courseId, "文档", "需要迁移的文档", "备份测试正文", "").getString("id");
            source.prefs.edit().putString("slots_default", "09:00-09:45").putFloat("font", 1.15f)
                .putString("reviewGenerated", "旧清单").putString("reviewChecks", "0")
                .putString(ReviewChecklists.ACTIVE, courseId).putString("tokendance_key", "private-fixture").commit();
            ReviewChecklists checklists = new ReviewChecklists(source.prefs);
            checklists.save(courseId, DataStore.object("result", "科目清单", "checks", "1"));
            new ReviewProgress(source.prefs).record("第一题", "测试笔记", false);
            target.prefs.edit().putString("tokendance_key", "keep-local-fixture").commit();

            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            LocalBackup.write(bytes, source.prefs, chats.savedSessions(), media);
            byte[] archive = bytes.toByteArray();
            String previousMaterials = target.prefs.getString("materials", "");
            try (LocalBackup.Restore unused = LocalBackup.prepare(
                    new ByteArrayInputStream(Arrays.copyOf(archive, archive.length / 2)), media)) {
                throw new AssertionError("A backup with a truncated attachment passed validation");
            } catch (IOException expected) {
                check(previousMaterials.equals(target.prefs.getString("materials", "")), "Invalid backup altered saved data");
            }
            try (LocalBackup.Restore restore = LocalBackup.prepare(new ByteArrayInputStream(archive), media)) {
                restore.apply(target.prefs);
            }
            target = new DataStore(context, targetName);
            restoredAudio = new File(target.material(audioId).getString("path"));
            restoredPhoto = new File(target.material(photoId).getString("path"));
            check(!original.equals(restoredAudio) && Arrays.equals(audioBytes, java.nio.file.Files.readAllBytes(restoredAudio.toPath())),
                "Restored audio was not moved to a local path with its original bytes");
            check(Arrays.equals(photoBytes, java.nio.file.Files.readAllBytes(restoredPhoto.toPath())), "Photo bytes changed");
            check("备份测试正文".equals(target.material(documentId).optString("content")), "Document was not restored");
            check(target.courseForId(courseId) != null && "09:00-09:45".equals(target.slots()), "Timetable or periods were not restored");
            ReviewChecklists restoredReview = new ReviewChecklists(target.prefs);
            check(new ReviewProgress(target.prefs).pending().size() == 1
                && "旧清单".equals(restoredReview.get(ReviewChecklists.UNCLASSIFIED).optString("result"))
                && "0".equals(restoredReview.get(ReviewChecklists.UNCLASSIFIED).optString("checks"))
                && "1".equals(restoredReview.get(courseId).optString("checks"))
                && "科目清单".equals(restoredReview.get(courseId).optString("result"))
                && courseId.equals(target.prefs.getString(ReviewChecklists.ACTIVE, "")),
                "Subject checklists, migrated checklist, or review progress were not restored");
            check(new ChatHistoryStore(context, targetName).getSession(sessionId).getJSONArray("messages").length() == 2,
                "Chat history was not restored");
            check("keep-local-fixture".equals(target.prefs.getString("tokendance_key", ""))
                && target.prefs.getFloat("font", 1f) == 1.15f, "Destination credential or restored appearance changed");
        } finally {
            target.prefs.edit().clear().commit();
            if (restoredPhoto != null) restoredPhoto.delete();
            if (restoredAudio != null) {
                restoredAudio.delete();
                restoredAudio.getParentFile().delete();
            }
            original.delete();
            photo.delete();
            media.delete();
        }
    }

    private void checkClassroomAi(Context context, Context testContext, String namespace) throws Exception {
        NoteReference reference = new NoteReference("高数", "导数表示瞬时变化率。\n另一个例题。", "导数是什么？");
        check(reference.prompt("导数是什么？").contains("导数表示瞬时变化率。"), "Reference not sent");
        String answer = reference.withSources("请看 [1]，以及 [99]。");
        check(answer.endsWith("[1] 导数表示瞬时变化率。") && !answer.contains("另一个例题"), "Wrong citation excerpt");

        android.content.SharedPreferences preferences = context.getSharedPreferences(namespace, Context.MODE_PRIVATE);
        ReviewProgress progress = new ReviewProgress(preferences);
        progress.record("1. 解释导数", "高数", false);
        progress = new ReviewProgress(preferences);
        check(progress.pending().size() == 1 && progress.find("3. 解释导数", "高数") != null, "Wrong answer did not persist");
        progress.record("解释导数", "高数", true);
        check(new ReviewProgress(preferences).pending().isEmpty() && new ReviewProgress(preferences).mastered() == 1,
            "Correct retry did not clear pending question");

        StringBuilder source = new StringBuilder();
        for (int i = 0; i < 9999; i++) source.append('文');
        source.append("📚公式与例题");
        java.util.List<String> sections = TokenDanceClient.noteSections(source.toString());
        check(sections.size() == 2 && sections.get(1).startsWith("📚")
            && String.join("", sections).contentEquals(source), "Long note split lost text or broke a Unicode character");

        File image = File.createTempFile("classroom_test_", ".png", context.getCacheDir());
        File audio = File.createTempFile("classroom_test_", ".wav", context.getCacheDir());
        try {
            writeOcrFixture(image, "CLASSROOM 123");
            check(OfflineImage.readText(image).contains("CLASSROOM 123"), "On-device OCR did not recognize fixture text");
            checkLocalImageExtraction(context, image, "提取文字", "CLASSROOM 123");
            checkLocalImageExtraction(context, image, "Tesseract 提取文字", "CLASSROOM 123");
            checkImageCrop(image);
            byte[] sample = new byte[32000];
            java.nio.ByteBuffer wav = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            wav.put(new byte[]{'R','I','F','F'}).putInt(sample.length + 36).put(new byte[]{'W','A','V','E','f','m','t',' '});
            wav.putInt(16).putShort((short) 1).putShort((short) 1).putInt(16000).putInt(32000)
                .putShort((short) 2).putShort((short) 16).put(new byte[]{'d','a','t','a'}).putInt(sample.length);
            try (OutputStream out = new FileOutputStream(audio)) { out.write(wav.array()); out.write(sample); }
            int[] partCount = {0};
            MediaNoteInputs.eachAudioPart(audio, (number, data, size, rate, channels) -> {
                check(number == ++partCount[0], "Audio segment numbering");
                check(rate == 16000 && size == sample.length && channels == 1, "PCM duration or format changed");
            });
            check(partCount[0] == 1, "Unexpected short-audio segment count");
            byte[] stereo = {100, 0, 44, 1, 100, 0, 44, 1};
            JSONObject audioRequest = TokenDanceClient.audioPayload(new byte[]{1, 2, 3, 4});
            JSONObject part = audioRequest.getJSONArray("messages").getJSONObject(0).getJSONArray("content")
                .getJSONObject(0);
            String data = part.getJSONObject("input_audio").getString("data");
            String prefix = "data:audio/wav;base64,";
            check(TokenDanceSpeech.FILE_MODEL.equals(audioRequest.getString("model")) && !audioRequest.getBoolean("stream")
                && "input_audio".equals(part.getString("type")) && data.startsWith(prefix)
                && audioRequest.getJSONObject("asr_options").getBoolean("enable_itn")
                && !audioRequest.getJSONObject("asr_options").has("language"), "Unexpected Qwen speech protocol");
            byte[] wavBytes = android.util.Base64.decode(data.substring(prefix.length()), android.util.Base64.DEFAULT);
            java.nio.ByteBuffer wavHeader = java.nio.ByteBuffer.wrap(wavBytes).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            check(wavBytes.length == 48
                && wavHeader.getInt(24) == 16000 && wavHeader.getInt(40) == 4 && wavBytes[44] == 1,
                "AI speech request sent an invalid WAV");
            JSONObject audioResponse = new JSONObject("{\"choices\":[{\"finish_reason\":\"stop\",\"message\":"
                + "{\"content\":\"12345 Hello\",\"reasoning_content\":\"thinking\"}}]}");
            check("12345 Hello".equals(TokenDanceClient.parseAnswer(audioResponse, true)), "ASR altered mixed speech");
            check(TokenDanceClient.preservesTranscriptNumbers("在 302 叫室上课", "在 302 教室上课", false), "AI copyedit rejected a homophone correction");
            check(!TokenDanceClient.preservesTranscriptNumbers("教室 302", "教室 320", false), "AI copyedit accepted a changed room number");
            check(!TokenDanceClient.preservesTranscriptNumbers("123？5", "12345", true), "AI copyedit guessed an uncertain digit");
            check("12345".equals(OfflineSpeech.formatDigits("一 二 三 四 五")), "Digit output order changed");
            check("021？98".equals(OfflineSpeech.formatDigits("零 两 幺 [unk] 九八")), "Unknown digit was guessed");
            byte[] mono = OfflineSpeech.monoPcm(stereo, stereo.length, 32000, 2);
            check(mono.length == 2 && (mono[0] & 0xff) == 200 && mono[1] == 0,
                "Offline ASR mono conversion changed duration or channel mix");
            try (InputStream fixture = testContext.getAssets().open("long-aac-recording.m4a");
                 OutputStream out = new FileOutputStream(audio)) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = fixture.read(buffer)) != -1) out.write(buffer, 0, count);
            }
            int[] samples = {0};
            MediaNoteInputs.eachAudioPart(audio, (number, segment, size, rate, channels) -> {
                samples[0]++;
                check(number == samples[0] && size > 0 && rate > 0 && channels > 0,
                    "AAC recording was not converted to numbered WAV segments");
            });
            check(samples[0] == 2, "Long AAC recording was not split at 60 seconds");
        } finally {
            image.delete();
            audio.delete();
        }
    }

    private static void checkImageCrop(File image) throws IOException {
        int width = 800;
        int height = 400;
        float[] corners = {0.10f, 0.12f, 0.88f, 0.23f, 0.80f, 0.64f, 0.15f, 0.62f};
        float[] destination = corners.clone();
        for (int i = 0; i < destination.length; i += 2) {
            destination[i] *= width;
            destination[i + 1] *= height;
        }
        var original = MediaNoteInputs.imageBitmap(image);
        var photo = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888);
        try {
            var canvas = new android.graphics.Canvas(photo);
            canvas.drawColor(android.graphics.Color.WHITE);
            var perspective = new android.graphics.Matrix();
            float[] rectangle = {0, 0, original.getWidth(), 0, original.getWidth(), original.getHeight(), 0, original.getHeight()};
            check(perspective.setPolyToPoly(rectangle, 0, destination, 0, 4), "Could not construct tilted OCR fixture");
            var pen = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG | android.graphics.Paint.FILTER_BITMAP_FLAG);
            canvas.drawBitmap(original, perspective, pen);
            pen.setTextSize(52);
            canvas.drawText("EXCLUDED FOOTER", 60, 355, pen);
            try (OutputStream out = new FileOutputStream(image)) {
                check(photo.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out), "Could not save OCR fixture");
            }
        } finally {
            original.recycle();
            photo.recycle();
        }
        check(OfflineImage.readText(image).contains("EXCLUDED FOOTER"), "The crop fixture did not expose the outside text");
        check(OfflineImage.readText(image, corners).equals("CLASSROOM 123"), "Perspective crop did not isolate the tilted text");
        check(!OfflineImage.validCrop(new float[] {0, 0, 1, 1, 1, 0, 0, 1}), "Crossing crop handles were accepted");
    }

    private static void writeOcrFixture(File image, String text) throws IOException {
        var bitmap = android.graphics.Bitmap.createBitmap(640, 160, android.graphics.Bitmap.Config.ARGB_8888);
        var canvas = new android.graphics.Canvas(bitmap);
        canvas.drawColor(android.graphics.Color.WHITE);
        var pen = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        pen.setColor(android.graphics.Color.BLACK);
        pen.setTextSize(56);
        canvas.drawText(text, 20, 105, pen);
        try (OutputStream out = new FileOutputStream(image)) {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, out);
        } finally {
            bitmap.recycle();
        }
    }

    private void checkLocalImageExtraction(Context context, File image, String action, String expected) {
        var preferences = TokenDanceClient.prefs(context);
        String originalKey = preferences.getString("tokendance_key", null);
        preferences.edit().remove("tokendance_key").commit();
        JSONObject source = new DataStore(context).add("", "图片", "文字提取测试", "", image.getPath());
        String id = source.optString("id");
        ActivityMonitor monitor = addMonitor(DocumentActivity.class.getName(), null, false);
        MainActivity screen = null;
        Activity documentScreen = null;
        try {
            screen = (MainActivity) startActivitySync(new android.content.Intent(context, MainActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            MainActivity current = screen;
            runOnMainSync(() -> {
                current.openMaterial(source);
                check(findEditorText(current.getWindow().getDecorView(), "框选提取文字") != null,
                    "Image details did not offer area selection");
                findEditorText(current.getWindow().getDecorView(), action).performClick();
            });
            documentScreen = waitForMonitorWithTimeout(monitor, 50_000);
            check(documentScreen != null, "Local extraction did not open a document without an API key");
            DataStore saved = new DataStore(context);
            JSONObject savedImage = saved.material(id);
            JSONObject textDocument = saved.material(savedImage.optString("image_text_doc"));
            String extracted = textDocument == null ? "" : textDocument.optString("content");
            check(expected.equals(extracted), "Local extraction expected " + expected + " but saved " + extracted);
            check(savedImage.optString("image_summary_doc").isEmpty(), "Local extraction created an AI summary");
            DocumentActivity result = (DocumentActivity) documentScreen;
            waitForIdleSync();
            runOnMainSync(() -> {
                android.view.View decor = result.getWindow().getDecorView();
                ImageComparisonView preview = decor.findViewWithTag(ImageComparisonView.class);
                check(preview != null && preview.file.equals(image) && findEditorText(decor, expected) != null,
                    "Original image and extracted text were not displayed together");
                findEditorText(decor, "编辑全文").performClick();
                check(decor.findViewWithTag(ImageComparisonView.class) == preview
                    && result.bodyInput != null && expected.contentEquals(result.bodyInput.getText()),
                    "Editing the extraction did not keep the original image in view");
            });
        } finally {
            removeMonitor(monitor);
            if (documentScreen != null) runOnMainSync(documentScreen::finish);
            if (screen != null) runOnMainSync(screen::finish);
            DataStore saved = new DataStore(context);
            String documentId = saved.material(id).optString("image_text_doc");
            for (int i = saved.materials.length() - 1; i >= 0; i--) {
                String item = saved.materials.optJSONObject(i).optString("id");
                if (item.equals(id) || item.equals(documentId)) saved.removeMaterial(i);
            }
            saved.save();
            preferences.edit().putString("tokendance_key", originalKey).commit();
        }
    }

    private void checkChatLimitActions(Context context) {
        check(TokenDanceClient.requiresRecharge(402, ""), "Payment required must expose the recharge action");
        check(TokenDanceClient.requiresRecharge(429, "{\"error\":{\"code\":\"insufficient_quota\"}}"),
            "Exhausted quota was treated as temporary rate limiting");
        check(!TokenDanceClient.requiresRecharge(429, "{\"error\":{\"code\":\"rate_limit_exceeded\"}}"),
            "Temporary throttling was treated as a billing problem");
        android.content.SharedPreferences config = TokenDanceClient.prefs(context);
        String endpoint = config.getString("tokendance_endpoint", null);
        config.edit().putString("tokendance_endpoint", TokenDanceClient.DEFAULT_GATEWAY).commit();
        AiChatActivity activity = null;
        try {
            activity = (AiChatActivity) startActivitySync(new android.content.Intent(context, AiChatActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            AiChatActivity chat = activity;
            runOnMainSync(() -> {
                android.view.View root = chat.getWindow().getDecorView();
                chat.showFailure("测试余额不足", true, true);
                check(findEditorText(root, "去充值") != null && findEditorText(root, "换模型") != null,
                    "Billing failure did not offer payment and model selection");
                chat.showFailure("测试临时限流", true, false);
                check(findEditorText(root, "去充值") == null && findEditorText(root, "换模型") != null,
                    "Temporary rate limit did not offer a billing-free recovery");
                chat.showFailure("测试网络错误", false, false);
                check(findEditorText(root, "换模型") == null && findEditorText(root, "重试") != null,
                    "Network failure no longer offers the normal retry action");
            });
        } finally {
            if (activity != null) runOnMainSync(activity::finish);
            config.edit().putString("tokendance_endpoint", endpoint).commit();
        }
    }

    private static void checkRecordingControls() {
        check(RecordingMode.from(null) == RecordingMode.NORMAL
            && RecordingMode.from("DISTANT") == RecordingMode.DISTANT, "Recording mode fallback failed");
        check(RecordingPlayback.parseTimestamp("02：13") == 133_000
            && RecordingPlayback.parseTimestamp("1:02:03") == 3_723_000
            && RecordingPlayback.parseTimestamp("01:65") == -1, "Playback range timestamps are invalid");
    }

    private static void checkTokenDanceResponses() throws Exception {
        check(TokenDanceClient.DEFAULT_GATEWAY.equals(TokenDanceClient.normalizeEndpoint(
            " https://tokendance.space/gateway/v1/ ")), "Gateway normalization duplicated v1");
        check(TokenDanceClient.parseAnswer(new JSONObject("{\"choices\":[{\"message\":{\"content\":\"\"}}]}"), true)
            .isEmpty(), "A silent audio segment should not stop transcription");
        try {
            TokenDanceClient.normalizeEndpoint("https://tokendance.space/gateway/v1?key=example");
            throw new AssertionError("Gateway accepted query parameters");
        } catch (IllegalArgumentException expected) {
            // Credentials belong in the authorization header.
        }
        JSONObject catalog = new JSONObject("{\"data\":[{\"id\":\"qwen3.5-plus\"},"
            + "{\"id\":\"qwen3.5-plus\"},{\"id\":\"glm-ocr\"},"
            + "{\"id\":\"seed-vision\",\"metadata\":{\"output_modalities\":[\"image\"]}},"
            + "{\"id\":\"vendor/model\",\"supported_protocols\":[\"openai:chat-completions\"]},"
            + "{\"id\":\"vendor/other\",\"supported_protocols\":[\"anthropic:messages\"]}]}");
        check(TokenDanceClient.parseModels(catalog).equals(Arrays.asList("qwen3.5-plus", "vendor/model")),
            "Catalog returned duplicate or incompatible models");
        JSONObject completion = new JSONObject("{\"choices\":[{\"message\":{\"content\":\" 正文 \","
            + "\"reasoning_content\":\"provider metadata\"}}]}");
        check(TokenDanceClient.parseAnswer(completion).equals("正文"), "Completion included non-answer fields");
        check("结论：42".equals(TokenDanceClient.finalChatAnswer(
            "<think>内部草稿<analysis>校验</analysis>草稿续写</think>\n结论：42")),
            "Nested reasoning leaked into the conversation");
        check("结论：42".equals(TokenDanceClient.finalChatAnswer("内部草稿</think>\n结论：42")),
            "Reasoning without an opening tag leaked into the conversation");
        check("结论：42".equals(TokenDanceClient.finalChatAnswer(
            "## 思考过程\n内部草稿\n\n**最终回答：** 结论：42")),
            "Reasoning under a Markdown heading leaked into the conversation");
        check(TokenDanceClient.finalChatAnswer("<think>尚无最终回答").isEmpty(),
            "Unclosed reasoning block was treated as an answer");
        check(TokenDanceClient.finalChatAnswer("思考过程：尚无最终回答").isEmpty(),
            "Reasoning-only reply was treated as an answer");
        String explanation = "解题步骤：先把 x 代入公式。\n`<think>示例</think>`";
        check(explanation.equals(TokenDanceClient.finalChatAnswer(explanation)),
            "An explanation or literal code example was removed");
        try {
            TokenDanceClient.parseAnswer(new JSONObject("{\"choices\":[{\"message\":{\"content\":null}}]}"));
            throw new AssertionError("Empty completion passed the connection test");
        } catch (IOException expected) {
            // A successful HTTP response alone does not verify a working model.
        }
        JSONObject structured = new JSONObject()
            .put("choices", new org.json.JSONArray().put(new JSONObject().put("message",
                new JSONObject().put("content", new org.json.JSONArray()
                    .put(DataStore.object("type", "text", "text", "第一行"))
                    .put(DataStore.object("type", "text", "text", "第二行"))))));
        check(TokenDanceClient.parseAnswer(structured).equals("第一行第二行"), "Structured reply was not combined");
        structured.getJSONArray("choices").getJSONObject(0).put("finish_reason", "length");
        try {
            TokenDanceClient.parseAnswer(structured);
            throw new AssertionError("Truncated reply accepted as a complete note");
        } catch (IOException expected) {
            // The app should report the incomplete output.
        }
        check(SecretStore.decrypt("legacy-plaintext").isEmpty(), "Unencrypted credential was accepted");
    }
    static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}

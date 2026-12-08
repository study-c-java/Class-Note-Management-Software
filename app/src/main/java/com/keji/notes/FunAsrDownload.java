package com.keji.notes;

import android.app.DownloadManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.zip.ZipInputStream;
import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

final class FunAsrDownload {
    private static final String DIRECTORY = "fun-asr-nano-2512-int8";
    private static final String SOURCE = "https://huggingface.co/csukuangfj/sherpa-onnx-funasr-nano-int8-2025-12-30"
        + "/resolve/6f16bd378457e13f36ccf3910df9017f96c346fb/";
    private static final String WEIGHT_MIRROR = "https://modelscope.cn/models/lu18851615825/"
        + "fuyuan_sherpa_onnx_funasr_nano_int8_2025_12_30_mirror/resolve/master/";
    private static final String TOKENIZER_MIRROR = SOURCE.replace("huggingface.co", "hf-mirror.com");
    private static final long CHUNK_BYTES = 8 * 1024 * 1024;
    private static final Pattern RANGE = Pattern.compile("bytes (\\d+)-(\\d+)/(\\d+)");
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
        .followSslRedirects(false).connectTimeout(12, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build();
    private static volatile boolean transferring;
    private static volatile boolean cancelled;
    private static volatile Call currentCall;
    private static volatile String transferDetail = "";
    private record ModelFile(String path, long bytes, String digest) {}
    private static final ModelFile[] FILES = {
        new ModelFile("encoder_adaptor.int8.onnx", 237792748, "f36dea2e30fbc33b5db1d7a7265cc976c5e5586c77b042d5adb1ad27c72db422"),
        new ModelFile("llm.int8.onnx", 600356593, "dfbf9aa3be41bccc257587f151e15c63fbe1b549f2b517f5ccd5bdce3bf4322a"),
        new ModelFile("embedding.int8.onnx", 155584380, "95e61cd0c9c3b9543339a4cf973c95c116815e745ccc1e0285cbd81f76d18644"),
        new ModelFile("Qwen3-0.6B/merges.txt", 1671853, "31349551d90c7606f325fe0f11bbb8bd5fa0d7c7"),
        new ModelFile("Qwen3-0.6B/tokenizer.json", 11422654, "aeb13307a71acd8fe81861d94ad54ab689df773318809eed3cbe794b4492dae4"),
        new ModelFile("Qwen3-0.6B/vocab.json", 2776833, "ca10d7e9fb3ed18575dd1e277a2579c16d108e32f27439684afa0e10b1440910")
    };
    record Status(int percent, int complete, boolean active, String detail) {
        boolean downloaded() { return complete == FILES.length; }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("fun_asr_download", Context.MODE_PRIVATE);
    }

    static File installed(Context context) {
        File directory = directory(context);
        if (directory == null || !prefs(context).getBoolean("verified", false)) return null;
        for (ModelFile file : FILES) {
            if (new File(directory, file.path()).length() != file.bytes()) return null;
        }
        return directory;
    }

    static Status status(Context context) {
        DownloadManager manager = context.getSystemService(DownloadManager.class);
        SharedPreferences prefs = prefs(context);
        long done = 0;
        long total = 0;
        int complete = 0;
        boolean active = false;
        String failure = "";
        String waiting = "";
        File directory = directory(context);
        for (ModelFile file : FILES) {
            var download = SpeechModelDownload.query(manager, prefs.getLong(file.path(), -1));
            total += file.bytes();
            if (completeFile(directory, file)) {
                complete++;
                done += file.bytes();
            } else {
                long saved = directory == null ? 0 : partial(directory, file).length();
                done += Math.min(file.bytes(), Math.max(saved, running(download.state()) ? download.bytes() : 0));
            }
            active |= running(download.state());
            if (download.state() == DownloadManager.STATUS_FAILED && failure.isEmpty()) {
                failure = download.detail(context);
            } else if ((download.state() == DownloadManager.STATUS_PAUSED
                || download.state() == DownloadManager.STATUS_PENDING) && waiting.isEmpty()) {
                waiting = download.detail(context);
            }
        }
        String detail = transferDetail.isEmpty() ? (failure.isEmpty() ? waiting : failure) : transferDetail;
        return new Status((int) (done * 100 / total), complete, transferring || active, detail);
    }

    static synchronized void enqueue(Context context, Consumer<String> finished) throws IOException {
        File directory = directory(context);
        if (directory == null) throw new IOException("存储目录不可用");
        if (transferring || installed(context) != null) return;
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("无法创建模型目录");
        long required = 0;
        for (ModelFile file : FILES) {
            if (!completeFile(directory, file)) required += Math.max(0, file.bytes() - partial(directory, file).length());
        }
        if (directory.getUsableSpace() < required) throw new IOException("存储空间不足，Fun-ASR 下载约需 1.01 GB");
        start(context, finished, () -> transfer(context, directory));
    }

    @FunctionalInterface
    private interface Work { void run() throws IOException; }

    private static void start(Context context, Consumer<String> finished, Work work) {
        cancelLegacy(context);
        cancelled = false;
        transferring = true;
        transferDetail = "正在连接下载源";
        BackgroundWork.run(context, "下载 Fun-ASR-Nano", () -> {
            String result;
            try {
                work.run();
                checkCancelled();
                if (!prefs(context).edit().putBoolean("verified", true).commit()) {
                    throw new IOException("无法记录模型校验结果");
                }
                FunAsrModel.select(context, true);
                result = "Fun-ASR-Nano 已安装并启用";
            } catch (IOException | RuntimeException error) {
                result = cancelled ? "下载已暂停，已保存进度" : "下载未完成 · " + error.getMessage();
            } finally {
                currentCall = null;
            }
            transferDetail = result;
            transferring = false;
            finished.accept(result);
        });
    }

    private static void transfer(Context context, File directory) throws IOException {
        prefs(context).edit().remove("verified").apply();
        for (ModelFile file : FILES) {
            checkCancelled();
            File destination = new File(directory, file.path());
            transferDetail = "正在准备 " + destination.getName();
            if (completeFile(directory, file) && matchesDigest(destination, file.digest())) continue;
            File parent = destination.getParentFile();
            if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("无法创建模型子目录");
            java.nio.file.Files.deleteIfExists(destination.toPath());
            File part = partial(directory, file);
            if (part.length() > file.bytes()) java.nio.file.Files.delete(part.toPath());
            transferDetail = "正在下载 " + destination.getName();
            download(file, part);
            checkCancelled();
            transferDetail = "正在校验 " + destination.getName();
            if (!matchesDigest(part, file.digest())) {
                java.nio.file.Files.delete(part.toPath());
                throw new IOException(destination.getName() + " 校验失败，请重试");
            }
            java.nio.file.Files.move(part.toPath(), destination.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static synchronized void importZip(Context context, Uri source, Consumer<String> finished) throws IOException {
        File directory = directory(context);
        if (directory == null) throw new IOException("存储目录不可用");
        if (transferring || installed(context) != null) return;
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("无法创建模型目录");
        start(context, finished, () -> {
            transferDetail = "正在导入并校验模型";
            try (InputStream input = context.getContentResolver().openInputStream(source)) {
                if (input == null) throw new IOException("无法读取 ZIP 文件");
                extractZip(directory, input);
            }
        });
    }

    private static void extractZip(File directory, InputStream input) throws IOException {
        var seen = new java.util.HashSet<String>();
        byte[] buffer = new byte[128 * 1024];
        try (ZipInputStream zip = new ZipInputStream(input)) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                checkCancelled();
                if (entry.isDirectory() && "Qwen3-0.6B/".equals(entry.getName()) && entry.getSize() == 0) continue;
                ModelFile selected = null;
                for (ModelFile file : FILES) {
                    if (file.path().equals(entry.getName())) selected = file;
                }
                if (selected == null || !seen.add(selected.path())) throw new IOException("请选择完整的 Fun-ASR-Nano ZIP");
                File local = new File(directory, selected.path());
                File parent = local.getParentFile();
                if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("无法创建模型子目录");
                File temporary = new File(parent, local.getName() + ".importing");
                transferDetail = "正在导入 " + local.getName();
                try {
                    long bytes = 0;
                    try (FileOutputStream output = new FileOutputStream(temporary)) {
                        for (int count; (count = zip.read(buffer)) != -1;) {
                            checkCancelled();
                            bytes += count;
                            if (bytes > selected.bytes()) throw new IOException("模型文件大小不符");
                            output.write(buffer, 0, count);
                        }
                    }
                    if (bytes != selected.bytes() || !matchesDigest(temporary, selected.digest())) {
                        throw new IOException(local.getName() + " 校验失败");
                    }
                    java.nio.file.Files.move(temporary.toPath(), local.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    java.nio.file.Files.deleteIfExists(partial(directory, selected).toPath());
                } finally {
                    java.nio.file.Files.deleteIfExists(temporary.toPath());
                }
            }
        }
        if (seen.size() != FILES.length) throw new IOException("ZIP 缺少 Fun-ASR-Nano 模型文件");
    }

    private static void download(ModelFile file, File part) throws IOException {
        String alternate = file.path().endsWith(".onnx") ? WEIGHT_MIRROR + file.path()
            : TOKENIZER_MIRROR + file.path() + "?download=true";
        String[] urls = {alternate, SOURCE + file.path() + "?download=true"};
        IOException lastError = null;
        int failures = 0;
        int source = 0;
        while (part.length() < file.bytes()) {
            checkCancelled();
            long offset = part.length();
            try {
                downloadRange(file, part, urls[source], offset);
                failures = 0;
            } catch (IOException failure) {
                lastError = failure;
                source = (source + 1) % urls.length;
                failures = part.length() > offset ? 0 : failures + 1;
                if (failures >= 4) break;
            }
        }
        if (part.length() != file.bytes()) {
            throw new IOException(file.path() + " 下载中断（" + lastError.getMessage() + "），可继续下载", lastError);
        }
    }

    private static void downloadRange(ModelFile file, File part, String url, long offset) throws IOException {
        long end = Math.min(file.bytes() - 1, offset + CHUNK_BYTES - 1);
        Request request = new Request.Builder().url(url).header("Accept-Encoding", "identity")
            .header("Range", "bytes=" + offset + "-" + end).build();
        Call call = CLIENT.newCall(request);
        currentCall = call;
        try {
            checkCancelled();
            try (Response response = call.execute()) {
                long expected;
                if (response.code() == 206) {
                    var range = RANGE.matcher(response.header("Content-Range", ""));
                    if (!range.matches() || Long.parseLong(range.group(1)) != offset
                        || Long.parseLong(range.group(2)) < offset || Long.parseLong(range.group(2)) > end
                        || Long.parseLong(range.group(3)) != file.bytes()) throw new IOException("下载源返回的文件范围无效");
                    expected = Long.parseLong(range.group(2)) - offset + 1;
                } else if (response.code() == 200 && offset == 0) {
                    expected = file.bytes();
                } else {
                    throw new IOException("下载源响应 HTTP " + response.code());
                }
                var body = response.body();
                if (body == null || (body.contentLength() >= 0 && body.contentLength() != expected)) {
                    throw new IOException("下载源返回的文件大小不符");
                }
                try (InputStream input = body.byteStream(); FileOutputStream output = new FileOutputStream(part, true)) {
                    byte[] buffer = new byte[128 * 1024];
                    long remaining = expected;
                    while (remaining > 0) {
                        checkCancelled();
                        int count = input.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                        if (count < 0) throw new IOException("下载响应提前结束");
                        output.write(buffer, 0, count);
                        remaining -= count;
                    }
                }
            }
        } finally {
            currentCall = null;
        }
    }

    private static void checkCancelled() throws IOException {
        if (cancelled) throw new IOException("下载已暂停");
    }

    static boolean transferring() {
        return transferring;
    }

    static synchronized void cancel(Context context) {
        cancelled = true;
        Call call = currentCall;
        if (call != null) call.cancel();
        cancelLegacy(context);
    }

    private static void cancelLegacy(Context context) {
        DownloadManager manager = context.getSystemService(DownloadManager.class);
        SharedPreferences prefs = prefs(context);
        if (manager == null || prefs.getBoolean("verified", false)) return;
        for (ModelFile file : FILES) {
            long id = prefs.getLong(file.path(), -1);
            if (!running(SpeechModelDownload.query(manager, id).state())) continue;
            manager.remove(id);
            prefs.edit().remove(file.path()).apply();
        }
    }

    static synchronized void verify(Context context, Consumer<String> progress) throws IOException {
        File directory = directory(context);
        DownloadManager manager = context.getSystemService(DownloadManager.class);
        SharedPreferences prefs = prefs(context);
        if (transferring || directory == null || !status(context).downloaded()) throw new IOException("模型尚未下载完成");
        for (ModelFile file : FILES) {
            File local = new File(directory, file.path());
            progress.accept("正在校验 " + local.getName());
            if (local.length() == file.bytes() && matchesDigest(local, file.digest())) continue;
            long id = prefs.getLong(file.path(), -1);
            if (id >= 0 && manager != null) manager.remove(id);
            java.nio.file.Files.deleteIfExists(local.toPath());
            prefs.edit().remove(file.path()).remove("verified").apply();
            throw new IOException("文件校验失败，请重试下载 " + local.getName());
        }
        if (!prefs.edit().putBoolean("verified", true).commit()) throw new IOException("无法记录模型校验结果");
    }

    static boolean matchesDigest(File file, String expected) throws IOException {
        boolean gitBlob = expected.length() == 40;
        try (FileInputStream input = new FileInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance(gitBlob ? "SHA-1" : "SHA-256");
            if (gitBlob) digest.update(("blob " + file.length() + "\0").getBytes(StandardCharsets.US_ASCII));
            byte[] buffer = new byte[256 * 1024];
            for (int read; (read = input.read(buffer)) != -1;) digest.update(buffer, 0, read);
            StringBuilder result = new StringBuilder();
            for (byte value : digest.digest()) result.append(String.format(Locale.ROOT, "%02x", value & 0xff));
            return expected.contentEquals(result);
        } catch (NoSuchAlgorithmException error) {
            throw new IOException("无法校验模型文件", error);
        }
    }

    private static File directory(Context context) {
        File downloads = context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS);
        return downloads == null ? null : new File(downloads, DIRECTORY);
    }

    private static boolean completeFile(File directory, ModelFile file) {
        return directory != null && new File(directory, file.path()).length() == file.bytes();
    }

    private static File partial(File directory, ModelFile file) {
        return new File(directory, file.path() + ".part");
    }

    private static boolean running(int state) {
        return state == DownloadManager.STATUS_RUNNING || state == DownloadManager.STATUS_PENDING || state == DownloadManager.STATUS_PAUSED;
    }

}

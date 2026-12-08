package com.keji.notes;

import android.content.Context;
import com.k2fsa.sherpa.onnx.OfflineRecognizer;
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.util.function.Consumer;

final class FunAsrModel {
    private static final String DIRECTORY = "fun-asr-nano-2512";
    private static final String MANIFEST = DIRECTORY + "/files.properties";
    private static final String ENCODER = "encoder_adaptor.int8.onnx";
    private static final String LLM = "llm.int8.onnx";
    private static final String EMBEDDING = "embedding.int8.onnx";
    private static final String TOKENIZER = "Qwen3-0.6B";
    private static final String[] FILES = {ENCODER, LLM, EMBEDDING, TOKENIZER + "/merges.txt",
        TOKENIZER + "/tokenizer.json", TOKENIZER + "/vocab.json"};

    static boolean isBundled(Context context) {
        try (InputStream ignored = context.getAssets().open(MANIFEST)) {
            return true;
        } catch (IOException unavailable) {
            return false;
        }
    }

    static boolean available(Context context) {
        return android.os.Process.is64Bit() && installed(context) && selected(context);
    }

    static boolean installed(Context context) {
        return FunAsrDownload.installed(context) != null || isBundled(context);
    }

    static boolean selected(Context context) {
        return context.getSharedPreferences("keji", Context.MODE_PRIVATE).getBoolean("prefer_fun_asr", false);
    }

    static void select(Context context, boolean enabled) {
        context.getSharedPreferences("keji", Context.MODE_PRIVATE).edit().putBoolean("prefer_fun_asr", enabled).apply();
    }

    static OfflineRecognizer open(Context context, Consumer<String> progress) throws IOException {
        File downloaded = FunAsrDownload.installed(context);
        File directory = downloaded != null ? downloaded : prepare(context, progress);
        OfflineRecognizerConfig config = new OfflineRecognizerConfig();
        config.getModelConfig().setNumThreads(2);
        var model = config.getModelConfig().getFunasrNano();
        model.setEncoderAdaptor(new File(directory, ENCODER).getPath());
        model.setLlm(new File(directory, LLM).getPath());
        model.setEmbedding(new File(directory, EMBEDDING).getPath());
        model.setTokenizer(new File(directory, TOKENIZER).getPath());
        model.setUserPrompt("语音转写：");
        model.setMaxNewTokens(256);
        model.setTemperature(0.000001f);
        model.setItn(true);
        progress.accept("正在加载 Fun-ASR-Nano");
        return new OfflineRecognizer(null, config);
    }

    private static synchronized File prepare(Context context, Consumer<String> progress) throws IOException {
        Properties sizes = new Properties();
        try (InputStream manifest = context.getAssets().open(MANIFEST)) {
            sizes.load(manifest);
        }
        File directory = new File(context.getNoBackupFilesDir(), DIRECTORY);
        long required = 0;
        for (String name : FILES) {
            long length = expectedSize(sizes, name);
            if (new File(directory, name).length() != length) required += length;
        }
        if (required > 0 && context.getNoBackupFilesDir().getUsableSpace() < required) {
            throw new IOException("存储空间不足，无法准备内置 Fun-ASR-Nano");
        }
        byte[] buffer = new byte[256 * 1024];
        for (String name : FILES) {
            long length = expectedSize(sizes, name);
            File target = new File(directory, name);
            if (target.length() == length) continue;
            File parent = target.getParentFile();
            if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("无法创建模型目录");
            progress.accept("正在准备内置 Fun-ASR-Nano · " + target.getName());
            File temporary = new File(parent, target.getName() + ".part");
            try {
                try (InputStream input = context.getAssets().open(DIRECTORY + "/" + name);
                     FileOutputStream output = new FileOutputStream(temporary)) {
                    for (int count; (count = input.read(buffer)) != -1;) output.write(buffer, 0, count);
                }
                if (temporary.length() != length) throw new IOException("内置 Fun-ASR-Nano 文件不完整");
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } finally {
                temporary.delete();
            }
        }
        return directory;
    }

    private static long expectedSize(Properties sizes, String name) throws IOException {
        try {
            long length = Long.parseLong(sizes.getProperty(name, ""));
            if (length > 0) return length;
        } catch (NumberFormatException unavailable) {
            // Both a missing value and an invalid size mean an incomplete bundle.
        }
        throw new IOException("内置 Fun-ASR-Nano 清单不完整");
    }
}

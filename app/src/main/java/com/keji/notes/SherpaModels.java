package com.keji.notes;

import android.content.Context;
import android.content.res.AssetManager;
import android.net.Uri;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

final class SherpaModels {
    private static final Object INSTALL_LOCK = new Object();
    static final String ASR = "sensevoice.onnx";
    static final String TOKENS = "tokens.txt";
    static final String VAD = "silero_vad.onnx";
    static final String DENOISE = "gtcrn_simple.onnx";
    static final String SPEAKER = "3dspeaker_speech_eres2net_base_sv_zh-cn_3dspeaker_16k.onnx";
    private static final long MAX_MODEL = 280L * 1024 * 1024;
    private final File root;
    private final AssetManager assets;

    SherpaModels(Context context) {
        root = context.getDir("sherpa_models", Context.MODE_PRIVATE);
        assets = context.getAssets();
    }

    boolean has(String name) {
        return name.equals(VAD) || name.equals(DENOISE) || imported(name);
    }

    private boolean imported(String name) {
        return new File(root, name).isFile() && new File(root, name).length() > 0;
    }

    String path(String name) throws IOException {
        if (!imported(name)) throw new IOException("请先安装离线模型\n" + name);
        return new File(root, name).getAbsolutePath();
    }

    boolean canTranscribe() {
        return has(ASR) && has(TOKENS);
    }

    com.k2fsa.sherpa.onnx.Vad openVad(float threshold) throws IOException {
        com.k2fsa.sherpa.onnx.VadModelConfig options = new com.k2fsa.sherpa.onnx.VadModelConfig();
        var config = options.getSileroVadModelConfig();
        config.setModel(location(VAD));
        config.setThreshold(threshold);
        config.setMinSpeechDuration(0.128f);
        config.setMinSilenceDuration(0.42f);
        config.setMaxSpeechDuration(15f);
        return new com.k2fsa.sherpa.onnx.Vad(assetManager(VAD), options);
    }

    String location(String name) throws IOException {
        return !imported(name) && (name.equals(VAD) || name.equals(DENOISE)) ? name : path(name);
    }

    AssetManager assetManager(String name) { return imported(name) ? null : assets; }

    int install(Context context, Uri uri) throws IOException {
        synchronized (INSTALL_LOCK) {
            return installZip(context, uri);
        }
    }

    private int installZip(Context context, Uri uri) throws IOException {
        Map<String, File> staged = new LinkedHashMap<>();
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("无法打开模型包");
            try (ZipInputStream zip = new ZipInputStream(input)) {
                byte[] buffer = new byte[32768];
                long total = 0;
                for (ZipEntry entry; (entry = zip.getNextEntry()) != null;) {
                    if (entry.isDirectory()) continue;
                    String entryName = entry.getName();
                    String filename = entryName.substring(entryName.lastIndexOf('/') + 1);
                    String name = modelName(filename);
                    File file = name == null ? null : File.createTempFile("model-", ".part", root);
                    if (file != null && staged.putIfAbsent(name, file) != null) {
                        file.delete();
                        throw new IOException("模型包中有重复的文件");
                    }
                    try (FileOutputStream output = file == null ? null : new FileOutputStream(file)) {
                        long length = 0;
                        for (int count; (count = zip.read(buffer)) != -1;) {
                            length += count;
                            total += count;
                            if (length > MAX_MODEL || total > 400L * 1024 * 1024) {
                                throw new IOException("模型包过大");
                            }
                            if (output != null) output.write(buffer, 0, count);
                        }
                        if (file != null && length == 0) throw new IOException("模型文件为空");
                    }
                }
            }
            if (staged.isEmpty()) throw new IOException("ZIP 中没有可识别的 sherpa-onnx 模型");
            for (Map.Entry<String, File> entry : staged.entrySet()) {
                File destination = new File(root, entry.getKey());
                if (!entry.getValue().renameTo(destination)) throw new IOException("无法写入离线模型");
            }
            return staged.size();
        } finally {
            for (File temporary : staged.values()) temporary.delete();
        }
    }

    private static String modelName(String filename) {
        if ("model.int8.onnx".equals(filename)) return ASR;
        return switch (filename) {
            case ASR, TOKENS, VAD, DENOISE, SPEAKER -> filename;
            default -> null;
        };
    }
}

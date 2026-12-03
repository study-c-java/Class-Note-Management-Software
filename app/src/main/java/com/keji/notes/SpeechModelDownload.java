package com.keji.notes;

import android.app.DownloadManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import java.util.function.Consumer;

final class SpeechModelDownload {
    private static final String MODEL_DIRECTORY = "https://alphacephei.com/vosk/models/";
    private static final String MIRROR_DIRECTORY = "https://raw.githubusercontent.com/kercre123/vosk-models/main/";

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("speech_download", Context.MODE_PRIVATE);
    }

    static int status(Context context, OfflineSpeech.Pack pack) {
        return status(context.getSystemService(DownloadManager.class), preferences(context).getLong(pack.downloadKey, -1));
    }

    static boolean isDownloading(int status) {
        return status == DownloadManager.STATUS_PENDING || status == DownloadManager.STATUS_RUNNING
            || status == DownloadManager.STATUS_PAUSED;
    }

    private static int status(DownloadManager manager, long id) {
        if (manager != null && id >= 0) {
            try (Cursor result = manager.query(new DownloadManager.Query().setFilterById(id))) {
                if (result != null && result.moveToFirst()) {
                    return result.getInt(result.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                }
            }
        }
        return 0;
    }

    static boolean canInstall(Context context) {
        return canInstall(context, OfflineSpeech.Pack.CHINESE) || canInstall(context, OfflineSpeech.Pack.ENGLISH);
    }

    static boolean canInstall(Context context, OfflineSpeech.Pack pack) {
        return OfflineSpeech.isModelReady(context, pack) || status(context, pack) == DownloadManager.STATUS_SUCCESSFUL;
    }

    static boolean usesMirror(Context context, OfflineSpeech.Pack pack) {
        return preferences(context).getBoolean(pack.downloadKey + "_mirror", false);
    }

    static synchronized void enqueue(Context context, OfflineSpeech.Pack pack, boolean mirror) {
        DownloadManager manager = context.getSystemService(DownloadManager.class);
        if (manager == null) throw new IllegalStateException("下载管理器不可用");
        SharedPreferences prefs = preferences(context);
        long previous = prefs.getLong(pack.downloadKey, -1);
        int state = status(manager, previous);
        if (state == DownloadManager.STATUS_SUCCESSFUL || (isDownloading(state) && mirror == usesMirror(context, pack))) return;
        String directory = mirror ? MIRROR_DIRECTORY : MODEL_DIRECTORY;
        DownloadManager.Request request = new DownloadManager.Request(Uri.parse(directory + pack.model + ".zip"))
            .setTitle("课拾" + pack.label + "离线语音包")
            .setDescription("下载后即可离线转写录音")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS,
                "speech-" + UUID.randomUUID() + ".zip");
        long id = manager.enqueue(request);
        if (!prefs.edit().putLong(pack.downloadKey, id).putBoolean(pack.downloadKey + "_mirror", mirror).commit()) {
            manager.remove(id);
            throw new IllegalStateException("无法记录下载任务");
        }
        if (previous >= 0) manager.remove(previous);
    }

    static synchronized File installDownloaded(Context context, OfflineSpeech.Pack pack, Consumer<String> progress) throws IOException {
        DownloadManager manager = context.getSystemService(DownloadManager.class);
        SharedPreferences prefs = preferences(context);
        long id = prefs.getLong(pack.downloadKey, -1);
        if (status(manager, id) != DownloadManager.STATUS_SUCCESSFUL) {
            File model = OfflineSpeech.modelDirectory(context, pack);
            if (OfflineSpeech.isModelReady(context, pack)) return model;
            throw new IOException("语音包尚未下载完成，请稍后再转写");
        }
        File model;
        try (InputStream input = new ParcelFileDescriptor.AutoCloseInputStream(manager.openDownloadedFile(id))) {
            model = OfflineSpeech.installModel(context, pack, input, progress, "正在校验");
        } catch (IOException error) {
            clear(context, pack);
            throw error;
        }
        clear(context, pack);
        return model;
    }

    static synchronized void clear(Context context, OfflineSpeech.Pack pack) {
        SharedPreferences prefs = preferences(context);
        long id = prefs.getLong(pack.downloadKey, -1);
        DownloadManager manager = context.getSystemService(DownloadManager.class);
        if (id >= 0 && manager != null) manager.remove(id);
        prefs.edit().remove(pack.downloadKey).apply();
    }

    static synchronized boolean cancel(Context context, OfflineSpeech.Pack pack) {
        if (!isDownloading(status(context, pack))) return false;
        clear(context, pack);
        return true;
    }
}

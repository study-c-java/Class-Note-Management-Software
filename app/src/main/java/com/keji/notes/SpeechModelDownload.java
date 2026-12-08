package com.keji.notes;

import android.app.DownloadManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.ConnectivityManager;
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

    record Download(int state, int reason, long bytes) {
        String detail(Context context) {
            return switch (state) {
                case DownloadManager.STATUS_PENDING -> {
                    ConnectivityManager network = context.getSystemService(ConnectivityManager.class);
                    yield network != null && network.getActiveNetwork() == null ? "等待联网" : "等待系统开始下载";
                }
                case DownloadManager.STATUS_RUNNING -> "正在后台下载";
                case DownloadManager.STATUS_PAUSED -> switch (reason) {
                    case DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "等待联网";
                    case DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "等待 Wi-Fi";
                    case DownloadManager.PAUSED_WAITING_TO_RETRY -> "连接中断，系统正在等待重试";
                    default -> "下载已暂停，等待系统恢复";
                };
                case DownloadManager.STATUS_FAILED -> switch (reason) {
                    case DownloadManager.ERROR_INSUFFICIENT_SPACE -> "下载失败：存储空间不足";
                    case DownloadManager.ERROR_DEVICE_NOT_FOUND -> "下载失败：存储设备不可用";
                    case DownloadManager.ERROR_CANNOT_RESUME -> "下载失败：当前来源无法续传";
                    case DownloadManager.ERROR_FILE_ERROR, DownloadManager.ERROR_FILE_ALREADY_EXISTS ->
                        "下载失败：无法写入文件";
                    default -> "下载失败：服务连接异常（" + reason + "）";
                };
                default -> "";
            };
        }
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("speech_download", Context.MODE_PRIVATE);
    }

    static int status(Context context, OfflineSpeech.Pack pack) {
        return info(context, pack).state();
    }

    static Download info(Context context, OfflineSpeech.Pack pack) {
        return query(context.getSystemService(DownloadManager.class), preferences(context).getLong(pack.downloadKey, -1));
    }

    static boolean isDownloading(int status) {
        return status == DownloadManager.STATUS_PENDING || status == DownloadManager.STATUS_RUNNING
            || status == DownloadManager.STATUS_PAUSED;
    }

    static Download query(DownloadManager manager, long id) {
        if (manager != null && id >= 0) {
            try (Cursor result = manager.query(new DownloadManager.Query().setFilterById(id))) {
                if (result != null && result.moveToFirst()) {
                    return new Download(result.getInt(result.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                        result.getInt(result.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)),
                        Math.max(0, result.getLong(result.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))));
                }
            }
        }
        return new Download(0, 0, 0);
    }

    static boolean canInstall(Context context) {
        return canInstall(context, OfflineSpeech.Pack.CHINESE) || canInstall(context, OfflineSpeech.Pack.ENGLISH)
            || FunAsrModel.available(context);
    }

    static boolean canInstall(Context context, OfflineSpeech.Pack pack) {
        return OfflineSpeech.isModelReady(context, pack) || OfflineSpeech.isBundled(context, pack)
            || status(context, pack) == DownloadManager.STATUS_SUCCESSFUL;
    }

    static boolean usesMirror(Context context, OfflineSpeech.Pack pack) {
        return preferences(context).getBoolean(pack.downloadKey + "_mirror", false);
    }

    static synchronized void enqueue(Context context, OfflineSpeech.Pack pack, boolean mirror) {
        DownloadManager manager = context.getSystemService(DownloadManager.class);
        if (manager == null) throw new IllegalStateException("下载管理器不可用");
        SharedPreferences prefs = preferences(context);
        long previous = prefs.getLong(pack.downloadKey, -1);
        int state = query(manager, previous).state();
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
        if (query(manager, id).state() != DownloadManager.STATUS_SUCCESSFUL) {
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

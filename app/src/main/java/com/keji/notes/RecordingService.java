package com.keji.notes;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import org.json.JSONException;
import org.json.JSONObject;

public final class RecordingService extends Service {
    private static final String CHANNEL = "classroom_recording";
    private static final String START = "com.keji.notes.START_RECORDING";
    private static final String STOP = "com.keji.notes.STOP_RECORDING";
    private static final String RESULT = "pending_recording";
    private static final int NOTIFICATION = 601;

    interface Listener {
        void onRecordingChanged(boolean chooseCourse, String message);
    }

    static Listener listener;
    private static String activeId;
    private static long startedAt;
    private MediaRecorder recorder;
    private EnhancedRecording enhanced;
    private boolean stopping;
    private boolean assignCourse;
    private File output;

    static boolean isRecording() {
        return activeId != null;
    }

    static long elapsedSeconds() {
        return (SystemClock.elapsedRealtime() - startedAt) / 1000;
    }

    static void start(Context context) {
        context.startForegroundService(new Intent(context, RecordingService.class).setAction(START));
    }

    static void stop(Context context) {
        if (activeId != null) context.startService(stopIntent(context, activeId).putExtra("chooseCourse", true));
    }

    private static Intent stopIntent(Context context, String id) {
        return new Intent(context, RecordingService.class).setAction(STOP).setData(Uri.parse("keshi-recording:" + id));
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && START.equals(intent.getAction())) {
            if (!isRecording()) startRecording();
        } else if (intent != null && STOP.equals(intent.getAction()) && isRecording()) {
            if (stopIntent(this, activeId).getData().equals(intent.getData())) {
                finishRecording(intent.getBooleanExtra("chooseCourse", false));
            }
        } else if (!isRecording()) {
            stopSelf(startId);
        }
        return START_NOT_STICKY;
    }

    private void startRecording() {
        String id = UUID.randomUUID().toString();
        File media = new File(getFilesDir(), "media");
        output = new File(media, "audio_" + id + ".m4a");
        try {
            Notification notification = notification(id);
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(NOTIFICATION, notification);
            }
            if (!media.isDirectory() && !media.mkdirs()) throw new IOException("录音目录不可用");
            try {
                enhanced = EnhancedRecording.start(output, this::completeRecording);
            } catch (IOException | RuntimeException unavailable) {
                try {
                    recorder = startRecorder(MediaRecorder.AudioSource.MIC);
                } catch (IOException | RuntimeException micUnavailable) {
                    recorder = startRecorder(MediaRecorder.AudioSource.VOICE_RECOGNITION);
                }
            }
            activeId = id;
            startedAt = SystemClock.elapsedRealtime();
        } catch (IOException | RuntimeException error) {
            output.delete();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            notifyListener(false, "无法启动录音，请检查麦克风权限");
            return;
        }
        notifyListener(false, "");
    }

    @SuppressWarnings("deprecation")
    private MediaRecorder startRecorder(int source) throws IOException {
        MediaRecorder next = Build.VERSION.SDK_INT >= 31 ? new MediaRecorder(this) : new MediaRecorder();
        try {
            next.setAudioSource(source);
            next.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            next.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            next.setAudioChannels(1);
            next.setAudioEncodingBitRate(96000);
            next.setOutputFile(output.getAbsolutePath());
            next.prepare();
            next.start();
            return next;
        } catch (IOException | RuntimeException error) {
            next.release();
            throw error;
        }
    }

    private Notification notification(String id) {
        NotificationChannel channel = new NotificationChannel(CHANNEL, "课堂录音", NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 0, stopIntent(this, id), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_capture_audio)
            .setContentTitle("课拾正在录音").setContentText("结束后保存到最近记录")
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setUsesChronometer(true)
            .addAction(new Notification.Action.Builder(null, "停止并保存", stop).build());
        if (Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return builder.build();
    }

    private void finishRecording(boolean chooseCourse) {
        if (stopping) return;
        stopping = true;
        assignCourse = chooseCourse;
        if (enhanced != null) {
            enhanced.stop();
            return;
        }
        boolean saved;
        try {
            recorder.stop();
            saved = output.length() > 0;
        } catch (RuntimeException error) {
            saved = false;
        } finally {
            recorder.release();
            recorder = null;
        }
        completeRecording(saved);
    }

    private void completeRecording(boolean saved) {
        String id = activeId;
        long seconds = elapsedSeconds();
        activeId = null;
        enhanced = null;
        stopping = false;
        boolean chooseCourse = assignCourse;
        assignCourse = false;
        if (saved) {
            JSONObject material = DataStore.object("id", id, "course", "", "type", "录音",
                "title", "", "durationSeconds", Long.toString(seconds), "content", "", "path", output.getAbsolutePath(),
                "date", LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm")));
            getSharedPreferences("keji", MODE_PRIVATE).edit().putString(RESULT, material.toString()).apply();
        } else {
            output.delete();
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
        notifyListener(saved && chooseCourse, saved ? "" : "录音过短或已中断，请重试");
    }

    // Add the completed recording when the main screen owns a fresh data store.
    static String collect(DataStore store) {
        String pending = store.prefs.getString(RESULT, "");
        if (pending.isEmpty()) return "";
        String id = "";
        try {
            JSONObject material = new JSONObject(pending);
            id = material.getString("id");
            if (store.material(id) == null) {
                if (material.optString("title").trim().isEmpty()) {
                    DataStore.put(material, "title", store.defaultMediaName("录音", ""));
                }
                store.materials.put(material);
            }
        } catch (JSONException ignored) {
            // Discard an unreadable pending record.
        }
        store.prefs.edit().putString("materials", store.materials.toString()).remove(RESULT).apply();
        return id;
    }

    private void notifyListener(boolean chooseCourse, String message) {
        if (listener != null) listener.onRecordingChanged(chooseCourse, message);
    }

    @Override public void onDestroy() {
        if (recorder != null || enhanced != null) finishRecording(false);
        super.onDestroy();
    }
}

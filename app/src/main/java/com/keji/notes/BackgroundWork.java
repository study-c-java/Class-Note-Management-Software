package com.keji.notes;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import java.util.LinkedHashSet;
import java.util.Set;

/** Keeps explicitly started operations running while the app is off screen. */
public final class BackgroundWork extends Service {
    private static final String CHANNEL = "background_operations";
    private static final int NOTIFICATION = 602;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Set<Task> ACTIVE = new LinkedHashSet<>();
    private static BackgroundWork service;
    private static boolean starting;
    private PowerManager.WakeLock wakeLock;

    static final class Task {
        final String label;
        final int type;

        Task(String label, int type) {
            this.label = label;
            this.type = type;
        }

        void finish() {
            MAIN.post(() -> {
                ACTIVE.remove(this);
                if (service != null) service.refresh();
            });
        }
    }

    static void run(Context context, String label, Runnable work) {
        run(context, label, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, work);
    }

    static void run(Context context, String label, WorkCancellation cancellation, Runnable work) {
        run(context, label, () -> cancellation.run(work));
    }

    static void audio(Context context, String label, Runnable work) {
        int type = Build.VERSION.SDK_INT >= 35 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            : ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC;
        run(context, label, type, work);
    }

    static void audio(Context context, String label, WorkCancellation cancellation, Runnable work) {
        audio(context, label, () -> cancellation.run(work));
    }

    private static void run(Context context, String label, int type, Runnable work) {
        Task task = begin(context, label, type);
        new Thread(() -> {
            try {
                work.run();
            } finally {
                task.finish();
            }
        }, "keshi-background").start();
    }

    static Task playback(Context context) {
        return begin(context, "播放录音", ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
    }

    private static Task begin(Context context, String label, int type) {
        Task task = new Task(label, type);
        Context app = context.getApplicationContext();
        Runnable register = () -> {
            ACTIVE.add(task);
            if (service != null) {
                service.refresh();
            } else if (!starting) {
                try {
                    app.startForegroundService(new Intent(app, BackgroundWork.class));
                    starting = true;
                } catch (IllegalStateException | SecurityException unavailable) {
                    android.util.Log.w("BackgroundWork", "Foreground service unavailable", unavailable);
                }
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) register.run();
        else MAIN.post(register);
        return task;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        starting = false;
        service = this;
        // Promote even if a short operation completed before this intent arrived.
        promote();
        if (service == this && ACTIVE.isEmpty()) stopWork();
        return START_NOT_STICKY;
    }

    private void refresh() {
        if (ACTIVE.isEmpty()) stopWork();
        else promote();
    }

    private void promote() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "后台操作", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE);
        int types = 0;
        StringBuilder detail = new StringBuilder();
        for (Task task : ACTIVE) {
            types |= task.type;
            if (detail.length() > 0) detail.append('\n');
            detail.append(task.label);
        }
        String description = detail.length() == 0 ? "正在准备" : detail.toString();
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_capture_audio).setContentTitle("课拾正在后台运行")
            .setContentText(description.replace('\n', '、')).setStyle(new Notification.BigTextStyle().bigText(description))
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true);
        if (Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION, builder.build(),
                    types == 0 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC : types);
            } else {
                startForeground(NOTIFICATION, builder.build());
            }
        } catch (IllegalStateException | SecurityException unavailable) {
            android.util.Log.w("BackgroundWork", "Cannot promote background operation", unavailable);
            stopWork();
            return;
        }
        if (!ACTIVE.isEmpty() && wakeLock == null) {
            wakeLock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "课拾:后台操作");
            wakeLock.acquire(6L * 60 * 60 * 1000);
        }
    }

    @Override public void onTimeout(int startId, int foregroundServiceType) { stopWork(); }

    private void stopWork() {
        if (service == this) service = null;
        releaseWakeLock();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void releaseWakeLock() {
        if (wakeLock != null) {
            if (wakeLock.isHeld()) wakeLock.release();
            wakeLock = null;
        }
    }

    @Override public void onDestroy() {
        if (service == this) service = null;
        releaseWakeLock();
        super.onDestroy();
    }
}

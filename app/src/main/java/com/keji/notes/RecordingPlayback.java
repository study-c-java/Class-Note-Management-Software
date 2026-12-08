package com.keji.notes;

import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.io.IOException;
import java.util.Locale;

final class RecordingPlayback {
    private final MainActivity activity;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::updatePosition;
    private MediaPlayer player;
    private BackgroundWork.Task backgroundPlayback;
    private String path = "";
    private boolean playWhenReady;
    private boolean playing;
    private boolean dragging;
    private int seekTarget = -1;
    private int submittedSeek = -1;
    private int duration;
    private int rangeStart;
    private int rangeEnd;
    private int position;
    private TextView playButton, time, rangeButton;
    private SeekBar progress;

    RecordingPlayback(MainActivity activity) {
        this.activity = activity;
    }

    void attach(LinearLayout card, String file) {
        if (!file.equals(path)) close();
        playButton = Ui.button(activity, "▶  播放录音", true, () -> toggle(file));
        card.addView(playButton);
        progress = new SeekBar(activity);
        progress.setContentDescription("播放进度");
        progress.setProgressTintList(ColorStateList.valueOf(Ui.accent));
        progress.setThumbTintList(ColorStateList.valueOf(Ui.accent));
        progress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                seek(bar.getProgress());
            }
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (!fromUser) return;
                if (dragging) showTime(value);
                else seek(value);
            }
        });
        card.addView(progress, new LinearLayout.LayoutParams(-1, Ui.dp(activity, 44)));
        LinearLayout footer = Ui.row(activity);
        time = Ui.label(activity, "");
        footer.addView(time, new LinearLayout.LayoutParams(0, -2, 1));
        rangeButton = Ui.textAction(activity, "选择播放时段", this::chooseRange);
        rangeButton.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        footer.addView(rangeButton);
        card.addView(footer);
        if (player == null) load(file, false);
        redraw();
    }

    private void toggle(String file) {
        if (playing) pause();
        else if (playWhenReady) {
            playWhenReady = false;
            redraw();
        }
        else play(file);
    }

    void play(String file) {
        if (!file.equals(path) || player == null) {
            load(file, true);
        } else if (duration > 0) {
            start();
        } else {
            playWhenReady = true;
            redraw();
        }
    }

    private void load(String file, boolean autoplay) {
        close();
        path = file;
        playWhenReady = autoplay;
        MediaPlayer media = new MediaPlayer();
        player = media;
        try {
            media.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            media.setDataSource(file);
            media.setOnPreparedListener(prepared -> {
                if (player != prepared) return;
                duration = prepared.getDuration();
                if (duration <= 0) { failed(); return; }
                rangeEnd = duration;
                if (playWhenReady) start();
                else redraw();
            });
            media.setOnSeekCompleteListener(seeker -> {
                if (player != seeker || submittedSeek < 0) return;
                if (submittedSeek != seekTarget) {
                    submitSeek();
                } else {
                    seekTarget = submittedSeek = -1;
                    if (playWhenReady) resumeMedia();
                    else updatePosition();
                }
            });
            media.setOnCompletionListener(completed -> {
                if (player != completed) return;
                playing = false;
                endBackgroundPlayback();
                position = duration;
                handler.removeCallbacks(tick);
                redraw();
            });
            media.setOnErrorListener((failed, code, detail) -> {
                if (player == failed) failed();
                return true;
            });
            media.prepareAsync();
        } catch (IOException | RuntimeException error) {
            failed();
        }
    }

    private void start() {
        if (playing) return;
        if (position < rangeStart || position >= rangeEnd) seek(rangeStart);
        if (player == null) return;
        if (seekTarget >= 0) {
            playWhenReady = true;
            redraw();
        } else {
            resumeMedia();
        }
    }

    private void resumeMedia() {
        playWhenReady = false;
        try {
            if (backgroundPlayback == null) backgroundPlayback = BackgroundWork.playback(activity);
            player.start();
            playing = true;
            updatePosition();
        } catch (RuntimeException error) {
            failed();
        }
    }

    private void pause() {
        if (!playing) return;
        try {
            player.pause();
            playing = false;
            endBackgroundPlayback();
            updatePosition();
        } catch (RuntimeException error) {
            failed();
        }
    }

    private void seek(int target) {
        if (duration <= 0) return;
        position = Math.max(rangeStart, Math.min(rangeEnd, target));
        seekTarget = position;
        if (submittedSeek < 0) submitSeek();
        redraw();
    }

    private void submitSeek() {
        submittedSeek = seekTarget;
        try {
            player.seekTo(submittedSeek, MediaPlayer.SEEK_CLOSEST);
        } catch (RuntimeException error) {
            failed();
        }
    }

    private void updatePosition() {
        handler.removeCallbacks(tick);
        if (player == null || duration <= 0) return;
        try {
            if (seekTarget < 0) position = player.getCurrentPosition();
            if (playing && seekTarget < 0 && position >= rangeEnd) {
                player.pause();
                playing = false;
                endBackgroundPlayback();
                position = rangeEnd;
            }
            redraw();
            if (playing) handler.postDelayed(tick, 150);
        } catch (RuntimeException error) {
            failed();
        }
    }

    private void redraw() {
        if (playButton == null) return;
        playButton.setText(playing ? "Ⅱ  暂停播放" : playWhenReady
            ? "正在载入录音…" : "▶  播放录音");
        playButton.setContentDescription(playing ? "暂停播放" : "播放录音");
        progress.setEnabled(duration > 0);
        rangeButton.setEnabled(duration > 0);
        rangeButton.setAlpha(duration > 0 ? 1f : 0.55f);
        rangeButton.setText(rangeStart == 0 && rangeEnd == duration ? "选择播放时段"
            : timestamp(rangeStart) + "–" + timestamp(rangeEnd));
        if (!dragging) {
            progress.setMax(Math.max(1, duration));
            progress.setProgress(position);
            showTime(position);
        }
    }

    private void showTime(int current) {
        time.setText(timestamp(current) + " / " + timestamp(duration));
    }

    private void chooseRange() {
        if (duration <= 0) return;
        LinearLayout fields = Ui.col(activity);
        Ui.pad(fields, 18);
        fields.addView(Ui.label(activity, "开始和结束时间（分:秒）"));
        EditText start = Ui.input(activity, "开始", timestamp(rangeStart));
        EditText end = Ui.input(activity, "结束", timestamp((int) Math.min(Integer.MAX_VALUE,
            ((long) rangeEnd + 999) / 1000 * 1000)));
        for (EditText field : new EditText[]{start, end}) {
            field.setSingleLine(true);
            field.setSelectAllOnFocus(true);
            field.setInputType(InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_TIME);
            fields.addView(field);
        }
        AlertDialog dialog = new AiDialogs(activity, "录音").setTitle("选择播放时段").setView(fields)
            .setNegativeButton("取消", null).setNeutralButton("完整录音", (d, which) -> {
                rangeStart = 0;
                rangeEnd = duration;
                redraw();
            }).setPositiveButton("应用", null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            long first = parseTimestamp(start.getText().toString());
            long last = parseTimestamp(end.getText().toString());
            if (first < 0 || first >= duration) { start.setError("请输入录音范围内的时间"); return; }
            if (last <= first || last > ((long) duration + 999) / 1000 * 1000) {
                end.setError("结束时间应晚于开始且在录音范围内");
                return;
            }
            rangeStart = (int) first;
            rangeEnd = (int) Math.min(last, duration);
            seek(rangeStart);
            dialog.dismiss();
        });
    }

    static long parseTimestamp(String input) {
        String value = input.trim().replace('：', ':');
        if (!value.matches("[0-9]{1,5}(?::[0-5]?[0-9]){0,2}")) return -1;
        long seconds = 0;
        for (String part : value.split(":")) seconds = seconds * 60 + Integer.parseInt(part);
        return seconds * 1000;
    }

    private static String timestamp(int millis) {
        int seconds = Math.max(0, millis) / 1000;
        return seconds >= 3600
            ? String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
            : String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }

    private void failed() {
        close();
        activity.toast("录音无法播放");
    }

    private void endBackgroundPlayback() {
        if (backgroundPlayback != null) {
            backgroundPlayback.finish();
            backgroundPlayback = null;
        }
    }

    void close() {
        endBackgroundPlayback();
        handler.removeCallbacks(tick);
        if (player != null) player.release();
        player = null;
        path = "";
        playWhenReady = playing = dragging = false;
        seekTarget = submittedSeek = -1;
        duration = rangeStart = rangeEnd = position = 0;
        redraw();
    }
}

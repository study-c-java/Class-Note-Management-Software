package com.keji.notes;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTimestamp;
import android.media.audiofx.AutomaticGainControl;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.function.Consumer;

/** Saves the captured 16 kHz mono PCM as WAV and measures the input before processing. */
final class EnhancedRecording {
    private static final int RATE = 16000;
    private static final int FRAME_SAMPLES = RATE / 50;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AudioRecord input;
    private final File destination;
    private final AutomaticGainControl gainControl;
    private final String gainControlState;
    private final Consumer<Boolean> finished;
    private volatile boolean stopping;
    private volatile Meter meter = new Meter(0, 0, 0, 0, false);
    private long sampleCount, clipped, activeFrames, frameCount, squares;
    private int peak;
    private boolean interrupted;
    private boolean discontinuity;

    record Meter(double rms, int peak, double clipping, double activeRatio, boolean recentClipping) {}

    Meter meter() { return meter; }
    boolean interrupted() { return interrupted; }
    boolean discontinuity() { return discontinuity; }
    String gainControlState() { return gainControlState; }

    @SuppressLint("MissingPermission") // The service starts only after microphone permission is granted.
    static EnhancedRecording start(File destination, int source, Consumer<Boolean> finished) throws IOException {
        int minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minimum <= 0) throw new IOException("Microphone format unavailable");
        AudioRecord input = new AudioRecord(source, RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, Math.max(minimum * 2, RATE / 2));
        AutomaticGainControl control = null;
        try {
            if (input.getState() != AudioRecord.STATE_INITIALIZED) throw new IOException("Microphone unavailable");
            String gainState = "unavailable";
            if (AutomaticGainControl.isAvailable()) {
                try {
                    control = AutomaticGainControl.create(input.getAudioSessionId());
                    if (control != null) {
                        if (control.getEnabled() && control.hasControl()) control.setEnabled(false);
                        gainState = control.getEnabled() ? "on" : "off";
                    }
                } catch (RuntimeException ignored) {
                    gainState = "unknown";
                }
            }
            input.startRecording();
            if (input.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) throw new IOException("Microphone did not start");
            EnhancedRecording recording = new EnhancedRecording(input, destination, control, gainState, finished);
            new Thread(recording::record, "classroom-pcm-recording").start();
            return recording;
        } catch (IOException | RuntimeException error) {
            if (control != null) control.release();
            input.release();
            throw error;
        }
    }

    private EnhancedRecording(AudioRecord input, File destination, AutomaticGainControl gainControl,
                              String gainControlState, Consumer<Boolean> finished) {
        this.input = input;
        this.destination = destination;
        this.gainControl = gainControl;
        this.gainControlState = gainControlState;
        this.finished = finished;
    }

    void stop() { stopping = true; }

    private void record() {
        boolean saved = false;
        try (RandomAccessFile output = new RandomAccessFile(destination, "rw")) {
            output.setLength(0);
            output.write(TokenDanceClient.waveBytes(new byte[0]));
            short[] samples = new short[FRAME_SAMPLES];
            byte[] bytes = new byte[FRAME_SAMPLES * 2];
            double recentRms = 0;
            double recentClip = 0;
            AudioTimestamp timestamp = new AudioTimestamp();
            long previousPosition = -1;
            long previousRead = 0;
            long nextTimestampCheck = RATE;
            while (!stopping && sampleCount < (Integer.MAX_VALUE - 44L) / 2) {
                int count = input.read(samples, 0, samples.length, AudioRecord.READ_BLOCKING);
                if (count <= 0) throw new IOException("Microphone read failed: " + count);
                long frameSquares = 0;
                long previousClipped = clipped;
                for (int i = 0; i < count; i++) {
                    int value = samples[i];
                    int magnitude = Math.abs(value);
                    peak = Math.max(peak, magnitude);
                    if (magnitude >= 32700) clipped++;
                    frameSquares += (long) value * value;
                    bytes[2 * i] = (byte) value;
                    bytes[2 * i + 1] = (byte) (value >> 8);
                }
                output.write(bytes, 0, count * 2);
                squares += frameSquares;
                sampleCount += count;
                frameCount++;
                if (sampleCount >= nextTimestampCheck) {
                    nextTimestampCheck += RATE;
                    if (input.getTimestamp(timestamp, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) {
                        if (previousPosition >= 0 && timestamp.framePosition > previousPosition
                                && timestamp.framePosition - previousPosition - (sampleCount - previousRead) > RATE / 8) {
                            discontinuity = true;
                        }
                        previousPosition = timestamp.framePosition;
                        previousRead = sampleCount;
                    }
                }
                double rms = Math.sqrt((double) frameSquares / count);
                if (rms >= 120) activeFrames++;
                recentRms = Math.max(rms, recentRms * 0.96);
                recentClip = Math.max((double) (clipped - previousClipped) / count, recentClip * 0.97);
                meter = new Meter(recentRms, peak, (double) clipped / sampleCount, (double) activeFrames / frameCount, recentClip >= 0.01);
            }
            saved = finishWave(output);
        } catch (IOException | RuntimeException error) {
            interrupted = true;
            android.util.Log.w("Recording", "PCM capture was interrupted", error);
            // Finalize the readable PCM prefix after an input failure.
            try (RandomAccessFile output = new RandomAccessFile(destination, "rw")) {
                saved = finishWave(output);
            } catch (IOException ignored) { }
        } finally {
            if (gainControl != null) gainControl.release();
            input.release();
            boolean completed = saved;
            main.post(() -> finished.accept(completed));
        }
    }

    private boolean finishWave(RandomAccessFile output) throws IOException {
        if (sampleCount == 0) return false;
        int bytes = (int) (sampleCount * 2);
        output.setLength(44L + bytes);
        output.seek(4);
        output.writeInt(Integer.reverseBytes(bytes + 36));
        output.seek(40);
        output.writeInt(Integer.reverseBytes(bytes));
        return true;
    }

    long durationSeconds() { return sampleCount / RATE; }
    double overallRms() { return sampleCount == 0 ? 0 : Math.sqrt((double) squares / sampleCount); }
}

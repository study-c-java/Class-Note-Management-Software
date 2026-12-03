package com.keji.notes;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.Consumer;

/** Captures mono PCM, adjusts quiet input, and writes the same M4A format used by the recorder. */
final class EnhancedRecording {
    private static final int SAMPLE_RATE = 16000;
    private static final int FRAME_SAMPLES = SAMPLE_RATE / 50;
    private static final long CODEC_TIMEOUT_US = 10_000;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AudioRecord input;
    private final MediaCodec encoder;
    private final MediaMuxer muxer;
    private final Consumer<Boolean> finished;
    private final MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
    private volatile boolean stopping;
    private int track = -1;
    private boolean wroteSamples;
    private double gain = 1;

    @SuppressLint("MissingPermission") // RecordingService starts only after microphone permission is granted.
    static EnhancedRecording start(File destination, Consumer<Boolean> finished) throws IOException {
        int minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT);
        if (minimum <= 0) throw new IOException("Microphone format unavailable");
        AudioRecord input = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, Math.max(minimum, FRAME_SAMPLES * 8));
        MediaCodec encoder = null;
        MediaMuxer muxer = null;
        try {
            if (input.getState() != AudioRecord.STATE_INITIALIZED) throw new IOException("Microphone unavailable");
            MediaFormat format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1);
            format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            format.setInteger(MediaFormat.KEY_BIT_RATE, 48000);
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, FRAME_SAMPLES * 2);
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            encoder.start();
            muxer = new MediaMuxer(destination.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            input.startRecording();
            if (input.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) throw new IOException("Microphone did not start");
            EnhancedRecording recording = new EnhancedRecording(input, encoder, muxer, finished);
            new Thread(recording::record, "classroom-audio-encoder").start();
            return recording;
        } catch (IOException | RuntimeException error) {
            input.release();
            if (encoder != null) encoder.release();
            if (muxer != null) muxer.release();
            throw error;
        }
    }

    private EnhancedRecording(AudioRecord input, MediaCodec encoder, MediaMuxer muxer, Consumer<Boolean> finished) {
        this.input = input;
        this.encoder = encoder;
        this.muxer = muxer;
        this.finished = finished;
    }

    void stop() {
        stopping = true;
    }

    private void record() {
        boolean saved = false;
        try {
            short[] samples = new short[FRAME_SAMPLES];
            long frames = 0;
            while (!stopping) {
                int count = input.read(samples, 0, samples.length, AudioRecord.READ_BLOCKING);
                if (count <= 0) throw new IOException("Microphone read failed");
                gain = enhance(samples, count, gain);
                queue(samples, count, frames);
                frames += count;
                drain(0);
            }
            input.stop();
            queue(samples, 0, frames);
            long deadline = SystemClock.elapsedRealtime() + 3000;
            while (!drain(CODEC_TIMEOUT_US)) {
                if (SystemClock.elapsedRealtime() >= deadline) throw new IOException("Audio encoder did not finish");
            }
            if (track >= 0 && wroteSamples && frames > 0) {
                muxer.stop();
                saved = true;
            }
        } catch (IOException | RuntimeException ignored) {
            // A failed encoder may leave an incomplete container.
        } finally {
            input.release();
            encoder.release();
            muxer.release();
            boolean completed = saved;
            main.post(() -> finished.accept(completed));
        }
    }

    static double enhance(short[] samples, int count, double previousGain) {
        int peak = 0;
        long sum = 0;
        long squares = 0;
        for (int i = 0; i < count; i++) {
            int sample = samples[i];
            peak = Math.max(peak, Math.abs(sample));
            sum += sample;
            squares += (long) sample * sample;
        }
        double mean = (double) sum / count;
        double rms = Math.sqrt(Math.max(0, (double) squares / count - mean * mean));
        double desired = rms < 16 ? 1 : Math.max(1, Math.min(6, 1800 / rms));
        double gain = previousGain + (desired - previousGain) * (desired > previousGain ? 0.18 : 0.36);
        if (peak > 0) gain = Math.max(1, Math.min(gain, 28_000.0 / peak));
        for (int i = 0; i < count; i++) samples[i] = (short) Math.round(samples[i] * gain);
        return gain;
    }

    private void queue(short[] samples, int count, long frames) throws IOException {
        int index = encoder.dequeueInputBuffer(CODEC_TIMEOUT_US);
        long deadline = SystemClock.elapsedRealtime() + 3000;
        while (index < 0) {
            drain(0);
            if (SystemClock.elapsedRealtime() >= deadline) throw new IOException("Audio encoder input stalled");
            index = encoder.dequeueInputBuffer(CODEC_TIMEOUT_US);
        }
        ByteBuffer buffer = encoder.getInputBuffer(index).order(ByteOrder.LITTLE_ENDIAN);
        buffer.clear();
        for (int i = 0; i < count; i++) buffer.putShort(samples[i]);
        encoder.queueInputBuffer(index, 0, count * 2, frames * 1_000_000 / SAMPLE_RATE,
            count == 0 ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
    }

    private boolean drain(long timeout) {
        while (true) {
            int index = encoder.dequeueOutputBuffer(bufferInfo, timeout);
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) return false;
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = muxer.addTrack(encoder.getOutputFormat());
                muxer.start();
            } else if (index >= 0) {
                boolean eos = (bufferInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                if (bufferInfo.size > 0 && (bufferInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    muxer.writeSampleData(track, encoder.getOutputBuffer(index), bufferInfo);
                    wroteSamples = true;
                }
                encoder.releaseOutputBuffer(index, false);
                if (eos) return true;
            }
        }
    }
}

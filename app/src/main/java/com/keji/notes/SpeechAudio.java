package com.keji.notes;

import java.util.Arrays;

/** Levels from short PCM windows, used to lift quiet speech and estimate decoder coverage. */
final class SpeechAudio {
    private static final int WINDOW = 320;
    private static final int WINDOWS_PER_SECOND = 50;

    final byte[] samples;
    final double activeSeconds;

    private SpeechAudio(byte[] samples, double activeSeconds) {
        this.samples = samples;
        this.activeSeconds = activeSeconds;
    }

    static SpeechAudio prepare(byte[] mono) {
        int frames = mono.length / 2;
        int count = (frames + WINDOW - 1) / WINDOW;
        if (count == 0) return new SpeechAudio(mono, 0);

        double[] levels = new double[count];
        int[] peaks = new int[count];
        double lowFrequency = 0;
        for (int window = 0; window < count; window++) {
            int start = window * WINDOW;
            int end = Math.min(frames, start + WINDOW);
            long squares = 0;
            for (int index = start; index < end; index++) {
                int value = sample(mono, index);
                // A first-order high-pass filter reduces rumble before estimating speech level.
                lowFrequency += 0.04 * (value - lowFrequency);
                int filtered = (int) Math.round(value - lowFrequency);
                filtered = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, filtered));
                putSample(mono, index, filtered);
                squares += (long) filtered * filtered;
                peaks[window] = Math.max(peaks[window], Math.abs(filtered));
            }
            levels[window] = Math.sqrt((double) squares / (end - start));
        }

        double[] sorted = levels.clone();
        Arrays.sort(sorted);
        double quieter = sorted[(count - 1) / 10];
        double lowerMiddle = sorted[(int) ((count - 1) * 0.35)];
        double threshold = quieter < lowerMiddle * 0.5 ? Math.max(14, Math.min(35, quieter * 1.6)) : 14;
        int active = 0;
        double gain = 1;
        for (int window = 0; window < count; window++) {
            double level = levels[window];
            if (level < threshold) {
                gain = 1;
                continue;
            }
            active++;
            double target = Math.max(1, Math.min(12, 1_500 / level));
            gain = window == 0 ? target : gain + (target - gain) * (target > gain ? 0.30 : 0.55);
            gain = Math.max(1, Math.min(gain, 28_000.0 / peaks[window]));
            if (gain >= 1.15) {
                int start = window * WINDOW;
                int end = Math.min(frames, start + WINDOW);
                for (int index = start; index < end; index++) {
                    putSample(mono, index, (int) Math.round(sample(mono, index) * gain));
                }
            }
        }
        return new SpeechAudio(mono, (double) active / WINDOWS_PER_SECOND);
    }

    private static short sample(byte[] pcm, int index) {
        return (short) ((pcm[2 * index] & 0xff) | (pcm[2 * index + 1] << 8));
    }

    private static void putSample(byte[] pcm, int index, int value) {
        pcm[2 * index] = (byte) value;
        pcm[2 * index + 1] = (byte) (value >> 8);
    }
}

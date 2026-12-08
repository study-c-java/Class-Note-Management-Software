package com.keji.notes;

import android.media.AudioManager;
import android.media.MediaRecorder.AudioSource;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.stream.Collectors;

enum RecordingMode {
    NORMAL("普通录音"),
    DISTANT("远距离录音"),
    NOISY("高噪声环境");

    final String label;

    RecordingMode(String label) { this.label = label; }

    int[] sources(AudioManager manager) {
        boolean raw = manager != null && "true".equalsIgnoreCase(
            manager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED));
        return switch (this) {
            case NORMAL -> new int[]{AudioSource.MIC, AudioSource.VOICE_RECOGNITION};
            case DISTANT -> raw
                ? new int[]{AudioSource.UNPROCESSED, AudioSource.VOICE_RECOGNITION, AudioSource.MIC}
                : new int[]{AudioSource.VOICE_RECOGNITION, AudioSource.MIC};
            case NOISY -> new int[]{AudioSource.VOICE_RECOGNITION, AudioSource.MIC};
        };
    }

    static RecordingMode from(String value) {
        for (RecordingMode mode : values()) if (mode.name().equals(value)) return mode;
        return NORMAL;
    }

    static EnumSet<RecordingMode> parse(String value) {
        EnumSet<RecordingMode> modes = EnumSet.noneOf(RecordingMode.class);
        if (value != null) {
            for (RecordingMode mode : values()) {
                for (String token : value.split(",")) if (mode.name().equals(token)) modes.add(mode);
            }
        }
        return modes.isEmpty() ? EnumSet.of(NORMAL) : modes;
    }

    static String encode(EnumSet<RecordingMode> modes) {
        return modes.stream().map(RecordingMode::name).collect(Collectors.joining(","));
    }

    static String labels(EnumSet<RecordingMode> modes) {
        return modes.stream().map(mode -> mode.label).collect(Collectors.joining(" + "));
    }

    static int[] sources(EnumSet<RecordingMode> modes, AudioManager manager) {
        LinkedHashSet<Integer> sources = new LinkedHashSet<>();
        for (RecordingMode mode : new RecordingMode[]{NOISY, DISTANT, NORMAL}) {
            if (modes.contains(mode)) for (int source : mode.sources(manager)) sources.add(source);
        }
        return sources.stream().mapToInt(Integer::intValue).toArray();
    }
}

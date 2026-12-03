package com.keji.notes;

import com.k2fsa.sherpa.onnx.DenoisedAudio;
import com.k2fsa.sherpa.onnx.OfflineRecognizer;
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiser;
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserConfig;
import com.k2fsa.sherpa.onnx.OfflineStream;
import com.k2fsa.sherpa.onnx.OnlineStream;
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor;
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig;
import com.k2fsa.sherpa.onnx.SpeechSegment;
import com.k2fsa.sherpa.onnx.Vad;
import com.k2fsa.sherpa.onnx.VadModelConfig;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

final class SherpaAudio {
    private static final int RATE = 16000;
    private static final int VAD_WINDOW = 512;
    enum Mode { TRANSCRIBE, DETECT, SPEAKERS, ENHANCE, SEPARATE }
    private final SherpaModels models;

    SherpaAudio(SherpaModels models) { this.models = models; }

    String analyze(File source, Mode mode, IntConsumer progress) throws Exception {
        Vad vad = null;
        OfflineRecognizer recognizer = null;
        SpeakerEmbeddingExtractor extractor = null;
        OfflineSpeechDenoiser denoiser = null;
        try {
            VadModelConfig options = new VadModelConfig();
            options.getSileroVadModelConfig().setModel(models.path(SherpaModels.VAD));
            options.getSileroVadModelConfig().setThreshold(0.42f);
            options.getSileroVadModelConfig().setMaxSpeechDuration(15f);
            vad = new Vad(null, options);
            if (mode == Mode.TRANSCRIBE) {
                OfflineRecognizerConfig config = new OfflineRecognizerConfig();
                config.getModelConfig().getSenseVoice().setModel(models.path(SherpaModels.ASR));
                config.getModelConfig().getSenseVoice().setLanguage("auto");
                config.getModelConfig().getSenseVoice().setUseInverseTextNormalization(true);
                config.getModelConfig().setTokens(models.path(SherpaModels.TOKENS));
                recognizer = new OfflineRecognizer(null, config);
            }
            if (mode == Mode.SPEAKERS) {
                extractor = new SpeakerEmbeddingExtractor(null,
                    new SpeakerEmbeddingExtractorConfig(models.path(SherpaModels.SPEAKER), 1, false, "cpu"));
            }
            if (models.has(SherpaModels.DENOISE)) denoiser = openDenoiser();
            return analyzeParts(source, vad, recognizer, extractor, denoiser, progress);
        } finally {
            if (denoiser != null) denoiser.release();
            if (extractor != null) extractor.release();
            if (recognizer != null) recognizer.release();
            if (vad != null) vad.release();
        }
    }

    private static String analyzeParts(File source, Vad vad, OfflineRecognizer recognizer, SpeakerEmbeddingExtractor extractor, OfflineSpeechDenoiser denoiser,
                                       IntConsumer progress) throws Exception {
        StringBuilder text = new StringBuilder();
        List<float[]> speakers = new ArrayList<>();
        long[] offset = {0};
        MediaNoteInputs.eachAudioPart(source, (number, audio, size, rate, channels) -> {
            progress.accept(number);
            byte[] mono = OfflineSpeech.monoPcm(audio, size, rate, channels);
            if (denoiser == null) SpeechAudio.prepare(mono);
            float[] samples = samples(mono);
            if (denoiser != null) samples = denoise(denoiser, samples);
            vad.reset();
            for (int start = 0; start < samples.length; start += VAD_WINDOW) {
                float[] frame = Arrays.copyOfRange(samples, start, start + VAD_WINDOW);
                vad.acceptWaveform(frame);
                appendSegments(vad, recognizer, extractor, speakers, offset[0], samples.length, text);
            }
            vad.flush();
            appendSegments(vad, recognizer, extractor, speakers, offset[0], samples.length, text);
            offset[0] += samples.length;
        });
        if (text.length() == 0) throw new IOException("没有检测到可用的人声");
        return text.toString();
    }

    private static void appendSegments(Vad vad, OfflineRecognizer recognizer, SpeakerEmbeddingExtractor extractor, List<float[]> speakers,
                                       long offset, int length, StringBuilder text) throws Exception {
        while (!vad.empty()) {
            SpeechSegment segment = vad.front();
            vad.pop();
            long start = segment.getStart();
            float[] samples = segment.getSamples();
            long end = Math.min(length, start + samples.length);
            if (end <= start) continue;
            String words = recognizer == null ? "检测到人声" : recognize(recognizer, samples);
            if (words.isEmpty()) continue;
            if (recognizer != null) {
                if (text.length() > 0) text.append('\n');
                text.append(words);
                continue;
            }
            text.append(time(offset + start)).append(" – ").append(time(offset + end));
            if (extractor != null) {
                int speaker = identify(extractor, samples, speakers);
                text.append(speaker < 0 ? " 说话人待确认" : " 说话人 " + (speaker + 1));
            }
            text.append('\n').append(words).append("\n\n");
        }
    }

    private static String recognize(OfflineRecognizer recognizer, float[] samples) throws Exception {
        OfflineStream stream = recognizer.createStream();
        try {
            stream.acceptWaveform(samples, RATE);
            recognizer.decode(stream);
            return recognizer.getResult(stream).getText().trim();
        } finally {
            stream.release();
        }
    }

    private static int identify(SpeakerEmbeddingExtractor extractor, float[] samples, List<float[]> speakers) throws Exception {
        if (samples.length < RATE) return -1;
        OnlineStream stream = extractor.createStream();
        float[] next;
        try {
            stream.acceptWaveform(samples, RATE);
            stream.inputFinished();
            if (!extractor.isReady(stream)) return -1;
            next = extractor.compute(stream);
        } finally {
            stream.release();
        }
        if (!normalize(next)) return -1;
        double best = 0.55;
        int match = -1;
        for (int i = 0; i < speakers.size(); i++) {
            float[] known = speakers.get(i);
            double similarity = 0;
            for (int j = 0; j < next.length; j++) similarity += next[j] * known[j];
            if (similarity > best) { match = i; best = similarity; }
        }
        if (match < 0) {
            if (speakers.size() >= 32) return -1;
            speakers.add(next);
            return speakers.size() - 1;
        }
        float[] known = speakers.get(match);
        for (int i = 0; i < known.length; i++) known[i] = known[i] * 0.8f + next[i] * 0.2f;
        normalize(known);
        return match;
    }

    private static boolean normalize(float[] vector) {
        double sum = 0;
        for (float value : vector) sum += (double) value * value;
        if (!(sum > 0) || !Double.isFinite(sum)) return false;
        float norm = (float) Math.sqrt(sum);
        for (int i = 0; i < vector.length; i++) vector[i] /= norm;
        return true;
    }

    void audioTracks(File source, File voice, File background, IntConsumer progress) throws Exception {
        OfflineSpeechDenoiser model = openDenoiser();
        try (WaveOutput speech = new WaveOutput(voice);
             WaveOutput residual = background == null ? null : new WaveOutput(background)) {
            MediaNoteInputs.eachAudioPart(source, (number, pcm, size, rate, channels) -> {
                progress.accept(number);
                float[] original = samples(OfflineSpeech.monoPcm(pcm, size, rate, channels));
                float[] enhanced = denoise(model, original);
                speech.write(enhanced, null);
                if (residual != null) residual.write(original, enhanced);
            });
            if (speech.bytes == 0) throw new IOException("没有可处理的录音");
        } finally {
            model.release();
        }
    }

    private OfflineSpeechDenoiser openDenoiser() throws IOException {
        OfflineSpeechDenoiserConfig options = new OfflineSpeechDenoiserConfig();
        options.getModel().getGtcrn().setModel(models.path(SherpaModels.DENOISE));
        return new OfflineSpeechDenoiser(null, options);
    }

    private static float[] denoise(OfflineSpeechDenoiser model, float[] original) throws IOException {
        DenoisedAudio result = model.run(original, RATE);
        if (result.getSampleRate() != RATE) throw new IOException("增强模型采样率不匹配");
        float[] enhanced = result.getSamples();
        return enhanced.length == original.length ? enhanced : Arrays.copyOf(enhanced, original.length);
    }

    private static float[] samples(byte[] mono) {
        float[] output = new float[mono.length / 2];
        for (int i = 0; i < output.length; i++) {
            short sample = (short) ((mono[i * 2] & 255) | (mono[i * 2 + 1] << 8));
            output[i] = sample / 32768f;
        }
        return output;
    }

    private static String time(long samples) {
        long milliseconds = samples * 1000 / RATE;
        long seconds = milliseconds / 1000;
        return String.format(Locale.ROOT, "%02d:%02d:%02d.%03d", seconds / 3600, seconds / 60 % 60,
            seconds % 60, milliseconds % 1000);
    }

    private static final class WaveOutput implements AutoCloseable {
        private final RandomAccessFile output;
        private long bytes;

        WaveOutput(File file) throws IOException {
            output = new RandomAccessFile(file, "rw");
            output.write(TokenDanceClient.waveBytes(new byte[0]));
        }

        void write(float[] primary, float[] subtract) throws IOException {
            byte[] pcm = new byte[primary.length * 2];
            for (int i = 0; i < primary.length; i++) {
                float value = primary[i] - (subtract == null ? 0f : subtract[i]);
                int sample = Math.round(Math.max(-1f, Math.min(32767f / 32768f, value)) * 32768);
                pcm[i * 2] = (byte) sample;
                pcm[i * 2 + 1] = (byte) (sample >> 8);
            }
            if (bytes + pcm.length > Integer.MAX_VALUE - 44) throw new IOException("录音过长，请分段处理");
            output.write(pcm);
            bytes += pcm.length;
        }

        @Override public void close() throws IOException {
            try {
                output.seek(4);
                output.writeInt(Integer.reverseBytes((int) bytes + 36));
                output.seek(40);
                output.writeInt(Integer.reverseBytes((int) bytes));
            } finally {
                output.close();
            }
        }
    }
}

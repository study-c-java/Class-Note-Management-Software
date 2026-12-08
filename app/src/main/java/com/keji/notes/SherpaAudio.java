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
    enum Trial {
        RAW_VAD("A · 原声 + 人声检测"), RAW("B · 原声、不筛选静音"),
        GAIN("C · 动态增益"), DENOISE_GAIN("D · GTCRN 降噪与增益"),
        FULL("E · GTCRN 降噪、增益和人声检测");

        final String label;
        Trial(String label) { this.label = label; }
        boolean usesDenoiser() { return this == DENOISE_GAIN || this == FULL; }
        boolean usesVad() { return this == RAW_VAD || this == FULL; }
    }
    private final SherpaModels models;

    SherpaAudio(SherpaModels models) { this.models = models; }

    String transcribeWithFunAsr(android.content.Context context, File source,
                                java.util.function.Consumer<String> status, IntConsumer progress) throws Exception {
        return analyze(source, Mode.TRANSCRIBE, progress, FunAsrModel.open(context, status));
    }

    String analyze(File source, Mode mode, IntConsumer progress) throws Exception {
        return analyze(source, mode, progress, null);
    }

    private String analyze(File source, Mode mode, IntConsumer progress, OfflineRecognizer supplied) throws Exception {
        Vad vad = null;
        OfflineRecognizer recognizer = supplied;
        SpeakerEmbeddingExtractor extractor = null;
        OfflineSpeechDenoiser denoiser = null;
        try {
            vad = models.openVad(0.30f);
            if (mode == Mode.TRANSCRIBE && recognizer == null) {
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
            int before = text.length();
            vad.reset();
            for (int start = 0; start < samples.length; start += VAD_WINDOW) {
                float[] frame = Arrays.copyOfRange(samples, start, start + VAD_WINDOW);
                vad.acceptWaveform(frame);
            }
            vad.flush();
            appendSegments(vad, recognizer, extractor, speakers, offset[0], samples, text);
            if (recognizer != null && before == text.length()) {
                for (int start = 0; start < samples.length; start += 15 * RATE) {
                    String words = recognize(recognizer, Arrays.copyOfRange(samples, start, Math.min(start + 15 * RATE, samples.length)));
                    appendWords(text, words);
                }
            }
            offset[0] += samples.length;
        });
        if (text.length() == 0) throw new IOException("没有检测到可用的人声");
        return text.toString();
    }

    private static void appendSegments(Vad vad, OfflineRecognizer recognizer, SpeakerEmbeddingExtractor extractor, List<float[]> speakers,
                                       long offset, float[] waveform, StringBuilder text) throws Exception {
        int consumed = 0;
        while (!vad.empty()) {
            WorkCancellation.checkpoint();
            SpeechSegment segment = vad.front();
            vad.pop();
            long start = segment.getStart();
            float[] samples = segment.getSamples();
            long end = Math.min(waveform.length, start + samples.length);
            if (end <= start) continue;
            if (recognizer != null) {
                int left = Math.max(consumed, (int) start - RATE / 5);
                int right = Math.min(waveform.length, (int) end + RATE / 5);
                if (right > left) appendWords(text, recognize(recognizer, Arrays.copyOfRange(waveform, left, right)));
                consumed = right;
                continue;
            }
            String words = "检测到人声";
            if (words.isEmpty()) continue;
            text.append(time(offset + start)).append(" – ").append(time(offset + end));
            if (extractor != null) {
                int speaker = identify(extractor, samples, speakers);
                text.append(speaker < 0 ? " 说话人待确认" : " 说话人 " + (speaker + 1));
            }
            text.append('\n').append(words).append("\n\n");
        }
    }

    private static void appendWords(StringBuilder text, String words) {
        if (words.isEmpty()) return;
        if (text.length() > 0) text.append('\n');
        text.append(words);
    }

    static final class TrialProcessor implements AutoCloseable {
        private final Trial trial;
        private final Vad vad;
        private final OfflineSpeechDenoiser denoiser;

        TrialProcessor(SherpaModels models, Trial trial) throws IOException {
            this.trial = trial;
            Vad detector = trial.usesVad() ? models.openVad(0.30f) : null;
            try {
                denoiser = trial.usesDenoiser() ? new SherpaAudio(models).openDenoiser() : null;
            } catch (IOException | RuntimeException | LinkageError error) {
                if (detector != null) detector.release();
                throw error;
            }
            vad = detector;
        }

        byte[] prepare(byte[] pcm) throws IOException {
            if (denoiser != null) pcm = pcmBytes(denoise(denoiser, samples(pcm)), null);
            if (trial != Trial.RAW && trial != Trial.RAW_VAD) SpeechAudio.prepare(pcm);
            if (vad == null) return pcm;

            float[] signal = samples(pcm);
            vad.reset();
            for (int cursor = 0; cursor < signal.length; cursor += VAD_WINDOW) {
                vad.acceptWaveform(Arrays.copyOfRange(signal, cursor, cursor + VAD_WINDOW));
            }
            vad.flush();
            if (vad.empty()) return pcm;
            byte[] filtered = new byte[pcm.length];
            while (!vad.empty()) {
                WorkCancellation.checkpoint();
                SpeechSegment segment = vad.front();
                vad.pop();
                int left = (int) Math.max(0, segment.getStart() - RATE / 4);
                int right = (int) Math.min(signal.length, segment.getStart() + segment.getSamples().length + RATE / 4);
                if (right > left) System.arraycopy(pcm, left * 2, filtered, left * 2, (right - left) * 2);
            }
            return filtered;
        }

        @Override public void close() {
            if (denoiser != null) denoiser.release();
            if (vad != null) vad.release();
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
        OfflineSpeechDenoiser model = models.has(SherpaModels.DENOISE) ? openDenoiser() : null;
        if (background != null && model == null) throw new IOException("请先导入 GTCRN 降噪模型");
        try (WaveOutput speech = new WaveOutput(voice);
             WaveOutput residual = background == null ? null : new WaveOutput(background)) {
            MediaNoteInputs.eachAudioPart(source, (number, pcm, size, rate, channels) -> {
                progress.accept(number);
                byte[] mono = OfflineSpeech.monoPcm(pcm, size, rate, channels);
                float[] original = samples(mono);
                float[] enhanced;
                if (model == null) {
                    enhanced = samples(SpeechAudio.prepare(mono).samples);
                } else {
                    enhanced = denoise(model, original);
                    if (background == null) enhanced = samples(SpeechAudio.prepare(pcmBytes(enhanced, null)).samples);
                }
                speech.write(enhanced, null);
                if (residual != null) residual.write(original, enhanced);
            });
            if (speech.bytes == 0) throw new IOException("没有可处理的录音");
        } finally {
            if (model != null) model.release();
        }
    }

    private static byte[] pcmBytes(float[] primary, float[] subtract) {
        byte[] pcm = new byte[primary.length * 2];
        for (int i = 0; i < primary.length; i++) {
            float value = primary[i] - (subtract == null ? 0f : subtract[i]);
            int sample = Math.round(Math.max(-1f, Math.min(32767f / 32768f, value)) * 32768);
            pcm[i * 2] = (byte) sample;
            pcm[i * 2 + 1] = (byte) (sample >> 8);
        }
        return pcm;
    }

    private OfflineSpeechDenoiser openDenoiser() throws IOException {
        OfflineSpeechDenoiserConfig options = new OfflineSpeechDenoiserConfig();
        options.getModel().getGtcrn().setModel(models.location(SherpaModels.DENOISE));
        return new OfflineSpeechDenoiser(models.assetManager(SherpaModels.DENOISE), options);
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
            byte[] pcm = pcmBytes(primary, subtract);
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

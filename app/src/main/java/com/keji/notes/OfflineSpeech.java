package com.keji.notes;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

final class OfflineSpeech {
    enum Pack {
        CHINESE("中文", "vosk-model-small-cn-0.22", 43_898_754,
            "3af8b0e7e0f835ae9d414ce5df580237a3cfb08d586c9fbbb0f7ff29ad5b14ba", "mandarin_model_download"),
        ENGLISH("英语", "vosk-model-small-en-us-0.15", 41_205_931,
            "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498", "english_model_download");

        final String label;
        final String model;
        final int bytes;
        final String hash;
        final String downloadKey;

        Pack(String label, String model, int bytes, String hash, String downloadKey) {
            this.label = label;
            this.model = model;
            this.bytes = bytes;
            this.hash = hash;
            this.downloadKey = downloadKey;
        }
    }
    private static final int RATE = 16000;
    private static final String MANDARIN_DIGITS = "零一二三四五六七八九";
    private static final java.util.regex.Pattern DIGIT_FILLER = java.util.regex.Pattern.compile("[嗯呃额呢啊]");

    static final class Transcript {
        final String text;
        final boolean needsReview;
        final String timeline;

        Transcript(String text, boolean needsReview, String timeline) {
            this.text = text;
            this.needsReview = needsReview;
            this.timeline = timeline;
        }
    }

    static Transcript transcribe(Context context, File audio, Consumer<String> downloadProgress,
                             IntConsumer progress) throws Exception {
        return transcribe(context, audio, downloadProgress, progress, EnumSet.of(RecordingMode.NORMAL), null);
    }

    static Transcript transcribe(Context context, File audio, Consumer<String> downloadProgress,
                                 IntConsumer progress, SherpaAudio.Trial trial) throws Exception {
        return transcribe(context, audio, downloadProgress, progress, EnumSet.of(RecordingMode.NORMAL), trial);
    }

    static Transcript transcribe(Context context, File audio, Consumer<String> downloadProgress,
                                 IntConsumer progress, EnumSet<RecordingMode> modes, SherpaAudio.Trial trial) throws Exception {
        if (trial == null && FunAsrModel.available(context)) {
            try {
                String text = transcribeFunAsr(context, audio, downloadProgress, progress);
                if (RecordingTranscript.contentLength(text) > 0) {
                    return new Transcript(text, RecordingTranscript.fragmented(text), "[]");
                }
            } catch (Exception | LinkageError | OutOfMemoryError unavailable) {
                WorkCancellation.checkpoint();
                android.util.Log.w("OfflineSpeech", "Fun-ASR-Nano unavailable", unavailable);
            }
            downloadProgress.accept("Fun-ASR-Nano 未完成，正在尝试中文或英语语音包");
        }
        Recognition chinese = new Recognition();
        Recognition english = new Recognition();
        IOException unavailable = null;
        SherpaModels models = new SherpaModels(context);
        for (Pack pack : Pack.values()) {
            WorkCancellation.checkpoint();
            if (trial != null && pack != Pack.CHINESE) continue;
            if (!SpeechModelDownload.canInstall(context, pack)) continue;
            File path;
            try {
                if (isModelReady(context, pack)) {
                    path = modelDirectory(context, pack);
                } else if (isBundled(context, pack)) {
                    try (InputStream bundled = context.getAssets().open(pack.model + ".zip")) {
                        path = installModel(context, pack, bundled, downloadProgress, "正在准备内置");
                    }
                } else {
                    path = SpeechModelDownload.installDownloaded(context, pack, downloadProgress);
                }
            } catch (IOException error) {
                unavailable = error;
                continue;
            }
            try (Model model = new Model(path.getPath())) {
                Recognition result = trial == null ? recognizeModes(models, model, audio, pack, modes, progress)
                    : recognize(models, model, audio, pack, trial, progress);
                if (pack == Pack.ENGLISH) {
                    english = result;
                } else {
                    chinese = result;
                }
            } catch (LinkageError error) {
                android.util.Log.e("OfflineSpeech", "Could not load the native speech recognizer", error);
                throw new IOException("这台设备无法载入离线转写组件");
            }
        }
        Recognition chosen = chooseLanguage(chinese, english);
        String transcript = chosen.text();
        if (!chinese.decoded && !english.decoded && unavailable != null) throw unavailable;
        return new Transcript(transcript, chosen.needsReview(), chosen.timeline.toString());
    }

    private static synchronized String transcribeFunAsr(Context context, File audio, Consumer<String> status,
                                                        IntConsumer progress) throws Exception {
        android.app.ActivityManager.MemoryInfo memory = new android.app.ActivityManager.MemoryInfo();
        context.getSystemService(android.app.ActivityManager.class).getMemoryInfo(memory);
        if (memory.lowMemory) throw new IOException("当前内存不足以加载 Fun-ASR-Nano");
        return new SherpaAudio(new SherpaModels(context)).transcribeWithFunAsr(context, audio, status, progress);
    }

    private static Recognition recognizeModes(SherpaModels models, Model model, File audio, Pack pack,
                                              EnumSet<RecordingMode> modes, IntConsumer progress) throws Exception {
        if (modes.size() == 1) return recognizeAdaptive(models, model, audio, pack, modes.iterator().next(), progress);
        Recognition best = null;
        for (RecordingMode mode : new RecordingMode[]{RecordingMode.NOISY, RecordingMode.DISTANT, RecordingMode.NORMAL}) {
            if (!modes.contains(mode)) continue;
            try {
                Recognition candidate = recognize(models, model, audio, pack, primaryTrial(mode), progress);
                if (best == null || prefer(candidate, best)) best = candidate;
            } catch (IOException | RuntimeException | LinkageError error) {
                if (mode != RecordingMode.NOISY) throw error;
                android.util.Log.w("OfflineSpeech", "Denoising unavailable", error);
            }
        }
        return retryFragmented(models, model, audio, pack, progress, best);
    }

    private static SherpaAudio.Trial primaryTrial(RecordingMode mode) {
        return switch (mode) {
            case NORMAL -> SherpaAudio.Trial.RAW;
            case DISTANT -> SherpaAudio.Trial.GAIN;
            case NOISY -> SherpaAudio.Trial.DENOISE_GAIN;
        };
    }

    private static Recognition recognizeAdaptive(SherpaModels models, Model model, File audio, Pack pack,
                                                 RecordingMode mode, IntConsumer progress) throws Exception {
        SherpaAudio.Trial primary = primaryTrial(mode);
        Recognition result;
        try {
            result = recognize(models, model, audio, pack, primary, progress);
        } catch (IOException | RuntimeException | LinkageError failure) {
            if (!primary.usesDenoiser()) throw failure;
            primary = SherpaAudio.Trial.GAIN;
            result = recognize(models, model, audio, pack, primary, progress);
        }
        if (result.needsReview() || result.confidence() < 0.78
                || (result.activeSeconds > 0.8 && result.wordSeconds < result.activeSeconds * 0.65)) {
            SherpaAudio.Trial alternative = primary == SherpaAudio.Trial.RAW ? SherpaAudio.Trial.GAIN : SherpaAudio.Trial.RAW;
            Recognition retry = recognize(models, model, audio, pack, alternative, progress);
            if (prefer(retry, result)) result = retry;
        }
        if (result.needsReview() && !primary.usesDenoiser()) {
            try {
                Recognition retry = recognize(models, model, audio, pack, SherpaAudio.Trial.DENOISE_GAIN, progress);
                if (prefer(retry, result)) result = retry;
            } catch (IOException | RuntimeException | LinkageError unavailable) {
                android.util.Log.w("OfflineSpeech", "Denoising retry unavailable", unavailable);
            }
        }
        return retryFragmented(models, model, audio, pack, progress, result);
    }

    private static Recognition retryFragmented(SherpaModels models, Model model, File audio, Pack pack,
                                               IntConsumer progress, Recognition current) throws Exception {
        if (!current.needsReview()) return current;
        try {
            Recognition retry = recognize(models, model, audio, pack, SherpaAudio.Trial.FULL, progress);
            if (prefer(retry, current)) return retry;
        } catch (IOException | RuntimeException | LinkageError unavailable) {
            android.util.Log.w("OfflineSpeech", "Voice detection retry unavailable", unavailable);
        }
        return current;
    }

    private static boolean prefer(Recognition candidate, Recognition previous) {
        if (candidate.text().isEmpty()) return false;
        if (candidate.needsReview() != previous.needsReview()) return !candidate.needsReview();
        return candidate.score > previous.score * 1.15 && candidate.confidence() >= previous.confidence() - 0.08;
    }

    private static Recognition chooseLanguage(Recognition chinese, Recognition english) {
        if (chinese.text().isEmpty()) return english;
        if (english.text().isEmpty()) return chinese;
        boolean chineseUsable = !chinese.needsReview();
        boolean englishUsable = !english.needsReview();
        if (chineseUsable != englishUsable) return englishUsable ? english : chinese;
        return english.score > chinese.score * 1.12 ? english : chinese;
    }

    static boolean needsReview(String text, double activeSeconds, double recognizedSeconds, double confidence) {
        int characters = RecordingTranscript.contentLength(text);
        if (characters == 0 || activeSeconds < 0.08 || confidence < 0.55) return true;
        if (digitSequenceHint(text) && DIGIT_FILLER.matcher(text).find()) return true;
        if (characters <= 2 && activeSeconds >= 1.15 && recognizedSeconds < activeSeconds * 0.78) return true;
        return activeSeconds >= 1.4 && recognizedSeconds < activeSeconds * 0.32;
    }

    private static Recognition recognize(SherpaModels models, Model model, File audio, Pack pack,
                                         SherpaAudio.Trial trial, IntConsumer progress) throws Exception {
        Recognition result = new Recognition();
        try (Recognizer recognizer = new Recognizer(model, RATE);
             SherpaAudio.TrialProcessor processor = new SherpaAudio.TrialProcessor(models, trial)) {
            recognizer.setWords(true);
            byte[] block = new byte[6400];
            MediaNoteInputs.eachAudioPart(audio, (number, pcm, size, sampleRate, channels) -> {
                progress.accept(number);
                byte[] mono = monoPcm(pcm, size, sampleRate, channels);
                SpeechAudio speech = SpeechAudio.prepare(mono.clone());
                result.decoded = true;
                result.audioSeconds += speech.samples.length / (2.0 * RATE);
                result.activeSeconds += speech.activeSeconds;
                byte[] samples = processor.prepare(mono);
                for (int offset = 0; offset < samples.length; offset += block.length) {
                    WorkCancellation.checkpoint();
                    int count = Math.min(block.length, samples.length - offset);
                    System.arraycopy(samples, offset, block, 0, count);
                    if (recognizer.acceptWaveForm(block, count)) {
                        result.append(recognizer.getResult(), pack);
                    }
                }
            });
            if (result.audioSeconds <= 12 && recognizer.acceptWaveForm(new byte[12800], 12800)) {
                result.append(recognizer.getResult(), pack);
            }
            result.append(recognizer.getFinalResult(), pack);
        }
        return result;
    }

    private static boolean digitSequenceHint(String transcript) {
        String compact = transcript.replaceAll("\\s+", "");
        return compact.length() <= 25 && formatDigits(compact).length() >= 3
            && compact.matches("[零〇一幺二两三四五六七八九0-9]*[嗯呃额呢啊]?[零〇一幺二两三四五六七八九0-9]*");
    }

    static String chooseDigitTranscript(String transcript, String numeric) {
        if (!digitSequenceHint(transcript) || !numeric.matches("[0-9]+")) return transcript;
        java.util.regex.Matcher filler = DIGIT_FILLER.matcher(transcript);
        if (!filler.find()) return numeric.equals(formatDigits(transcript)) ? numeric : transcript;
        String before = formatDigits(transcript.substring(0, filler.start()));
        String after = formatDigits(transcript.substring(filler.end()));
        if (numeric.length() == before.length() + after.length() + 1
                && numeric.startsWith(before) && numeric.endsWith(after)) {
            return numeric;
        }
        return transcript;
    }

    private static final class Recognition {
        final List<String> sentences = new ArrayList<>();
        final JSONArray timeline = new JSONArray();
        double score;
        double audioSeconds;
        double activeSeconds;
        double wordSeconds;
        double weightedConfidence;
        double weakWordSeconds;
        boolean decoded;

        double confidence() {
            return wordSeconds == 0 ? 0 : weightedConfidence / wordSeconds;
        }

        String text() {
            return String.join("\n", sentences);
        }

        boolean needsReview() {
            return fragmentedOrUncertain(text(), activeSeconds, wordSeconds, confidence())
                || (wordSeconds >= 1.2 && weakWordSeconds > wordSeconds * 0.4);
        }

        void append(String result, Pack pack) throws Exception {
            JSONObject response = new JSONObject(result);
            String text = response.optString("text").trim();
            if (text.isEmpty()) return;
            JSONArray words = response.optJSONArray("result");
            if (words != null) {
                for (int i = 0; i < words.length(); i++) {
                    JSONObject word = words.getJSONObject(i);
                    double duration = Math.max(0, word.getDouble("end") - word.getDouble("start"));
                    double confidence = word.getDouble("conf");
                    timeline.put(word);
                    score += duration * confidence * confidence * confidence;
                    wordSeconds += duration;
                    weightedConfidence += duration * confidence;
                    if (confidence < 0.58) weakWordSeconds += duration;
                }
            }
            if (pack == Pack.ENGLISH) {
                sentences.add(englishDigits(text));
                return;
            }
            String clean = text.replaceAll("(?<=[㐀-鿿]) +(?=[㐀-鿿])", "");
            sentences.add(clean.matches("[零〇一幺二两三四五六七八九0-9]{2,}") ? formatDigits(clean) : clean);
        }
    }

    private static boolean fragmentedOrUncertain(String text, double activity, double words, double confidence) {
        return RecordingTranscript.fragmented(text) || needsReview(text, activity, words, confidence);
    }

    static String englishDigits(String text) {
        String[] words = text.split("\\s+");
        if (words.length < 3) return text;
        List<String> digits = java.util.Arrays.asList("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine");
        StringBuilder result = new StringBuilder();
        for (String word : words) {
            int digit = digits.indexOf(word);
            if (digit < 0) return text;
            result.append(digit);
        }
        return result.toString();
    }

    static String formatDigits(String text) {
        StringBuilder digits = new StringBuilder();
        for (String word : text.replace("[unk]", " ? ").trim().split("\\s+")) {
            for (int index = 0; index < word.length(); index++) {
                char digit = word.charAt(index);
                if (digit == '〇') digit = '零';
                if (digit == '幺') digit = '一';
                if (digit == '两') digit = '二';
                int value = MANDARIN_DIGITS.indexOf(digit);
                if (value >= 0) digits.append((char) ('0' + value));
                else if (digit >= '0' && digit <= '9') digits.append(digit);
                else if (digit == '?') digits.append('？');
            }
        }
        return digits.toString();
    }

    static boolean isModelReady(Context context, Pack pack) {
        return new File(modelDirectory(context, pack), ".ready").isFile();
    }

    static boolean isBundled(Context context, Pack pack) {
        if (pack != Pack.CHINESE) return false;
        try (InputStream ignored = context.getAssets().open(pack.model + ".zip")) {
            return true;
        } catch (IOException missing) {
            return false;
        }
    }

    static File modelDirectory(Context context, Pack pack) {
        return new File(context.getDir("speech", Context.MODE_PRIVATE), pack.model);
    }

    static synchronized File installModel(Context context, Pack pack, InputStream input, Consumer<String> progress,
                                          String action) throws IOException {
        File storage = context.getDir("speech", Context.MODE_PRIVATE);
        File model = new File(storage, pack.model);
        File complete = new File(model, ".ready");
        if (complete.isFile()) return model;
        File archive = new File(storage, pack.model + ".part");
        try {
            receiveModel(pack, input, archive, progress, action);
            progress.accept("正在安装离线语音模型");
            extractModel(archive, storage, model);
            if (!new File(model, "am/final.mdl").isFile() || !complete.createNewFile()) {
                throw new IOException("离线语音模型文件不完整");
            }
            return model;
        } finally {
            archive.delete();
        }
    }

    private static void receiveModel(Pack pack, InputStream input, File archive, Consumer<String> progress,
                                     String action) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IOException("无法校验语音模型", error);
        }
        int total = 0;
        int lastProgress = 0;
        try (FileOutputStream output = new FileOutputStream(archive)) {
            byte[] buffer = new byte[32768];
            for (int count; (count = input.read(buffer)) != -1;) {
                total += count;
                if (total > pack.bytes) throw new IOException("请选择完整的语音包 ZIP 文件");
                digest.update(buffer, 0, count);
                output.write(buffer, 0, count);
                int percent = (int) (total * 100L / pack.bytes);
                if (percent >= lastProgress + 5 || percent == 100) {
                    progress.accept(action + "离线语音模型 · " + percent + "%");
                    lastProgress = percent;
                }
            }
        }
        String hash = String.format(Locale.ROOT, "%064x", new BigInteger(1, digest.digest()));
        if (total != pack.bytes || !pack.hash.equals(hash)) {
            throw new IOException("模型校验失败，请选择 " + pack.model + ".zip");
        }
    }

    private static void extractModel(File archive, File storage, File model) throws IOException {
        String destination = model.getCanonicalPath() + File.separator;
        try (ZipInputStream zip = new ZipInputStream(new FileInputStream(archive))) {
            byte[] buffer = new byte[16384];
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null;) {
                File file = new File(storage, entry.getName());
                if (!file.getCanonicalPath().startsWith(destination)) continue;
                File directory = entry.isDirectory() ? file : file.getParentFile();
                if (!directory.mkdirs() && !directory.isDirectory()) throw new IOException("无法初始化离线语音模型");
                if (entry.isDirectory()) continue;
                try (FileOutputStream output = new FileOutputStream(file)) {
                    for (int count; (count = zip.read(buffer)) != -1;) output.write(buffer, 0, count);
                }
            }
        }
    }

    static byte[] monoPcm(byte[] pcm, int size, int sourceRate, int channels) {
        if (sourceRate == RATE && channels == 1) return java.util.Arrays.copyOf(pcm, size);
        int frames = size / (channels * 2);
        int samples = Math.max(1, (int) Math.round((double) frames * RATE / sourceRate));
        ByteBuffer input = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer output = ByteBuffer.allocate(samples * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int index = 0; index < samples; index++) {
            double frame = (double) index * sourceRate / RATE;
            int left = Math.min(frames - 1, (int) frame);
            int right = Math.min(frames - 1, left + 1);
            double weight = frame - left;
            int sum = 0;
            for (int channel = 0; channel < channels; channel++) {
                short first = input.getShort((left * channels + channel) * 2);
                short second = input.getShort((right * channels + channel) * 2);
                sum += (int) Math.round(first + weight * (second - first));
            }
            output.putShort((short) (sum / channels));
        }
        return output.array();
    }
}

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
    private static final String DIGIT_GRAMMAR =
        "[\"零\",\"〇\",\"一\",\"幺\",\"二\",\"两\",\"三\",\"四\",\"五\",\"六\",\"七\",\"八\",\"九\",\"[unk]\"]";
    private static final String MANDARIN_DIGITS = "零一二三四五六七八九";
    private static final java.util.regex.Pattern DIGIT_FILLER = java.util.regex.Pattern.compile("[嗯呃额呢啊]");

    static final class Transcript {
        final String text;
        final boolean needsReview;

        Transcript(String text, boolean needsReview) {
            this.text = text;
            this.needsReview = needsReview;
        }
    }

    static Transcript transcribe(Context context, File audio, Consumer<String> downloadProgress,
                             IntConsumer progress) throws Exception {
        Recognition chinese = new Recognition();
        Recognition english = new Recognition();
        IOException unavailable = null;
        for (Pack pack : Pack.values()) {
            if (!SpeechModelDownload.canInstall(context, pack)) continue;
            File path;
            try {
                path = isModelReady(context, pack) ? modelDirectory(context, pack)
                    : SpeechModelDownload.installDownloaded(context, pack, downloadProgress);
            } catch (IOException error) {
                unavailable = error;
                continue;
            }
            try (Model model = new Model(path.getPath())) {
                Recognition result = recognize(model, audio, pack, false, progress);
                if (pack == Pack.ENGLISH) {
                    english = result;
                } else {
                    chinese = result;
                    if (digitSequenceHint(result.text())) {
                        Recognition numeric = recognize(model, audio, pack, true, progress);
                        if (numeric.minimumConfidence >= 0.80 && numeric.wordSeconds > 0) {
                            result.corrected = chooseDigitTranscript(result.text(), numeric.text());
                        }
                    }
                }
            } catch (LinkageError error) {
                android.util.Log.e("OfflineSpeech", "Could not load the native speech recognizer", error);
                throw new IOException("这台设备无法载入离线转写组件");
            }
        }
        Recognition chosen = chooseLanguage(chinese, english);
        String transcript = chosen.text();
        if (!chinese.decoded && !english.decoded && unavailable != null) throw unavailable;
        return new Transcript(transcript, needsReview(transcript, chosen.activeSeconds, chosen.wordSeconds, chosen.confidence()));
    }

    private static Recognition chooseLanguage(Recognition chinese, Recognition english) {
        if (chinese.text().isEmpty()) return english;
        if (english.text().isEmpty()) return chinese;
        boolean chineseUsable = !needsReview(chinese.text(), chinese.activeSeconds, chinese.wordSeconds, chinese.confidence());
        boolean englishUsable = !needsReview(english.text(), english.activeSeconds, english.wordSeconds, english.confidence());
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

    private static Recognition recognize(Model model, File audio, Pack pack, boolean digits, IntConsumer progress) throws Exception {
        Recognition result = new Recognition();
        try (Recognizer recognizer = digits ? new Recognizer(model, RATE, DIGIT_GRAMMAR) : new Recognizer(model, RATE)) {
            recognizer.setWords(true);
            byte[] block = new byte[6400];
            MediaNoteInputs.eachAudioPart(audio, (number, pcm, size, sampleRate, channels) -> {
                progress.accept(number);
                SpeechAudio speech = SpeechAudio.prepare(monoPcm(pcm, size, sampleRate, channels));
                result.decoded = true;
                result.audioSeconds += speech.samples.length / (2.0 * RATE);
                result.activeSeconds += speech.activeSeconds;
                byte[] samples = speech.samples;
                for (int offset = 0; offset < samples.length; offset += block.length) {
                    int count = Math.min(block.length, samples.length - offset);
                    System.arraycopy(samples, offset, block, 0, count);
                    if (recognizer.acceptWaveForm(block, count)) {
                        result.append(recognizer.getResult(), pack, digits);
                    }
                }
            });
            if (result.audioSeconds <= 12 && recognizer.acceptWaveForm(new byte[12800], 12800)) {
                result.append(recognizer.getResult(), pack, digits);
            }
            result.append(recognizer.getFinalResult(), pack, digits);
        }
        if (digits) result.corrected = String.join("", result.sentences);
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
        double score;
        double audioSeconds;
        double activeSeconds;
        double wordSeconds;
        double weightedConfidence;
        double minimumConfidence = 1;
        boolean decoded;
        String corrected;

        double confidence() {
            return wordSeconds == 0 ? 0 : weightedConfidence / wordSeconds;
        }

        String text() {
            return corrected == null ? String.join("\n", sentences) : corrected;
        }

        void append(String result, Pack pack, boolean digits) throws Exception {
            JSONObject response = new JSONObject(result);
            String text = response.optString("text").trim();
            if (text.isEmpty()) return;
            JSONArray words = response.optJSONArray("result");
            if (words != null) {
                for (int i = 0; i < words.length(); i++) {
                    JSONObject word = words.getJSONObject(i);
                    double duration = Math.max(0, word.getDouble("end") - word.getDouble("start"));
                    double confidence = word.getDouble("conf");
                    minimumConfidence = Math.min(minimumConfidence, confidence);
                    score += duration * confidence * confidence * confidence;
                    wordSeconds += duration;
                    weightedConfidence += duration * confidence;
                }
            }
            if (digits) {
                sentences.add(formatDigits(text));
                return;
            }
            if (pack == Pack.ENGLISH) {
                sentences.add(englishDigits(text));
                return;
            }
            String clean = text.replaceAll("(?<=[㐀-鿿]) +(?=[㐀-鿿])", "");
            sentences.add(clean.matches("[零〇一幺二两三四五六七八九0-9]{2,}") ? formatDigits(clean) : clean);
        }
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

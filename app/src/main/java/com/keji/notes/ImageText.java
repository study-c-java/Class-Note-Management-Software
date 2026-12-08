package com.keji.notes;

import android.os.Build;
import java.text.Normalizer;
import java.util.List;
import java.util.regex.Pattern;

final class ImageText {
    record Line(String text, int left, int top, int right, int bottom, int block) {
        int height() { return Math.max(1, bottom - top); }
        int width() { return right - left; }
    }

    private static final Pattern STATUS = Pattern.compile("(?i)(?:PCL|\\d{1,3}\\h*[%％]\\h*[<＜>＞]?)");
    private static final Pattern LIST = Pattern.compile("^(?:[•■▪◼●◆]|[-*+]\\s|[（(]?[0-9一二三四五六七八九十]+[.)）、])");
    private static final Pattern HAN_SPACE = Pattern.compile("(?<=\\p{IsHan})\\h+(?=\\p{IsHan})");

    private ImageText() {}

    static String formatLocal(List<Line> lines, int width, int height) {
        int end = DocumentText.imageUiFooterStart(lines.stream().map(Line::text).collect(java.util.stream.Collectors.toList()));
        boolean hasUiFooter = end < lines.size();
        if (hasUiFooter) lines = lines.subList(0, end);
        Line clock = null;
        Line date = null;
        for (Line line : lines) {
            if (!footer(line, width, height)) continue;
            if (DocumentText.STATUS_CLOCK.matcher(line.text().trim()).matches()) clock = line;
            if (DocumentText.STATUS_DATE.matcher(line.text().trim()).matches()) date = line;
        }
        int statusTop = height;
        if (clock != null && date != null
                && Math.abs(clock.top() - date.top()) <= 4L * Math.max(clock.height(), date.height())) {
            int start = Math.min(clock.top(), date.top()) - 4 * Math.max(clock.height(), date.height());
            for (Line line : lines) {
                if (line.top() >= start && footer(line, width, height) && STATUS.matcher(line.text().trim()).matches()) {
                    statusTop = start;
                    break;
                }
            }
        }

        StringBuilder result = new StringBuilder();
        Line previous = null;
        String previousText = "";
        for (Line line : lines) {
            if (DocumentText.isImageLanguageStatus(line.text())) continue;
            if ((hasUiFooter || statusTop < height) && DocumentText.isRecognizedOverlay(line.text())) continue;
            String value = line.text().trim().replaceFirst("^[■▪◼●◆]\\h*", "• ")
                .replaceFirst("^[|｜](?=\\h*\\p{IsHan}[^|｜]*$)\\h*", "• ");
            if (value.isEmpty()) continue;
            if (line.top() >= statusTop && footer(line, width, height)
                    && (line == clock || line == date || STATUS.matcher(value).matches())) continue;
            value = HAN_SPACE.matcher(value).replaceAll("");
            if (previous != null) {
                if (continues(previous, previousText, line, value)) {
                    int last = previousText.codePointBefore(previousText.length());
                    int first = value.codePointAt(0);
                    if (Character.UnicodeScript.of(last) != Character.UnicodeScript.HAN
                            && Character.UnicodeScript.of(first) != Character.UnicodeScript.HAN
                            && Character.isLetterOrDigit(last) && Character.isLetterOrDigit(first)) result.append(' ');
                } else {
                    result.append(previous.block() == line.block() ? "\n" : "\n\n");
                }
            }
            result.append(value);
            previous = line;
            previousText = value;
        }
        return correctOcrPhrases(result.toString());
    }

    static String correctOcrPhrases(String text) {
        return text.replaceAll("[数敷救教鼓]据楼型", "数据模型")
            .replaceAll("[敷救教鼓]据(?=模型|对象|[，,。])|效据(?=模型|对象)", "数据")
            .replace("色含含", "包含").replace("相互美联", "相互关联")
            .replace("实现方法无美", "实现方法无关").replace("按服用户", "按照用户");
    }

    private static boolean footer(Line line, int width, int height) {
        return line.bottom() >= 0.87 * height && line.width() <= 0.38 * width;
    }

    private static boolean continues(Line previous, String previousText, Line line, String text) {
        int size = Math.max(previous.height(), line.height());
        int gap = line.top() - previous.bottom();
        if (gap < -size / 3 || gap > size * (previous.block() == line.block() ? 0.9 : 0.5)
                || Math.abs(previous.left() - line.left()) > size || previous.width() < 5 * size
                || previous.width() + size < line.width() || LIST.matcher(text).find()
                || previousText.matches(".*[。！？!?：:；;]$")
                || previousText.contains("|") || text.contains("|")) return false;
        return !DocumentText.STATUS_CLOCK.matcher(text).matches() && !DocumentText.STATUS_DATE.matcher(text).matches()
            && !STATUS.matcher(text).matches();
    }

    static String normalize(String text) {
        String clean = Normalizer.normalize(text, Normalizer.Form.NFC)
            .replace("\r\n", "\n").replace('\r', '\n')
            .replace("\uFEFF", "").replace("\u200B", "").replace("\u0000", "")
            .replaceAll("[\uFFFD\uFFFC\\p{Co}]+", "[字迹不清]")
            .replaceAll("[\\p{Cc}&&[^\\n\\t]]+", "[字迹不清]");
        if (Build.VERSION.SDK_INT >= 29) clean = Simplified.convert(clean);
        return DocumentText.withoutStatusText(clean).trim();
    }

    @android.annotation.TargetApi(29)
    private static final class Simplified {
        private static final android.icu.text.Transliterator HAN =
            android.icu.text.Transliterator.getInstance("Traditional-Simplified");

        static synchronized String convert(String text) {
            return HAN.transliterate(text);
        }
    }
}

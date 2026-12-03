package com.keji.notes;

import android.os.Build;
import java.text.Normalizer;

final class ImageText {
    private ImageText() {}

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

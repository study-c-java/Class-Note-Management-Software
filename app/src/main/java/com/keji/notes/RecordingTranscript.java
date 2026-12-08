package com.keji.notes;

import org.json.JSONObject;

final class RecordingTranscript {
    static final int LOCAL = 1;
    static final int REVIEWED = 2;
    static final int CLOUD = 3;
    private static final String LEGACY_SUFFIX = " · 转写原文";
    private static final String REVIEW_HEADING = "AI 校订稿\n";
    private static final String ORIGINAL_HEADING = "\n\n本机转写原文\n";

    static String paragraph(String text) {
        StringBuilder result = new StringBuilder();
        for (String line : text.split("\\R")) {
            String part = line.trim();
            if (part.isEmpty()) continue;
            if (result.length() > 0) {
                int last = result.codePointBefore(result.length());
                int first = part.codePointAt(0);
                boolean eastAsian = eastAsian(last) || eastAsian(first);
                if (!punctuation(first)) {
                    if (eastAsian && !punctuation(last)) result.append('，');
                    else if (!eastAsian) result.append(' ');
                }
            }
            result.append(part);
        }
        return result.toString();
    }

    private static boolean eastAsian(int codePoint) {
        return switch (Character.UnicodeScript.of(codePoint)) {
            case HAN, HIRAGANA, KATAKANA, HANGUL -> true;
            default -> false;
        };
    }

    private static boolean punctuation(int c) {
        return "，。！？；：、,.!?;:)]】）》”’".indexOf(c) >= 0;
    }

    static void reflowGenerated(JSONObject source, JSONObject document) {
        String body = document.optString("content");
        String baseline = document.optString("transcript_generated", source.optString("transcript"));
        if (!body.equals(baseline)) return;
        String paragraph = paragraph(body);
        if (body.equals(paragraph)) return;
        if (!document.has("transcript_raw")) DataStore.put(document, "transcript_raw", body);
        DataStore.put(document, "content", paragraph);
        DataStore.put(document, "transcript_generated", paragraph);
        DataStore.put(source, "transcript", paragraph);
    }

    static void migrateDocument(JSONObject document) {
        String title = document.optString("title");
        if (!"文档".equals(document.optString("type")) || !title.endsWith(LEGACY_SUFFIX)) return;
        String body = document.optString("content");
        int original = body.lastIndexOf(ORIGINAL_HEADING);
        if (body.startsWith(REVIEW_HEADING) && original > REVIEW_HEADING.length()
                && original + ORIGINAL_HEADING.length() < body.length()) {
            String reviewed = body.substring(REVIEW_HEADING.length(), original).trim();
            DataStore.put(document, "content", reviewed);
            DataStore.put(document, "transcript_generated", reviewed);
            DataStore.put(document, "transcript_quality", String.valueOf(REVIEWED));
        }
        DataStore.put(document, "title", title.substring(0, title.length() - LEGACY_SUFFIX.length()) + " · 转写");
    }

    static JSONObject save(DataStore store, JSONObject source, String candidate, int quality) {
        String raw = candidate;
        candidate = paragraph(candidate);
        JSONObject document = store.material(source.optString("transcript_doc"));
        String body = document == null ? "" : document.optString("content");
        String baseline = document == null ? "" : document.optString("transcript_generated", source.optString("transcript"));
        String previousRaw = document == null ? "" : document.optString("transcript_raw", body);
        if (!paragraph(previousRaw).equals(body)) previousRaw = body;
        int previousQuality = document == null ? 0 : document.optInt("transcript_quality", LOCAL);
        boolean recoveredDigits = previousQuality < CLOUD && !body.equals(candidate) && candidate.matches("[0-9]+")
            && candidate.equals(OfflineSpeech.chooseDigitTranscript(previousRaw, candidate));
        int previousLength = contentLength(body);
        int candidateLength = contentLength(candidate);
        // Copyediting a tiny fragment gives no evidence that the missing speech was heard.
        boolean recoveredShortFragment = quality == LOCAL && previousQuality == REVIEWED
            && previousLength <= 2 && candidateLength >= 4;
        if (document != null && (!body.equals(baseline)
                || (quality < previousQuality && !recoveredDigits && !recoveredShortFragment)
                || (uncertainty(candidate) > uncertainty(body))
                || (candidateLength * 4L < previousLength * 3L))) {
            return document;
        }
        if (document == null) {
            document = store.add(source.optString("course"), "文档", source.optString("title") + " · 转写", candidate, "");
        } else {
            DataStore.put(document, "content", candidate);
        }
        DataStore.put(document, "transcript_generated", candidate);
        DataStore.put(document, "transcript_raw", raw);
        DataStore.put(document, "transcript_quality", String.valueOf(quality));
        DataStore.put(source, "transcript_doc", document.optString("id"));
        DataStore.put(source, "transcript", candidate);
        store.save();
        return document;
    }

    static int contentLength(String text) {
        return text.replace("[听不清]", "").replaceAll("[^\\p{L}\\p{N}]", "").length();
    }

    static boolean fragmented(String text) {
        int lines = 0, tinyLines = 0, shortLines = 0, characters = 0;
        for (String line : text.split("\\R")) {
            int length = contentLength(line);
            if (length == 0) continue;
            lines++;
            characters += length;
            if (length <= 3) tinyLines++;
            if (length <= 6) shortLines++;
        }
        if (lines >= 3 && tinyLines * 4 >= lines * 3) return true;
        return lines >= 8 && shortLines * 2 >= lines && characters <= lines * 9;
    }

    static int uncertainty(String text) {
        java.util.regex.Matcher markers = java.util.regex.Pattern.compile("\\[听不清\\]|(?<=[0-9])？(?=[0-9])").matcher(text);
        int count = 0;
        while (markers.find()) count++;
        return count;
    }
}

package com.keji.notes;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;

/** Snapshots a bounded set of excerpts so citations always resolve to the text sent. */
final class NoteReference {
    private static final int PASSAGE_LENGTH = 600;
    private static final Pattern WORD = Pattern.compile("[a-z0-9]{2,}|[\\p{IsHan}]+");
    private static final Pattern CITATION = Pattern.compile("\\[(\\d{1,2})\\]");
    private final String title;
    private final List<String> excerpts = new ArrayList<>();

    NoteReference(String title, String content, String question) {
        this.title = title;
        List<String> passages = new ArrayList<>();
        for (String paragraph : content.split("\\R+")) {
            String text = paragraph.trim();
            for (int start = 0; start < text.length();) {
                int end = Math.min(text.length(), start + PASSAGE_LENGTH);
                if (end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) end--;
                passages.add(text.substring(start, end));
                start = end;
            }
        }
        Set<String> terms = terms(question);
        List<Integer> ranks = new ArrayList<>();
        int[] scores = new int[passages.size()];
        for (int i = 0; i < passages.size(); i++) {
            ranks.add(i);
            Set<String> overlap = terms(passages.get(i));
            overlap.retainAll(terms);
            scores[i] = overlap.size();
        }
        ranks.sort((first, second) -> Integer.compare(scores[second], scores[first]));
        List<Integer> chosen = ranks.subList(0, Math.min(8, ranks.size()));
        chosen.sort(Integer::compare);
        for (int index : chosen) excerpts.add(passages.get(index));
    }

    String prompt(String question) {
        JSONArray passages = new JSONArray();
        for (int i = 0; i < excerpts.size(); i++) passages.put(DataStore.object("编号", "[" + (i + 1) + "]", "原文", excerpts.get(i)));
        org.json.JSONObject prompt = DataStore.object("问题", question);
        try { prompt.put("参考段落", passages); } catch (org.json.JSONException error) { throw new IllegalStateException(error); }
        return prompt.toString();
    }

    String withSources(String answer) {
        Set<Integer> cited = new LinkedHashSet<>();
        Matcher matcher = CITATION.matcher(answer);
        while (matcher.find()) {
            int index = Integer.parseInt(matcher.group(1));
            if (index >= 1 && index <= excerpts.size()) cited.add(index);
        }
        if (cited.isEmpty()) return answer + "\n\n未标注可核对的笔记段落。";
        StringBuilder result = new StringBuilder(answer).append("\n\n笔记原文 · ").append(title);
        for (int index : cited) result.append("\n\n[").append(index).append("] ").append(excerpts.get(index - 1));
        return result.toString();
    }

    private static Set<String> terms(String text) {
        Set<String> terms = new HashSet<>();
        Matcher matcher = WORD.matcher(text.toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            String word = matcher.group();
            if (Character.UnicodeScript.of(word.codePointAt(0)) == Character.UnicodeScript.HAN) {
                for (int i = 0; i < word.length() - 1; i++) terms.add(word.substring(i, i + 2));
            } else terms.add(word);
        }
        return terms;
    }
}

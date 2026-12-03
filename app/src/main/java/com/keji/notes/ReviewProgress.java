package com.keji.notes;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Local self-assessment history, independent of the current generated checklist. */
final class ReviewProgress {
    static final String KEY = "reviewQuestionProgress";
    private final SharedPreferences preferences;
    private final List<Entry> entries = new ArrayList<>();

    static final class Entry {
        final String question;
        final String source;
        final boolean correct;

        Entry(String question, String source, boolean correct) {
            this.question = question;
            this.source = source;
            this.correct = correct;
        }
    }

    ReviewProgress(SharedPreferences preferences) {
        this.preferences = preferences;
        try {
            JSONArray saved = new JSONArray(preferences.getString(KEY, "[]"));
            for (int index = 0; index < saved.length(); index++) {
                JSONObject item = saved.optJSONObject(index);
                if (item != null) entries.add(new Entry(item.optString("question"), item.optString("source"), item.optBoolean("correct")));
            }
        } catch (JSONException ignored) {
            // An unreadable history does not prevent reviewing the current checklist.
        }
    }

    Entry find(String question, String source) {
        String key = normalized(question);
        for (Entry entry : entries) {
            if (normalized(entry.question).equals(key) && entry.source.equals(source)) return entry;
        }
        return null;
    }

    void record(String question, String source, boolean correct) {
        entries.remove(find(question, source));
        entries.add(new Entry(question, source, correct));
        JSONArray saved = new JSONArray();
        for (Entry entry : entries) {
            JSONObject item = DataStore.object("question", entry.question, "source", entry.source);
            try { item.put("correct", entry.correct); } catch (JSONException error) { throw new IllegalStateException(error); }
            saved.put(item);
        }
        preferences.edit().putString(KEY, saved.toString()).apply();
    }

    List<Entry> pending() {
        List<Entry> result = new ArrayList<>();
        for (Entry entry : entries) if (!entry.correct) result.add(entry);
        return result;
    }

    int mastered() { return entries.size() - pending().size(); }

    private static String normalized(String question) {
        return question.replaceFirst("^\\s*\\d+[.、]\\s*", "").replaceAll("\\s+", " ").trim();
    }
}

package com.keji.notes;

import android.content.SharedPreferences;
import java.util.Iterator;
import org.json.JSONException;
import org.json.JSONObject;

final class ReviewChecklists {
    static final String KEY = "reviewChecklists";
    static final String ACTIVE = "reviewActiveSubject";
    static final String UNCLASSIFIED = "";
    private final SharedPreferences preferences;

    ReviewChecklists(SharedPreferences preferences) {
        this.preferences = preferences;
        if (preferences.contains("reviewSource") || preferences.contains("reviewGenerated")
                || preferences.contains("reviewChecks")) {
            JSONObject groups = read();
            if (!groups.has(UNCLASSIFIED)) {
                put(groups, UNCLASSIFIED, DataStore.object(
                    "source", preferences.getString("reviewSource", ""),
                    "result", preferences.getString("reviewGenerated", ""),
                    "checks", preferences.getString("reviewChecks", "")));
            }
            preferences.edit().putString(KEY, groups.toString()).remove("reviewSource")
                .remove("reviewGenerated").remove("reviewChecks").apply();
        }
    }

    JSONObject get(String subject) {
        JSONObject checklist = read().optJSONObject(subject);
        return checklist == null ? new JSONObject() : checklist;
    }

    Iterator<String> subjects() {
        return read().keys();
    }

    void save(String subject, JSONObject checklist) {
        JSONObject groups = read();
        put(groups, subject, checklist);
        preferences.edit().putString(KEY, groups.toString()).apply();
    }

    private JSONObject read() {
        try {
            return new JSONObject(preferences.getString(KEY, "{}"));
        } catch (JSONException invalid) {
            return new JSONObject();
        }
    }

    static void put(JSONObject target, String key, Object value) {
        try {
            target.put(key, value);
        } catch (JSONException invalid) {
            throw new IllegalStateException(invalid);
        }
    }
}

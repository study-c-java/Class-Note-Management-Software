package com.keji.notes;

import android.content.Context;
import android.content.SharedPreferences;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Persistent local store for AI chat sessions and messages. */
final class ChatHistoryStore {
    static final String KEY_SESSIONS = "chatSessions";
    private final SharedPreferences legacy;
    private final SharedPreferences prefs;

    ChatHistoryStore(Context context) {
        this(context, "keji");
    }

    ChatHistoryStore(Context context, String namespace) {
        prefs = context.getSharedPreferences(namespace, Context.MODE_PRIVATE);
        legacy = "keji".equals(namespace)
            ? context.getSharedPreferences("keji_ai_chat_history", Context.MODE_PRIVATE) : null;
    }

    List<JSONObject> listSessions() {
        JSONArray array = readArray();
        List<JSONObject> list = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject obj = array.optJSONObject(i);
            if (obj != null) list.add(obj);
        }
        return list;
    }

    int count() {
        return readArray().length();
    }

    JSONObject getSession(String id) {
        if (id == null || id.isEmpty()) return null;
        JSONArray array = readArray();
        for (int i = 0; i < array.length(); i++) {
            JSONObject obj = array.optJSONObject(i);
            if (obj != null && id.equals(obj.optString("id"))) return obj;
        }
        return null;
    }

    JSONObject createSession(String firstQuestion) {
        String title = firstQuestion == null ? "新对话" : firstQuestion.trim().replaceAll("\\s+", " ");
        if (title.isEmpty()) title = "新对话";
        if (title.length() > 26) title = title.substring(0, 26) + "…";
        JSONObject session = new JSONObject();
        try {
            session.put("id", UUID.randomUUID().toString());
            session.put("title", title);
            session.put("updatedAt", nowText());
            session.put("messages", new JSONArray());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        saveSession(session);
        return session;
    }

    String appendMessage(String sessionId, String role, String content, String referenceTitle) {
        JSONObject session = getSession(sessionId);
        if (session == null) return "";
        try {
            JSONArray messages = session.optJSONArray("messages");
            if (messages == null) {
                messages = new JSONArray();
                session.put("messages", messages);
            }
            JSONObject msg = new JSONObject();
            msg.put("id", UUID.randomUUID().toString());
            msg.put("role", role);
            msg.put("content", content);
            msg.put("referenceTitle", referenceTitle == null ? "" : referenceTitle);
            msg.put("time", nowText());
            messages.put(msg);
            if ("user".equals(role) && "新对话".equals(session.optString("title"))) {
                String title = content.trim().replaceAll("\\s+", " ");
                if (title.length() > 26) title = title.substring(0, 26) + "…";
                if (!title.isEmpty()) session.put("title", title);
            }
            session.put("updatedAt", nowText());
            saveSession(session);
            return msg.optString("id");
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    static boolean endsWithQuestion(JSONObject session, String messageId) {
        JSONArray messages = session == null ? null : session.optJSONArray("messages");
        JSONObject last = messages == null ? null : messages.optJSONObject(messages.length() - 1);
        return last != null && !messageId.isEmpty()
            && messageId.equals(last.optString("id")) && "user".equals(last.optString("role"));
    }

    String recordQuestion(String sessionId, String content, String referenceTitle, String retryId) {
        if (retryId.isEmpty()) return appendMessage(sessionId, "user", content, referenceTitle);
        return endsWithQuestion(getSession(sessionId), retryId) ? retryId : "";
    }

    void deleteMessage(String sessionId, String messageId) {
        JSONObject session = getSession(sessionId);
        if (session == null) return;
        JSONArray messages = session.optJSONArray("messages");
        if (messages == null) return;
        JSONArray kept = new JSONArray();
        for (int i = 0; i < messages.length(); i++) {
            JSONObject msg = messages.optJSONObject(i);
            if (msg != null && !messageId.equals(msg.optString("id"))) {
                kept.put(msg);
            }
        }
        try {
            session.put("messages", kept);
            session.put("updatedAt", nowText());
            if (kept.length() == 0) {
                deleteSession(sessionId);
            } else {
                saveSession(session);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    void deleteSession(String sessionId) {
        JSONArray array = readArray();
        JSONArray kept = new JSONArray();
        for (int i = 0; i < array.length(); i++) {
            JSONObject obj = array.optJSONObject(i);
            if (obj != null && !sessionId.equals(obj.optString("id"))) {
                kept.put(obj);
            }
        }
        writeArray(kept);
    }

    void clearAll() {
        writeArray(new JSONArray());
    }

    private void saveSession(JSONObject session) {
        String id = session.optString("id");
        JSONArray old = readArray();
        JSONArray next = new JSONArray();
        next.put(session); // Move updated session to top
        for (int i = 0; i < old.length(); i++) {
            JSONObject obj = old.optJSONObject(i);
            if (obj != null && !id.equals(obj.optString("id"))) {
                next.put(obj);
            }
        }
        writeArray(next);
    }

    private JSONArray readArray() {
        try {
            return new JSONArray(savedSessions());
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    String savedSessions() {
        String saved = prefs.getString(KEY_SESSIONS, null);
        return saved != null ? saved : legacy == null ? "[]" : legacy.getString("sessions", "[]");
    }

    private void writeArray(JSONArray array) {
        prefs.edit().putString(KEY_SESSIONS, array.toString()).apply();
    }

    private static String nowText() {
        return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date());
    }
}

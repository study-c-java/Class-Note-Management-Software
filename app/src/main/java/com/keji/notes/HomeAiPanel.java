package com.keji.notes;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/** Compact AI question entry on the home tab; opens dedicated AiChatActivity for chatting and history. */
final class HomeAiPanel {
    private final MainActivity activity;
    private static final int MAX_QUESTION_LENGTH = 4000;

    private final State request;
    private EditText question;
    private TextView reference;
    private TextView clearReference;

    static final class State {
        String draft = "";
        String referenceId = "";
    }

    HomeAiPanel(MainActivity activity, Object retained, Bundle saved) {
        this.activity = activity;
        request = retained instanceof State ? (State) retained : new State();
        if (retained == null && saved != null) {
            request.draft = saved.getString("home_ai_draft", "");
            request.referenceId = saved.getString("home_ai_reference", "");
        }
    }

    void show(LinearLayout content) {
        LinearLayout form = Ui.card(activity);

        LinearLayout header = Ui.row(activity);
        header.addView(Ui.text(activity, "AI 问答", 17, Ui.INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(Ui.textAction(activity, "聊天记录", this::openHistory));
        form.addView(header);

        boolean connected = TokenDanceClient.isConnected(activity);

        question = Ui.input(activity, "输入想问的问题", "");
        question.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        question.setGravity(Gravity.TOP | Gravity.START);
        question.setMinLines(2);
        question.setMaxLines(6);
        question.setFilters(new InputFilter[]{new InputFilter.LengthFilter(MAX_QUESTION_LENGTH)});
        question.setText(request.draft);
        question.setBackground(Ui.shape(Ui.BG, Ui.dp(activity, 14)));
        Ui.pad(question, 12);
        form.addView(question);
        Ui.gap(form, 8);
        LinearLayout actions = Ui.row(activity);
        reference = Ui.textAction(activity, "参考笔记", this::selectReference);
        reference.setSingleLine();
        reference.setEllipsize(android.text.TextUtils.TruncateAt.END);
        reference.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        actions.addView(reference, new LinearLayout.LayoutParams(0, -2, 1));
        clearReference = Ui.textAction(activity, "移除", () -> {
            request.referenceId = "";
            renderReference();
        });
        clearReference.setContentDescription("移除参考笔记");
        actions.addView(clearReference);
        actions.addView(Ui.button(activity, connected ? "发送问题" : "连接 AI", true,
            connected ? this::submit : this::openSettings));
        renderReference();
        form.addView(actions);
        Ui.addCard(content, form);
    }

    private void submit() {
        if (!TokenDanceClient.isConnected(activity)) {
            openSettings();
            return;
        }
        String text = question.getText().toString().trim();
        if (text.isEmpty()) {
            question.setError("请输入你的问题");
            question.requestFocus();
            return;
        }
        JSONObject selected = activity.store.material(request.referenceId);
        if (!request.referenceId.isEmpty() && selected == null) {
            request.referenceId = "";
            renderReference();
            activity.toast("参考笔记已删除，请重新选择或直接提问");
            return;
        }
        hideKeyboard();
        question.setText("");
        request.draft = "";
        String refId = request.referenceId;

        Intent intent = new Intent(activity, AiChatActivity.class);
        intent.putExtra(AiChatActivity.EXTRA_QUESTION, text);
        intent.putExtra(AiChatActivity.EXTRA_REFERENCE_ID, refId);
        activity.startActivity(intent);
    }

    private void openHistory() {
        hideKeyboard();
        Intent intent = new Intent(activity, AiChatActivity.class);
        intent.putExtra(AiChatActivity.EXTRA_OPEN_HISTORY, true);
        activity.startActivity(intent);
    }

    private void openSettings() {
        hideKeyboard();
        activity.openSettingsSection(SettingsPage.Section.AI);
    }

    private void hideKeyboard() {
        if (question == null) return;
        InputMethodManager keyboard = activity.getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(question.getWindowToken(), 0);
        question.clearFocus();
    }

    private void selectReference() {
        List<JSONObject> notes = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (int i = activity.store.materials.length() - 1; i >= 0; i--) {
            JSONObject note = activity.store.materials.optJSONObject(i);
            if (!note.optString("type").equals("文档") || note.optString("content").trim().isEmpty()) continue;
            notes.add(note);
            labels.add(activity.store.courseName(note.optString("course")) + " · " + note.optString("title"));
        }
        if (notes.isEmpty()) { activity.toast("请先保存一份课堂文档"); return; }
        new AiDialogs(activity).setTitle("选择参考笔记")
            .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                request.referenceId = notes.get(which).optString("id");
                renderReference();
            }).setNegativeButton("取消", null).show();
    }

    private void renderReference() {
        JSONObject note = activity.store.material(request.referenceId);
        reference.setText(note == null ? "＋ 参考笔记" : "参考 · " + note.optString("title"));
        reference.setContentDescription(note == null ? "选择参考笔记" : "更换参考笔记 " + note.optString("title"));
        clearReference.setVisibility(note == null ? View.GONE : View.VISIBLE);
    }

    Object retain() {
        captureDraft();
        return request;
    }

    void save(Bundle out) {
        captureDraft();
        out.putString("home_ai_draft", request.draft);
        out.putString("home_ai_reference", request.referenceId);
    }

    void detach() {
        captureDraft();
        question = null;
        reference = null;
        clearReference = null;
    }

    private void captureDraft() {
        if (question != null) request.draft = question.getText().toString();
    }
}

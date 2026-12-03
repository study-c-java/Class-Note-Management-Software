package com.keji.notes;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;

public class ReviewPracticeActivity extends Activity {
    private ReviewProgress progress;
    private String question;
    private String source;
    private boolean reviewing;
    private EditText draft;

    static void open(Activity activity, String question, String source, boolean reviewing) {
        activity.startActivity(new Intent(activity, ReviewPracticeActivity.class)
            .putExtra("question", question).putExtra("source", source).putExtra("reviewing", reviewing));
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        DataStore store = new DataStore(this);
        Ui.scale = store.prefs.getFloat("font", 1f);
        Ui.accent = store.prefs.getInt("accent", Ui.DEFAULT_ACCENT);
        progress = new ReviewProgress(store.prefs);
        Bundle args = saved == null ? getIntent().getExtras() : saved;
        if (args == null) {
            finish();
            return;
        }
        question = args.getString("question", "");
        source = args.getString("source", "");
        reviewing = args.getBoolean("reviewing");
        render(args.getString("draft", ""));
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("question", question);
        out.putString("source", source);
        out.putBoolean("reviewing", reviewing);
        if (draft != null) out.putString("draft", draft.getText().toString());
    }

    private void render(String currentDraft) {
        LinearLayout root = Ui.detailPage(this, reviewing ? "重练错题" : "自测详情", this::finish);
        root.setFitsSystemWindows(true);
        root.setFocusableInTouchMode(true);
        setContentView(root);
        root.requestFocus();

        LinearLayout content = Ui.col(this);
        Ui.pad(content, 18);
        LinearLayout card = Ui.card(this);
        TextView title = Ui.text(this, "", 17, Ui.INK, true);
        title.setText(AiRichText.format(this, question));
        card.addView(title);
        Ui.gap(card, 12);
        draft = Ui.input(this, "写下解题思路（可选）", currentDraft);
        draft.setMinLines(4);
        draft.setGravity(Gravity.TOP);
        card.addView(draft);
        if (!source.isEmpty()) {
            Ui.gap(card, 12);
            TextView excerpt = Ui.text(this, source, 14, Ui.INK, false);
            excerpt.setVisibility(View.GONE);
            TextView toggle = Ui.button(this, "查看复习素材", false, null);
            toggle.setOnClickListener(v -> {
                boolean visible = excerpt.getVisibility() == View.VISIBLE;
                excerpt.setVisibility(visible ? View.GONE : View.VISIBLE);
                toggle.setText(visible ? "查看复习素材" : "收起复习素材");
            });
            card.addView(toggle);
            card.addView(excerpt);
        }
        Ui.addCard(content, card);
        content.addView(Ui.button(this, "答对 · 已掌握", true, () -> mark(true)));
        Ui.gap(content, 8);
        content.addView(Ui.button(this, "答错 · 待复习", false, () -> mark(false)));
        root.addView(Ui.scroll(this, content), new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void mark(boolean correct) {
        progress.record(question, source, correct);
        List<ReviewProgress.Entry> pending = progress.pending();
        if (reviewing && correct && !pending.isEmpty()) {
            ReviewProgress.Entry next = pending.get(0);
            question = next.question;
            source = next.source;
            render("");
        } else {
            finish();
        }
    }
}

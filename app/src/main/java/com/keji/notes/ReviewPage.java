package com.keji.notes;

import android.app.AlertDialog;
import android.app.Dialog;
import android.widget.*;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

final class ReviewPage {
    static void render(MainActivity a, LinearLayout body) {
        ReviewProgress progress = new ReviewProgress(a.store.prefs);
        ReviewChecklists checklists = new ReviewChecklists(a.store.prefs);
        Map<String, String> subjects = subjects(a.store, checklists);
        String selected = a.store.prefs.getString(ReviewChecklists.ACTIVE, ReviewChecklists.UNCLASSIFIED);
        String subject = subjects.containsKey(selected) ? selected : ReviewChecklists.UNCLASSIFIED;
        String subjectName = subjects.get(subject);
        showSubjectPicker(a, body, subjects, subject, subjectName);
        showProgress(a, body, progress);
        JSONObject session = checklists.get(subject);
        String savedName = a.store.courseForId(subject) == null ? session.optString("name", subjectName) : subjectName;
        String saved = session.optString("result");

        LinearLayout form = Ui.card(a);
        form.addView(Ui.text(a, "复习素材", 17, Ui.INK, true));
        Ui.gap(form, 8);
        EditText source = Ui.input(a, "输入或粘贴笔记内容……", session.optString("source"));
        source.setMinLines(3);
        source.setMaxLines(7);
        source.setGravity(48);
        source.setBackground(Ui.shape(Ui.BG, Ui.dp(a, 12)));
        form.addView(source);

        TextView pickDocument = Ui.textAction(a, subject.isEmpty() ? "选择未分类文档" : "选择本科目文档", () -> {
            ArrayList<JSONObject> docs = new ArrayList<>();
            ArrayList<String> titles = new ArrayList<>();
            for (int i = 0; i < a.store.materials.length(); i++) {
                JSONObject m = a.store.materials.optJSONObject(i);
                if (m != null && "文档".equals(m.optString("type")) && subject.equals(m.optString("course"))) {
                    docs.add(m);
                    titles.add(m.optString("title"));
                }
            }
            if (docs.isEmpty()) {
                a.toast("当前科目暂无文档，可以输入或粘贴复习内容");
                return;
            }
            new AlertDialog.Builder(a).setTitle(subjectName + " · 选择复习资料")
                .setItems(titles.toArray(new String[0]), (d, n) -> source.setText(docs.get(n).optString("content"))).show();
        });
        pickDocument.setGravity(android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.START);
        form.addView(pickDocument);

        String generation = a.store.prefs.getString(LocalBackup.GENERATION, "");
        java.util.function.BiConsumer<String, String> saveGeneration = (text, result) -> {
            if (!generation.equals(a.store.prefs.getString(LocalBackup.GENERATION, ""))) return;
            checklists.save(subject, DataStore.object("name", savedName, "source", text, "result", result));
            if (!a.isFinishing() && !a.isDestroyed() && a.page == 2
                    && subject.equals(a.store.prefs.getString(ReviewChecklists.ACTIVE, ""))) a.show(2);
        };
        LinearLayout actionRow = Ui.row(a);
        LinearLayout.LayoutParams primary = new LinearLayout.LayoutParams(0, -2, 1);
        primary.setMarginEnd(Ui.dp(a, 8));
        actionRow.addView(Ui.button(a, "AI 生成", true, () -> {
            String text = source.getText().toString().trim();
            if (text.isEmpty()) {
                source.setError("请先提供复习内容");
                return;
            }
            if (!TokenDanceClient.isConnected(a)) {
                new AiDialogs(a)
                    .setTitle("连接 TokenDance")
                    .setMessage("您尚未连接 TokenDance 词元跳动服务。是否前往「设置」添加密钥并连接？")
                    .setPositiveButton("去设置连接", (d, w) -> a.openSettingsSection(SettingsPage.Section.AI))
                    .setNeutralButton("使用本地离线规则", (d, w) -> saveGeneration.accept(text, text))
                    .setNegativeButton("取消", null)
                    .show();
                return;
            }

            WorkCancellation cancellation = new WorkCancellation();
            Dialog pd = AiDialogs.loading(a, "正在生成复习内容", TokenDanceClient.getModel(a), cancellation, () -> {});

            String sys = "你是一位资深大学教授与学习方法专家。请根据学生的课堂笔记内容，提炼出核心复习要点并生成启发式思考题。\n请严格按以下格式输出：\n【复习清单】\n回顾：知识点1\n回顾：知识点2\n...\n【自测思考】\n1. 题目...\n2. 题目...";
            TokenDanceClient.chat(a, text, sys, cancellation, new TokenDanceClient.ChatCallback() {
                @Override public void onResponse(String result) {
                    saveGeneration.accept(text, result);
                    if (a.isFinishing() || a.isDestroyed()) return;
                    pd.dismiss();
                    a.toast(subjectName + "的复习清单已生成");
                }
                @Override public void onError(String message) {
                    if (a.isFinishing() || a.isDestroyed()) return;
                    pd.dismiss();
                    new AiDialogs(a)
                        .setTitle("AI 生成未完成")
                        .setMessage(message)
                        .setPositiveButton("使用本地规则生成", (d, w) -> saveGeneration.accept(text, text))
                        .setNegativeButton("取消", null)
                        .show();
                }
            });
        }), primary);
        actionRow.addView(Ui.button(a, "离线生成", false, () -> {
            String text = source.getText().toString().trim();
            if (text.isEmpty()) {
                source.setError("请先提供复习内容");
                return;
            }
            saveGeneration.accept(text, text);
        }), new LinearLayout.LayoutParams(0, -2, 1));
        form.addView(actionRow);
        if (!saved.isEmpty()) {
            form.setVisibility(android.view.View.GONE);
            TextView changeSource = Ui.textAction(a, "更换复习素材", null);
            changeSource.setOnClickListener(view -> {
                boolean expand = form.getVisibility() != android.view.View.VISIBLE;
                form.setVisibility(expand ? android.view.View.VISIBLE : android.view.View.GONE);
                changeSource.setText(expand ? "收起复习素材" : "更换复习素材");
            });
            changeSource.setGravity(android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.START);
            body.addView(changeSource);
        }
        Ui.addCard(body, form);

        if (saved.isEmpty()) return;

        ArrayList<String> topics = new ArrayList<>();
        ArrayList<String> questions = new ArrayList<>();

        if (saved.contains("【复习清单】") || saved.contains("【自测思考】")) {
            String[] lines = saved.split("\n");
            boolean inQuestions = false;
            StringBuilder qBuffer = new StringBuilder();
            for (String line : lines) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) continue;
                if (trimmed.contains("【自测思考】") || trimmed.contains("自测题") || trimmed.contains("【自测一下】")) {
                    inQuestions = true;
                    continue;
                }
                if (!inQuestions) {
                    if (trimmed.startsWith("回顾：") || trimmed.startsWith("•") || trimmed.startsWith("-") || trimmed.matches("^\\d+\\..*")) {
                        String clean = trimmed.replaceAll("^[•\\-\\d+.\\s]+", "");
                        if (clean.startsWith("回顾：")) clean = clean.substring(3).trim();
                        if (clean.length() > 2) topics.add(clean);
                    }
                } else {
                    if (trimmed.matches("^\\d+[.、].*")) {
                        if (qBuffer.length() > 0) questions.add(qBuffer.toString().trim());
                        qBuffer = new StringBuilder(trimmed);
                    } else if (qBuffer.length() > 0) {
                        qBuffer.append("\n").append(trimmed);
                    } else {
                        qBuffer.append(trimmed);
                    }
                }
            }
            if (qBuffer.length() > 0) questions.add(qBuffer.toString().trim());
        }

        if (topics.isEmpty()) {
            String[] parts = saved.split("[。！？；\\n]+");
            for (String part : parts) {
                String t = part.trim();
                if (t.length() > 3) topics.add(t);
                if (topics.size() == 6) break;
            }
        }
        if (topics.isEmpty()) topics.add(saved);

        ArrayList<String> questionTopics = new ArrayList<>(topics);
        JSONArray revised = session.optJSONArray("topics");
        if (revised != null) {
            topics.clear();
            for (int i = 0; i < revised.length(); i++) topics.add(revised.optString(i));
        }
        a.section("复习清单");
        LinearLayout checklist = Ui.card(a);
        Set<String> checked = new HashSet<>(Arrays.asList(session.optString("checks").split(",")));
        checked.remove("");
        TextView checklistTitle = Ui.text(a, subjectName, 16, Ui.INK, true);
        checklist.addView(checklistTitle);
        TextView count = Ui.label(a, "已完成 " + checked.size() + " / " + topics.size() + " 项");
        checklist.addView(count);
        if (!topics.isEmpty()) Ui.gap(checklist, 8);
        for (int i = 0; i < topics.size(); i++) {
            final String key = String.valueOf(i);
            final int index = i;
            String topic = topics.get(i);
            CheckBox check = new CheckBox(a);
            check.setText(AiRichText.format(a, topic));
            check.setTextSize(15 * Ui.scale);
            check.setTextColor(Ui.INK);
            check.setMinHeight(Ui.dp(a, 44));
            check.setChecked(checked.contains(key));
            check.setOnCheckedChangeListener((button, on) -> {
                if (on) checked.add(key);
                else checked.remove(key);
                DataStore.put(session, "checks", String.join(",", checked));
                checklists.save(subject, session);
                count.setText("已完成 " + checked.size() + " / " + topics.size() + " 项");
            });
            check.setOnLongClickListener(v -> {
                new AlertDialog.Builder(a).setTitle("删除此条复习？").setMessage("“" + topic + "”").setNegativeButton("取消", null).setPositiveButton("删除", (d, w) -> {
                    Set<String> remainingChecks = new LinkedHashSet<>();
                    for (int item = 0; item < topics.size(); item++) {
                        if (item != index && checked.contains(String.valueOf(item))) {
                            remainingChecks.add(String.valueOf(item > index ? item - 1 : item));
                        }
                    }
                    topics.remove(index);
                    ReviewChecklists.put(session, "topics", new JSONArray(topics));
                    DataStore.put(session, "checks", String.join(",", remainingChecks));
                    checklists.save(subject, session);
                    a.show(2);
                }).show();
                return true;
            });
            if (i > 0) Ui.divider(checklist);
            checklist.addView(check);
        }
        Ui.addCard(body, checklist);

        a.section("自测一下");
        if (questions.isEmpty()) {
            for (int i = 0; i < Math.min(3, questionTopics.size()); i++) {
                String topic = questionTopics.get(i);
                questions.add((i + 1) + ". 请用自己的话解释：“" + topic + "”。并举一个相关例子。");
            }
        }

        String reviewSource = session.optString("source");
        String sourceExcerpt = reviewSource.substring(0, Math.min(1200, reviewSource.length()));
        questions.sort(Comparator.comparingInt(q -> {
            ReviewProgress.Entry entry = progress.find(q, sourceExcerpt);
            return entry == null ? 1 : entry.correct ? 2 : 0;
        }));
        StringBuilder qExport = new StringBuilder();
        for (int i = 0; i < questions.size(); i++) {
            String q = questions.get(i);
            qExport.append(q).append("\n\n");
            LinearLayout card = Ui.card(a);
            TextView qView = Ui.text(a, "", 15, Ui.INK, true);
            qView.setText(AiRichText.format(a, q));
            card.addView(qView);
            ReviewProgress.Entry assessment = progress.find(q, sourceExcerpt);
            if (assessment != null) card.addView(Ui.label(a, assessment.correct ? "已掌握" : "待复习"));
            Ui.gap(card, 10);
            Ui.cardAction(card, "", "查看题目  →", "查看题目 " + q,
                () -> practice(a, q, sourceExcerpt, false));
            Ui.addCard(body, card);
        }

        String result = subjectName + " · 复习清单\n" + String.join("\n", topics)
            + "\n\n自测题\n" + qExport;
        body.addView(Ui.button(a, "导出本次复习内容", false, () -> a.export(result, false)));
        Ui.gap(body, 10);
        body.addView(Ui.button(a, "清空本科目复习清单", false, () -> new AlertDialog.Builder(a).setTitle("清空复习清单？").setMessage("确定清空「" + subjectName + "」的复习清单与自测题吗？").setNegativeButton("取消", null).setPositiveButton("清空", (d, w) -> {
            checklists.save(subject, DataStore.object("name", savedName, "source", reviewSource));
            a.show(2);
        }).show()));
    }

    private static Map<String, String> subjects(DataStore store, ReviewChecklists checklists) {
        Map<String, String> names = new LinkedHashMap<>();
        names.put(ReviewChecklists.UNCLASSIFIED, "未分类");
        Map<String, Integer> occurrences = new HashMap<>();
        for (int i = 0; i < store.courses.length(); i++) {
            JSONObject course = store.courses.optJSONObject(i);
            occurrences.merge(course.optString("name"), 1, Integer::sum);
        }
        for (int i = 0; i < store.courses.length(); i++) {
            JSONObject course = store.courses.optJSONObject(i);
            String name = course.optString("name");
            if (occurrences.get(name) > 1) {
                for (int termIndex = 0; termIndex < store.semesters.length(); termIndex++) {
                    JSONObject semester = store.semesters.optJSONObject(termIndex);
                    if (semester.optString("id").equals(course.optString("semester"))) {
                        name += " · " + semester.optString("name");
                        break;
                    }
                }
            }
            names.put(course.optString("id"), name);
        }
        for (Iterator<String> saved = checklists.subjects(); saved.hasNext();) {
            String id = saved.next();
            if (!names.containsKey(id)) {
                names.put(id, checklists.get(id).optString("name", "原课程") + "（已移除）");
            }
        }
        return names;
    }

    private static void showSubjectPicker(MainActivity activity, LinearLayout body, Map<String, String> subjects,
                                          String subject, String subjectName) {
        LinearLayout card = Ui.card(activity);
        card.addView(Ui.label(activity, "复习科目"));
        TextView picker = Ui.textAction(activity, subjectName + "  ▾", () -> {
            List<String> ids = new ArrayList<>(subjects.keySet());
            new AlertDialog.Builder(activity).setTitle("选择复习科目")
                .setSingleChoiceItems(subjects.values().toArray(new String[0]), ids.indexOf(subject), (dialog, index) -> {
                    activity.store.prefs.edit().putString(ReviewChecklists.ACTIVE, ids.get(index)).apply();
                    dialog.dismiss();
                    activity.show(2);
                }).setNegativeButton("取消", null).show();
        });
        picker.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
        picker.setContentDescription("选择复习科目，当前为" + subjectName);
        card.addView(picker);
        Ui.addCard(body, card);
    }

    private static void showProgress(MainActivity activity, LinearLayout body, ReviewProgress progress) {
        List<ReviewProgress.Entry> pending = progress.pending();
        LinearLayout card = Ui.card(activity);
        card.addView(Ui.text(activity, "待复习 " + pending.size() + " 题  ·  已掌握 " + progress.mastered() + " 题",
            15, Ui.INK, true));
        if (!pending.isEmpty()) {
            Ui.gap(card, 10);
            card.addView(Ui.button(activity, "优先重练错题", true, () -> {
                ReviewProgress.Entry first = pending.get(0);
                practice(activity, first.question, first.source, true);
            }));
        }
        Ui.addCard(body, card);
    }

    private static void practice(MainActivity activity, String question, String source, boolean reviewing) {
        ReviewPracticeActivity.open(activity, question, source, reviewing);
    }
}

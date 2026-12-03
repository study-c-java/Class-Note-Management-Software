package com.keji.notes;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONObject;

final class CoursePicker {
    static void show(MainActivity activity, MainActivity.CourseCallback callback) {
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout layout = Ui.col(activity);
        layout.setBackground(Ui.shape(Ui.BG, Ui.dp(activity, 24)));
        layout.setClipToOutline(true);

        LinearLayout heading = Ui.col(activity);
        Ui.pad(heading, 20);
        heading.setBackgroundColor(Color.WHITE);
        heading.addView(Ui.text(activity, "保存到课程", 22, Ui.INK, true));
        Ui.gap(heading, 5);
        heading.addView(Ui.label(activity, "选择这份资料的归属"));
        layout.addView(heading);

        LinearLayout entries = Ui.col(activity);
        Ui.pad(entries, 16);
        addOption(entries, "未分类", "稍后可在资料详情关联课程", () -> {
            dialog.dismiss();
            callback.selected("");
        });
        for (int index = 0; index < activity.store.courses.length(); index++) {
            JSONObject course = activity.store.courses.optJSONObject(index);
            if (course == null) continue;
            String term = "";
            for (int semester = 0; semester < activity.store.semesters.length(); semester++) {
                JSONObject item = activity.store.semesters.optJSONObject(semester);
                if (item != null && item.optString("id").equals(course.optString("semester"))) {
                    term = item.optString("name");
                    break;
                }
            }
            addOption(entries, course.optString("name"), term, () -> {
                dialog.dismiss();
                callback.selected(course.optString("id"));
            });
        }
        ScrollView list = Ui.scroll(activity, entries);
        layout.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout controls = Ui.row(activity);
        controls.setBackgroundColor(Color.WHITE);
        Ui.pad(controls, 14);
        controls.addView(Ui.button(activity, "取消", false, dialog::dismiss));
        LinearLayout.LayoutParams action = new LinearLayout.LayoutParams(0, -2, 1);
        action.setMarginStart(Ui.dp(activity, 10));
        controls.addView(Ui.button(activity, "＋ 新建课程", true, () -> {
            dialog.dismiss();
            TimetablePage.editCourse(activity, null, callback);
        }), action);
        layout.addView(controls);

        dialog.setContentView(layout);
        dialog.show();
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.CENTER);
        int width = activity.getResources().getDisplayMetrics().widthPixels;
        int height = activity.getResources().getDisplayMetrics().heightPixels;
        int idealHeight = Ui.dp(activity, 174 + Math.min(6, activity.store.courses.length() + 1) * 83 * Ui.scale);
        window.setLayout(Math.min(Ui.dp(activity, 440), width - Ui.dp(activity, 32)),
            Math.min(idealHeight, (int) (height * .86f)));
    }

    private static void addOption(LinearLayout list, String name, String subtitle, Runnable action) {
        MainActivity activity = (MainActivity) list.getContext();
        LinearLayout card = Ui.card(activity);
        Ui.pad(card, 14);
        card.addView(Ui.text(activity, name, 16, Ui.INK, true));
        Ui.cardAction(card, subtitle, "选择  ›", subtitle.isEmpty() ? name : name + "，" + subtitle, action);
        Ui.addCard(list, card);
    }
}

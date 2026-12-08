package com.keji.notes;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.InsetDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** Shared presentation for TokenDance setup and AI feedback. */
final class AiDialogs extends AlertDialog.Builder {
    private final Activity activity;
    private final String label;

    AiDialogs(Activity activity) {
        this(activity, "TokenDance");
    }

    AiDialogs(Activity activity, String label) {
        super(activity);
        this.activity = activity;
        this.label = label;
    }

    @Override public AlertDialog.Builder setTitle(CharSequence title) {
        return setCustomTitle(header(activity, title.toString(), label));
    }

    @Override public AlertDialog.Builder setItems(CharSequence[] items, DialogInterface.OnClickListener listener) {
        return setAdapter(options(items, -1), listener);
    }

    ArrayAdapter<CharSequence> options(CharSequence[] items, int selected) {
        return new ArrayAdapter<CharSequence>(activity, android.R.layout.simple_list_item_1, items) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                boolean active = position == selected;
                TextView row = Ui.text(activity, items[position].toString(), 15,
                    active ? Ui.accent : Ui.INK, active);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinHeight(Ui.dp(activity, 48));
                row.setPadding(Ui.dp(activity, 22), Ui.dp(activity, 8), Ui.dp(activity, 22), Ui.dp(activity, 8));
                if (active) row.setBackgroundColor(Ui.tint());
                return row;
            }
        };
    }

    static LinearLayout header(Activity activity, String title) {
        return header(activity, title, "TokenDance");
    }

    static LinearLayout header(Activity activity, String title, String label) {
        LinearLayout header = Ui.col(activity);
        header.setPadding(Ui.dp(activity, 22), Ui.dp(activity, 20), Ui.dp(activity, 22), Ui.dp(activity, 12));
        header.addView(Ui.text(activity, label, 12, Ui.accent, true));
        Ui.gap(header, 4);
        header.addView(Ui.text(activity, title, 22, Ui.INK, true));
        return header;
    }

    @Override public AlertDialog show() {
        AlertDialog dialog = super.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new InsetDrawable(Ui.shape(Color.WHITE, Ui.dp(activity, 24)), Ui.dp(activity, 12)));
        }
        TextView message = dialog.findViewById(android.R.id.message);
        if (message != null) {
            message.setTextColor(Ui.INK);
            message.setTextSize(15 * Ui.scale);
            message.setLineSpacing(Ui.dp(activity, 4), 1f);
        }
        for (int role : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL}) {
            Button button = dialog.getButton(role);
            if (button == null || button.getVisibility() != android.view.View.VISIBLE) continue;
            boolean primary = role == AlertDialog.BUTTON_POSITIVE;
            button.setAllCaps(false);
            button.setTextSize(13 * Ui.scale);
            button.setTextColor(primary ? Color.WHITE : Ui.accent);
            button.setBackground(Ui.shape(primary ? Ui.accent : Ui.tint(), Ui.dp(activity, 12)));
        }
        return dialog;
    }

    static Dialog loading(Activity activity, String title, String detail, boolean cancelable) {
        return loading(activity, title, detail, cancelable, null);
    }

    static Dialog loading(Activity activity, String title, String detail, WorkCancellation cancellation, Runnable onCancel) {
        return loading(activity, title, detail, true, () -> {
            cancellation.cancel();
            onCancel.run();
        });
    }

    private static Dialog loading(Activity activity, String title, String detail, boolean cancelable, Runnable onCancel) {
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout body = Ui.card(activity);
        LinearLayout row = Ui.row(activity);
        ProgressBar spinner = new ProgressBar(activity);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(Ui.accent));
        LinearLayout.LayoutParams iconSize = new LinearLayout.LayoutParams(Ui.dp(activity, 28), Ui.dp(activity, 28));
        iconSize.setMarginEnd(Ui.dp(activity, 16));
        row.addView(spinner, iconSize);
        LinearLayout copy = Ui.col(activity);
        copy.addView(Ui.text(activity, title, 17, Ui.INK, true));
        Ui.gap(copy, 4);
        TextView detailLabel = Ui.label(activity, detail);
        detailLabel.setTag("progress_detail");
        copy.addView(detailLabel);
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        body.addView(row);
        if (onCancel != null) {
            Ui.gap(body, 12);
            body.addView(Ui.button(activity, "取消", false, () -> {
                onCancel.run();
                dialog.dismiss();
            }));
            dialog.setOnCancelListener(ignored -> onCancel.run());
            dialog.setCanceledOnTouchOutside(false);
        }
        dialog.setContentView(body);
        dialog.setCancelable(cancelable);
        dialog.show();
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.CENTER);
        window.setLayout(Math.min(Ui.dp(activity, 360), activity.getResources().getDisplayMetrics().widthPixels - Ui.dp(activity, 36)), -2);
        return dialog;
    }
    static void updateDetail(Dialog dialog, String detail) {
        TextView label = dialog.getWindow().getDecorView().findViewWithTag("progress_detail");
        if (label != null) label.setText(detail);
    }
}

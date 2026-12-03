package com.keji.notes;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.View;
import android.widget.*;

/** Small native UI kit; no third party runtime dependencies. */
public final class Ui {
    public static final int INK=0xff202c29, MUTED=0xff5f706c, BG=0xfff3f6f4;
    static final int LINE=0xffdfe8e2;
    static final int DEFAULT_ACCENT = 0xff287e75;
    public static int accent=DEFAULT_ACCENT;
    public static float scale=1f;
    static int tint() {
        return Color.rgb((Color.red(accent)*12+255*88)/100, (Color.green(accent)*12+255*88)/100,
            (Color.blue(accent)*12+255*88)/100);
    }
    public static int dp(Context c,float n) { return (int)(n*c.getResources().getDisplayMetrics().density+0.5f); }
    public static GradientDrawable shape(int color,int radius) { GradientDrawable d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(radius); return d; }
    public static LinearLayout col(Context c) { LinearLayout l=new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); return l; }
    public static LinearLayout row(Context c) { LinearLayout l=new LinearLayout(c); l.setOrientation(LinearLayout.HORIZONTAL); l.setGravity(android.view.Gravity.CENTER_VERTICAL); return l; }
    public static void pad(View v,int n) { int p=dp(v.getContext(),n); v.setPadding(p,p,p,p); }
    public static TextView text(Context c,String s,int size,int color,boolean bold) {
        TextView t=new TextView(c); t.setText(s); t.setTextSize(size*scale); t.setTextColor(color); t.setLineSpacing(dp(c,4),1f);
        if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD); return t;
    }
    public static TextView label(Context c,String s) { return text(c,s,13,MUTED,false); }
    public static void gap(LinearLayout l,int h) { View v=new View(l.getContext()); l.addView(v,new LinearLayout.LayoutParams(1,dp(l.getContext(),h))); }
    public static LinearLayout card(Context c) {
        LinearLayout card = col(c);
        pad(card, 16);
        card.setBackground(cardBackground(c, false));
        return card;
    }
    static GradientDrawable cardBackground(Context context, boolean selected) {
        GradientDrawable background = shape(selected ? tint() : Color.WHITE, dp(context, 18));
        background.setStroke(dp(context, 1), selected ? accent : LINE);
        return background;
    }
    public static void addCard(LinearLayout parent, View child) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2); p.bottomMargin=dp(parent.getContext(),12); parent.addView(child,p);
    }
    public static TextView button(Context c,String title, boolean primary, Runnable action) {
        TextView b=text(c,title,14,primary?Color.WHITE:accent,true); b.setGravity(17);
        b.setPadding(dp(c, 12), dp(c, 9), dp(c, 12), dp(c, 9));
        b.setMinHeight(dp(c, 44));
        b.setBackground(shape(primary?accent:tint(),dp(c,12))); if(action!=null)b.setOnClickListener(v->action.run()); return b;
    }
    static TextView textAction(Context c, String title, Runnable action) {
        TextView button = text(c, title, 13, accent, true);
        button.setGravity(android.view.Gravity.CENTER);
        button.setMinHeight(dp(c, 44));
        button.setPadding(dp(c, 8), 0, dp(c, 8), 0);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(tint()), null, shape(Color.WHITE, dp(c, 10))));
        if (action != null) button.setOnClickListener(view -> action.run());
        return button;
    }
    static void divider(LinearLayout parent) {
        View divider = new View(parent.getContext());
        divider.setBackgroundColor(LINE);
        parent.addView(divider, new LinearLayout.LayoutParams(-1, dp(parent.getContext(), 1)));
    }
    static TextView cardAction(LinearLayout card, String detail, String label, String description, Runnable action) {
        Context context = card.getContext();
        LinearLayout footer = row(context);
        int metadataColor = 0xff676d7d;
        footer.addView(text(context, detail, 13, metadataColor, false), new LinearLayout.LayoutParams(0, -2, 1));
        TextView direction = text(context, label, 13, accent, true);
        direction.setGravity(android.view.Gravity.END);
        footer.addView(direction, new LinearLayout.LayoutParams(-2, -2));
        card.addView(footer);
        card.setForeground(new RippleDrawable(ColorStateList.valueOf(tint()), null, shape(Color.WHITE, dp(context, 20))));
        card.setFocusable(true);
        card.setContentDescription(description);
        card.setOnClickListener(v -> action.run());
        return direction;
    }

    static LinearLayout detailPage(Context context, String title, Runnable back) {
        LinearLayout root = col(context);
        root.setBackgroundColor(BG);
        LinearLayout toolbar = row(context);
        pad(toolbar, 12);
        toolbar.setBackgroundColor(Color.WHITE);
        toolbar.addView(button(context, "‹ 返回", false, back));
        TextView heading = text(context, title, 18, INK, true);
        heading.setGravity(android.view.Gravity.CENTER);
        toolbar.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(toolbar);
        return root;
    }
    public static EditText input(Context c,String hint,String value) {
        EditText e=new EditText(c); e.setTextSize(15*scale); e.setTextColor(INK); e.setHint(hint); e.setText(value); e.setPadding(dp(c,12),dp(c,10),dp(c,12),dp(c,10)); return e;
    }
    public static ScrollView scroll(Context c,View child) { ScrollView s=new ScrollView(c); s.setFillViewport(true); s.setClipToPadding(false); s.addView(child); return s; }
}

package com.keji.notes;

import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.LineHeightSpan;
import android.text.style.StyleSpan;
import android.widget.TextView;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class DocumentTypography {
    private static final Pattern LIST_MARKER = Pattern.compile(
        "^[ \\t]*(?:[0-9０-９]{1,3}[)）、]|[0-9０-９]{1,3}[.．](?=[ \\t])"
            + "|[（(][0-9０-９一二三四五六七八九十]{1,3}[）)]|[•●▪]|[-*](?=[ \\t]))[ \\t]*");
    private static final Pattern SECTION = Pattern.compile("^[ \\t]*[一二三四五六七八九十]{1,3}、.{1,22}$");
    private static final Pattern LABEL = Pattern.compile("^[ \\t]*[\\p{sc=Han}A-Za-z]{2,10}[：:]");

    static void setTextMetrics(TextView text) {
        text.setTextSize(16 * Ui.scale);
        text.setLineSpacing(Ui.dp(text.getContext(), 3), 1.08f);
    }

    static void apply(TextView view) {
        setTextMetrics(view);
        SpannableString text = new SpannableString(view.getText());
        Matcher marker = LIST_MARKER.matcher(text);
        Matcher section = SECTION.matcher(text);
        Matcher label = LABEL.matcher(text);
        int gap = Ui.dp(view.getContext(), 5);
        int maxIndent = Ui.dp(view.getContext(), 52);
        String plain = text.toString();
        for (int start = 0; start < plain.length();) {
            int newline = plain.indexOf('\n', start);
            int end = newline < 0 ? plain.length() : newline;
            int paragraphEnd = newline < 0 ? end : end + 1;
            if (end > start) {
                int bodyStart = start;
                if (marker.region(start, end).lookingAt() && marker.end() < end) {
                    bodyStart = marker.end();
                    float width = view.getPaint().measureText(plain, start, bodyStart);
                    int indent = Math.min(maxIndent, (int) Math.ceil(width));
                    text.setSpan(new LeadingMarginSpan.Standard(0, indent), start, paragraphEnd, Spannable.SPAN_PARAGRAPH);
                    text.setSpan(new ForegroundColorSpan(Ui.accent), start, bodyStart, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (section.region(start, end).matches()) {
                    text.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                } else if (label.region(bodyStart, end).lookingAt()) {
                    text.setSpan(new StyleSpan(Typeface.BOLD), bodyStart, label.end(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (newline >= 0 && paragraphEnd < plain.length() && plain.charAt(paragraphEnd) != '\n') {
                    text.setSpan((LineHeightSpan) (value, from, to, top, y, metrics) -> {
                        if (to >= paragraphEnd) addParagraphGap(metrics, gap);
                    }, start, paragraphEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            start = paragraphEnd;
        }
        view.setText(text);
    }

    private static void addParagraphGap(Paint.FontMetricsInt metrics, int gap) {
        metrics.descent += gap;
        metrics.bottom += gap;
    }
}

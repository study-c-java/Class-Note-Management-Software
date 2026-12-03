package com.keji.notes;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.style.BackgroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.SubscriptSpan;
import android.text.style.SuperscriptSpan;
import android.text.style.TypefaceSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Renders AI Markdown and LaTeX math formulas natively without third-party dependencies.
 * Supports both inline rich text (Spannable) and 2D block math (fractions, limits, integrals, sums).
 */
final class AiRichText {
    private static final Map<String, String> SYMBOLS = new HashMap<>();
    private static final Pattern BLOCK_MATH = Pattern.compile("\\\\\\[([\\s\\S]*?)\\\\\\]|\\$\\$([\\s\\S]*?)\\$\\$");
    private static final Pattern CODE_BLOCK = Pattern.compile("```([a-zA-Z0-9_-]*)\\R?([\\s\\S]*?)```");
    private static final Pattern INLINE_OR_MARKDOWN = Pattern.compile(
        "\\\\\\([^\\r\\n]+?\\\\\\)|(?<!\\\\)\\$[^$\\r\\n]+(?<!\\\\)\\$"
            + "|\\*\\*[^\\r\\n]+?\\*\\*|`[^`\\r\\n]+`|(?m)^[ \\t]*(?:#{1,6} |[-*] |---[ \\t]*$)");
    private static final Pattern TABLE_DIVIDER = Pattern.compile(":?-{3,}:?");

    static {
        // Greek lowercase
        SYMBOLS.put("alpha", "α"); SYMBOLS.put("beta", "β"); SYMBOLS.put("gamma", "γ");
        SYMBOLS.put("delta", "δ"); SYMBOLS.put("epsilon", "ε"); SYMBOLS.put("varepsilon", "ε");
        SYMBOLS.put("zeta", "ζ"); SYMBOLS.put("eta", "η"); SYMBOLS.put("theta", "θ");
        SYMBOLS.put("vartheta", "ϑ"); SYMBOLS.put("iota", "ι"); SYMBOLS.put("kappa", "κ");
        SYMBOLS.put("lambda", "λ"); SYMBOLS.put("mu", "μ"); SYMBOLS.put("nu", "ν");
        SYMBOLS.put("xi", "ξ"); SYMBOLS.put("pi", "π"); SYMBOLS.put("varpi", "ϖ");
        SYMBOLS.put("rho", "ρ"); SYMBOLS.put("sigma", "σ"); SYMBOLS.put("tau", "τ");
        SYMBOLS.put("upsilon", "υ"); SYMBOLS.put("phi", "φ"); SYMBOLS.put("varphi", "φ");
        SYMBOLS.put("chi", "χ"); SYMBOLS.put("psi", "ψ"); SYMBOLS.put("omega", "ω");
        // Greek uppercase
        SYMBOLS.put("Gamma", "Γ"); SYMBOLS.put("Delta", "Δ"); SYMBOLS.put("Theta", "Θ");
        SYMBOLS.put("Lambda", "Λ"); SYMBOLS.put("Xi", "Ξ"); SYMBOLS.put("Pi", "Π");
        SYMBOLS.put("Sigma", "Σ"); SYMBOLS.put("Phi", "Φ"); SYMBOLS.put("Psi", "Ψ");
        SYMBOLS.put("Omega", "Ω");
        // Operators & arrows
        SYMBOLS.put("to", "→"); SYMBOLS.put("rightarrow", "→"); SYMBOLS.put("leftarrow", "←");
        SYMBOLS.put("leftrightarrow", "↔"); SYMBOLS.put("Rightarrow", "⇒"); SYMBOLS.put("Leftarrow", "⇐");
        SYMBOLS.put("Leftrightarrow", "⇔"); SYMBOLS.put("mapsto", "↦");
        SYMBOLS.put("times", "×"); SYMBOLS.put("cdot", "·"); SYMBOLS.put("div", "÷");
        SYMBOLS.put("pm", "±"); SYMBOLS.put("mp", "∓"); SYMBOLS.put("circ", "∘");
        SYMBOLS.put("le", "≤"); SYMBOLS.put("leq", "≤"); SYMBOLS.put("ge", "≥"); SYMBOLS.put("geq", "≥");
        SYMBOLS.put("ne", "≠"); SYMBOLS.put("neq", "≠"); SYMBOLS.put("approx", "≈");
        SYMBOLS.put("equiv", "≡"); SYMBOLS.put("sim", "∼"); SYMBOLS.put("propto", "∝");
        SYMBOLS.put("infty", "∞"); SYMBOLS.put("partial", "∂"); SYMBOLS.put("nabla", "∇");
        SYMBOLS.put("in", "∈"); SYMBOLS.put("notin", "∉"); SYMBOLS.put("subset", "⊂");
        SYMBOLS.put("subseteq", "⊆"); SYMBOLS.put("supset", "⊃"); SYMBOLS.put("supseteq", "⊇");
        SYMBOLS.put("cup", "∪"); SYMBOLS.put("cap", "∩"); SYMBOLS.put("emptyset", "∅");
        SYMBOLS.put("forall", "∀"); SYMBOLS.put("exists", "∃"); SYMBOLS.put("neg", "¬");
        SYMBOLS.put("land", "∧"); SYMBOLS.put("lor", "∨"); SYMBOLS.put("because", "∵");
        SYMBOLS.put("therefore", "∴"); SYMBOLS.put("angle", "∠"); SYMBOLS.put("perp", "⊥");
        SYMBOLS.put("parallel", "∥"); SYMBOLS.put("degree", "°"); SYMBOLS.put("prime", "′");
        SYMBOLS.put("ldots", "…"); SYMBOLS.put("cdots", "⋯"); SYMBOLS.put("dots", "…");
        SYMBOLS.put("sum", "∑"); SYMBOLS.put("prod", "∏"); SYMBOLS.put("int", "∫");
        SYMBOLS.put("iint", "∬"); SYMBOLS.put("iiint", "∭"); SYMBOLS.put("oint", "∮");
        SYMBOLS.put("quad", "  "); SYMBOLS.put("qquad", "    ");
    }

    static boolean hasFormatting(String text) {
        return BLOCK_MATH.matcher(text).find() || CODE_BLOCK.matcher(text).find()
            || INLINE_OR_MARKDOWN.matcher(text).find() || hasTable(text);
    }

    /** Renders full AI content (Markdown + 2D display math blocks + code blocks) into a container. */
    static void addContent(Context context, LinearLayout container, String raw) {
        if (raw == null || raw.trim().isEmpty()) return;
        String text = raw.replace("\r\n", "\n").replace("\r", "\n");

        // Split by code blocks first so we don't interpret math inside code
        Matcher codeMatcher = CODE_BLOCK.matcher(text);
        int cursor = 0;
        while (codeMatcher.find()) {
            if (codeMatcher.start() > cursor) {
                addTablesAndProse(context, container, text.substring(cursor, codeMatcher.start()));
            }
            String language = codeMatcher.group(1);
            String block = codeMatcher.group(2).trim();
            if ((language.isEmpty() || "markdown".equalsIgnoreCase(language) || "md".equalsIgnoreCase(language))
                    && hasTable(block)) addTablesAndProse(context, container, block);
            else addCodeBlock(context, container, block);
            cursor = codeMatcher.end();
        }
        if (cursor < text.length()) {
            addTablesAndProse(context, container, text.substring(cursor));
        }
    }

    private static boolean hasTable(String text) {
        if (text.indexOf('|') < 0) return false;
        String[] lines = text.split("\\R", -1);
        for (int i = 0; i + 1 < lines.length; i++) {
            if (tableAlignment(lines[i], lines[i + 1]) != null) return true;
        }
        return false;
    }

    private static java.util.List<String> tableCells(String line) {
        String text = line.trim();
        java.util.List<String> cells = new java.util.ArrayList<>();
        if (text.indexOf('|') < 0) return cells;
        StringBuilder value = new StringBuilder();
        boolean code = false;
        int start = text.startsWith("|") ? 1 : 0;
        for (int i = start; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '\\' && i + 1 < text.length() && text.charAt(i + 1) == '|') {
                value.append('|');
                i++;
            } else if (ch == '|' && !code) {
                cells.add(value.toString().trim());
                value.setLength(0);
                if (i == text.length() - 1) return cells;
            } else {
                if (ch == '`') code = !code;
                value.append(ch);
            }
        }
        cells.add(value.toString().trim());
        return cells;
    }

    private static int[] tableAlignment(String heading, String divider) {
        if (heading.indexOf('|') < 0 || divider.indexOf('|') < 0) return null;
        java.util.List<String> rules = tableCells(divider);
        if (rules.isEmpty() || rules.size() != tableCells(heading).size()) return null;
        int[] align = new int[rules.size()];
        for (int i = 0; i < rules.size(); i++) {
            String rule = rules.get(i);
            if (!TABLE_DIVIDER.matcher(rule).matches()) return null;
            align[i] = !rule.endsWith(":") ? Gravity.START
                : rule.startsWith(":") ? Gravity.CENTER_HORIZONTAL : Gravity.END;
        }
        return align;
    }

    private static void addTablesAndProse(Context context, LinearLayout container, String text) {
        String[] lines = text.split("\n", -1);
        StringBuilder prose = new StringBuilder();
        for (int i = 0; i < lines.length;) {
            int[] align = i + 1 < lines.length ? tableAlignment(lines[i], lines[i + 1]) : null;
            if (align == null) {
                prose.append(lines[i++]).append('\n');
                continue;
            }
            addProseAndMath(context, container, prose.toString());
            prose.setLength(0);
            java.util.List<java.util.List<String>> rows = new java.util.ArrayList<>();
            rows.add(tableCells(lines[i]));
            i += 2;
            while (i < lines.length) {
                java.util.List<String> cells = tableCells(lines[i]);
                if (cells.size() != align.length || cells.isEmpty()) break;
                rows.add(cells);
                i++;
            }
            addTable(context, container, rows, align);
        }
        addProseAndMath(context, container, prose.toString());
    }

    private static void addTable(Context context, LinearLayout container,
                                 java.util.List<java.util.List<String>> rows, int[] align) {
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setScrollbarFadingEnabled(false);
        int[] widths = new int[align.length];
        android.widget.TableLayout table = new android.widget.TableLayout(context);
        for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
            android.widget.TableRow row = new android.widget.TableRow(context);
            for (int col = 0; col < align.length; col++) {
                TextView cell = Ui.text(context, "", 14, Ui.INK, rowIndex == 0);
                SpannableStringBuilder value = new SpannableStringBuilder();
                appendInline(value, rows.get(rowIndex).get(col));
                cell.setText(value);
                cell.setTextIsSelectable(true);
                cell.setGravity(align[col] | Gravity.CENTER_VERTICAL);
                cell.setPadding(Ui.dp(context, 10), Ui.dp(context, 7), Ui.dp(context, 10), Ui.dp(context, 7));
                android.graphics.drawable.GradientDrawable background = Ui.shape(
                    rowIndex == 0 ? Ui.tint() : rowIndex % 2 == 0 ? Ui.BG : Color.WHITE, 0);
                background.setStroke(Ui.dp(context, 0.5f), Ui.LINE);
                cell.setBackground(background);
                int desired = (int) Math.ceil(android.text.Layout.getDesiredWidth(value, cell.getPaint())) + Ui.dp(context, 22);
                widths[col] = Math.max(widths[col], Math.min(Ui.dp(context, 240), Math.max(Ui.dp(context, 96), desired)));
                row.addView(cell, new android.widget.TableRow.LayoutParams(-2, -1));
            }
            table.addView(row);
        }
        for (int i = 0; i < table.getChildCount(); i++) {
            android.widget.TableRow row = (android.widget.TableRow) table.getChildAt(i);
            for (int j = 0; j < widths.length; j++) row.getChildAt(j).getLayoutParams().width = widths[j];
        }
        scroll.addView(table, new HorizontalScrollView.LayoutParams(-2, -2));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = Ui.dp(context, 8);
        container.addView(scroll, params);
    }

    private static void addCodeBlock(Context context, LinearLayout container, String code) {
        if (code.isEmpty()) return;
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setBackground(Ui.shape(Ui.BG, Ui.dp(context, 12)));
        Ui.pad(scroll, 12);
        TextView view = Ui.text(context, code, 13, Ui.INK, false);
        view.setTypeface(Typeface.MONOSPACE);
        view.setTextIsSelectable(true);
        scroll.addView(view);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(context, 6);
        lp.bottomMargin = Ui.dp(context, 6);
        container.addView(scroll, lp);
    }

    private static void addProseAndMath(Context context, LinearLayout container, String text) {
        Matcher matcher = BLOCK_MATH.matcher(text);
        int cursor = 0;
        while (matcher.find()) {
            String before = text.substring(cursor, matcher.start()).trim();
            if (!before.isEmpty()) addProseView(context, container, before);
            String expr = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            if (expr != null && !expr.trim().isEmpty()) {
                addMathBlock(context, container, expr.trim());
            }
            cursor = matcher.end();
        }
        String tail = text.substring(cursor).trim();
        if (!tail.isEmpty()) addProseView(context, container, tail);
    }

    private static void addProseView(Context context, LinearLayout container, String prose) {
        TextView tv = Ui.text(context, "", 15, Ui.INK, false);
        tv.setText(format(context, prose));
        tv.setTextIsSelectable(true);
        tv.setLineSpacing(Ui.dp(context, 5), 1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(context, 6);
        container.addView(tv, lp);
    }

    /** Renders a display math block with 2D fractions, stacked limits/sums/integrals, etc. */
    private static void addMathBlock(Context context, LinearLayout container, String expr) {
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        scroll.setBackground(Ui.shape(Ui.tint(), Ui.dp(context, 12)));
        scroll.setPadding(Ui.dp(context, 14), Ui.dp(context, 12), Ui.dp(context, 14), Ui.dp(context, 12));

        LinearLayout mathCol = Ui.col(context);
        mathCol.setGravity(Gravity.CENTER_HORIZONTAL);
        String[] lines = expr.split("\\\\\\\\|\\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            View row = buildMathRow(context, line, 16);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2);
            if (i > 0) rlp.topMargin = Ui.dp(context, 8);
            mathCol.addView(row, rlp);
        }
        scroll.addView(mathCol, new HorizontalScrollView.LayoutParams(-2, -2));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(context, 4);
        lp.bottomMargin = Ui.dp(context, 10);
        container.addView(scroll, lp);
    }

    private static View buildMathRow(Context context, String expr, int textSize) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        int i = 0;
        int len = expr.length();
        StringBuilder buf = new StringBuilder();

        while (i < len) {
            if (expr.charAt(i) == '\\') {
                String cmd = readCommand(expr, i + 1);
                int afterCmd = i + 1 + cmd.length();
                if ("frac".equals(cmd) || "dfrac".equals(cmd) || "tfrac".equals(cmd)) {
                    int[] numSpan = readGroup(expr, skipSpaces(expr, afterCmd));
                    int[] denSpan = numSpan == null ? null : readGroup(expr, skipSpaces(expr, numSpan[1]));
                    if (numSpan != null && denSpan != null) {
                        flushMathText(context, row, buf, textSize);
                        String num = expr.substring(numSpan[0], numSpan[1] - (expr.charAt(numSpan[1] - 1) == '}' ? 1 : 0));
                        String den = expr.substring(denSpan[0], denSpan[1] - (expr.charAt(denSpan[1] - 1) == '}' ? 1 : 0));
                        row.addView(buildFractionView(context, num, den, Math.max(12, textSize - 1)));
                        i = denSpan[1];
                        continue;
                    }
                } else if ("lim".equals(cmd) || "sum".equals(cmd) || "prod".equals(cmd) || "int".equals(cmd)) {
                    int pos = skipSpaces(expr, afterCmd);
                    String sub = null, sup = null;
                    for (int pass = 0; pass < 2; pass++) {
                        pos = skipSpaces(expr, pos);
                        if (pos < len && expr.charAt(pos) == '_' && sub == null) {
                            int[] g = readGroup(expr, pos + 1);
                            if (g != null) {
                                sub = extractGroupContent(expr, g);
                                pos = g[1];
                            }
                        } else if (pos < len && expr.charAt(pos) == '^' && sup == null) {
                            int[] g = readGroup(expr, pos + 1);
                            if (g != null) {
                                sup = extractGroupContent(expr, g);
                                pos = g[1];
                            }
                        }
                    }
                    if (sub != null || sup != null) {
                        flushMathText(context, row, buf, textSize);
                        String symbol = "lim".equals(cmd) ? "lim" : SYMBOLS.getOrDefault(cmd, cmd);
                        row.addView(buildStackedOperator(context, symbol, sup, sub, textSize));
                        i = pos;
                        continue;
                    }
                }
            }
            buf.append(expr.charAt(i));
            i++;
        }
        flushMathText(context, row, buf, textSize);
        return row;
    }

    private static void flushMathText(Context context, LinearLayout row, StringBuilder buf, int textSize) {
        if (buf.length() == 0) return;
        String chunk = buf.toString();
        buf.setLength(0);
        SpannableStringBuilder formatted = formatMathInline(chunk);
        if (formatted.length() == 0) return;
        TextView tv = Ui.text(context, "", textSize, Ui.INK, false);
        tv.setTypeface(Typeface.SERIF);
        tv.setText(formatted);
        tv.setTextIsSelectable(true);
        row.addView(tv);
    }

    private static View buildFractionView(Context context, String num, String den, int size) {
        LinearLayout col = Ui.col(context);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(Ui.dp(context, 4), 0, Ui.dp(context, 4), 0);

        View numView = buildMathRow(context, num.trim(), size);
        col.addView(numView);

        View bar = new View(context);
        bar.setBackgroundColor(Ui.INK);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(-1, Math.max(2, Ui.dp(context, 1.2f)));
        barLp.topMargin = Ui.dp(context, 2);
        barLp.bottomMargin = Ui.dp(context, 2);
        col.addView(bar, barLp);

        View denView = buildMathRow(context, den.trim(), size);
        col.addView(denView);
        return col;
    }

    private static View buildStackedOperator(Context context, String symbol, String sup, String sub, int size) {
        LinearLayout col = Ui.col(context);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(Ui.dp(context, 3), 0, Ui.dp(context, 4), 0);

        if (sup != null && !sup.trim().isEmpty()) {
            TextView supTv = Ui.text(context, "", Math.max(10, size - 5), Ui.INK, false);
            supTv.setTypeface(Typeface.SERIF);
            supTv.setText(formatMathInline(sup.trim()));
            supTv.setIncludeFontPadding(false);
            col.addView(supTv);
        }

        int opSize = "lim".equals(symbol) ? size : size + 4;
        TextView opTv = Ui.text(context, symbol, opSize, Ui.INK, false);
        opTv.setTypeface(Typeface.SERIF);
        opTv.setIncludeFontPadding(false);
        col.addView(opTv);

        if (sub != null && !sub.trim().isEmpty()) {
            TextView subTv = Ui.text(context, "", Math.max(10, size - 5), Ui.INK, false);
            subTv.setTypeface(Typeface.SERIF);
            subTv.setText(formatMathInline(sub.trim()));
            subTv.setIncludeFontPadding(false);
            col.addView(subTv);
        }
        return col;
    }

    /** Formats Markdown + inline/block LaTeX into a clean Spannable for any TextView. */
    static CharSequence format(Context context, String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String normalized = raw.replace("\r\n", "\n").replace("\r", "\n");
        SpannableStringBuilder out = new SpannableStringBuilder();
        String[] lines = normalized.split("\n", -1);
        for (int lineIdx = 0; lineIdx < lines.length; lineIdx++) {
            if (lineIdx > 0) out.append('\n');
            String line = lines[lineIdx];
            String trimmed = line.trim();
            if (trimmed.equals("---") || trimmed.equals("***")) {
                int start = out.length();
                out.append("──────────");
                out.setSpan(new RelativeSizeSpan(0.85f), start, out.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }
            int headingLevel = 0;
            while (headingLevel < trimmed.length() && trimmed.charAt(headingLevel) == '#' && headingLevel < 6) {
                headingLevel++;
            }
            if (headingLevel > 0 && headingLevel < trimmed.length() && trimmed.charAt(headingLevel) == ' ') {
                String title = trimmed.substring(headingLevel + 1).trim();
                int start = out.length();
                appendInline(out, title);
                out.setSpan(new StyleSpan(Typeface.BOLD), start, out.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new RelativeSizeSpan(headingLevel <= 2 ? 1.12f : 1.05f), start, out.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }
            if (trimmed.startsWith("- ") || trimmed.startsWith("* ")) {
                out.append("• ");
                appendInline(out, trimmed.substring(2));
                continue;
            }
            appendInline(out, line);
        }
        return out;
    }

    private static void appendInline(SpannableStringBuilder out, String text) {
        int i = 0;
        int len = text.length();
        while (i < len) {
            // Inline math \( ... \)
            if (i + 1 < len && text.charAt(i) == '\\' && text.charAt(i + 1) == '(') {
                int end = text.indexOf("\\)", i + 2);
                if (end != -1) {
                    appendMathSpan(out, text.substring(i + 2, end));
                    i = end + 2;
                    continue;
                }
            }
            // Block math \[ ... \] appearing inline in format()
            if (i + 1 < len && text.charAt(i) == '\\' && text.charAt(i + 1) == '[') {
                int end = text.indexOf("\\]", i + 2);
                if (end != -1) {
                    appendMathSpan(out, text.substring(i + 2, end));
                    i = end + 2;
                    continue;
                }
            }
            // Display math $$ ... $$ appearing inline in format()
            if (i + 1 < len && text.charAt(i) == '$' && text.charAt(i + 1) == '$') {
                int end = text.indexOf("$$", i + 2);
                if (end != -1) {
                    appendMathSpan(out, text.substring(i + 2, end));
                    i = end + 2;
                    continue;
                }
            }
            // Inline math $ ... $
            if (text.charAt(i) == '$' && (i == 0 || text.charAt(i - 1) != '\\')) {
                int end = findClosingDollar(text, i + 1);
                if (end != -1) {
                    appendMathSpan(out, text.substring(i + 1, end));
                    i = end + 1;
                    continue;
                }
            }
            // Bold ** ... **
            if (i + 1 < len && text.charAt(i) == '*' && text.charAt(i + 1) == '*') {
                int end = text.indexOf("**", i + 2);
                if (end != -1) {
                    int start = out.length();
                    appendInline(out, text.substring(i + 2, end));
                    out.setSpan(new StyleSpan(Typeface.BOLD), start, out.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = end + 2;
                    continue;
                }
            }
            // Inline code ` ... `
            if (text.charAt(i) == '`') {
                int end = text.indexOf('`', i + 1);
                if (end != -1) {
                    int start = out.length();
                    out.append(text.substring(i + 1, end));
                    out.setSpan(new TypefaceSpan("monospace"), start, out.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    out.setSpan(new BackgroundColorSpan(0x14000000), start, out.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = end + 1;
                    continue;
                }
            }
            out.append(text.charAt(i));
            i++;
        }
    }

    private static int findClosingDollar(String text, int from) {
        for (int i = from; i < text.length(); i++) {
            if (text.charAt(i) == '\n') return -1;
            if (text.charAt(i) == '$' && text.charAt(i - 1) != '\\') {
                if (i == from) return -1;
                return i;
            }
        }
        return -1;
    }

    private static void appendMathSpan(SpannableStringBuilder out, String expr) {
        int start = out.length();
        out.append(formatMathInline(expr));
        out.setSpan(new TypefaceSpan("serif"), start, out.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /** Converts a LaTeX math expression into a clean Unicode + Subscript/Superscript Spannable. */
    static SpannableStringBuilder formatMathInline(String expr) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        int i = 0;
        int len = expr.length();
        while (i < len) {
            char c = expr.charAt(i);
            if (c == '\\') {
                if (i + 1 < len && !Character.isLetter(expr.charAt(i + 1))) {
                    char next = expr.charAt(i + 1);
                    if (next == ',' || next == ';' || next == '!' || next == ' ') sb.append(' ');
                    else if (next == '{' || next == '}' || next == '%' || next == '$' || next == '_') sb.append(next);
                    i += 2;
                    continue;
                }
                String cmd = readCommand(expr, i + 1);
                int after = i + 1 + cmd.length();
                if ("left".equals(cmd) || "right".equals(cmd) || "big".equals(cmd) || "Big".equals(cmd)
                        || "displaystyle".equals(cmd) || "limits".equals(cmd)) {
                    i = after;
                    continue;
                }
                if ("frac".equals(cmd) || "dfrac".equals(cmd) || "tfrac".equals(cmd)) {
                    int[] numSpan = readGroup(expr, skipSpaces(expr, after));
                    int[] denSpan = numSpan == null ? null : readGroup(expr, skipSpaces(expr, numSpan[1]));
                    if (numSpan != null && denSpan != null) {
                        SpannableStringBuilder num = formatMathInline(extractGroupContent(expr, numSpan));
                        SpannableStringBuilder den = formatMathInline(extractGroupContent(expr, denSpan));
                        boolean wrapNum = num.length() > 2 && containsOp(num.toString());
                        boolean wrapDen = den.length() > 2 && containsOp(den.toString());
                        if (wrapNum) sb.append('(');
                        sb.append(num);
                        if (wrapNum) sb.append(')');
                        sb.append(" / ");
                        if (wrapDen) sb.append('(');
                        sb.append(den);
                        if (wrapDen) sb.append(')');
                        i = denSpan[1];
                        continue;
                    }
                }
                if ("sqrt".equals(cmd)) {
                    int[] grp = readGroup(expr, skipSpaces(expr, after));
                    if (grp != null) {
                        SpannableStringBuilder inner = formatMathInline(extractGroupContent(expr, grp));
                        sb.append('√');
                        if (inner.length() > 1) sb.append('(').append(inner).append(')');
                        else sb.append(inner);
                        i = grp[1];
                        continue;
                    }
                }
                if ("text".equals(cmd) || "mathrm".equals(cmd) || "mathbf".equals(cmd) || "mathit".equals(cmd)
                        || "operatorname".equals(cmd) || "mathbb".equals(cmd)) {
                    int[] grp = readGroup(expr, skipSpaces(expr, after));
                    if (grp != null) {
                        int start = sb.length();
                        sb.append(formatMathInline(extractGroupContent(expr, grp)));
                        if ("mathbf".equals(cmd)) {
                            sb.setSpan(new StyleSpan(Typeface.BOLD), start, sb.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                        }
                        i = grp[1];
                        continue;
                    }
                }
                if (SYMBOLS.containsKey(cmd)) {
                    String sym = SYMBOLS.get(cmd);
                    if (isSpacedOperator(sym)) {
                        if (sb.length() > 0 && sb.charAt(sb.length() - 1) != ' ') sb.append(' ');
                        sb.append(sym).append(' ');
                    } else {
                        sb.append(sym);
                    }
                    i = after;
                    continue;
                }
                // Standard math functions: sin, cos, lim, ln, log, etc.
                sb.append(cmd);
                i = after;
                continue;
            }
            if (c == '_' || c == '^') {
                int[] grp = readGroup(expr, i + 1);
                if (grp != null) {
                    SpannableStringBuilder script = formatMathInline(extractGroupContent(expr, grp));
                    int start = sb.length();
                    sb.append(script);
                    sb.setSpan(c == '_' ? new SubscriptSpan() : new SuperscriptSpan(), start, sb.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    sb.setSpan(new RelativeSizeSpan(0.75f), start, sb.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = grp[1];
                    continue;
                }
            }
            if (c == '{' || c == '}') {
                i++;
                continue;
            }
            if (c == '-' && sb.length() > 0 && sb.charAt(sb.length() - 1) != ' ') {
                sb.append(" − ");
                i++;
                continue;
            }
            sb.append(c);
            i++;
        }
        return sb;
    }

    private static boolean containsOp(String s) {
        return s.contains("+") || s.contains("-") || s.contains("−") || s.contains(" ");
    }

    private static boolean isSpacedOperator(String sym) {
        return "→".equals(sym) || "⇒".equals(sym) || "≤".equals(sym) || "≥".equals(sym)
            || "≠".equals(sym) || "≈".equals(sym) || "≡".equals(sym) || "∈".equals(sym);
    }

    private static String readCommand(String s, int from) {
        int i = from;
        while (i < s.length() && Character.isLetter(s.charAt(i))) i++;
        return s.substring(from, i);
    }

    private static int skipSpaces(String s, int from) {
        int i = from;
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        return i;
    }

    /** Returns [contentStart, nextIndexAfterGroup] or null. */
    private static int[] readGroup(String s, int from) {
        if (from >= s.length()) return null;
        if (s.charAt(from) == '{') {
            int depth = 1;
            int i = from + 1;
            while (i < s.length() && depth > 0) {
                char c = s.charAt(i);
                if (c == '\\' && i + 1 < s.length()) { i += 2; continue; }
                if (c == '{') depth++;
                else if (c == '}') depth--;
                i++;
            }
            return new int[]{from + 1, i};
        }
        if (s.charAt(from) == '\\') {
            String cmd = readCommand(s, from + 1);
            return new int[]{from, from + 1 + Math.max(1, cmd.length())};
        }
        return new int[]{from, from + 1};
    }

    private static String extractGroupContent(String s, int[] span) {
        int end = span[1];
        if (end > span[0] && s.charAt(end - 1) == '}' && span[0] > 0 && s.charAt(span[0] - 1) == '{') {
            end--;
        }
        return s.substring(span[0], end);
    }
}

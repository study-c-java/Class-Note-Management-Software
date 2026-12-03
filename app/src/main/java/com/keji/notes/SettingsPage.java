package com.keji.notes;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.PersistableBundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup.LayoutParams;
import android.view.Window;
import android.view.WindowManager;
import android.widget.*;

/**
 * 设置页面 · 参考 LexiNote 设计优化
 * 包含 TokenDance 词元跳动完整服务门户：授权、密钥管理、全系模型目录、AI强度调控、原生快捷充费与状态检查。
 */
final class SettingsPage {
    enum Section {
        AI("AI 服务"), SPEECH("录音转写"), APPEARANCE("外观与阅读"), DATA("导出与数据");

        final String title;
        Section(String title) { this.title = title; }
    }

    static void render(MainActivity a, LinearLayout body) {
        if (a.settingsSection == null) {
            LinearLayout overview = Ui.card(a);
            overview.setPadding(Ui.dp(a, 16), Ui.dp(a, 4), Ui.dp(a, 16), Ui.dp(a, 4));
            settingRow(a, overview, Section.AI, TokenDanceClient.isConnected(a)
                ? TokenDanceClient.getModel(a) : "连接 TokenDance、管理 API 和模型");
            Ui.divider(overview);
            settingRow(a, overview, Section.SPEECH, "本机转写、离线语音包");
            Ui.divider(overview);
            settingRow(a, overview, Section.APPEARANCE, "字体大小、主题色");
            Ui.divider(overview);
            settingRow(a, overview, Section.DATA, "笔记导出、备份与恢复");
            Ui.addCard(body, overview);
            return;
        }
        switch (a.settingsSection) {
            case AI: tokendanceModule(a, body); break;
            case SPEECH: renderSpeech(a, body); break;
            case APPEARANCE: renderAppearance(a, body); break;
            case DATA: renderData(a, body); break;
        }
    }

    private static void settingRow(MainActivity a, LinearLayout overview, Section section, String detail) {
        LinearLayout row = Ui.row(a);
        row.setMinimumHeight(Ui.dp(a, 66));
        row.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 10));
        LinearLayout text = Ui.col(a);
        text.addView(Ui.text(a, section.title, 16, Ui.INK, true));
        text.addView(Ui.label(a, detail));
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        TextView arrow = Ui.text(a, "›", 24, Ui.accent, false);
        row.addView(arrow);
        row.setContentDescription(section.title + "，" + detail);
        row.setFocusable(true);
        row.setOnClickListener(view -> a.openSettingsSection(section));
        overview.addView(row);
    }

    private static void renderAppearance(MainActivity a, LinearLayout body) {
        LinearLayout appearance = Ui.card(a);
        appearance.addView(Ui.text(a, "字体大小", 16, Ui.INK, true));
        Ui.gap(appearance, 12);
        String[] fonts = {"标准", "较大", "大字"};
        float[] scales = {1f, 1.15f, 1.3f};
        LinearLayout row = Ui.row(a);
        for (int i = 0; i < fonts.length; i++) {
            final float scale = scales[i];
            TextView option = Ui.button(a, fonts[i], Ui.scale == scale, () -> {
                a.store.prefs.edit().putFloat("font", scale).apply();
                a.applyPreferences();
                a.show(3);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(0, 0, Ui.dp(a, 6), 0);
            row.addView(option, lp);
        }
        appearance.addView(row);
        Ui.gap(appearance, 22);

        appearance.addView(Ui.text(a, "界面主题色", 16, Ui.INK, true));
        Ui.gap(appearance, 12);
        LinearLayout colors = Ui.row(a);
        int[] values = {Ui.DEFAULT_ACCENT, 0xff7560db, 0xff4a7dc3, 0xffb46e55};
        String[] names = {"松石绿", "鸢尾紫", "晴空蓝", "暖陶橙"};
        for (int i = 0; i < values.length; i++) {
            final int color = values[i];
            TextView chip = Ui.text(a, names[i] + (Ui.accent == color || color == Ui.DEFAULT_ACCENT && Ui.accent == 0xff338c82 ? " ✓" : ""), 12, Color.WHITE, true);
            chip.setGravity(17);
            Ui.pad(chip, 12);
            chip.setBackground(Ui.shape(color, Ui.dp(a, 12)));
            chip.setOnClickListener(v -> {
                a.store.prefs.edit().putInt("accent", color).apply();
                a.applyPreferences();
                a.show(3);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.rightMargin = Ui.dp(a, 5);
            colors.addView(chip, lp);
        }
        appearance.addView(colors);
        Ui.addCard(body, appearance);
    }

    private static void renderSpeech(MainActivity a, LinearLayout body) {
        LinearLayout speech = Ui.card(a);
        speech.addView(Ui.text(a, "本机转写", 17, Ui.INK, true));
        Ui.gap(speech, 6);
        speech.addView(Ui.label(a, "安装离线语音包后可断网使用。中文和英语包都已安装时，会自动识别主要语言。"));
        Ui.gap(speech, 10);
        addActionRow(a, speech, speechPackLabel(a, OfflineSpeech.Pack.CHINESE),
            () -> a.manageSpeechPack(OfflineSpeech.Pack.CHINESE), speechPackLabel(a, OfflineSpeech.Pack.ENGLISH),
            () -> a.manageSpeechPack(OfflineSpeech.Pack.ENGLISH));
        Ui.gap(speech, 8);
        speech.addView(Ui.button(a, "离线语音处理模型", false, a::manageSherpaModels));
        Ui.addCard(body, speech);

        LinearLayout online = Ui.card(a);
        boolean onlineEnabled = TokenDanceClient.allowsOnlineTranscription(a.store.prefs);
        Switch onlineSwitch = speechSwitch(a, "允许联网转写", onlineEnabled);
        onlineSwitch.setOnCheckedChangeListener((button, enabled) -> {
            a.store.prefs.edit().putBoolean(TokenDanceClient.ALLOW_ONLINE_TRANSCRIPTION, enabled).apply();
            a.show(3);
        });
        online.addView(onlineSwitch);
        online.addView(Ui.label(a, "开启后可选择在线模型识别录音，或用 AI 校订转写文字。"));
        if (onlineEnabled) {
            Ui.gap(online, 10);
            online.addView(Ui.label(a, TokenDanceClient.getSpeechModel(a)));
            Ui.gap(online, 8);
            online.addView(Ui.button(a, "选择转写模型", false, () -> chooseSpeechModel(a)));
            if (!TokenDanceClient.supportsCloudSpeech(a)) {
                online.addView(Ui.textAction(a, "连接 TokenDance ›", () -> a.openSettingsSection(Section.AI)));
            }
            Switch aiReview = speechSwitch(a, "用 AI 校订转写文字", TokenDanceClient.allowsTranscriptCopyedit(a.store.prefs));
            aiReview.setOnCheckedChangeListener((button, enabled) ->
                a.store.prefs.edit().putBoolean(TokenDanceClient.REVIEW_TRANSCRIPT_WITH_AI, enabled).apply());
            Ui.gap(online, 8);
            online.addView(aiReview);
            online.addView(Ui.label(a, "开启校订后，本机转写的文字会发送给已配置的 AI 服务。"));
        }
        Ui.addCard(body, online);
    }

    private static Switch speechSwitch(MainActivity a, String label, boolean checked) {
        Switch toggle = new Switch(a);
        toggle.setText(label);
        toggle.setTextColor(Ui.INK);
        toggle.setTextSize(14 * Ui.scale);
        toggle.setMinHeight(Ui.dp(a, 48));
        toggle.setChecked(checked);
        return toggle;
    }

    private static void chooseSpeechModel(MainActivity activity) {
        String[] models = {TokenDanceSpeech.QWEN_MODEL, TokenDanceSpeech.FILE_MODEL};
        String[] labels = {"通义千问实时转写（默认）\n" + models[0], "通义千问文件转写（HTTPS）\n" + models[1]};
        int selected = models[1].equals(TokenDanceClient.getSpeechModel(activity)) ? 1 : 0;
        AiDialogs dialog = new AiDialogs(activity);
        dialog.setTitle("选择转写模型")
            .setAdapter(dialog.options(labels, selected), (d, which) -> {
                TokenDanceClient.setSpeechModel(activity, models[which]);
                d.dismiss();
                activity.show(3);
            })
            .setNegativeButton("取消", null).show();
    }

    private static void renderData(MainActivity a, LinearLayout body) {
        LinearLayout exports = Ui.card(a);
        exports.addView(Ui.text(a, "导出全部笔记", 17, Ui.INK, true));
        Ui.gap(exports, 8);
        addActionRow(a, exports, "TXT 文档", () -> a.export(a.store.allText(), false),
            "PNG 图片", () -> a.export(a.store.allText(), true));
        Ui.addCard(body, exports);

        LinearLayout backup = Ui.card(a);
        backup.addView(Ui.text(a, "备份与恢复", 17, Ui.INK, true));
        Ui.gap(backup, 8);
        backup.addView(Ui.label(a, "打包课表、资料、聊天记录、复习进度和外观设置。换机后需重新连接 AI 服务和下载语音包。"));
        Ui.gap(backup, 12);
        addActionRow(a, backup, "创建备份", () -> a.pickBackupFile(false), "恢复备份", () -> a.pickBackupFile(true));
        Ui.addCard(body, backup);
    }

    private static String speechPackLabel(MainActivity activity, OfflineSpeech.Pack pack) {
        if (OfflineSpeech.isModelReady(activity, pack)) return pack.label + "包 · 已安装";
        int status = SpeechModelDownload.status(activity, pack);
        String label = SpeechModelDownload.isDownloading(status) ? "下载中"
            : status == android.app.DownloadManager.STATUS_SUCCESSFUL ? "可安装" : "下载";
        return pack.label + "包 · " + label;
    }

    /** 核心卡片：词元跳动服务门户 */
    static void tokendanceModule(MainActivity a, LinearLayout body) {
        LinearLayout card = Ui.card(a);
        card.addView(Ui.text(a, "TokenDance · 词元跳动", 20, Ui.INK, true));
        Ui.gap(card, 8);
        boolean connected = TokenDanceClient.isConnected(a);
        TextView status = Ui.text(a, TokenDanceClient.getStatusText(a), 13,
            connected ? Ui.accent : Ui.INK, true);
        Ui.pad(status, 10);
        status.setBackground(Ui.shape(connected ? Ui.tint() : Ui.BG, Ui.dp(a, 12)));
        card.addView(status);
        Ui.gap(card, 12);
        card.addView(Ui.label(a, "当前主模型"));
        card.addView(Ui.text(a, TokenDanceClient.getModel(a), 16, Ui.INK, true));
        int strength = Math.max(0, Math.min(TokenDanceClient.STRENGTH_TITLES.length - 1,
            TokenDanceClient.getStrength(a)));
        card.addView(Ui.label(a, TokenDanceClient.STRENGTH_TITLES[strength]));
        Ui.gap(card, 12);
        card.addView(Ui.button(a, connected ? "重新连接 TokenDance" : "连接 TokenDance", true,
            () -> testConnection(a)));
        Ui.gap(card, 8);
        addActionRow(a, card, "API 与模型", () -> configureTokenDance(a), "生成详略", () -> chooseStrength(a));
        Ui.gap(card, 8);
        card.addView(Ui.textAction(a, "账户充值 ›", () -> showRechargeDialog(a)));
        Ui.addCard(body, card);
    }

    private static void addActionRow(MainActivity a, LinearLayout card, String first, Runnable firstAction,
                                     String second, Runnable secondAction) {
        LinearLayout row = Ui.row(a);
        LinearLayout.LayoutParams leading = new LinearLayout.LayoutParams(0, -2, 1);
        leading.setMarginEnd(Ui.dp(a, 8));
        row.addView(Ui.button(a, first, false, firstAction), leading);
        row.addView(Ui.button(a, second, false, secondAction), new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(row);
    }

    /** 直接充费界面 (原生充值选择 + 支付宝唤起 + 网页充值备选) */
    static void showRechargeDialog(Activity a) {
        LinearLayout form = Ui.col(a);
        Ui.pad(form, 18);

        form.addView(Ui.text(a, "充值金额（元）", 14, Ui.INK, true));
        EditText amountInput = Ui.input(a, "输入正整数，例如 15", "10");
        amountInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        amountInput.setSingleLine();
        form.addView(amountInput);
        Ui.gap(form, 10);
        LinearLayout amountRow = Ui.row(a);
        int[] amounts = {5, 10, 20, 50, 100};
        TextView[] chips = new TextView[amounts.length];
        Runnable updateChips = () -> {
            String value = amountInput.getText().toString().trim();
            for (int index = 0; index < chips.length; index++) {
                boolean selected = Integer.toString(amounts[index]).equals(value);
                chips[index].setTextColor(selected ? Color.WHITE : Ui.INK);
                chips[index].setBackground(Ui.shape(selected ? Ui.accent : Ui.tint(), Ui.dp(a, 8)));
            }
        };

        for (int i = 0; i < amounts.length; i++) {
            final int amt = amounts[i];
            TextView chip = Ui.text(a, "¥" + amt, 13, amt == 10 ? Color.WHITE : Ui.INK, true);
            chip.setGravity(Gravity.CENTER);
            Ui.pad(chip, 10);
            chip.setBackground(Ui.shape(amt == 10 ? Ui.accent : Ui.tint(), Ui.dp(a, 8)));
            chip.setOnClickListener(v -> {
                amountInput.setText(Integer.toString(amt));
                amountInput.setSelection(amountInput.length());
            });
            chips[i] = chip;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i < amounts.length - 1) lp.rightMargin = Ui.dp(a, 6);
            amountRow.addView(chip, lp);
        }
        form.addView(amountRow);
        amountInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                updateChips.run();
            }
            @Override public void afterTextChanged(android.text.Editable text) {}
        });
        Ui.gap(form, 18);

        // 充值操作按钮
        TextView btnQuickPay = Ui.button(a, "创建充值订单", true, null);
        btnQuickPay.setOnClickListener(v -> {
            int amount;
            try {
                amount = Integer.parseInt(amountInput.getText().toString().trim());
                if (amount <= 0) throw new NumberFormatException();
            } catch (NumberFormatException error) {
                amountInput.setError("请输入有效的正整数金额");
                amountInput.requestFocus();
                return;
            }
            String key = TokenDanceClient.getApiKey(a);
            if (key.isEmpty()) {
                Toast.makeText(a, "请先配置 API 密钥，或使用下方网页充值", Toast.LENGTH_SHORT).show();
                return;
            }
            btnQuickPay.setEnabled(false);
            Dialog pd = AiDialogs.loading(a, "正在创建订单", "充值金额 ¥" + amount, false);

            TokenDanceClient.createPayment(a, amount, new TokenDanceClient.PaymentCallback() {
                @Override public void onSuccess(TokenDanceClient.PaymentSession session) {
                    if (a.isFinishing() || a.isDestroyed()) return;
                    pd.dismiss();
                    btnQuickPay.setEnabled(true);
                    if (session.amount != amount) {
                        Toast.makeText(a, "订单金额与输入不一致，请在 TokenDance 核对", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (session.alipayUrl != null && !session.alipayUrl.isEmpty()) {
                        try {
                            Intent payIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(session.alipayUrl));
                            payIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            a.startActivity(payIntent);
                            Toast.makeText(a, "正在打开支付宝…", Toast.LENGTH_SHORT).show();
                        } catch (Exception e) {
                            TokenDanceClient.openWeb(a, TokenDanceClient.URL_TOPUP);
                        }
                    }
                    showPendingPaymentDialog(a, session);
                }
                @Override public void onError(String message) {
                    if (a.isFinishing() || a.isDestroyed()) return;
                    pd.dismiss();
                    btnQuickPay.setEnabled(true);
                    new AiDialogs(a)
                        .setTitle("创建订单失败")
                        .setMessage(message + "\n\n建议直接前往 TokenDance 网页充费中心充值。")
                        .setPositiveButton("打开网页充值", (d, w) -> TokenDanceClient.openWeb(a, TokenDanceClient.URL_TOPUP))
                        .setNegativeButton("取消", null)
                        .show();
                }
            });
        });
        form.addView(btnQuickPay);
        Ui.gap(form, 10);

        TextView btnWebPay = Ui.button(a, "🌐 打开 TokenDance 网页充费中心 ➔", false, () -> TokenDanceClient.openWeb(a, TokenDanceClient.URL_TOPUP));
        form.addView(btnWebPay);

        new AiDialogs(a)
            .setTitle("TokenDance 充费")
            .setView(Ui.scroll(a, form))
            .setNegativeButton("关闭", null)
            .show();
    }

    /** 待支付订单状态监控弹窗 (检查到账与刷新) */
    static void showPendingPaymentDialog(Activity a, TokenDanceClient.PaymentSession session) {
        new AiDialogs(a)
            .setTitle("充值订单已创建")
            .setMessage("订单金额：¥" + session.amount + "\n订单号：" + session.id + "\n状态：待支付\n\n完成付款后，请点击下方「检查到账状态」刷新余额。")
            .setPositiveButton("检查到账状态", (d, w) -> {
                Dialog pd = AiDialogs.loading(a, "正在查询订单", "检查充值到账状态", true);
                TokenDanceClient.getPaymentStatus(a, session, new TokenDanceClient.PaymentCallback() {
                    @Override public void onSuccess(TokenDanceClient.PaymentSession updated) {
                        if (a.isFinishing() || a.isDestroyed()) return;
                        pd.dismiss();
                        if ("paid".equalsIgnoreCase(updated.status)) {
                            Toast.makeText(a, "充值成功，¥" + updated.amount + " 已到账", Toast.LENGTH_SHORT).show();
                            new AiDialogs(a).setTitle("充值成功").setMessage("¥" + updated.amount + " 已经成功充入您的 TokenDance 账户，可以开始畅快使用 AI 功能了！").setPositiveButton("好的", null).show();
                        } else {
                            Toast.makeText(a, "当前状态：" + updated.status + "，若已付款请稍等 10 秒后再次检查", Toast.LENGTH_SHORT).show();
                            showPendingPaymentDialog(a, updated);
                        }
                    }
                    @Override public void onError(String message) {
                        if (a.isFinishing() || a.isDestroyed()) return;
                        pd.dismiss();
                        Toast.makeText(a, "查询失败：" + message, Toast.LENGTH_SHORT).show();
                    }
                });
            })
            .setNeutralButton("网页充值中心", (d, w) -> TokenDanceClient.openWeb(a, TokenDanceClient.URL_TOPUP))
            .setNegativeButton("稍后确认", null)
            .show();
    }

    /** Edit the TokenDance connection used by classroom documents and review. */
    static void configureTokenDance(MainActivity a) {
        Dialog dialog = new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout sheet = Ui.col(a);
        sheet.setBackground(Ui.shape(Ui.BG, Ui.dp(a, 24)));
        sheet.setClipToOutline(true);
        sheet.setFocusableInTouchMode(true);

        sheet.addView(AiDialogs.header(a, "连接 TokenDance"));

        LinearLayout form = Ui.col(a);
        form.setPadding(Ui.dp(a, 14), 0, Ui.dp(a, 14), 0);
        LinearLayout credentials = Ui.card(a);
        credentials.addView(Ui.text(a, "API Key", 15, Ui.INK, true));
        Ui.gap(credentials, 8);
        boolean hasKey = !TokenDanceClient.getApiKey(a).isEmpty();
        EditText keyInput = configInput(a, "粘贴 API Key", "");
        keyInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        keyInput.setSaveEnabled(false);
        keyInput.setSingleLine(true);
        TextView keySource = Ui.button(a, hasKey ? "使用已保存密钥 ▾" : "输入 TokenDance API Key ▾", false, null);
        credentials.addView(keySource);
        Ui.gap(credentials, 8);
        credentials.addView(keyInput);
        keyInput.setVisibility(hasKey ? android.view.View.GONE : android.view.View.VISIBLE);
        keySource.setOnClickListener(v -> new AiDialogs(a).setTitle("选择 API Key")
            .setItems(hasKey ? new String[]{"使用已保存密钥", "输入新密钥"} : new String[]{"输入新密钥"}, (picker, index) -> {
                boolean useSaved = hasKey && index == 0;
                keyInput.setVisibility(useSaved ? android.view.View.GONE : android.view.View.VISIBLE);
                keySource.setText(useSaved ? "使用已保存密钥 ▾" : "输入 TokenDance API Key ▾");
                if (useSaved) keyInput.setText("");
            }).setNegativeButton("取消", null).show());
        if (hasKey) {
            credentials.addView(configAction(a, "查看已保存的 API Key", () -> viewSavedKey(a)));
            credentials.addView(configAction(a, "清除密钥", () -> new AiDialogs(a)
                .setTitle("清除 TokenDance 密钥？")
                .setNegativeButton("取消", null)
                .setPositiveButton("清除", (confirmation, action) -> {
                    TokenDanceClient.clearKey(a);
                    dialog.dismiss();
                    a.show(3);
                }).show()));
        }
        credentials.addView(configAction(a, "在应用内打开 TokenDance 官网", () -> {
            keySource.setText("输入 TokenDance API Key ▾");
            keyInput.setVisibility(android.view.View.VISIBLE);
            KeyPortalDialog.show(a);
        }));
        credentials.addView(Ui.label(a, "在官网复制密钥后，点击「返回配置」即可粘贴。"));
        Ui.gap(credentials, 10);
        credentials.addView(Ui.text(a, "API 网关", 14, Ui.INK, true));
        Ui.gap(credentials, 7);
        EditText urlInput = configInput(a, "HTTPS 网关基础地址", TokenDanceClient.getEndpoint(a));
        urlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlInput.setSingleLine(true);
        boolean official = TokenDanceClient.DEFAULT_GATEWAY.equals(TokenDanceClient.getEndpoint(a));
        TextView gateway = Ui.button(a, official ? "TokenDance 官方 API ▾" : "自定义 HTTPS 网关 ▾", false, null);
        credentials.addView(gateway);
        credentials.addView(urlInput);
        urlInput.setVisibility(official ? android.view.View.GONE : android.view.View.VISIBLE);
        gateway.setOnClickListener(v -> new AiDialogs(a).setTitle("选择 API 网关")
            .setItems(new String[]{"TokenDance 官方 API", "自定义 HTTPS 网关"}, (picker, index) -> {
                boolean useOfficial = index == 0;
                gateway.setText(useOfficial ? "TokenDance 官方 API ▾" : "自定义 HTTPS 网关 ▾");
                urlInput.setVisibility(useOfficial ? android.view.View.GONE : android.view.View.VISIBLE);
                if (useOfficial) urlInput.setText(TokenDanceClient.DEFAULT_GATEWAY);
            }).setNegativeButton("取消", null).show());
        Ui.addCard(form, credentials);

        LinearLayout modelCard = Ui.card(a);
        modelCard.addView(Ui.text(a, "对话模型", 15, Ui.INK, true));
        Ui.gap(modelCard, 8);
        EditText modelInput = configInput(a, "手动输入模型 ID", TokenDanceClient.getModel(a));
        modelCard.addView(modelInput);
        Ui.gap(modelCard, 9);
        LinearLayout modelActions = Ui.row(a);
        TextView fetch = configAction(a, "获取在线模型", null);
        fetch.setBackground(configSurface(a, 12, false));
        fetch.setGravity(Gravity.CENTER);
        modelActions.addView(fetch, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        TextView offline = configAction(a, "选择预设模型", () ->
            chooseModel(a, modelInput, "预设对话模型", TokenDanceClient.OFFLINE_MODELS));
        offline.setGravity(Gravity.CENTER);
        modelActions.addView(offline, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        modelCard.addView(modelActions);
        Ui.addCard(form, modelCard);
        ScrollView scroll = Ui.scroll(a, form);
        sheet.addView(scroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 1));

        LinearLayout footer = Ui.row(a);
        footer.setPadding(Ui.dp(a, 14), Ui.dp(a, 4), Ui.dp(a, 14), Ui.dp(a, 14));
        TextView cancel = configAction(a, "取消", dialog::dismiss);
        cancel.setGravity(Gravity.CENTER);
        footer.addView(cancel, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        TextView save = Ui.button(a, "连接并保存", true, null);
        footer.addView(save, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 2));
        sheet.addView(footer);
        dialog.setContentView(sheet);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        sheet.requestFocus();
        fetch.setOnClickListener(v -> {
            try {
                String endpoint = TokenDanceClient.normalizeEndpoint(urlInput.getText().toString());
                String entered = keyInput.getText().toString().trim();
                boolean useSaved = keyInput.getVisibility() != android.view.View.VISIBLE;
                String key = useSaved ? TokenDanceClient.draftKey(a, endpoint, "") : entered;
                fetch.setEnabled(false);
                fetch.setAlpha(.65f);
                fetch.setText("正在获取模型…");
                TokenDanceClient.fetchModels(endpoint, key, new TokenDanceClient.ModelsCallback() {
                    private boolean restoreButton() {
                        if (a.isFinishing() || a.isDestroyed() || !dialog.isShowing()) return false;
                        fetch.setEnabled(true);
                        fetch.setAlpha(1f);
                        fetch.setText("获取在线模型");
                        try {
                            return endpoint.equals(TokenDanceClient.normalizeEndpoint(urlInput.getText().toString()))
                                && useSaved == (keyInput.getVisibility() != android.view.View.VISIBLE)
                                && entered.equals(keyInput.getText().toString().trim());
                        } catch (IllegalArgumentException ignored) {
                            return false;
                        }
                    }

                    @Override public void onModels(java.util.List<String> models) {
                        if (restoreButton()) chooseModel(a, modelInput, "在线对话模型", models.toArray(new String[0]));
                    }

                    @Override public void onError(String message) {
                        if (restoreButton()) a.toast(message + "。也可选择预设模型或手动填写。");
                    }
                });
            } catch (IllegalArgumentException e) {
                urlInput.setError(e.getMessage());
            }
        });
        save.setOnClickListener(w -> {
            String endpoint;
            try {
                endpoint = TokenDanceClient.normalizeEndpoint(urlInput.getText().toString());
            } catch (IllegalArgumentException e) {
                urlInput.setError(e.getMessage());
                return;
            }
            String model = modelInput.getText().toString().trim();
            if (!TokenDanceClient.isChatModel(model)) {
                modelInput.setError("请输入有效的对话模型 ID");
                return;
            }
            boolean enteredKey = keyInput.getVisibility() == android.view.View.VISIBLE;
            String key = enteredKey ? keyInput.getText().toString().trim() : TokenDanceClient.draftKey(a, endpoint, "");
            if (key.isEmpty()) {
                if (enteredKey) keyInput.setError("请输入 API Key");
                else a.toast("当前网关需要输入新的 API Key");
                return;
            }
            Dialog progress = AiDialogs.loading(a, "正在连接模型", model, false);
            TokenDanceClient.connect(a.getApplicationContext(), endpoint, key, model, new TokenDanceClient.TestCallback() {
                @Override public void onSuccess(long latencyMs) {
                    if (a.isDestroyed() || a.isFinishing()) return;
                    progress.dismiss();
                    dialog.dismiss();
                    a.show(3);
                    a.toast("已连接 " + model + " · " + latencyMs + " ms");
                }

                @Override public void onError(String message) {
                    if (a.isDestroyed() || a.isFinishing()) return;
                    progress.dismiss();
                    new AiDialogs(a).setTitle("连接未完成").setMessage(message)
                        .setNegativeButton("返回配置", null)
                        .setPositiveButton("仅保存配置", (failure, which) -> {
                            try {
                                TokenDanceClient.saveConfiguration(a, endpoint, model, key);
                                keyInput.setText("");
                                dialog.dismiss();
                                a.show(3);
                                a.toast("配置已加密保存，可以单独尝试录音转写");
                            } catch (Exception error) {
                                a.toast("密钥保存失败，请检查格式后重试");
                            }
                        }).show();
                }
            });
        });
        dialog.show();
        int availableWidth = a.getResources().getDisplayMetrics().widthPixels - Ui.dp(a, 28);
        window.setLayout(Math.min(availableWidth, Ui.dp(a, 460)), LayoutParams.WRAP_CONTENT);
    }

    private static void viewSavedKey(MainActivity activity) {
        String key = TokenDanceClient.getApiKey(activity);
        if (key.isEmpty()) {
            activity.toast("尚未保存 API Key");
            return;
        }

        LinearLayout content = Ui.col(activity);
        Ui.pad(content, 18);
        TextView value = Ui.text(activity, "••••••••••••", 15, Ui.INK, false);
        Ui.pad(value, 12);
        value.setBackground(Ui.shape(Ui.BG, Ui.dp(activity, 12)));
        content.addView(value);
        Ui.gap(content, 8);
        TextView reveal = Ui.button(activity, "显示密钥", false, null);
        reveal.setOnClickListener(view -> {
            boolean showing = value.getText().toString().equals(key);
            value.setText(showing ? "••••••••••••" : key);
            reveal.setText(showing ? "显示密钥" : "隐藏密钥");
        });
        content.addView(reveal);

        AlertDialog dialog = new AiDialogs(activity).setTitle("已保存的 API Key")
            .setView(Ui.scroll(activity, content))
            .setNegativeButton("关闭", null)
            .setPositiveButton("复制密钥", (view, which) -> copyKey(activity, key))
            .show();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    private static void copyKey(MainActivity activity, String key) {
        ClipboardManager clipboard = activity.getSystemService(ClipboardManager.class);
        if (clipboard == null) return;
        ClipData clip = ClipData.newPlainText("TokenDance API Key", key);
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
        clip.getDescription().setExtras(extras);
        clipboard.setPrimaryClip(clip);
        activity.toast("已复制 API Key");
    }

    private static EditText configInput(MainActivity a, String hint, String value) {
        EditText input = Ui.input(a, hint, value);
        input.setSingleLine(true);
        input.setMinHeight(Ui.dp(a, 46));
        input.setBackground(configSurface(a, 12, true));
        input.setOnFocusChangeListener((view, focused) -> {
            GradientDrawable background = configSurface(a, 12, !focused);
            if (focused) background.setStroke(Ui.dp(a, 1), Ui.accent);
            input.setBackground(background);
        });
        return input;
    }

    private static TextView configAction(MainActivity a, String title, Runnable action) {
        TextView button = Ui.button(a, title, false, action);
        button.setTextSize(13 * Ui.scale);
        button.setBackground(null);
        button.setGravity(Gravity.CENTER_VERTICAL);
        button.setMinHeight(Ui.dp(a, 44));
        button.setPadding(Ui.dp(a, 8), 0, Ui.dp(a, 8), 0);
        return button;
    }

    private static GradientDrawable configSurface(MainActivity a, int radius, boolean neutral) {
        return Ui.shape(neutral ? Ui.BG : (Ui.accent & 0x00ffffff) | 0x16000000, Ui.dp(a, radius));
    }

    private static void chooseModel(MainActivity a, EditText modelInput, String title, String[] models) {
        new AiDialogs(a).setTitle(title)
            .setItems(models, (dialog, index) -> modelInput.setText(models[index]))
            .setNegativeButton("取消", null).show();
    }

    /** 设置文档与复习的生成详略 */
    static void chooseStrength(MainActivity a) {
        String[] options = TokenDanceClient.STRENGTH_TITLES;
        int current = TokenDanceClient.getStrength(a);
        AiDialogs picker = new AiDialogs(a);
        picker.setTitle("生成详略")
            .setAdapter(picker.options(options, current), (d, which) -> {
                TokenDanceClient.prefs(a).edit().putInt("tokendance_strength", which).apply();
                d.dismiss();
                a.toast("已切换为" + options[which]);
                a.show(3);
            })
            .setNegativeButton("取消", null)
            .show();
    }

    /** 一键测试连接 */
    static void testConnection(MainActivity a) {
        String key = TokenDanceClient.getApiKey(a);
        if (key.isEmpty()) {
            configureTokenDance(a);
            return;
        }

        Dialog progress = AiDialogs.loading(a, "正在测试模型", TokenDanceClient.getModel(a), false);

        TokenDanceClient.testConnection(a, TokenDanceClient.getEndpoint(a), key, TokenDanceClient.getModel(a), new TokenDanceClient.TestCallback() {
            @Override public void onSuccess(long latencyMs) {
                if (a.isFinishing() || a.isDestroyed()) return;
                progress.dismiss();
                new AiDialogs(a)
                    .setTitle("模型测试通过")
                    .setMessage(TokenDanceClient.getModel(a) + "\n响应时间 " + latencyMs + " ms")
                    .setPositiveButton("完成", (d, w) -> a.show(3))
                    .show();
            }
            @Override public void onError(String message) {
                if (a.isFinishing() || a.isDestroyed()) return;
                progress.dismiss();
                a.show(3);
                AlertDialog.Builder builder = new AiDialogs(a)
                    .setTitle("连接未完成")
                    .setMessage(message)
                    .setPositiveButton("重试", (d, w) -> testConnection(a))
                    .setNegativeButton("稍后", null);
                if (message.contains("HTTP 402")) {
                    builder.setNeutralButton("前往充费", (d, w) -> showRechargeDialog(a));
                }
                builder.show();
            }
        });
    }
}

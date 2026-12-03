package com.keji.notes;

import android.annotation.SuppressLint;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.net.Uri;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** Opens the key portal above the current configuration form. */
final class KeyPortalDialog {
    private KeyPortalDialog() {}

    @SuppressLint("SetJavaScriptEnabled")
    static void show(MainActivity activity) {
        Dialog portal = new Dialog(activity, android.R.style.Theme_Material_Light_NoActionBar);
        LinearLayout root = Ui.col(activity);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(Color.WHITE);

        LinearLayout toolbar = Ui.row(activity);
        Ui.pad(toolbar, 12);
        toolbar.addView(Ui.button(activity, "‹ 返回配置", false, portal::dismiss));
        TextView host = Ui.text(activity, "tokendance.space", 13, Ui.INK, true);
        host.setPaddingRelative(Ui.dp(activity, 12), 0, 0, 0);
        toolbar.addView(host, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(toolbar);

        ProgressBar progress = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(ColorStateList.valueOf(Ui.accent));
        root.addView(progress, new LinearLayout.LayoutParams(-1, Ui.dp(activity, 3)));

        WebView web;
        try {
            web = new WebView(activity);
        } catch (RuntimeException unavailable) {
            activity.toast("系统网页组件不可用，请更新 Android System WebView");
            return;
        }
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));

        TextView retry = Ui.button(activity, "网页加载失败 · 重试", false, web::reload);
        retry.setVisibility(View.GONE);
        root.addView(retry);

        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSupportMultipleWindows(false);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);

        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                boolean blocked = !isHttps(request.getUrl());
                if (blocked && request.isForMainFrame()) activity.toast("此链接无法在课拾内打开");
                return blocked;
            }

            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                Uri location = Uri.parse(url);
                if (!isHttps(location)) {
                    view.stopLoading();
                    retry.setVisibility(View.VISIBLE);
                    return;
                }
                host.setText(location.getHost());
                retry.setVisibility(View.GONE);
            }

            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) retry.setVisibility(View.VISIBLE);
            }

            @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
                if (request.isForMainFrame()) retry.setVisibility(View.VISIBLE);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView view, int value) {
                progress.setProgress(value);
                progress.setVisibility(value == 100 ? View.INVISIBLE : View.VISIBLE);
            }
        });

        portal.setContentView(root);
        portal.setOnDismissListener(dialog -> {
            web.stopLoading();
            root.removeView(web);
            web.destroy();
        });
        portal.show();
        portal.getWindow().setLayout(-1, -1);
        portal.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        web.loadUrl(TokenDanceClient.URL_KEY_PORTAL);
    }

    private static boolean isHttps(Uri uri) {
        return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null;
    }
}

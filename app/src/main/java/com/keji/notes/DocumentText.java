package com.keji.notes;

import java.util.regex.Pattern;

final class DocumentText {
    private static final Pattern WORD_STATUS = Pattern.compile(
        "(?m)^\\h*(?:以\\h*)?简体中文\\h*[(（]\\h*中国大陆\\h*[)）]\\h*辅助功能\\h*[:：]"
            + "\\h*(?:调查\\h*(?:\\R\\h*)?样式|调查|检查|审阅|良好|需要检查|未发现问题)"
            + "\\h*(?:\\R|\\z)");

    static String withoutStatusText(String text) {
        return WORD_STATUS.matcher(text).replaceAll("");
    }
}

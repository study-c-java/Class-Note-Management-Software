package com.keji.notes;

import java.util.regex.Pattern;

final class DocumentText {
    private static final Pattern LANGUAGE_STATUS = Pattern.compile(
        "(?:以\\h*)?(?:简\\h*)?(?:体\\h*)?(?:中\\h*)?文\\h*[(（]\\h*中\\h*国\\h*大\\h*陆\\h*[)）]?");
    private static final Pattern LANGUAGE_STATUS_LINE = Pattern.compile("(?m)^\\h*" + LANGUAGE_STATUS + "\\h*(?:\\R|\\z)");
    static final Pattern STATUS_CLOCK = Pattern.compile("(?:[01]?\\d|2[0-3])\\h*[:：]\\h*[0-5]\\d(?:\\h*[-–—−－])?");
    static final Pattern STATUS_DATE = Pattern.compile("\\d{4}[./年-]\\d{1,2}[./月-][0-9Il丨]{1,2}日?");
    private static final Pattern STATUS_YEAR = Pattern.compile("(?:19|20)\\d{2}(?:年|[./-]\\d{1,2}[./-]?)?");
    private static final Pattern STATUS_ZOOM = Pattern.compile("\\d{1,3}\\h*[%％]\\h*[<＜>＞:：]?");
    private static final Pattern STATUS_FIELDS = Pattern.compile(
        "(?<clock>" + STATUS_CLOCK + ")(?:\\h+(?<date>" + STATUS_DATE + "))?"
            + "|(?<firstDate>" + STATUS_DATE + ")(?:\\h+(?<afterDate>" + STATUS_CLOCK + "))?"
            + "|(?<zoom>" + STATUS_ZOOM + ")(?:\\h+(?<afterZoom>" + STATUS_CLOCK + "))?"
            + "|(?<year>" + STATUS_YEAR + ")");
    private static final Pattern STATUS_ICON = Pattern.compile("(?i)(?:PCL|回|圆\\h*豆|中|令\\h*x|[□■▣<>＜＞])");
    private static final Pattern STATUS_ACTIONS = Pattern.compile(
        "^[•▪■●*-]?\\h*[口□]?\\h*批\\h*注\\h*[白口□/／|｜]?\\h*共\\h*享[。.]?$");
    private static final Pattern UPGRADE_NOTIFICATION = Pattern.compile("安\\h*升级计划");
    private static final Pattern OCR_NOTE = Pattern.compile("[（(]\\h*(?:原文(?:作|误作|疑为)|OCR(?:识别|疑似))[^）)\\r\\n]{0,90}[）)]");
    private static final Pattern STATUS_COMMENT = Pattern.compile(
        "(?m)(^|[。！？!?][\\h]*)(?:原文(?:末尾|底部|开头|中的?)|(?:截图|图片)(?:末尾|底部|顶部|中的?))"
            + "[^。！？!?\\r\\n]{0,48}(?:状态栏|界面状态|时间信息|日期信息|工具栏|缩放比例|系统时间)"
            + "[^。！？!?\\r\\n]{0,40}(?:不属于(?:正文|原文|内容)|(?:已|应|可)?(?:忽略|省略|过滤|剔除|排除|删除)|"
            + "未纳入|未计入)[^。！？!?\\r\\n]{0,18}(?:[。！？!?]|$)");
    private static final Pattern GENERATED_DATE = Pattern.compile(
        "(?m)^\\h*(?:[-*]\\h+)?(?:\\*\\*)?(?:生成日期|生成时间|总结日期|总结时间|识别日期|识别时间)"
            + "[:：]\\h*(?:\\*\\*)?\\d{4}(?:[-./年])\\d{1,2}(?:[-./月])\\d{1,2}日?"
            + "(?:\\h+\\d{1,2}[:：]\\d{2}(?:[:：]\\d{2})?)?\\h*(?:\\R|\\z)");
    private static final Pattern WORD_STATUS = Pattern.compile(
        "(?m)^\\h*(?:以\\h*)?简体中文\\h*[(（]\\h*中国大陆\\h*[)）]\\h*辅助功能\\h*[:：]"
            + "\\h*(?:调查\\h*(?:\\R\\h*)?样式|调查|检查|审阅|良好|需要检查|未发现问题)"
            + "\\h*(?:\\R|\\z)");

    static String withoutStatusText(String text) {
        return WORD_STATUS.matcher(text).replaceAll("");
    }

    static String imageSourceText(String text) {
        String clean = LANGUAGE_STATUS_LINE.matcher(withoutStatusText(text)).replaceAll("").trim();
        var lines = java.util.Arrays.asList(clean.split("\\R", -1));
        int first = imageUiFooterStart(lines);
        if (first == lines.size()) return clean;
        return lines.subList(0, first).stream().filter(line -> !isRecognizedOverlay(line))
            .collect(java.util.stream.Collectors.joining("\n")).replaceAll("\n{3,}", "\n\n").trim();
    }

    static int imageUiFooterStart(java.util.List<String> lines) {
        boolean clock = false;
        boolean date = false;
        boolean year = false;
        boolean zoom = false;
        boolean toolbar = false;
        int first = lines.size();
        for (int i = lines.size() - 1; i >= 0; i--) {
            String line = lines.get(i).trim();
            // OCR can put several status fields on one line. Only accept whole fields.
            var fields = STATUS_FIELDS.matcher(line);
            if (fields.matches()) {
                clock |= fields.group("clock") != null || fields.group("afterDate") != null
                    || fields.group("afterZoom") != null;
                date |= fields.group("date") != null || fields.group("firstDate") != null;
                year |= fields.group("year") != null;
                zoom |= fields.group("zoom") != null;
            }
            else if (STATUS_ACTIONS.matcher(line).matches() || STATUS_ICON.matcher(line).matches()) toolbar = true;
            else if (!line.isEmpty()) break;
            first = i;
        }
        return clock && ((date && (zoom || toolbar)) || (zoom && (year || toolbar))) ? first : lines.size();
    }

    static boolean isRecognizedOverlay(String text) {
        String line = text.trim();
        return UPGRADE_NOTIFICATION.matcher(line).matches() || STATUS_ACTIONS.matcher(line).matches();
    }

    static boolean isImageLanguageStatus(String text) {
        return LANGUAGE_STATUS.matcher(text.trim()).matches();
    }

    static String imageSummaryBody(String text) {
        String clean = OCR_NOTE.matcher(text).replaceAll("");
        clean = STATUS_COMMENT.matcher(clean).replaceAll("$1");
        return imageSourceText(GENERATED_DATE.matcher(clean).replaceAll(""));
    }
}

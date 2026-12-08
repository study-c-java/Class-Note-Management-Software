package com.keji.notes;

import org.json.JSONObject;

final class ImageSummary {
    private ImageSummary() {}

    static String displayContent(DataStore store, JSONObject document) {
        String body = DocumentText.withoutStatusText(document.optString("content"));
        if (!document.optString("image_text_source_id").isEmpty() || extractionSource(store, document) != null) {
            return DocumentText.imageSourceText(body);
        }
        if (!body.startsWith(MainActivity.MATERIAL_SOURCE_PREFIX)) return body;
        String separator = "\n\n" + TokenDanceClient.IMAGE_SOURCE_HEADING + "\n";
        int start = body.indexOf("\n\n");
        int end = start < 0 ? -1 : body.indexOf(separator, start + 2);
        if (end < 0) return body;
        String summary = DocumentText.imageSummaryBody(TokenDanceClient.finalChatAnswer(body.substring(start + 2, end)));
        String source = ImageText.correctOcrPhrases(DocumentText.imageSourceText(body.substring(end + separator.length())));
        return body.substring(0, start + 2) + summary + separator + source;
    }

    static JSONObject extractionSource(DataStore store, JSONObject document) {
        if (document == null) return null;
        String sourceId = document.optString("image_text_source_id");
        if (!sourceId.isEmpty()) {
            JSONObject source = store.material(sourceId);
            return source != null && "图片".equals(source.optString("type")) ? source : null;
        }
        String id = document.optString("id");
        if (id.isEmpty()) return null;
        for (int i = 0; i < store.materials.length(); i++) {
            JSONObject material = store.materials.optJSONObject(i);
            if ("图片".equals(material.optString("type")) && id.equals(material.optString("image_text_doc"))) return material;
        }
        return null;
    }

    static JSONObject source(DataStore store, JSONObject document) {
        if (document == null) return null;
        String id = document.optString("source_image_id");
        if (!id.isEmpty()) {
            JSONObject linked = store.material(id);
            return linked != null && "图片".equals(linked.optString("type")) ? linked : null;
        }
        String content = document.optString("content");
        if (DocumentActivity.imageSummaryText(content).isEmpty()) return null;
        int titleEnd = content.indexOf("\n\n");
        String title = content.substring(MainActivity.MATERIAL_SOURCE_PREFIX.length(), titleEnd);
        String separator = "\n\n" + TokenDanceClient.IMAGE_SOURCE_HEADING + "\n";
        String recognized = content.substring(content.indexOf(separator, titleEnd + 2) + separator.length()).trim();
        JSONObject match = null;
        for (int i = 0; i < store.materials.length(); i++) {
            JSONObject item = store.materials.optJSONObject(i);
            if (!"图片".equals(item.optString("type")) || !title.equals(item.optString("title"))) continue;
            String original = item.optString("recognized_text").trim();
            if (!original.isEmpty() && (original.equals(recognized) || recognized.startsWith(original + "\n\n"))) {
                if (match != null) return null;
                match = item;
            }
        }
        return match;
    }

    static JSONObject latest(DataStore store, JSONObject image) {
        String id = image.optString("id");
        JSONObject saved = store.material(image.optString("image_summary_doc"));
        if (saved != null && id.equals(saved.optString("source_image_id"))) return saved;
        for (int i = store.materials.length() - 1; i >= 0; i--) {
            JSONObject doc = store.materials.optJSONObject(i);
            if (!"文档".equals(doc.optString("type"))) continue;
            JSONObject source = source(store, doc);
            if (source != null && id.equals(source.optString("id"))) return doc;
        }
        return null;
    }

    static JSONObject save(DataStore store, JSONObject image, JSONObject previous, String answer) {
        String title = image.optString("title");
        String content = MainActivity.MATERIAL_SOURCE_PREFIX + title + "\n\n" + answer;
        JSONObject old = previous == null ? null : store.material(previous.optString("id"));
        JSONObject doc = old != null && old.optString("content").equals(previous.optString("content")) ? old
            : store.add(image.optString("course"), "文档", title + " · 总结", content, "");
        DataStore.put(doc, "content", content);
        DataStore.put(doc, "source_image_id", image.optString("id"));
        DataStore.put(image, "image_summary_doc", doc.optString("id"));
        DataStore.put(doc, "date", java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm")));
        store.save();
        return doc;
    }
}

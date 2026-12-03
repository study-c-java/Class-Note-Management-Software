package com.keji.notes;

import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.json.JSONArray;
import org.json.JSONObject;

final class LocalBackup {
    private static final String MANIFEST = "keshi.json";
    private static final String FORMAT = "keshi-backup";
    static final String GENERATION = "localDataGeneration";
    private static final int VERSION = 1;
    private static final int MAX_MANIFEST_BYTES = 32 * 1024 * 1024;
    private static final Set<String> TEXT_OPTIONS = new HashSet<>(Arrays.asList(
        "semester", "reviewSource", "reviewGenerated", "reviewChecks", ReviewProgress.KEY,
        ReviewChecklists.KEY, ReviewChecklists.ACTIVE));
    private static final Set<String> INT_OPTIONS = new HashSet<>(Arrays.asList(
        "accent", "gridDays", "rowHeight", "gridBg", "tokendance_strength"));
    private static final Set<String> DATA_KEYS = new HashSet<>(Arrays.asList(
        "initialized", "courses", "semesters", "materials", ChatHistoryStore.KEY_SESSIONS, GENERATION));

    static void write(OutputStream output, SharedPreferences preferences, String chatHistory, File mediaRoot)
            throws Exception {
        Map<String, ?> snapshot = preferences.getAll();
        JSONObject options = new JSONObject();
        for (Map.Entry<String, ?> entry : snapshot.entrySet()) {
            if (isOption(entry.getKey())) options.put(entry.getKey(), entry.getValue());
        }
        JSONArray materials = new JSONArray((String) snapshot.get("materials"));
        Map<String, File> attachments = new LinkedHashMap<>();
        for (int i = 0; i < materials.length(); i++) {
            JSONObject material = materials.getJSONObject(i);
            String path = material.optString("path");
            if (path.isEmpty()) continue;
            File file = mediaFile(mediaRoot, path);
            if (file == null || !file.isFile() || file.length() == 0) {
                throw new IOException("找不到原始文件 · " + material.optString("title"));
            }
            String entry = entryName(i);
            attachments.put(entry, file);
            material.put("path", entry).put("backupBytes", file.length());
        }
        JSONObject manifest = new JSONObject().put("format", FORMAT).put("version", VERSION)
            .put("courses", new JSONArray((String) snapshot.get("courses"))).put("materials", materials)
            .put("semesters", new JSONArray((String) snapshot.get("semesters")))
            .put("chats", new JSONArray(chatHistory)).put("options", options);
        byte[] metadata = manifest.toString().getBytes(StandardCharsets.UTF_8);
        if (metadata.length > MAX_MANIFEST_BYTES) throw new IOException("备份中的文本数据太大");
        try (ZipOutputStream zip = new ZipOutputStream(output)) {
            zip.putNextEntry(new ZipEntry(MANIFEST));
            zip.write(metadata);
            zip.closeEntry();
            for (int i = 0; i < materials.length(); i++) {
                JSONObject material = materials.getJSONObject(i);
                String path = material.optString("path");
                File attachment = attachments.get(path);
                if (attachment == null) continue;
                zip.putNextEntry(new ZipEntry(path));
                try (InputStream file = new FileInputStream(attachment)) {
                    long length = material.getLong("backupBytes");
                    if (copy(file, zip, length) != length) throw new IOException("备份期间附件发生变化");
                }
                zip.closeEntry();
            }
        }
    }

    static Restore prepare(InputStream input, File mediaRoot) throws Exception {
        File staging = new File(mediaRoot, "restore-" + UUID.randomUUID());
        Set<File> stagedFiles = new HashSet<>();
        JSONObject manifest;
        try (ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry first = zip.getNextEntry();
            if (first == null || !MANIFEST.equals(first.getName())) throw invalid();
            ByteArrayOutputStream metadata = new ByteArrayOutputStream();
            copy(zip, metadata, MAX_MANIFEST_BYTES);
            manifest = new JSONObject(metadata.toString(StandardCharsets.UTF_8.name()));
            if (!FORMAT.equals(manifest.optString("format")) || manifest.optInt("version") != VERSION) throw invalid();
            JSONArray courses = manifest.getJSONArray("courses");
            JSONArray semesters = manifest.getJSONArray("semesters");
            JSONArray materials = manifest.getJSONArray("materials");
            JSONArray chats = manifest.getJSONArray("chats");
            JSONObject options = manifest.getJSONObject("options");
            validateRecords(courses);
            validateRecords(semesters);
            validateRecords(materials);
            validateRecords(chats);
            if (semesters.length() == 0) throw invalid();
            for (int i = 0; i < semesters.length(); i++) LocalDate.parse(semesters.getJSONObject(i).getString("start"));
            for (int i = 0; i < chats.length(); i++) validateRecords(chats.getJSONObject(i).getJSONArray("messages"));
            validateOptions(options);

            for (int i = 0; i < materials.length(); i++) {
                JSONObject material = materials.getJSONObject(i);
                String path = material.optString("path");
                if (path.isEmpty()) continue;
                long size = material.getLong("backupBytes");
                ZipEntry attachment = zip.getNextEntry();
                if (!entryName(i).equals(path) || size <= 0 || attachment == null || attachment.isDirectory()
                        || !path.equals(attachment.getName())) throw invalid();
                if (!staging.isDirectory() && !staging.mkdirs()) throw new IOException("无法创建恢复目录");
                File file = new File(staging, i + ".media");
                stagedFiles.add(file);
                try (OutputStream destination = new FileOutputStream(file)) {
                    if (copy(zip, destination, size) != size) throw invalid();
                }
                material.put("path", file.getAbsolutePath());
                material.remove("backupBytes");
            }
            if (zip.getNextEntry() != null) throw invalid();
        } catch (Exception error) {
            discard(staging, stagedFiles);
            throw error;
        }
        return new Restore(mediaRoot, staging, stagedFiles, manifest);
    }

    static final class Restore implements AutoCloseable {
        private final File mediaRoot;
        private final File staging;
        private final Set<File> stagedFiles;
        private final JSONObject manifest;
        private boolean committed;

        private Restore(File mediaRoot, File staging, Set<File> stagedFiles, JSONObject manifest) {
            this.mediaRoot = mediaRoot;
            this.staging = staging;
            this.stagedFiles = stagedFiles;
            this.manifest = manifest;
        }

        void apply(SharedPreferences preferences) throws Exception {
            JSONObject options = manifest.getJSONObject("options");
            Map<String, ?> previous = preferences.getAll();
            Set<File> oldFiles = previousFiles(mediaRoot, preferences.getString("materials", "[]"));
            SharedPreferences.Editor edit = preferences.edit();
            for (String key : previous.keySet()) if (isOption(key)) edit.remove(key);
            for (java.util.Iterator<String> keys = options.keys(); keys.hasNext();) {
                String key = keys.next();
                if (isOption(key)) set(edit, key, options.get(key));
            }
            edit.putBoolean("initialized", true).putString("courses", manifest.getJSONArray("courses").toString())
                .putString("semesters", manifest.getJSONArray("semesters").toString())
                .putString("materials", manifest.getJSONArray("materials").toString())
                .putString(ChatHistoryStore.KEY_SESSIONS, manifest.getJSONArray("chats").toString())
                .putString(GENERATION, UUID.randomUUID().toString());
            if (!edit.commit()) {
                SharedPreferences.Editor rollback = preferences.edit();
                Set<String> changed = new HashSet<>(previous.keySet());
                changed.addAll(preferences.getAll().keySet());
                for (String key : changed) {
                    if (isOption(key) || DATA_KEYS.contains(key)) {
                        rollback.remove(key);
                        if (previous.containsKey(key)) set(rollback, key, previous.get(key));
                    }
                }
                rollback.commit();
                throw new IOException("无法写入恢复数据，请检查剩余存储空间");
            }
            committed = true;
            for (File old : oldFiles) {
                if (old.delete() && old.getParentFile().getName().startsWith("restore-")) old.getParentFile().delete();
            }
        }

        @Override public void close() {
            if (!committed) discard(staging, stagedFiles);
        }
    }

    private static void discard(File staging, Set<File> files) {
        for (File file : files) file.delete();
        staging.delete();
    }

    private static void validateRecords(JSONArray records) throws Exception {
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < records.length(); i++) {
            String id = records.getJSONObject(i).getString("id");
            if (id.isEmpty() || !ids.add(id)) throw invalid();
        }
    }

    private static void validateOptions(JSONObject options) throws Exception {
        for (java.util.Iterator<String> keys = options.keys(); keys.hasNext();) {
            String key = keys.next();
            Object value = options.get(key);
            if ((TEXT_OPTIONS.contains(key) || key.startsWith("slots_")) && !(value instanceof String)) throw invalid();
            if (INT_OPTIONS.contains(key) && !(value instanceof Integer)) throw invalid();
        }
        if (options.has("font")) {
            double font = options.getDouble("font");
            if (!(font >= 0.75 && font <= 1.75)) throw invalid();
            options.put("font", font);
        }
        int columns = options.optInt("gridDays", 7);
        int height = options.optInt("rowHeight", 86);
        if ((columns != 5 && columns != 7) || height < 1 || height > 200) throw invalid();
    }

    private static boolean isOption(String key) {
        return TEXT_OPTIONS.contains(key) || INT_OPTIONS.contains(key) || "font".equals(key) || key.startsWith("slots_");
    }

    private static void set(SharedPreferences.Editor edit, String key, Object value) {
        if (value instanceof String) edit.putString(key, (String) value);
        else if (value instanceof Boolean) edit.putBoolean(key, (Boolean) value);
        else if (value instanceof Integer) edit.putInt(key, (Integer) value);
        else if (value instanceof Number) edit.putFloat(key, ((Number) value).floatValue());
    }

    private static Set<File> previousFiles(File root, String savedMaterials) throws Exception {
        Set<File> files = new HashSet<>();
        JSONArray materials = new JSONArray(savedMaterials);
        for (int i = 0; i < materials.length(); i++) {
            String path = materials.getJSONObject(i).optString("path");
            File file = mediaFile(root, path);
            if (file != null && file.isFile()) files.add(file);
        }
        return files;
    }

    private static File mediaFile(File root, String path) throws IOException {
        if (path.isEmpty()) return null;
        File file = new File(path).getCanonicalFile();
        return file.getPath().startsWith(root.getCanonicalPath() + File.separator) ? file : null;
    }

    private static String entryName(int index) {
        return "media/" + index;
    }

    private static long copy(InputStream input, OutputStream output, long limit) throws IOException {
        byte[] buffer = new byte[32 * 1024];
        long total = 0;
        for (int count; (count = input.read(buffer)) != -1;) {
            total += count;
            if (total > limit) throw invalid();
            output.write(buffer, 0, count);
        }
        return total;
    }

    private static IOException invalid() {
        return new IOException("备份格式有误或文件不完整");
    }
}

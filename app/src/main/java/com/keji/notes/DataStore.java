package com.keji.notes;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;
import java.time.LocalDate;

/** Local prototype repository. All user-created data persists across launches. */
public final class DataStore {
    final SharedPreferences prefs;
    public JSONArray courses, materials, semesters;
    public DataStore(Context context) {
        this(context,"keji");
    }
    DataStore(Context context,String namespace) {
        prefs = context.getSharedPreferences(namespace, Context.MODE_PRIVATE);
        courses = read("courses"); materials = read("materials"); semesters=read("semesters");
        if(semesters.length()==0){
            LocalDate now=LocalDate.now(); int year=now.getMonthValue()>=8?now.getYear():now.getYear()-1;
            LocalDate start=LocalDate.of(year,9,7);start=start.minusDays(start.getDayOfWeek().getValue()-1);
            semesters.put(object("id","default","name",year+"–"+(year+1)+" 学年 · 秋季","start",start.toString(),"weeks","20"));
        }
        if (!prefs.getBoolean("initialized", false)) {
            course("高等数学", "周一 08:00–09:40", "教学楼 A · 302", "陈老师");
            course("大学英语", "周二 10:00–11:40", "教学楼 B · 205", "李老师");
            course("程序设计基础", "周三 14:00–15:40", "实验楼 · 401", "王老师");
            add(courses.optJSONObject(0).optString("id"), "文档", "导数与微分 · 示例笔记", "【示例内容】\n导数描述函数的瞬时变化率。\n复习重点：导数定义、求导法则、复合函数求导。\n练习：用定义求 f(x)=x² 的导数。", "");
            add(courses.optJSONObject(0).optString("id"), "文档", "导数知识结构 · 示例", "导数与微分\n\n一、导数定义\n理解平均变化率、极限与瞬时变化率。\n\n二、求导法则\n掌握四则运算与复合函数求导。\n\n三、几何应用\n利用导数计算切线斜率。", "");
            prefs.edit().putBoolean("initialized", true).apply();
        }
        // Non-destructive upgrade: keep previous notes and convert old text maps to documents.
        for(int i=0;i<materials.length();i++) {
            JSONObject m=materials.optJSONObject(i);
            if(m.optString("type").equals("思维导图"))put(m,"type","文档");
            RecordingTranscript.migrateDocument(m);
            if(m.optString("date","").startsWith("10-22"))put(m,"date",new SimpleDateFormat("MM-dd HH:mm",Locale.CHINA).format(new Date()));
        }
        for (int i = 0; i < materials.length(); i++) {
            JSONObject source = materials.optJSONObject(i);
            String documentId = source.optString("transcript_doc");
            if (documentId.isEmpty()) continue;
            JSONObject document = material(documentId);
            if (document == null) clearTranscript(source);
            else RecordingTranscript.reflowGenerated(source, document);
        }
        for(int i=0;i<courses.length();i++){
            JSONObject c=courses.optJSONObject(i);
            if(!c.has("semester")){
                put(c,"semester","default");put(c,"day",String.valueOf(i%5+1));put(c,"first",i==1?"3":i==2?"6":"1");put(c,"last",i==1?"4":i==2?"7":"2");
                put(c,"fromWeek","1");put(c,"toWeek","20");put(c,"color",new String[]{"#338C82","#B66455","#7560DB"}[i%3]);
            }
        }
        save();
    }
    private JSONArray read(String key) { try { return new JSONArray(prefs.getString(key, "[]")); } catch (Exception e) { return new JSONArray(); } }
    public void save() { prefs.edit().putString("courses", courses.toString()).putString("materials", materials.toString()).putString("semesters",semesters.toString()).apply(); }
    public static void put(JSONObject obj,String key,String value){try{obj.put(key,value);}catch(Exception e){throw new IllegalStateException(e);}}
    JSONObject courseForId(String id) {
        for (int index = 0; index < courses.length(); index++) {
            JSONObject course = courses.optJSONObject(index);
            if (course != null && course.optString("id").equals(id)) return course;
        }
        return null;
    }
    boolean removeCourse(String id) {
        for (int i = 0; i < courses.length(); i++) {
            if (!id.equals(courses.optJSONObject(i).optString("id"))) continue;
            courses.remove(i);
            for (int index = 0; index < materials.length(); index++) {
                JSONObject material = materials.optJSONObject(index);
                if (id.equals(material.optString("course"))) put(material, "course", "");
            }
            save();
            return true;
        }
        return false;
    }
    public JSONObject material(String id){for(int i=0;i<materials.length();i++)if(materials.optJSONObject(i).optString("id").equals(id))return materials.optJSONObject(i);return null;}
    JSONObject recordingForTranscript(String id) {
        if (id == null || id.isEmpty()) return null;
        for (int i = 0; i < materials.length(); i++) {
            JSONObject item = materials.optJSONObject(i);
            if ("录音".equals(item.optString("type")) && id.equals(item.optString("transcript_doc"))) return item;
        }
        return null;
    }

    JSONObject recordingForDocument(String id) {
        JSONObject transcriptSource = recordingForTranscript(id);
        if (transcriptSource != null) return transcriptSource;
        JSONObject doc = material(id);
        if (doc == null) return null;
        String linked = doc.optString("recording_source_id");
        if (!linked.isEmpty()) {
            JSONObject recording = material(linked);
            return recording != null && "录音".equals(recording.optString("type")) ? recording : null;
        }
        String body = doc.optString("content");
        String title = doc.optString("title");
        if (!title.endsWith(" · 总结") || !body.contains("\n\n原始转写\n")) return null;
        JSONObject match = null;
        for (int i = 0; i < materials.length(); i++) {
            JSONObject item = materials.optJSONObject(i);
            String sourceTitle = item.optString("title");
            if ("录音".equals(item.optString("type")) && item.optString("course").equals(doc.optString("course"))
                    && title.equals(sourceTitle + " · 总结")
                    && body.startsWith(MainActivity.MATERIAL_SOURCE_PREFIX + sourceTitle + "\n\n")) {
                if (match != null) return null;
                match = item;
            }
        }
        return match;
    }
    void removeMaterial(int index) {
        String id = materials.optJSONObject(index).optString("id");
        materials.remove(index);
        for (int i = 0; i < materials.length(); i++) {
            JSONObject source = materials.optJSONObject(i);
            if (id.equals(source.optString("transcript_doc"))) clearTranscript(source);
        }
    }
    private static void clearTranscript(JSONObject source) {
        source.remove("transcript_doc");
        source.remove("transcript");
    }
    public JSONObject semester(){String selected=prefs.getString("semester","default");for(int i=0;i<semesters.length();i++)if(semesters.optJSONObject(i).optString("id").equals(selected))return semesters.optJSONObject(i);return semesters.optJSONObject(0);}
    public String slots(){return prefs.getString("slots_"+semester().optString("id"),"08:00-08:45\n08:50-09:35\n09:55-10:40\n10:45-11:30\n11:35-12:20\n13:00-13:45\n13:50-14:35\n14:50-15:35\n15:40-16:25\n16:40-17:25\n19:00-19:45\n19:50-20:35");}
    public static JSONObject object(String... pairs) {
        JSONObject obj = new JSONObject();
        try { for (int i=0; i<pairs.length; i+=2) obj.put(pairs[i], pairs[i+1]); } catch (Exception e) { throw new IllegalStateException(e); }
        return obj;
    }
    public void course(String name, String time, String place, String teacher) {
        courses.put(object("id", UUID.randomUUID().toString(), "name", name, "time", time, "place", place, "teacher", teacher)); save();
    }
    public JSONObject add(String course, String type, String title, String content, String path) {
        if (title.trim().isEmpty() && ("录音".equals(type) || "图片".equals(type))) {
            title = defaultMediaName(type, "");
        }
        JSONObject material = object("id", UUID.randomUUID().toString(), "course", course, "type", type,
            "title", title, "content", content, "path", path,
            "date", new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date()));
        materials.put(material);
        save();
        return material;
    }

    String defaultMediaName(String type, String currentId) {
        String prefix = "图片".equals(type) ? "照片" : "录音";
        java.util.Set<String> used = new java.util.HashSet<>();
        for (int index = 0; index < materials.length(); index++) {
            JSONObject item = materials.optJSONObject(index);
            if (item != null && type.equals(item.optString("type")) && !currentId.equals(item.optString("id"))) {
                used.add(item.optString("title"));
            }
        }
        int number = 1;
        while (used.contains(prefix + " " + number) || used.contains(prefix + number)) number++;
        return prefix + " " + number;
    }
    public String courseName(String id) {
        for (int i=0; i<courses.length(); i++) if(courses.optJSONObject(i).optString("id").equals(id)) return courses.optJSONObject(i).optString("name");
        return "未分类";
    }
    public int count(String course) { int n=0; for(int i=0;i<materials.length();i++) if(materials.optJSONObject(i).optString("course").equals(course)) n++; return n; }
    public String allText() {
        StringBuilder out = new StringBuilder();
        for(int i=0;i<materials.length();i++) { JSONObject m=materials.optJSONObject(i); if(m.optString("type").equals("文档"))out.append(m.optString("title")).append('\n').append(m.optString("content")).append("\n\n"); }
        return out.toString();
    }
}

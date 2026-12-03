package com.keji.notes;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;
import java.io.*;
import java.lang.ref.WeakReference;
import java.util.*;

public class MainActivity extends Activity {
    static final String MATERIAL_SOURCE_PREFIX = "原始资料：";
    DataStore store;
    LinearLayout root, body, navigation;
    private static final int PICK_SPEECH_MODEL = 70;
    private static final int CREATE_BACKUP = 71;
    private static final int OPEN_BACKUP = 72;
    private static final int PICK_ENGLISH_SPEECH_MODEL = 73;
    private static final int PICK_SHERPA_MODELS = 74;
    private static final int RECORD_MICROPHONE = 20;
    private static final int RECORD_NOTIFICATIONS = 21;
    private static BackupOperation backupOperation;
    private Dialog backupProgress;
    private ScrollView screenScroll;
    private String openMediaId = "";
    private int materialListScroll;
    private int courseListScroll;
    private int initialScroll;
    private boolean recordsOpen;
    private int recordsFilter;
    private int recordsReturnScroll;
    private final Set<String> selectedMaterials = new LinkedHashSet<>();
    private final Map<String, Runnable> materialSelections = new LinkedHashMap<>();
    private boolean choosingMaterials;
    private LinearLayout materialSelectionBar;
    String pendingImportCourse="";
    int page=0;
    private HomeAiPanel homeAi;
    SettingsPage.Section settingsSection;
    private static final Set<String> mediaNotesInProgress = new HashSet<>();
    private TextView recordingStatus;
    final Handler handler=new Handler(Looper.getMainLooper());
    private final RecordingService.Listener recordingListener = this::updateRecording;
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!RecordingService.isRecording()) return;
            if (recordingStatus != null) {
                recordingStatus.setText("正在录音 · " + RecordingService.elapsedSeconds() + " 秒");
            }
            handler.postDelayed(this, 1000);
        }
    };
    String exportText="";
    boolean exportImage=false;
    private final RecordingPlayback playback = new RecordingPlayback(this);

    JSONObject currentDetailCourse = null;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE);
        android.content.res.Configuration config = getResources().getConfiguration();
        config.setLocale(Locale.SIMPLIFIED_CHINESE);
        getResources().updateConfiguration(config, getResources().getDisplayMetrics());
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        store=new DataStore(this);
        TimetablePage.sessionDate = java.time.LocalDate.now();
        store.prefs.edit().putString("calendarDate", TimetablePage.sessionDate.toString()).apply();
        if(state!=null){pendingPhoto=state.getString("pendingPhoto");exportText=state.getString("exportText","");exportImage=state.getBoolean("exportImage");pendingImportCourse=state.getString("importCourse","");}
        homeAi = new HomeAiPanel(this, getLastNonConfigurationInstance(), state);
        applyPreferences();
        if (state != null) {
            page = state.getInt("page");
            currentDetailCourse = store.courseForId(state.getString("detailCourse", ""));
            openMediaId = state.getString("openMediaId", "");
            materialListScroll = state.getInt("materialListScroll");
            courseListScroll = state.getInt("courseListScroll");
            initialScroll = state.getInt("screenScroll");
            recordsOpen = state.getBoolean("recordsOpen");
            recordsFilter = state.getInt("recordsFilter");
            recordsReturnScroll = state.getInt("recordsReturnScroll");
            String section = state.getString("settingsSection");
            if (section != null) settingsSection = SettingsPage.Section.valueOf(section);
        }
    }
    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); out.putInt("page",page); out.putString("pendingPhoto",pendingPhoto);out.putString("exportText",exportText);out.putBoolean("exportImage",exportImage);out.putString("importCourse",pendingImportCourse);homeAi.save(out);
        out.putString("detailCourse", currentDetailCourse == null ? "" : currentDetailCourse.optString("id"));
        out.putString("openMediaId", openMediaId);
        out.putInt("materialListScroll", materialListScroll);
        out.putInt("courseListScroll", courseListScroll);
        out.putInt("screenScroll", scrollPosition());
        out.putBoolean("recordsOpen", recordsOpen);
        out.putInt("recordsFilter", recordsFilter);
        out.putInt("recordsReturnScroll", recordsReturnScroll);
        if (settingsSection != null) out.putString("settingsSection", settingsSection.name());
    }
    void applyPreferences(){ Ui.scale=store.prefs.getFloat("font",1f); Ui.accent=store.prefs.getInt("accent",Ui.DEFAULT_ACCENT); }
    public void show(int index) {
        clearMaterialSelection();
        homeAi.detach();
        materialSelections.clear();
        openMediaId = "";
        recordsOpen = false;
        currentDetailCourse = null;
        page=index;
        root=Ui.col(this); root.setBackgroundColor(Ui.BG); root.setFitsSystemWindows(true); root.setFocusableInTouchMode(true); setContentView(root); root.requestFocus();
        LinearLayout container=Ui.col(this);
        container.setPadding(Ui.dp(this,16), Ui.dp(this,12), Ui.dp(this,16), Ui.dp(this,14));
        body=container;
        ScrollView scroll=Ui.scroll(this,container);
        screenScroll=scroll;
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        addPageHeader(index);
        switch(index){ case 0:home();break; case 1:courses();break; case 2:ReviewPage.render(this,body);break; default:SettingsPage.render(this,body); }
        Ui.divider(root);
        navigation=Ui.row(this); navigation.setBackgroundColor(Color.WHITE); navigation.setPadding(Ui.dp(this,8),Ui.dp(this,5),Ui.dp(this,8),Ui.dp(this,5));
        String[] names={"⌂\n首页","▦\n课程","✓\n复习","⚙\n设置"};
        for(int i=0;i<4;i++){ final int p=i; TextView tab=Ui.text(this,names[i],12,i==index?Ui.accent:Ui.MUTED,i==index);tab.setGravity(17);tab.setLineSpacing(0,1f);Ui.pad(tab,5);tab.setMinHeight(Ui.dp(this,48));tab.setSelected(i==index); if(i==index)tab.setBackground(Ui.shape(Ui.tint(),Ui.dp(this,12)));tab.setOnClickListener(v->{if(p==1&&page==1){TimetablePage.selectDate(this,java.time.LocalDate.now());toast("已同步到今天");}else{if(p==3)settingsSection=null;show(p);}});navigation.addView(tab,new LinearLayout.LayoutParams(0,-2,1)); }
        root.addView(navigation);
    }

    private void addPageHeader(int index) {
        LinearLayout header = Ui.row(this);
        String[] titles = {"课拾", "课程", "复习", "设置"};
        String title = titles[index];
        if (index == 0) {
            ImageView logo = new ImageView(this);
            logo.setImageResource(R.mipmap.keshi_launcher);
            LinearLayout.LayoutParams image = new LinearLayout.LayoutParams(Ui.dp(this, 38), Ui.dp(this, 38));
            image.setMarginEnd(Ui.dp(this, 10));
            header.addView(logo, image);
        }
        if (index == 3 && settingsSection != null) title = settingsSection.title;
        header.addView(Ui.text(this, title, 27, Ui.INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        if (index == 1) header.addView(Ui.button(this, "＋ 添加课程", true, this::newCourse));
        if (index == 3 && settingsSection != null) {
            header.addView(Ui.textAction(this, "‹ 设置", () -> openSettingsSection(null)));
        }
        body.addView(header);
        Ui.gap(body, 12);
    }

    void openSettingsSection(SettingsPage.Section section) {
        settingsSection = section;
        show(3);
    }

    void section(String title){ Ui.gap(body,8);body.addView(Ui.text(this,title,17,Ui.INK,true));Ui.gap(body,8); }
    void home(){
        LinearLayout capture = Ui.card(this);
        LinearLayout actions=Ui.row(this);
        addCaptureTile(actions, R.drawable.ic_capture_photo, "拍照", this::takePhoto);
        boolean recording = RecordingService.isRecording();
        addCaptureTile(actions, R.drawable.ic_capture_audio, recording ? "结束录音" : "录音", this::toggleRecording);
        addCaptureTile(actions, R.drawable.ic_capture_import, "导入", () -> pickCourse(this::openImport));
        capture.addView(actions);
        recordingStatus = null;
        if (recording) {
            recordingStatus = Ui.label(this, "正在录音 · " + RecordingService.elapsedSeconds() + " 秒");
            Ui.gap(capture, 8);
            capture.addView(recordingStatus);
        }
        Ui.addCard(body, capture);
        homeAi.show(body);
        LinearLayout recent = Ui.row(this);
        recent.addView(Ui.text(this, "最近记录", 17, Ui.INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        recent.addView(Ui.textAction(this, "查看全部记录 ›", this::openRecords));
        body.addView(recent);
        if(store.materials.length()==0)body.addView(Ui.label(this,"暂无记录"));
        for(int i=store.materials.length()-1;i>=Math.max(0,store.materials.length()-4);i--)materialCard(body,store.materials.optJSONObject(i));
    }

    private void addCaptureTile(LinearLayout row, int icon, String label, Runnable action) {
        LinearLayout tile = Ui.col(this);
        tile.setGravity(Gravity.CENTER);
        Ui.pad(tile, 8);
        tile.setMinimumHeight(Ui.dp(this, 66));
        tile.setBackground(Ui.shape(Ui.tint(), Ui.dp(this, 12)));
        ImageView image = new ImageView(this);
        image.setImageResource(icon);
        image.setColorFilter(Ui.accent);
        tile.addView(image, new LinearLayout.LayoutParams(Ui.dp(this, 23), Ui.dp(this, 23)));
        Ui.gap(tile, 3);
        TextView text = Ui.text(this, label, 13, Ui.accent, true);
        text.setGravity(Gravity.CENTER);
        tile.addView(text);
        tile.setOnClickListener(view -> action.run());
        tile.setContentDescription(icon == R.drawable.ic_capture_import ? "导入图片或录音" : label);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, -1, 1);
        if (row.getChildCount() > 0) size.setMarginStart(Ui.dp(this, 8));
        row.addView(tile, size);
    }
    void courses(){ TimetablePage.render(this,body); }
    void newCourse(){ TimetablePage.editCourse(this,null,null); }
    void courseDetail(JSONObject c){
        courseListScroll = scrollPosition();
        showCourseDetailPage(c);
    }

    void confirmCourseDeletion(JSONObject course) {
        String id = course.optString("id");
        new AlertDialog.Builder(this).setTitle("删除课程？")
            .setMessage("确定从课表删除「" + course.optString("name") + "」？相关文档、图片和录音会保留在未分类资料中。")
            .setNegativeButton("取消", null)
            .setPositiveButton("删除", (dialog, which) -> {
                int scrollY = currentDetailCourse == null ? scrollPosition() : courseListScroll;
                store = new DataStore(this);
                boolean removed = store.removeCourse(id);
                currentDetailCourse = null;
                renderCurrentScreen(scrollY);
                toast(removed ? "课程已删除" : "课程已不存在");
            }).show();
    }

    private void closeCourseDetail() {
        if (choosingMaterials) {
            clearMaterialSelection();
            return;
        }
        currentDetailCourse = null;
        renderCurrentScreen(courseListScroll);
    }
    void showCourseDetailPage(JSONObject c){
        clearMaterialSelection();
        currentDetailCourse = c;
        root=Ui.col(this); root.setBackgroundColor(Ui.BG); root.setFitsSystemWindows(true); setContentView(root);
        materialSelections.clear();

        // 顶部工具栏
        LinearLayout toolbar=Ui.row(this); Ui.pad(toolbar,12); toolbar.setBackgroundColor(Color.WHITE);
        toolbar.addView(Ui.button(this,"‹ 返回课表",false,this::closeCourseDetail));
        TextView titleBar=Ui.text(this,c.optString("name"),17,Ui.INK,true);
        titleBar.setGravity(Gravity.CENTER);
        toolbar.addView(titleBar,new LinearLayout.LayoutParams(0,-2,1));
        toolbar.addView(Ui.button(this,"删除课程",false,()->confirmCourseDeletion(c)));
        root.addView(toolbar);

        // 可滚动的长界面内容
        LinearLayout content=Ui.col(this); Ui.pad(content,18);
        body=content;
        ScrollView scroll=Ui.scroll(this,content);
        screenScroll=scroll;
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));

        // 1. 修改时间段与教室
        LinearLayout infoCard=Ui.card(this);
        infoCard.addView(Ui.text(this,"时间段与教室设置",18,Ui.INK,true)); Ui.gap(infoCard,6);
        infoCard.addView(Ui.label(this,"在此直接修改上课教室、教师及节次时间")); Ui.gap(infoCard,12);

        EditText nameInput=Ui.input(this,"课程名称",c.optString("name"));
        EditText placeInput=Ui.input(this,"上课教室 / 地点",c.optString("place"));
        EditText teacherInput=Ui.input(this,"任课老师",c.optString("teacher"));
        infoCard.addView(Ui.label(this,"课程名称")); infoCard.addView(nameInput);
        infoCard.addView(Ui.label(this,"上课教室 / 地点")); infoCard.addView(placeInput);
        infoCard.addView(Ui.label(this,"任课老师")); infoCard.addView(teacherInput);

        Spinner daySpinner=TimetablePage.spinner(this,infoCard,"上课星期",TimetablePage.DAYS,Math.max(0,Math.min(6,c.optInt("day",1)-1)));
        int totalSlots=store.slots().split("\n").length;
        Spinner firstSpinner=TimetablePage.spinner(this,infoCard,"开始节次",TimetablePage.numbers(totalSlots," 节"),Math.max(0,Math.min(totalSlots-1,c.optInt("first",1)-1)));
        Spinner lastSpinner=TimetablePage.spinner(this,infoCard,"结束节次",TimetablePage.numbers(totalSlots," 节"),Math.max(0,Math.min(totalSlots-1,c.optInt("last",2)-1)));
        JSONObject term=store.semester();
        int termWeeks=term.optInt("weeks",20);
        Spinner fromSpinner=TimetablePage.spinner(this,infoCard,"开始教学周",TimetablePage.numbers(termWeeks," 周"),Math.max(0,Math.min(termWeeks-1,c.optInt("fromWeek",1)-1)));
        Spinner toSpinner=TimetablePage.spinner(this,infoCard,"结束教学周",TimetablePage.numbers(termWeeks," 周"),Math.max(0,Math.min(termWeeks-1,c.optInt("toWeek",termWeeks)-1)));

        infoCard.addView(Ui.label(this,"课程卡片颜色（#RRGGBB）"));
        EditText colorInput=Ui.input(this,"#338C82",c.optString("color","#338C82"));
        infoCard.addView(colorInput);
        TimetablePage.palette(this,infoCard,colorInput);
        Ui.gap(infoCard,14);

        infoCard.addView(Ui.button(this,"✓ 保存时间段与教室修改",true,()->{
            String newName=nameInput.getText().toString().trim();
            String newPlace=placeInput.getText().toString().trim();
            String newTeacher=teacherInput.getText().toString().trim();
            String newColor=colorInput.getText().toString().trim();
            if(newName.isEmpty()){toast("课程名称不能为空");return;}
            if(firstSpinner.getSelectedItemPosition()>lastSpinner.getSelectedItemPosition()||fromSpinner.getSelectedItemPosition()>toSpinner.getSelectedItemPosition()){
                toast("结束节次和周数不能早于开始");return;
            }
            if(!newColor.matches("#[0-9a-fA-F]{6}")){toast("请填写正确的颜色格式，如 #338C82");return;}

            DataStore.put(c,"name",newName);
            DataStore.put(c,"place",newPlace);
            DataStore.put(c,"teacher",newTeacher);
            DataStore.put(c,"day",String.valueOf(daySpinner.getSelectedItemPosition()+1));
            DataStore.put(c,"first",String.valueOf(firstSpinner.getSelectedItemPosition()+1));
            DataStore.put(c,"last",String.valueOf(lastSpinner.getSelectedItemPosition()+1));
            DataStore.put(c,"fromWeek",String.valueOf(fromSpinner.getSelectedItemPosition()+1));
            DataStore.put(c,"toWeek",String.valueOf(toSpinner.getSelectedItemPosition()+1));
            DataStore.put(c,"color",newColor);
            store.save();
            toast("时间段与教室已保存");
            titleBar.setText(newName);
        }));
        Ui.addCard(content,infoCard);

        // 2. 添加课堂笔记卡片
        LinearLayout noteCard=Ui.card(this);
        noteCard.addView(Ui.text(this,"添加笔记与资料",18,Ui.INK,true)); Ui.gap(noteCard,6);
        noteCard.addView(Ui.label(this,"为本课程新建文档笔记、拍照或导入资料")); Ui.gap(noteCard,12);

        noteCard.addView(Ui.button(this,"＋  新建课堂文档",true,()->editMaterial(c.optString("id"),null)));
        Ui.gap(noteCard,10);
        noteCard.addView(Ui.button(this,"＋  快速添加文字笔记",false,()->quickAddNote(c.optString("id"))));
        Ui.gap(noteCard,10);
        noteCard.addView(Ui.button(this,"＋  导入图片 / 录音到本课程",false,()->openImport(c.optString("id"))));
        Ui.addCard(content,noteCard);

        // 3. 课程所有笔记与资料列表
        section("课程资料与笔记 ("+store.count(c.optString("id"))+")");
        int count=0;
        for(int i=store.materials.length()-1;i>=0;i--){
            JSONObject m=store.materials.optJSONObject(i);
            if(m.optString("course").equals(c.optString("id"))){
                materialCard(content,m);
                count++;
            }
        }
        if(count==0){
            content.addView(Ui.label(this,"本课程暂无笔记资料，点击上方按钮开始记录。"));
        }
    }
    void quickAddNote(String courseId){
        LinearLayout form=Ui.col(this); Ui.pad(form,16);
        EditText titleInput=Ui.input(this,"笔记标题（如：导数知识点）","");
        EditText bodyInput=Ui.input(this,"输入笔记正文要点...","");
        bodyInput.setMinLines(5);
        bodyInput.setGravity(Gravity.TOP);
        form.addView(titleInput);
        form.addView(bodyInput);
        new AlertDialog.Builder(this)
            .setTitle("快速添加笔记")
            .setView(form)
            .setNegativeButton("取消",null)
            .setPositiveButton("保存",(d,w)->{
                String t=titleInput.getText().toString().trim();
                String b=bodyInput.getText().toString().trim();
                if(t.isEmpty())t="课堂笔记";
                if(b.isEmpty()){toast("内容不能为空");return;}
                store.add(courseId,"文档",t,b,"");
                toast("笔记已添加");
                if(currentDetailCourse!=null)showCourseDetailPage(currentDetailCourse);
            }).show();
    }
    void materialCard(LinearLayout parent, JSONObject material) {
        LinearLayout card = Ui.card(this);
        String id = material.optString("id");
        String type = material.optString("type");
        String title = material.optString("title");
        card.addView(Ui.text(this, type + "  /  " + store.courseName(material.optString("course")), 12, Ui.accent, true));
        Ui.gap(card, 4);
        TextView titleView = Ui.text(this, title, 17, Ui.INK, true);
        card.addView(titleView);
        Ui.gap(card, 5);

        String description = "查看" + type + "，" + title;
        String viewAction = "查看" + type + "  →";
        TextView direction = Ui.cardAction(card, material.optString("date"), viewAction, description, () -> {
            if (!choosingMaterials) openMaterial(material);
            else toggleMaterialSelection(id);
        });
        card.setOnLongClickListener(view -> {
            toggleMaterialSelection(id);
            return true;
        });
        Runnable updateSelection = () -> {
            boolean selected = selectedMaterials.contains(id);
            card.setSelected(selected);
            card.setBackground(Ui.cardBackground(this, selected));
            titleView.setText(choosingMaterials ? (selected ? "✓  " : "○  ") + title : title);
            direction.setText(choosingMaterials ? (selected ? "已选中" : "选择") : viewAction);
            card.setContentDescription(choosingMaterials ? (selected ? "已选中，" : "未选中，") + title : description);
        };
        materialSelections.put(id, updateSelection);
        updateSelection.run();
        Ui.addCard(parent, card);
    }

    private void toggleMaterialSelection(String id) {
        choosingMaterials = true;
        if (!selectedMaterials.add(id)) selectedMaterials.remove(id);
        updateMaterialSelection();
    }

    private void clearMaterialSelection() {
        if (!choosingMaterials) return;
        choosingMaterials = false;
        selectedMaterials.clear();
        updateMaterialSelection();
    }

    private void toggleAllMaterials() {
        boolean allSelected = selectedMaterials.containsAll(materialSelections.keySet());
        selectedMaterials.clear();
        if (!allSelected) selectedMaterials.addAll(materialSelections.keySet());
        updateMaterialSelection();
    }

    private void updateMaterialSelection() {
        for (Runnable update : materialSelections.values()) update.run();
        if (materialSelectionBar != null) {
            if (materialSelectionBar.getParent() instanceof ViewGroup) {
                ((ViewGroup) materialSelectionBar.getParent()).removeView(materialSelectionBar);
            }
            materialSelectionBar = null;
        }
        if (!choosingMaterials || materialSelections.isEmpty()) return;

        materialSelectionBar = Ui.row(this);
        materialSelectionBar.setBackgroundColor(Color.WHITE);
        Ui.pad(materialSelectionBar, 10);
        addMaterialSelectionButton(Ui.button(this, "取消", false, this::clearMaterialSelection));
        boolean allSelected = selectedMaterials.containsAll(materialSelections.keySet());
        addMaterialSelectionButton(Ui.button(this, allSelected ? "取消全选" : "全选", false, this::toggleAllMaterials));
        int count = selectedMaterials.size();
        TextView delete = Ui.button(this, "删除 (" + count + ")", count > 0, this::confirmSelectedDeletion);
        delete.setContentDescription("批量删除，已选 " + count + " 项");
        delete.setEnabled(count > 0);
        addMaterialSelectionButton(delete);
        int index = navigation != null && navigation.getParent() == root ? root.indexOfChild(navigation) : root.getChildCount();
        root.addView(materialSelectionBar, index);
    }

    private void addMaterialSelectionButton(TextView button) {
        button.setPadding(Ui.dp(this, 4), button.getPaddingTop(), Ui.dp(this, 4), button.getPaddingBottom());
        button.setMinHeight(Ui.dp(this, 48));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, -1, 1);
        if (materialSelectionBar.getChildCount() > 0) size.setMarginStart(Ui.dp(this, 8));
        materialSelectionBar.addView(button, size);
    }

    private void confirmSelectedDeletion() {
        if (selectedMaterials.isEmpty()) return;
        Set<String> ids = new LinkedHashSet<>(selectedMaterials);
        new AlertDialog.Builder(this).setTitle("删除选中的 " + ids.size() + " 项资料？")
            .setMessage("选中的文档、照片或录音将被永久删除。")
            .setNegativeButton("取消", null).setPositiveButton("删除", (dialog, which) -> {
                int scrollY = scrollPosition();
                Set<String> failed = deleteMaterials(ids);
                clearMaterialSelection();
                renderCurrentScreen(scrollY);
                int deleted = ids.size() - failed.size();
                toast(failed.isEmpty() ? "已删除 " + deleted + " 项"
                    : "已删除 " + deleted + " 项，" + failed.size() + " 项删除失败或正在处理");
            }).show();
    }

    void openMaterial(JSONObject material) {
        if ("文档".equals(material.optString("type"))) {
            editMaterial(material.optString("course"), material);
            return;
        }
        materialListScroll = scrollPosition();
        renderMedia(material);
    }

    private void renderMedia(JSONObject material) {
        homeAi.detach();
        openMediaId = material.optString("id");
        String type = material.optString("type");
        String path = material.optString("path");
        boolean audio = "录音".equals(type);

        root = Ui.col(this);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);
        LinearLayout toolbar = Ui.row(this);
        Ui.pad(toolbar, 12);
        toolbar.setBackgroundColor(Color.WHITE);
        toolbar.addView(Ui.button(this, "‹ 返回", false, this::closeMedia));
        TextView heading = Ui.text(this, audio ? "录音详情" : "图片详情", 18, Ui.INK, true);
        heading.setGravity(Gravity.CENTER);
        toolbar.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(toolbar);

        LinearLayout content = Ui.col(this);
        Ui.pad(content, 22);
        LinearLayout info = Ui.card(this);
        info.addView(Ui.text(this, store.courseName(material.optString("course")), 13, Ui.accent, true));
        Ui.gap(info, 8);
        info.addView(Ui.text(this, material.optString("title"), 23, Ui.INK, true));
        Ui.gap(info, 8);
        String date = material.optString("date");
        String duration = material.optString("durationSeconds");
        info.addView(Ui.label(this, audio && !duration.isEmpty() ? date + " · " + duration + " 秒" : date));
        if (!material.optString("content").isEmpty()) {
            Ui.gap(info, 8);
            info.addView(Ui.label(this, material.optString("content")));
        }
        Ui.addCard(content, info);

        LinearLayout preview = Ui.card(this);
        if (audio) {
            playback.attach(preview, path);
        } else {
            stopPlayer();
            showPhotoPreview(preview, path);
        }
        Ui.addCard(content, preview);

        LinearLayout actions = Ui.card(this);
        if (audio) {
            actions.addView(Ui.button(this, "离线语音处理", false, () -> showSherpaActions(material)));
            Ui.gap(actions, 10);
            String action = material.optString("transcript").isEmpty() ? "转为文字" : "查看转写";
            actions.addView(Ui.button(this, action, false, () -> offerMediaNote(material, true)));
            Ui.gap(actions, 10);
            if (!material.optString("transcript").isEmpty()) {
                actions.addView(Ui.button(this, "重新转写", false, () -> offerMediaNote(material, true, true)));
                Ui.gap(actions, 10);
            }
        }
        JSONObject imageSummary = audio ? null : ImageSummary.latest(store, material);
        if (imageSummary == null) {
            actions.addView(Ui.button(this, "AI 生成总结", true, () -> offerMediaNote(material)));
        } else {
            actions.addView(Ui.button(this, "查看图片总结", true, () -> openMaterial(imageSummary)));
            Ui.gap(actions, 10);
            actions.addView(Ui.button(this, "重新总结图片", false, () -> offerImageSummary(material, imageSummary)));
        }
        Ui.gap(actions, 10);
        actions.addView(Ui.button(this, "重命名", false, () -> showMediaNameEditor(material.optString("id"), false)));
        Ui.gap(actions, 10);
        actions.addView(Ui.button(this, "关联到课程", false, () -> pickCourse(course -> {
            JSONObject current = store.material(openMediaId);
            if (current == null) return;
            DataStore.put(current, "course", course);
            store.save();
            toast("课程关联已更新");
            renderCurrentScreen(scrollPosition());
        })));
        Ui.addCard(content, actions);
        content.addView(Ui.button(this, "删除资料", false, () -> confirmMediaDeletion(openMediaId)));
        screenScroll = Ui.scroll(this, content);
        root.addView(screenScroll, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void showPhotoPreview(LinearLayout preview, String path) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, options);
        options.inSampleSize = 1;
        while (options.outWidth / options.inSampleSize > 1600 || options.outHeight / options.inSampleSize > 2200) {
            options.inSampleSize *= 2;
        }
        options.inJustDecodeBounds = false;
        Bitmap bitmap = BitmapFactory.decodeFile(path, options);
        if (bitmap == null) {
            preview.addView(Ui.label(this, "无法读取原始图片"));
            return;
        }
        ImageView image = new ImageView(this);
        image.setContentDescription("原始课堂图片");
        image.setImageBitmap(bitmap);
        image.setAdjustViewBounds(true);
        preview.addView(image, new LinearLayout.LayoutParams(-1, -2));
    }

    private void confirmMediaDeletion(String id) {
        new AlertDialog.Builder(this).setTitle("删除这份资料？")
            .setMessage("资料和原始文件将被删除，此操作无法撤销。")
            .setNegativeButton("取消", null).setPositiveButton("删除", (d, which) -> {
                stopPlayer();
                if (deleteMaterials(Collections.singleton(id)).isEmpty()) closeMedia();
                else toast("删除失败或资料正在处理，请稍后重试");
            }).show();
    }

    private Set<String> deleteMaterials(Set<String> ids) {
        Set<String> failed = new HashSet<>();
        Set<String> retainedPaths = new HashSet<>();
        for (int index = 0; index < store.materials.length(); index++) {
            JSONObject material = store.materials.optJSONObject(index);
            if (material == null) continue;
            String id = material.optString("id");
            if (!ids.contains(id) || mediaNotesInProgress.contains(id)) {
                retainedPaths.add(material.optString("path"));
            }
        }
        boolean changed = false;
        for (int index = store.materials.length() - 1; index >= 0; index--) {
            JSONObject material = store.materials.optJSONObject(index);
            if (material == null) continue;
            String id = material.optString("id");
            if (!ids.contains(id)) continue;
            String path = material.optString("path");
            if (mediaNotesInProgress.contains(id) || (!retainedPaths.contains(path) && !deleteOriginalFile(path))) {
                failed.add(id);
                continue;
            }
            store.removeMaterial(index);
            changed = true;
        }
        if (changed) store.save();
        return failed;
    }

    private boolean deleteOriginalFile(String path) {
        if (path.isEmpty()) return true;
        try {
            File file = new File(path).getCanonicalFile();
            if (!file.exists()) return true;
            String storage = getFilesDir().getCanonicalPath() + File.separator;
            return file.getPath().startsWith(storage) && file.isFile() && file.delete();
        } catch (IOException | SecurityException error) {
            return false;
        }
    }

    private int scrollPosition() {
        return screenScroll == null ? 0 : screenScroll.getScrollY();
    }

    private void renderCurrentScreen(int scrollY) {
        JSONObject media = store.material(openMediaId);
        if (media != null) {
            renderMedia(media);
        } else {
            openMediaId = "";
            if (recordsOpen) renderRecords();
            else if (currentDetailCourse != null) showCourseDetailPage(currentDetailCourse);
            else show(page);
        }
        ScrollView scroll = screenScroll;
        if (scrollY > 0) scroll.post(() -> scroll.scrollTo(0, scrollY));
    }

    private void openRecords() {
        recordsReturnScroll = scrollPosition();
        recordsOpen = true;
        recordsFilter = 0;
        renderRecords();
    }

    private void renderRecords() {
        clearMaterialSelection();
        materialSelections.clear();
        homeAi.detach();
        root = Ui.detailPage(this, "全部记录", this::closeRecords);
        root.setFitsSystemWindows(true);
        setContentView(root);
        String[] filters = {"全部", "文档", "图片", "录音"};
        LinearLayout tabs = Ui.row(this);
        int margin = Ui.dp(this, 16);
        tabs.setPadding(margin, Ui.dp(this, 12), margin, Ui.dp(this, 8));
        for (int index = 0; index < filters.length; index++) {
            final int filter = index;
            boolean selected = filter == recordsFilter;
            TextView tab = Ui.button(this, filters[index], selected, () -> {
                if (recordsFilter == filter) return;
                recordsFilter = filter;
                renderRecords();
            });
            tab.setSelected(selected);
            int inset = Ui.dp(this, 5);
            tab.setPadding(inset, Ui.dp(this, 12), inset, Ui.dp(this, 12));
            tab.setMinHeight(Ui.dp(this, 48));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, -1, 1);
            if (index > 0) size.setMarginStart(Ui.dp(this, 6));
            tabs.addView(tab, size);
        }
        root.addView(tabs);

        LinearLayout records = Ui.col(this);
        Ui.pad(records, 16);
        for (int index = store.materials.length() - 1; index >= 0; index--) {
            JSONObject item = store.materials.optJSONObject(index);
            if (item != null && (recordsFilter == 0 || filters[recordsFilter].equals(item.optString("type")))) {
                materialCard(records, item);
            }
        }
        if (records.getChildCount() == 0) {
            records.addView(Ui.label(this, recordsFilter == 0 ? "还没有记录" : "暂无" + filters[recordsFilter] + "记录"));
        }
        screenScroll = Ui.scroll(this, records);
        root.addView(screenScroll, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void closeRecords() {
        if (choosingMaterials) {
            clearMaterialSelection();
            return;
        }
        recordsOpen = false;
        renderCurrentScreen(recordsReturnScroll);
    }

    private void closeMedia() {
        stopPlayer();
        openMediaId = "";
        renderCurrentScreen(materialListScroll);
    }

    void editMaterial(String course, JSONObject existing) {
        Intent intent = new Intent(this, DocumentActivity.class).putExtra("course", course);
        if (existing != null) intent.putExtra("id", existing.optString("id"));
        startActivityForResult(intent, 60);
    }
    interface CourseCallback { void selected(String id); }
    void pickCourse(CourseCallback callback) {
        CoursePicker.show(this, callback);
    }
    void takePhoto(){
        try {File dir=new File(getFilesDir(),"media");dir.mkdirs();File f=new File(dir,"photo_"+System.currentTimeMillis()+".jpg");pendingPhoto=f.getAbsolutePath();Intent camera=new Intent(MediaStore.ACTION_IMAGE_CAPTURE);camera.putExtra(MediaStore.EXTRA_OUTPUT,Uri.parse("content://"+getPackageName()+".photos/"+f.getName()));camera.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivityForResult(camera,10);}catch(Exception e){toast("未找到可用相机，请在安卓真机上体验拍照。");}
    }
    String pendingPhoto;
    void toggleRecording() {
        if (RecordingService.isRecording()) {
            RecordingService.stop(this);
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, RECORD_MICROPHONE);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !store.prefs.getBoolean("recordingNotificationRequested", false)) {
            store.prefs.edit().putBoolean("recordingNotificationRequested", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, RECORD_NOTIFICATIONS);
            return;
        }
        startBackgroundRecording();
    }

    private void startBackgroundRecording() {
        if (isFinishing() || isDestroyed()) return;
        try {
            RecordingService.start(this);
        } catch (RuntimeException unavailable) {
            toast("无法启动录音，请在应用内重试");
        }
    }

    private void updateRecording(boolean chooseCourse, String message) {
        store = new DataStore(this);
        String material = RecordingService.collect(store);
        if (currentDetailCourse != null) currentDetailCourse = store.courseForId(currentDetailCourse.optString("id"));
        renderCurrentScreen(scrollPosition());
        handler.removeCallbacks(ticker);
        if (RecordingService.isRecording()) handler.post(ticker);
        if (!message.isEmpty()) toast(message);
        if (chooseCourse && !material.isEmpty()) showMediaNameEditor(material, true);
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == RECORD_MICROPHONE && results.length > 0) {
            if (results[0] == PackageManager.PERMISSION_GRANTED) toggleRecording();
            else toast("录音需要麦克风权限，可以在系统设置中开启");
        } else if (request == RECORD_NOTIFICATIONS && results.length > 0) {
            startBackgroundRecording();
        }
    }
    void play(String path) { playback.play(path); }
    void stopPlayer() { playback.close(); }
    void export(String text,boolean image){if(text.trim().isEmpty()){toast("暂无可导出的内容");return;}exportText=text;exportImage=image;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType(image?"image/png":"text/plain");i.putExtra(Intent.EXTRA_TITLE,"课记笔记_"+System.currentTimeMillis()+(image?".png":".txt"));startActivityForResult(i,30);}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==10&&result==RESULT_OK&&pendingPhoto!=null){File photo=new File(pendingPhoto);if(photo.length()==0){toast("相机没有返回照片，请重试");return;}saveCaptured("图片","原始课堂照片",photo.getAbsolutePath());pendingPhoto=null;}
        if (request == 60 && result == RESULT_OK && data != null) {
            if (data.getBooleanExtra("open_ai_settings", false)) openSettingsSection(SettingsPage.Section.AI);
            String sourceId = data.getStringExtra("open_recording_id");
            if (sourceId != null) {
                store = new DataStore(this);
                JSONObject source = store.material(sourceId);
                if (source != null) openMaterial(source);
                else toast("原录音已删除");
            }
            String summaryId = data.getStringExtra("redo_image_summary_id");
            if (summaryId != null) {
                store = new DataStore(this);
                JSONObject document = store.material(summaryId);
                JSONObject image = ImageSummary.source(store, document);
                if (image == null) toast("找不到关联的原图，请从原图片页重新生成");
                else new Handler(Looper.getMainLooper()).post(() -> offerImageSummary(image, document));
            }
        }
        if(request==50&&result==RESULT_OK&&data!=null){importSelected(data);}
        if ((request == PICK_SPEECH_MODEL || request == PICK_ENGLISH_SPEECH_MODEL)
                && result == RESULT_OK && data != null && data.getData() != null) {
            installSpeechPack(request == PICK_SPEECH_MODEL
                ? OfflineSpeech.Pack.CHINESE : OfflineSpeech.Pack.ENGLISH, data.getData());
        }
        if (result == RESULT_OK && data != null && data.getData() != null) {
            if (request == PICK_SHERPA_MODELS) installSherpaModels(data.getData());
            if (request == CREATE_BACKUP) runBackup(data.getData(), false);
            if (request == OPEN_BACKUP) {
                Uri file = data.getData();
                new AiDialogs(this, "课拾").setTitle("恢复备份？")
                    .setMessage("恢复后，这台设备上的课表、资料、聊天记录与复习进度将由备份中的数据替换。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("确认替换并恢复", (d, w) -> runBackup(file, true)).show();
            }
        }
        if(request==30&&result==RESULT_OK&&data!=null){try(OutputStream out=getContentResolver().openOutputStream(data.getData())){if(out==null)throw new IOException();if(exportImage)writeImage(out,exportText);else out.write(exportText.getBytes(java.nio.charset.StandardCharsets.UTF_8));toast("已导出到所选位置");}catch(Exception e){toast("导出失败，请重试或减少导出内容");}}
    }

    void pickBackupFile(boolean restore) {
        if (!canStartBackup()) return;
        Intent intent = new Intent(restore ? Intent.ACTION_OPEN_DOCUMENT : Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(restore ? "*/*" : "application/zip");
        if (!restore) intent.putExtra(Intent.EXTRA_TITLE, "课拾备份_" + java.time.LocalDate.now() + ".zip");
        startActivityForResult(intent, restore ? OPEN_BACKUP : CREATE_BACKUP);
    }

    private boolean canStartBackup() {
        if (backupOperation == null && mediaNotesInProgress.isEmpty() && !RecordingService.isRecording()) return true;
        toast("请等待当前资料处理完成后再操作");
        return false;
    }

    private void runBackup(Uri file, boolean restore) {
        if (!canStartBackup()) return;
        BackupOperation operation = new BackupOperation(restore);
        backupOperation = operation;
        showBackupProgress();
        Context context = getApplicationContext();
        SharedPreferences preferences = store.prefs;
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            LocalBackup.Restore prepared = null;
            String errorMessage = null;
            File mediaRoot = new File(context.getFilesDir(), "media");
            try {
                if (restore) {
                    InputStream input = context.getContentResolver().openInputStream(file);
                    if (input == null) throw new IOException("无法打开所选备份");
                    prepared = LocalBackup.prepare(input, mediaRoot);
                } else {
                    try (OutputStream output = context.getContentResolver().openOutputStream(file, "wt")) {
                        if (output == null) throw new IOException("无法写入所选位置");
                        LocalBackup.write(output, preferences, new ChatHistoryStore(context).savedSessions(), mediaRoot);
                    }
                }
            } catch (Exception error) {
                if (!restore && error instanceof IOException && error.getMessage() != null
                        && error.getMessage().startsWith("找不到原始文件")) {
                    errorMessage = error.getMessage();
                } else {
                    errorMessage = restore ? "恢复失败，请检查备份文件与剩余空间" : "备份失败，请检查保存位置与剩余空间";
                }
            }
            LocalBackup.Restore result = prepared;
            String failure = errorMessage;
            main.post(() -> operation.finish(preferences, result, failure));
        }, "keshi-backup").start();
    }

    private void showBackupProgress() {
        backupOperation.screen = new WeakReference<>(this);
        if (backupProgress == null) {
            backupProgress = AiDialogs.loading(this, backupOperation.restore ? "正在恢复备份" : "正在创建备份",
                "正在处理本机资料", false);
        }
    }

    private static final class BackupOperation {
        final boolean restore;
        WeakReference<MainActivity> screen;

        BackupOperation(boolean restore) { this.restore = restore; }

        void finish(SharedPreferences preferences, LocalBackup.Restore prepared, String failure) {
            if (prepared != null) {
                try (LocalBackup.Restore result = prepared) {
                    result.apply(preferences);
                } catch (Exception error) {
                    failure = "恢复失败，请检查本机剩余空间";
                }
            }
            backupOperation = null;
            MainActivity activity = screen.get();
            if (activity == null || activity.isDestroyed() || activity.isFinishing()) return;
            activity.backupProgress.dismiss();
            activity.backupProgress = null;
            activity.store = new DataStore(activity);
            activity.applyPreferences();
            activity.show(3);
            activity.toast(failure == null ? (restore ? "备份已恢复" : "备份已保存") : failure);
        }
    }
    void openImport(String course){
        pendingImportCourse=course;Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);intent.setType("*/*");intent.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"image/*","audio/*"});intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);startActivityForResult(intent,50);
    }
    void saveCaptured(String type, String content, String path) {
        store = new DataStore(this);
        String materialId = store.add("", type, "", content, path).optString("id");
        renderCurrentScreen(scrollPosition());
        showMediaNameEditor(materialId, true);
    }

    private void showMediaNameEditor(String id, boolean captured) {
        JSONObject material = store.material(id);
        if (material == null) return;
        String type = material.optString("type");
        String kind = "图片".equals(type) ? "照片" : "录音";
        String title = material.optString("title");
        LinearLayout form = Ui.col(this);
        Ui.pad(form, 18);
        EditText name = Ui.input(this, captured ? "留空使用「" + title + "」" : "留空使用默认编号", captured ? "" : title);
        name.setSingleLine(true);
        if (!captured) name.setSelectAllOnFocus(true);
        form.addView(name);
        new AiDialogs(this, "课拾").setTitle(captured ? "为" + kind + "命名" : "重命名" + kind)
            .setView(form).setNegativeButton(captured ? "使用默认名" : "关闭",
                captured ? (dialog, which) -> assignCaptured(id) : null)
            .setPositiveButton(captured ? "继续" : "保存", (dialog, which) -> {
                DataStore latest = new DataStore(this);
                JSONObject current = latest.material(id);
                if (current == null) { toast("资料已不存在"); return; }
                String chosen = name.getText().toString().trim();
                if (chosen.isEmpty()) chosen = captured ? current.optString("title") : latest.defaultMediaName(type, id);
                DataStore.put(current, "title", chosen);
                latest.save();
                store = latest;
                if (currentDetailCourse != null) currentDetailCourse = store.courseForId(currentDetailCourse.optString("id"));
                renderCurrentScreen(scrollPosition());
                if (captured) assignCaptured(id);
            }).show();
    }

    private void assignCaptured(String materialId) {
        pickCourse(course->{
            JSONObject material=store.material(materialId);
            if(material!=null){DataStore.put(material,"course",course);store.save();}
            show(page);
            if(material!=null) offerMediaNote(material);
        });
    }

    private void offerMediaNote(JSONObject material) {
        offerMediaNote(material, false);
    }

    private void offerMediaNote(JSONObject material, boolean transcriptOnly) {
        offerMediaNote(material, transcriptOnly, false);
    }

    private void offerMediaNote(JSONObject material, boolean transcriptOnly, boolean fresh) {
        String id = material.optString("id");
        DataStore latest = new DataStore(this);
        JSONObject source = latest.material(id);
        if (source == null) return;
        boolean image = "图片".equals(source.optString("type"));
        if (image) {
            offerImageSummary(source, ImageSummary.latest(latest, source));
            return;
        }
        String saved = fresh ? "" : source.optString("transcript");
        if (transcriptOnly && !saved.isEmpty()) {
            openTranscript(latest, source, saved);
            return;
        }
        if (transcriptOnly) {
            if (canUseCloudTranscript()) offerCloudTranscript(source, fresh);
            else startTranscript(source, fresh);
            return;
        }
        String action = "生成总结";
        if (TokenDanceClient.getApiKey(this).isEmpty()) {
            new AiDialogs(this).setTitle("请先配置 AI 服务")
                .setMessage("原始资料已保存。连接 TokenDance 后可继续" + action + "。")
                .setNeutralButton(saved.isEmpty() ? "只转写" : null, (dialog, which) -> offerMediaNote(source, true))
                .setNegativeButton("稍后", null).setPositiveButton("前往设置", (dialog, which) -> {
                    stopPlayer();
                    openSettingsSection(SettingsPage.Section.AI);
                }).show();
            return;
        }
        if (saved.isEmpty() && !SpeechModelDownload.canInstall(this)) {
            offerSpeechPacks();
            return;
        }
        String detail;
        if (!saved.isEmpty()) detail = "总结已保存的转写正文。";
        else detail = "先在本机转写录音，再用当前模型生成总结。";
        AiDialogs dialog = new AiDialogs(this, "课拾");
        dialog.setTitle(action).setMessage(detail).setNegativeButton("稍后", null)
            .setPositiveButton("开始", (d, w) -> generateMediaNote(source, false, false, fresh, false));
        if (saved.isEmpty()) {
            dialog.setNeutralButton("只转写", (d, w) -> offerMediaNote(source, true));
        }
        dialog.show();
    }

    private void offerImageSummary(JSONObject image, JSONObject existing) {
        if (TokenDanceClient.getApiKey(this).isEmpty()) {
            new AiDialogs(this).setTitle("请先配置 AI 服务")
                .setMessage("连接 TokenDance 后即可生成图片总结。")
                .setNegativeButton("取消", null)
                .setPositiveButton("前往设置", (d, w) -> openSettingsSection(SettingsPage.Section.AI)).show();
            return;
        }
        boolean replace = existing != null;
        boolean cloud = TokenDanceClient.DEFAULT_GATEWAY.equals(TokenDanceClient.getEndpoint(this));
        AiDialogs dialog = new AiDialogs(this, "课拾");
        dialog.setTitle(replace ? "重新总结图片" : "生成图片总结")
            .setMessage((replace ? "重新识别原图，成功后替换现有总结正文。\n" : "")
                + (cloud ? "本机识别只发送提取的文字。AI 读原图会将图片发送给 TokenDance，适合表格和错字较多的照片。"
                    : "本机识别后会将提取的文字发送给已配置的 AI 服务。"))
            .setNegativeButton("取消", null)
            .setPositiveButton("本机识别", (d, w) -> generateMediaNote(image, true, false, true, false, false, existing));
        if (cloud) {
            dialog.setNeutralButton("AI 读原图", (d, w) -> generateMediaNote(image, true, false, true, false, true, existing));
        }
        dialog.show();
    }

    private void startTranscript(JSONObject source, boolean fresh) {
        if (new SherpaModels(this).canTranscribe()) {
            processSherpaAudio(source, SherpaAudio.Mode.TRANSCRIBE, "转写");
            return;
        }
        if (!SpeechModelDownload.canInstall(this)) {
            offerSpeechPacks();
            return;
        }
        boolean assist = TokenDanceClient.allowsTranscriptCopyedit(store.prefs)
            && !TokenDanceClient.getApiKey(this).isEmpty();
        generateMediaNote(source, false, true, fresh, assist);
    }

    private boolean canUseCloudTranscript() {
        return TokenDanceClient.allowsOnlineTranscription(store.prefs) && TokenDanceClient.supportsCloudSpeech(this);
    }

    private void offerCloudTranscript(JSONObject source, boolean fresh) {
        String model = TokenDanceClient.getSpeechModel(this);
        new AiDialogs(this, "课拾").setTitle("AI 听录音转写")
            .setMessage("将原录音发送给 TokenDance 的 " + model + " 进行识别，可能产生模型费用。")
            .setPositiveButton("发送录音并转写", (d, w) -> generateCloudTranscript(source, model, fresh))
            .setNeutralButton("使用本机", (d, w) -> startTranscript(source, fresh))
            .setNegativeButton("取消", null).show();
    }

    private void generateCloudTranscript(JSONObject material, String model, boolean fresh) {
        generateCloudTranscript(material, model, fresh, false);
    }

    private void generateCloudTranscript(JSONObject material, String model, boolean fresh, boolean rememberModel) {
        String id = material.optString("id");
        if (!mediaNotesInProgress.add(id)) { toast("这份资料正在处理"); return; }
        stopPlayer();
        Dialog progress = AiDialogs.loading(this, "AI 听录音转写", "正在准备录音", false);
        TokenDanceClient.transcribeAudio(getApplicationContext(), new File(material.optString("path")), model,
            stage -> {
                if (!isDestroyed() && !isFinishing()) AiDialogs.updateDetail(progress, stage);
            }, new TokenDanceClient.ChatCallback() {
                @Override public void onResponse(String text) {
                    mediaNotesInProgress.remove(id);
                    DataStore latest = new DataStore(getApplicationContext());
                    JSONObject source = latest.material(id);
                    JSONObject doc = source == null || transcriptWasDeleted(material, source) ? null
                        : RecordingTranscript.save(latest, source, text, RecordingTranscript.CLOUD);
                    if (isDestroyed() || isFinishing()) return;
                    progress.dismiss();
                    if (doc != null) {
                        if (rememberModel && TokenDanceSpeech.alternateModel(model).equals(TokenDanceClient.getSpeechModel(MainActivity.this))) {
                            TokenDanceClient.setSpeechModel(MainActivity.this, model);
                        }
                        store = latest;
                        editMaterial(source.optString("course"), doc);
                    } else if (source != null) {
                        store = latest;
                        toast("转写文档已删除");
                    }
                }

                @Override public void onError(String message) {
                    mediaNotesInProgress.remove(id);
                    if (isDestroyed() || isFinishing()) return;
                    progress.dismiss();
                    showCloudTranscriptFailure(material, model, fresh, message);
                }
            });
    }

    private void showCloudTranscriptFailure(JSONObject source, String model, boolean fresh, String message) {
        String alternative = TokenDanceSpeech.alternateModel(model);
        String alternateName = TokenDanceSpeech.modelName(alternative);
        LinearLayout details = Ui.col(this);
        Ui.pad(details, 18);
        details.addView(Ui.label(this, TokenDanceSpeech.modelName(model) + " · " + message));
        Ui.gap(details, 8);
        details.addView(Ui.label(this, "重试会将这份录音发送给 " + alternateName
            + "，可能产生费用。成功后将它设为默认转写模型。"));
        TextView settings = Ui.textAction(this, "转写模型设置 ›", null);
        details.addView(settings);
        AlertDialog dialog = new AiDialogs(this, "课拾").setTitle("AI 转写未完成")
            .setView(details).setNegativeButton("关闭", null)
            .setPositiveButton("换 " + alternateName + " 重试", (d, w) -> generateCloudTranscript(source, alternative, fresh, true))
            .setNeutralButton("使用本机", (d, w) -> startTranscript(source, fresh)).show();
        settings.setOnClickListener(view -> {
            dialog.dismiss();
            openSettingsSection(SettingsPage.Section.SPEECH);
        });
    }

    private void offerSpeechPacks() {
        new AiDialogs(this, "本机识别").setTitle("准备离线语音包")
            .setMessage("首次离线转写需安装语音包。中英文语音包可按需下载，安装后直接转写。")
            .setNegativeButton("取消", null)
            .setNeutralButton("英语包", (d, w) -> manageSpeechPack(OfflineSpeech.Pack.ENGLISH))
            .setPositiveButton("中文包", (d, w) -> manageSpeechPack(OfflineSpeech.Pack.CHINESE)).show();
    }

    void manageSherpaModels() {
        SherpaModels models = new SherpaModels(this);
        String detail = modelStatus("语音识别", models.canTranscribe())
            + "\n" + modelStatus("人声检测", models.has(SherpaModels.VAD))
            + "\n" + modelStatus("说话人区分", models.has(SherpaModels.VAD) && models.has(SherpaModels.SPEAKER))
            + "\n" + modelStatus("语音增强和人声分离", models.has(SherpaModels.DENOISE));
        new AiDialogs(this, "离线语音处理").setTitle("离线模型")
            .setMessage(detail)
            .setNegativeButton("关闭", null)
            .setPositiveButton("导入模型 ZIP", (dialog, which) -> {
                Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*");
                startActivityForResult(picker, PICK_SHERPA_MODELS);
            }).show();
    }

    private static String modelStatus(String name, boolean ready) {
        return name + " · " + (ready ? "已安装" : "待安装");
    }

    private void installSherpaModels(Uri uri) {
        Dialog progress = AiDialogs.loading(this, "正在导入离线模型", "正在读取模型 ZIP", false);
        Context context = getApplicationContext();
        new Thread(() -> {
            String result;
            try {
                int count = new SherpaModels(context).install(context, uri);
                result = "已导入 " + count + " 个模型文件";
            } catch (IOException error) {
                result = "导入失败 · " + error.getMessage();
            }
            String message = result;
            handler.post(() -> {
                if (isDestroyed() || isFinishing()) return;
                progress.dismiss();
                toast(message);
                manageSherpaModels();
            });
        }, "install-sherpa-models").start();
    }

    private void showSherpaActions(JSONObject material) {
        String[] actions = {"转写", "人声时间轴", "说话人时间轴", "增强语音", "分离人声与背景"};
        new AiDialogs(this, "离线语音处理").setTitle("处理录音")
            .setItems(actions, (dialog, index) -> processSherpaAudio(material, SherpaAudio.Mode.values()[index], actions[index]))
            .setNegativeButton("关闭", null).show();
    }

    private void processSherpaAudio(JSONObject material, SherpaAudio.Mode mode, String action) {
        Context context = getApplicationContext();
        SherpaModels models = new SherpaModels(context);
        boolean ready = switch (mode) {
            case TRANSCRIBE -> models.canTranscribe();
            case DETECT -> models.has(SherpaModels.VAD);
            case SPEAKERS -> models.has(SherpaModels.VAD) && models.has(SherpaModels.SPEAKER);
            case ENHANCE, SEPARATE -> models.has(SherpaModels.DENOISE);
        };
        if (!ready) {
            manageSherpaModels();
            return;
        }
        File sourceFile = new File(material.optString("path"));
        if (!sourceFile.isFile()) { toast("找不到原录音"); return; }
        String id = material.optString("id");
        if (!mediaNotesInProgress.add(id)) { toast("这份资料正在处理"); return; }
        stopPlayer();
        Dialog progress = AiDialogs.loading(this, action, "正在准备录音", false);
        new Thread(() -> {
            File voice = null;
            File background = null;
            String result = "";
            String failure = null;
            try {
                SherpaAudio processor = new SherpaAudio(models);
                java.util.function.IntConsumer report = part -> handler.post(() -> {
                    if (!isDestroyed() && !isFinishing()) AiDialogs.updateDetail(progress, "正在处理第 " + part + " 段");
                });
                if (mode == SherpaAudio.Mode.ENHANCE || mode == SherpaAudio.Mode.SEPARATE) {
                    File directory = new File(context.getFilesDir(), "media");
                    directory.mkdirs();
                    voice = File.createTempFile("speech_", ".wav", directory);
                    if (mode == SherpaAudio.Mode.SEPARATE) background = File.createTempFile("background_", ".wav", directory);
                    processor.audioTracks(sourceFile, voice, background, report);
                } else {
                    result = processor.analyze(sourceFile, mode, report);
                }
            } catch (Exception | LinkageError error) {
                if (voice != null) voice.delete();
                if (background != null) background.delete();
                android.util.Log.w("SherpaAudio", "Offline processing failed", error);
                failure = error instanceof IOException ? error.getMessage() : "无法处理此录音，请检查模型包和录音格式";
                if (failure == null) failure = "处理录音失败";
            }
            File savedVoice = voice;
            File savedBackground = background;
            String text = result;
            String error = failure;
            handler.post(() -> finishSherpaAudio(material, mode, action, progress, savedVoice, savedBackground, text, error));
        }, "sherpa-recording").start();
    }

    private void finishSherpaAudio(JSONObject original, SherpaAudio.Mode mode, String action, Dialog progress,
                                   File voice, File background, String text, String error) {
        String id = original.optString("id");
        mediaNotesInProgress.remove(id);
        boolean visible = !isFinishing() && !isDestroyed();
        if (visible) progress.dismiss();
        if (error != null) {
            if (visible) new AiDialogs(this, "离线语音处理").setTitle("处理未完成").setMessage(error)
                .setNegativeButton("关闭", null).show();
            return;
        }
        DataStore latest = new DataStore(getApplicationContext());
        JSONObject source = latest.material(id);
        if (source == null || (mode == SherpaAudio.Mode.TRANSCRIBE && transcriptWasDeleted(original, source))) {
            if (voice != null) voice.delete();
            if (background != null) background.delete();
            return;
        }
        String course = source.optString("course");
        String title = source.optString("title");
        JSONObject saved;
        if (voice != null) {
            saved = latest.add(course, "录音", title + (background == null ? " · 增强" : " · 人声"), "", voice.getAbsolutePath());
            if (background != null) latest.add(course, "录音", title + " · 背景声", "", background.getAbsolutePath());
        } else if (mode == SherpaAudio.Mode.TRANSCRIBE) {
            saved = RecordingTranscript.save(latest, source, text, RecordingTranscript.LOCAL);
        } else {
            saved = latest.add(course, "文档", title + " · " + action, text, "");
        }
        if (visible) {
            store = latest;
            if (background != null) toast("已保存人声和背景声两份录音");
            openMaterial(saved);
        }
    }

    void manageSpeechPack(OfflineSpeech.Pack pack) {
        if (OfflineSpeech.isModelReady(this, pack)) {
            toast(pack.label + "离线语音包已安装");
        } else if (SpeechModelDownload.canInstall(this, pack)) {
            installSpeechPack(pack, null);
        } else {
            showSpeechDownload(pack);
        }
    }

    private void showSpeechDownload(OfflineSpeech.Pack pack) {
        int status = SpeechModelDownload.status(this, pack);
        boolean downloading = SpeechModelDownload.isDownloading(status);
        boolean mirror = SpeechModelDownload.usesMirror(this, pack);
        String detail = downloading ? "当前来源：" + (mirror ? "备用镜像" : "官方源")
            + "。系统通知中可查看进度，切换来源会重新下载。"
            : status == DownloadManager.STATUS_FAILED ? "上次下载失败，可以重新下载或导入 ZIP。"
            : "语音包约 " + Math.round(pack.bytes / 1_000_000.0) + " MB。下载慢时可换源，或把电脑上的 ZIP 传到手机导入。";
        LinearLayout options = Ui.col(this);
        Ui.pad(options, 18);
        options.addView(Ui.label(this, detail));
        Ui.gap(options, 6);
        AiDialogs dialog = new AiDialogs(this, "本机识别");
        boolean alternate = !downloading || !mirror;
        TextView switchSource = Ui.textAction(this, alternate ? "使用备用镜像下载 ›" : "使用官方源下载 ›", null);
        options.addView(switchSource);
        dialog.setTitle(pack.label + "离线语音包").setView(options)
            .setNeutralButton("导入 ZIP", (d, w) -> pickSpeechModel(pack))
            .setNegativeButton("关闭", null);
        if (downloading) dialog.setPositiveButton("取消下载", (d, w) -> cancelSpeechDownload(pack));
        else dialog.setPositiveButton("下载", (d, w) -> startSpeechDownload(pack, false));
        AlertDialog shown = dialog.show();
        switchSource.setOnClickListener(view -> {
            shown.dismiss();
            startSpeechDownload(pack, alternate);
        });
    }

    private void cancelSpeechDownload(OfflineSpeech.Pack pack) {
        try {
            toast(SpeechModelDownload.cancel(this, pack) ? "已取消" + pack.label + "语音包下载" : "此下载任务已结束");
        } catch (RuntimeException unavailable) {
            toast("无法取消下载，请重试");
        }
        if (page == 3 && settingsSection == SettingsPage.Section.SPEECH) show(3);
    }

    private void startSpeechDownload(OfflineSpeech.Pack pack, boolean mirror) {
        try {
            SpeechModelDownload.enqueue(getApplicationContext(), pack, mirror);
        } catch (RuntimeException error) {
            toast("无法启动系统下载，请重试或导入模型");
            return;
        }
        toast("下载已开始，进度可在系统通知中查看");
        if (page == 3 && settingsSection == SettingsPage.Section.SPEECH) show(3);
    }

    private void pickSpeechModel(OfflineSpeech.Pack pack) {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*");
        startActivityForResult(picker, pack == OfflineSpeech.Pack.CHINESE ? PICK_SPEECH_MODEL : PICK_ENGLISH_SPEECH_MODEL);
    }

    private void installSpeechPack(OfflineSpeech.Pack pack, Uri uri) {
        Context context = getApplicationContext();
        Dialog progress = AiDialogs.loading(this, "安装" + pack.label + "离线语音包", "正在读取模型文件", false);
        new Thread(() -> {
            String message;
            java.util.function.Consumer<String> status = stage -> handler.post(() -> {
                if (!isFinishing() && !isDestroyed()) AiDialogs.updateDetail(progress, stage);
            });
            try {
                if (uri == null) {
                    SpeechModelDownload.installDownloaded(context, pack, status);
                } else {
                    try (InputStream input = context.getContentResolver().openInputStream(uri)) {
                        if (input == null) throw new IOException("无法打开模型文件");
                        OfflineSpeech.installModel(context, pack, input, status, "正在导入");
                    }
                    SpeechModelDownload.clear(context, pack);
                }
                message = pack.label + "离线语音包已安装";
            } catch (IOException error) {
                message = "安装失败，请检查可用空间或选择完整的 " + pack.model + ".zip";
            }
            String result = message;
            handler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                progress.dismiss();
                toast(result);
                if (page == 3) show(3);
            });
        }, "import-speech-model").start();
    }

    private void openTranscript(DataStore data, JSONObject source, String transcript) {
        JSONObject doc = data.material(source.optString("transcript_doc"));
        if (doc == null) doc = RecordingTranscript.save(data, source, transcript, RecordingTranscript.LOCAL);
        editMaterial(source.optString("course"), doc);
    }

    private static boolean transcriptWasDeleted(JSONObject original, JSONObject current) {
        return !original.optString("transcript_doc").isEmpty() && current.optString("transcript_doc").isEmpty();
    }

    AlertDialog showUnclearTranscript(JSONObject original, String fragment) {
        DataStore latest = new DataStore(this);
        JSONObject source = latest.material(original.optString("id"));
        if (source == null || transcriptWasDeleted(original, source)) return null;
        store = latest;
        boolean hasTranscript = latest.material(source.optString("transcript_doc")) != null;
        AiDialogs dialog = new AiDialogs(this, "录音转写");
        dialog.setTitle("这段录音没有听清").setNegativeButton("关闭", null);
        if (canUseCloudTranscript()) {
            dialog.setPositiveButton("用 AI 听录音", (d, w) -> offerCloudTranscript(source, true))
                .setNeutralButton("试听录音", (d, w) -> play(source.optString("path")));
        } else {
            dialog.setPositiveButton("试听录音", (d, w) -> play(source.optString("path")));
        }
        if (fragment.isEmpty()) {
            return dialog.setMessage("没有听到足够清晰的语音。").show();
        }

        LinearLayout body = Ui.col(this);
        Ui.pad(body, 18);
        body.addView(Ui.label(this, "本机识别到的文字可能不完整"));
        Ui.gap(body, 8);
        TextView text = Ui.text(this, fragment, 16, Ui.INK, false);
        text.setTextIsSelectable(true);
        DocumentTypography.setTextMetrics(text);
        Ui.pad(text, 12);
        ScrollView scroll = new ScrollView(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int limit = Ui.dp(MainActivity.this, getResources().getConfiguration().screenHeightDp * 0.48f);
                if (View.MeasureSpec.getMode(heightSpec) != View.MeasureSpec.UNSPECIFIED) {
                    limit = Math.min(limit, View.MeasureSpec.getSize(heightSpec));
                }
                super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.AT_MOST));
            }
        };
        scroll.setBackground(Ui.shape(Ui.BG, Ui.dp(this, 12)));
        scroll.setScrollbarFadingEnabled(false);
        scroll.addView(text, new ScrollView.LayoutParams(-1, -2));
        body.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        if (!hasTranscript) {
            TextView edit = Ui.textAction(this, "编辑并保存片段", null);
            body.addView(edit);
            AlertDialog shown = dialog.setView(body).show();
            edit.setOnClickListener(view -> {
                shown.dismiss();
                editTranscriptFragment(source, fragment);
            });
            return shown;
        }
        return dialog.setView(body).show();
    }

    private void editTranscriptFragment(JSONObject source, String fragment) {
        EditText input = Ui.input(this, "输入确认后的正文", fragment);
        input.setMinLines(3);
        input.setMaxLines(8);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("核对转写片段")
            .setView(input).setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        dialog.setOnShowListener(visible -> dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(view -> {
            String text = input.getText().toString().trim();
            if (text.isEmpty()) { input.setError("请输入正文"); return; }
            DataStore latest = new DataStore(this);
            JSONObject current = latest.material(source.optString("id"));
            dialog.dismiss();
            if (current == null || latest.material(current.optString("transcript_doc")) != null) return;
            JSONObject doc = RecordingTranscript.save(latest, current, text, RecordingTranscript.LOCAL);
            DataStore.put(doc, "transcript_generated", "");
            latest.save();
            store = latest;
            editMaterial(current.optString("course"), doc);
        }));
        dialog.show();
    }

    private void generateMediaNote(JSONObject material, boolean image, boolean transcriptOnly, boolean fresh, boolean assist) {
        generateMediaNote(material, image, transcriptOnly, fresh, assist, false, null);
    }

    private void generateMediaNote(JSONObject material, boolean image, boolean transcriptOnly, boolean fresh, boolean assist,
                                   boolean vision, JSONObject existing) {
        DataStore current = new DataStore(this);
        JSONObject transcriptDoc = current.material(material.optString("transcript_doc"));
        String transcript = transcriptDoc == null ? "" : transcriptDoc.optString("content").trim();
        String sourceField = image ? "recognized_text" : "transcript";
        String input = fresh ? "" : (transcript.isEmpty() ? material.optString(sourceField) : transcript);
        String id = material.optString("id");
        if (!mediaNotesInProgress.add(id)) { toast("这份资料正在处理"); return; }
        stopPlayer();
        Dialog progress = AiDialogs.loading(this, transcriptOnly ? "正在转写录音" : "正在生成总结",
            image ? "正在识别图片" : "正在处理录音资料", false);
        TokenDanceClient.makeMediaNote(getApplicationContext(), new File(material.optString("path")), image,
            input, transcriptOnly, assist, vision,
            new TokenDanceClient.MediaNoteCallback() {
                private boolean reviewed;
                private String recognizedImage;

                @Override public void onProgress(String stage) {
                    if (!isDestroyed() && !isFinishing()) AiDialogs.updateDetail(progress, stage);
                }

                @Override public void onReviewSkipped(String reason) {
                    if (!isDestroyed() && !isFinishing()) toast(reason);
                }

                @Override public void onReviewed() {
                    reviewed = true;
                }

                @Override public void onUnclearTranscript(String fragment) {
                    mediaNotesInProgress.remove(id);
                    if (isDestroyed() || isFinishing()) return;
                    progress.dismiss();
                    showUnclearTranscript(material, fragment);
                }

                @Override public void onSourceText(String sourceText) {
                    if (transcriptOnly) return;
                    if (image) {
                        recognizedImage = sourceText;
                        return;
                    }
                    DataStore latest = new DataStore(getApplicationContext());
                    JSONObject source = latest.material(id);
                    if (source == null) return;
                    DataStore.put(source, sourceField, sourceText);
                    latest.save();
                    if (!isDestroyed() && !isFinishing()) store = latest;
                }

                @Override public void onResponse(String answer) {
                    mediaNotesInProgress.remove(id);
                    boolean visible = !isDestroyed() && !isFinishing();
                    if (visible) progress.dismiss();
                    DataStore latest = new DataStore(getApplicationContext());
                    JSONObject source = latest.material(id);
                    if (source == null) return;
                    if (transcriptOnly && transcriptWasDeleted(material, source)) {
                        if (visible) {
                            store = latest;
                            toast("转写文档已删除");
                        }
                        return;
                    }
                    String course = source.optString("course");
                    if (recognizedImage != null) DataStore.put(source, "recognized_text", recognizedImage);
                    JSONObject doc = transcriptOnly ? RecordingTranscript.save(latest, source, answer,
                        reviewed ? RecordingTranscript.REVIEWED : RecordingTranscript.LOCAL)
                        : image ? ImageSummary.save(latest, source, existing, answer)
                        : latest.add(course, "文档", source.optString("title") + " · 总结",
                            MATERIAL_SOURCE_PREFIX + source.optString("title") + "\n\n" + answer, "");
                    if (visible) {
                        store = latest;
                        editMaterial(course, doc);
                    }
                }

                @Override public void onError(String message) {
                    mediaNotesInProgress.remove(id);
                    if (isDestroyed() || isFinishing()) return;
                    progress.dismiss();
                    AiDialogs error = new AiDialogs(MainActivity.this, transcriptOnly ? "本机识别" : "课拾");
                    error.setTitle("处理未完成").setMessage(message)
                        .setNegativeButton("关闭", null)
                        .setPositiveButton("重试", (dialog, which) -> {
                            if (image) offerImageSummary(material, existing);
                            else offerMediaNote(material, transcriptOnly, fresh);
                        });
                    if (!image && !SpeechModelDownload.canInstall(MainActivity.this, OfflineSpeech.Pack.ENGLISH)) {
                        error.setNeutralButton("英语语音包", (dialog, which) -> manageSpeechPack(OfflineSpeech.Pack.ENGLISH));
                    }
                    error.show();
                }
            });
    }
    void importSelected(Intent data){
        ArrayList<Uri> uris=new ArrayList<>();if(data.getClipData()!=null){for(int i=0;i<data.getClipData().getItemCount();i++)uris.add(data.getClipData().getItemAt(i).getUri());}else if(data.getData()!=null)uris.add(data.getData());
        if(uris.size()>10){toast("每次最多导入 10 个文件，请重新选择");return;}
        final String course=pendingImportCourse;toast("正在导入资料……");
        new Thread(()->{
            ArrayList<String[]> copied=new ArrayList<>();int failed=0;
            for(Uri uri:uris){File target=null;try{
                String mime=getContentResolver().getType(uri);if(mime==null||(!mime.startsWith("image/")&&!mime.startsWith("audio/")))throw new IOException("Unsupported media");
                String name="";try(android.database.Cursor cursor=getContentResolver().query(uri,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){if(cursor!=null&&cursor.moveToFirst()&&!cursor.isNull(0))name=cursor.getString(0);}
                File dir=new File(getFilesDir(),"media");dir.mkdirs();target=new File(dir,"import_"+UUID.randomUUID()+".media");
                try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(target)){if(in==null)throw new IOException();byte[] buffer=new byte[32768];int n;long length=0;while((n=in.read(buffer))!=-1){length+=n;if(length>100L*1024*1024)throw new IOException("File exceeds 100 MB");out.write(buffer,0,n);}if(length==0)throw new IOException("Empty file");}
                copied.add(new String[]{mime.startsWith("image/")?"图片":"录音",name,target.getAbsolutePath()});
            }catch(Exception e){failed++;if(target!=null)target.delete();}}
            final int rejected=failed;
            runOnUiThread(()->{store=new DataStore(this);for(String[] item:copied)store.add(course,item[0],item[1],"从手机导入的原始资料",item[2]);if(!isDestroyed()){show(page);toast("已导入 "+copied.size()+" 份资料"+(rejected>0?"；"+rejected+" 份失败（仅支持图片/音频、单个不超过 100 MB）":""));}});
        },"media-import").start();
    }
    @Override public Object onRetainNonConfigurationInstance() { return homeAi.retain(); }

    @Override protected void onDestroy() {
        homeAi.detach();
        if (backupProgress != null) backupProgress.dismiss();
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        RecordingService.listener = recordingListener;
        if (backupOperation != null) {
            showBackupProgress();
            return;
        }
        int scrollY = root == null ? initialScroll : scrollPosition();
        store = new DataStore(this);
        RecordingService.collect(store);
        if (currentDetailCourse != null) currentDetailCourse = store.courseForId(currentDetailCourse.optString("id"));
        applyPreferences();
        renderCurrentScreen(scrollY);
        if (RecordingService.isRecording()) handler.post(ticker);
    }
    void writeImage(OutputStream out,String text)throws IOException{
        android.text.TextPaint paint=new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);paint.setTextSize(30);paint.setColor(Ui.INK);
        android.text.StaticLayout layout=android.text.StaticLayout.Builder.obtain(text,0,text.length(),paint,960).setLineSpacing(12,1).build();
        if(layout.getHeight()>16000)throw new IOException("内容过长");Bitmap bitmap=Bitmap.createBitmap(1080,layout.getHeight()+120,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(bitmap);canvas.drawColor(Color.WHITE);canvas.translate(60,60);layout.draw(canvas);bitmap.compress(Bitmap.CompressFormat.PNG,100,out);bitmap.recycle();
    }
    void toast(String message){Toast.makeText(this,message,Toast.LENGTH_LONG).show();}
    @Override public void onBackPressed(){
        if (choosingMaterials) {
            clearMaterialSelection();
            return;
        }
        if (!openMediaId.isEmpty()) {
            closeMedia();
            return;
        }
        if (recordsOpen) {
            closeRecords();
            return;
        }
        if(currentDetailCourse!=null){
            closeCourseDetail();
            return;
        }
        if (page == 3 && settingsSection != null) {
            openSettingsSection(null);
            return;
        }
        super.onBackPressed();
    }
    @Override protected void onPause() {
        if (RecordingService.listener == recordingListener) RecordingService.listener = null;
        handler.removeCallbacks(ticker);
        super.onPause();
    }

    @Override protected void onStop(){super.onStop();stopPlayer();}
}

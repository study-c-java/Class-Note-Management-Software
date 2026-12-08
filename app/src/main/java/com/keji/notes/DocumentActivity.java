package com.keji.notes;

import android.app.*;
import android.content.*;
import android.content.ClipboardManager;
import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.os.Bundle;
import android.text.*;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** Dedicated reading/editing surface. New notes are saved only by explicit Save. */
public class DocumentActivity extends Activity {
    private static final int EXPORT_DOCUMENT = 40;
    private static final int IMPORT_DOCUMENT = 41;
    DataStore store;
    String id,course,title="",content="",exportFormat="txt",exportText="";
    boolean editing;
    private boolean editingSource = true;
    private int sourceSelectionStart = -1;
    private int sourceSelectionEnd = -1;
    private int sourceScroll;
    private ScrollView editorScroll;
    private ImageComparisonView imageComparison;
    private Dialog importProgress;
    private AlertDialog summaryDialog;
    private static final java.util.Set<String> supplementInProgress = new java.util.HashSet<>();
    private boolean resumed;
    EditText titleInput,bodyInput;
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        store=new DataStore(this);Ui.scale=store.prefs.getFloat("font",1f);Ui.accent=store.prefs.getInt("accent",Ui.DEFAULT_ACCENT);
        id=getIntent().getStringExtra("id");course=getIntent().getStringExtra("course");if(course==null)course="";
        if(saved!=null){id=saved.getString("id");course=saved.getString("course","");title=saved.getString("title","");content=saved.getString("content","");editing=saved.getBoolean("editing");exportText=saved.getString("exportText","");exportFormat=saved.getString("format","txt");}
        else if(id!=null){JSONObject doc=store.material(id);if(doc==null){finish();return;}title=doc.optString("title");content=ImageSummary.displayContent(store,doc);course=doc.optString("course");}
        else editing=true;
        if (saved != null) {
            editingSource = saved.getBoolean("editingSource", true);
            sourceSelectionStart = saved.getInt("sourceSelectionStart", -1);
            sourceSelectionEnd = saved.getInt("sourceSelectionEnd", -1);
            sourceScroll = saved.getInt("sourceScroll");
        }
        render();
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        capture();
        out.putString("id",id);
        out.putString("course",course);
        out.putString("title",title);
        out.putString("content",content);
        out.putBoolean("editing",editing);
        out.putBoolean("editingSource",editingSource);
        out.putInt("sourceSelectionStart",sourceSelectionStart);
        out.putInt("sourceSelectionEnd",sourceSelectionEnd);
        out.putInt("sourceScroll",sourceScroll);
        out.putString("exportText",exportText);
        out.putString("format",exportFormat);
    }
    void capture(){
        if (!editing || titleInput == null) return;
        title = titleInput.getText().toString();
        if (bodyInput != null) {
            content = bodyInput.getText().toString();
            sourceSelectionStart = bodyInput.getSelectionStart();
            sourceSelectionEnd = bodyInput.getSelectionEnd();
            sourceScroll = editorScroll.getScrollY();
        }
    }
    void render(){
        titleInput = null;
        bodyInput = null;
        editorScroll = null;
        LinearLayout root=Ui.col(this);root.setFitsSystemWindows(true);root.setBackgroundColor(Ui.BG);setContentView(root);
        LinearLayout toolbar=Ui.row(this);Ui.pad(toolbar,12);toolbar.addView(Ui.button(this,"‹ 返回",false,this::back));TextView label=Ui.text(this,editing?"编辑文档":"文档",18,Ui.INK,true);label.setGravity(Gravity.CENTER);toolbar.addView(label,new LinearLayout.LayoutParams(0,-2,1));if(editing)toolbar.addView(Ui.button(this,"保存",true,this::save));root.addView(toolbar);
        if (editing) {
            renderEditor(root);
            return;
        }
        LinearLayout page = Ui.col(this);
        page.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 24));
        page.addView(Ui.label(this, store.courseName(course)));
        Ui.gap(page, 6);
        page.addView(Ui.text(this, title, 23, Ui.INK, true));
        Ui.gap(page, 14);
        JSONObject recording = store.recordingForDocument(id);
        if (recording != null) {
            page.addView(Ui.button(this, "查看原录音", false, () -> returnToRecording(recording, false)));
            Ui.gap(page, 8);
            page.addView(Ui.button(this, "离线语音处理", false, () -> returnToRecording(recording, true)));
            Ui.gap(page, 12);
        }
        JSONObject document = store.material(id);
        if (store.recordingForTranscript(id) != null || (document != null && document.has("transcript_generated"))) {
            page.addView(Ui.button(this, "AI 补充校对", true, () -> offerTranscriptSupplement(recording)));
            Ui.gap(page, 12);
        }
        String summary = imageSummaryText(content);
        boolean linkedImage = ImageSummary.source(store, store.material(id)) != null;
        if (!summary.isEmpty() || linkedImage) {
            LinearLayout tools = Ui.row(this);
            if (!summary.isEmpty()) {
                LinearLayout.LayoutParams copySize = new LinearLayout.LayoutParams(0, -2, 1);
                if (linkedImage) copySize.setMarginEnd(Ui.dp(this, 6));
                tools.addView(Ui.button(this, "复制总结", false, () -> copyText("图片总结", summary)), copySize);
            }
            if (linkedImage) {
                tools.addView(Ui.button(this, "重新总结图片", false, () -> {
                    setResult(RESULT_OK, new Intent().putExtra("redo_image_summary_id", id));
                    finish();
                }), new LinearLayout.LayoutParams(0, -2, 1));
            }
            page.addView(tools);
            Ui.gap(page, 12);
        }
        Ui.addCard(page, documentPaper());
        LinearLayout actions=Ui.row(this);
        LinearLayout.LayoutParams lpBtn=new LinearLayout.LayoutParams(0,-2,1);
        lpBtn.rightMargin=Ui.dp(this,4);
        actions.addView(Ui.button(this,"编辑全文",false,this::beginEditing),lpBtn);
        LinearLayout.LayoutParams lpBtn2=new LinearLayout.LayoutParams(0,-2,1);
        lpBtn2.rightMargin=Ui.dp(this,4);
        actions.addView(Ui.button(this,"＋ 追加",false,this::append),lpBtn2);
        actions.addView(Ui.button(this,"AI 总结",true,this::aiSummarize),new LinearLayout.LayoutParams(0,-2,1));
        page.addView(actions);Ui.gap(page,16);
        page.addView(Ui.button(this, "导入外部文档", false, this::pickDocument));
        Ui.gap(page, 8);
        page.addView(Ui.button(this,"导出文档  ↓",false,()->new AlertDialog.Builder(this).setTitle("导出文档").setItems(new String[]{"TXT · 可编辑纯文本","PDF · 分页阅读文档"},(d,n)->export(n==0?"txt":"pdf")).show()));
        Ui.gap(page,14);page.addView(Ui.button(this,"删除文档",false,this::confirmDelete));
        addDocumentContent(root, Ui.scroll(this, page));
    }

    private void addDocumentContent(LinearLayout root, ScrollView text) {
        JSONObject source = ImageSummary.extractionSource(store, store.material(id));
        String path = source == null ? "" : source.optString("path");
        File file = new File(path);
        if (!file.isFile()) {
            root.addView(text, new LinearLayout.LayoutParams(-1, 0, 1));
            return;
        }

        if (imageComparison == null || !file.equals(imageComparison.file)) {
            imageComparison = new ImageComparisonView(this, file);
        }
        if (imageComparison.getParent() instanceof ViewGroup previous) previous.removeView(imageComparison);

        boolean landscape = getResources().getConfiguration().orientation
            == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        LinearLayout comparison = landscape ? Ui.row(this) : Ui.col(this);
        int gap = Ui.dp(this, 8);
        LinearLayout.LayoutParams imageSize = landscape ? new LinearLayout.LayoutParams(0, -1, 1)
            : new LinearLayout.LayoutParams(-1, 0, 1);
        if (landscape) imageSize.setMarginEnd(gap);
        else imageSize.bottomMargin = gap;
        comparison.addView(imageComparison, imageSize);
        comparison.addView(text, landscape ? new LinearLayout.LayoutParams(0, -1, 1)
            : new LinearLayout.LayoutParams(-1, 0, 2));
        root.addView(comparison, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void returnToRecording(JSONObject recording, boolean tools) {
        setResult(RESULT_OK, new Intent().putExtra("open_recording_id", recording.optString("id"))
            .putExtra("open_recording_tools", tools));
        finish();
    }

    static String imageSummaryText(String body) {
        if (!body.startsWith(MainActivity.MATERIAL_SOURCE_PREFIX)) return "";
        int sourceTitleEnd = body.indexOf("\n\n");
        if (sourceTitleEnd < 0) return "";
        int summaryStart = sourceTitleEnd + 2;
        int summaryEnd = body.indexOf("\n\n" + TokenDanceClient.IMAGE_SOURCE_HEADING + "\n", summaryStart);
        return summaryEnd < 0 ? "" : body.substring(summaryStart, summaryEnd).trim();
    }

    private void copyText(String label, String text) {
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        if (clipboard == null) {
            toast("复制失败，请重试");
            return;
        }
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text));
        toast("已复制到剪贴板");
    }

    private LinearLayout documentPaper() {
        LinearLayout paper = Ui.card(this);
        paper.setPadding(Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16));
        if (AiRichText.hasFormatting(content)) {
            AiRichText.addContent(this, paper, content);
        } else {
            TextView text = Ui.text(this, content.isEmpty() ? "暂无正文" : content, 16, Ui.INK, false);
            text.setTextIsSelectable(true);
            paper.addView(text);
        }
        for (int index = 0; index < paper.getChildCount(); index++) {
            if (paper.getChildAt(index) instanceof TextView prose) DocumentTypography.apply(prose);
        }
        return paper;
    }

    private void beginEditing() {
        editing = true;
        editingSource = !AiRichText.hasFormatting(content);
        sourceSelectionStart = sourceSelectionEnd = -1;
        sourceScroll = 0;
        render();
    }

    private void renderEditor(LinearLayout root) {
        LinearLayout controls = Ui.col(this);
        controls.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 10));
        controls.addView(Ui.label(this, "文档标题"));
        titleInput = Ui.input(this, "输入标题", title);
        titleInput.setSingleLine(true);
        titleInput.setMinHeight(Ui.dp(this, 48));
        titleInput.setBackground(Ui.shape(Color.WHITE, Ui.dp(this, 12)));
        controls.addView(titleInput);
        Ui.gap(controls, 8);

        LinearLayout tabs = Ui.row(this);
        TextView preview = Ui.button(this, "排版预览", !editingSource, () -> showEditorTab(false));
        preview.setSelected(!editingSource);
        LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, -2, 1);
        left.setMarginEnd(Ui.dp(this, 8));
        tabs.addView(preview, left);
        TextView edit = Ui.button(this, "编辑正文", editingSource, () -> showEditorTab(true));
        edit.setSelected(editingSource);
        tabs.addView(edit, new LinearLayout.LayoutParams(0, -2, 1));
        controls.addView(tabs);
        root.addView(controls);

        LinearLayout page = Ui.col(this);
        page.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 16));
        if (editingSource) {
            bodyInput = Ui.input(this, "输入或粘贴正文……", content);
            bodyInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            bodyInput.setSingleLine(false);
            bodyInput.setGravity(Gravity.TOP | Gravity.START);
            bodyInput.setMinLines(12);
            DocumentTypography.setTextMetrics(bodyInput);
            bodyInput.setBackground(Ui.shape(Color.WHITE, Ui.dp(this, 16)));
            if (sourceSelectionStart >= 0 && sourceSelectionEnd >= 0) {
                bodyInput.setSelection(Math.min(sourceSelectionStart, bodyInput.length()),
                    Math.min(sourceSelectionEnd, bodyInput.length()));
            }
            page.addView(bodyInput);
        } else {
            Ui.addCard(page, documentPaper());
        }
        editorScroll = Ui.scroll(this, page);
        addDocumentContent(root, editorScroll);
        root.setFocusableInTouchMode(true);
        root.requestFocus();
        if (editingSource && sourceScroll > 0) {
            ScrollView sourceView = editorScroll;
            int offset = sourceScroll;
            sourceView.post(() -> sourceView.scrollTo(0, offset));
        }
    }

    private void showEditorTab(boolean source) {
        if (editingSource == source) return;
        capture();
        hideKeyboard();
        editingSource = source;
        render();
    }

    private void hideKeyboard() {
        View focused = getCurrentFocus();
        android.view.inputmethod.InputMethodManager keyboard = getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (focused != null && keyboard != null) keyboard.hideSoftInputFromWindow(focused.getWindowToken(), 0);
    }
    private void confirmDelete() {
        new AlertDialog.Builder(this).setTitle("删除文档？").setMessage("此操作无法撤销。")
            .setNegativeButton("取消", null).setPositiveButton("删除", (dialog, which) -> {
                DataStore latest = new DataStore(this);
                for (int index = 0; index < latest.materials.length(); index++) {
                    if (!id.equals(latest.materials.optJSONObject(index).optString("id"))) continue;
                    latest.removeMaterial(index);
                    latest.save();
                    break;
                }
                finish();
            }).show();
    }
    void save(){capture();if(title.trim().isEmpty()||content.trim().isEmpty()){toast("请填写标题和正文");return;}
        if(id==null){store.add(course,"文档",title.trim(),content,"");id=store.materials.optJSONObject(store.materials.length()-1).optString("id");}
        else{JSONObject doc=store.material(id);if(doc==null){toast("文档已不存在");finish();return;}DataStore.put(doc,"title",title.trim());DataStore.put(doc,"content",content);DataStore.put(doc,"date",LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm")));store.save();}
        hideKeyboard();title=title.trim();editing=false;render();toast("文档已保存");
    }
    void append(){EditText text=Ui.input(this,"输入要追加的内容","");text.setMinLines(6);text.setGravity(Gravity.TOP);AlertDialog dialog=new AlertDialog.Builder(this).setTitle("追加内容").setView(text).setNegativeButton("取消",null).setPositiveButton("添加并保存",null).create();dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(w->{String value=text.getText().toString().trim();if(value.isEmpty()){text.setError("请输入内容");return;}content+="\n\n"+value;JSONObject doc=store.material(id);DataStore.put(doc,"content",content);DataStore.put(doc,"date",LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm")));store.save();dialog.dismiss();render();}));dialog.show();}
    void back(){if(editing){capture();JSONObject original=id==null?null:store.material(id);boolean dirty=original==null?!(title.isEmpty()&&content.isEmpty()):!title.equals(original.optString("title"))||!content.equals(ImageSummary.displayContent(store,original));if(dirty){new AlertDialog.Builder(this).setTitle("尚有未保存的修改").setMessage("保存文档后再返回，或放弃本次修改。").setNegativeButton("继续编辑",null).setNeutralButton("放弃修改",(d,w)->finish()).setPositiveButton("保存",(d,w)->save()).show();return;}}finish();}
    void aiSummarize(){
        if(content.trim().isEmpty()){toast("文档内容为空");return;}
        if(!TokenDanceClient.isConnected(this)){
            new AiDialogs(this)
                .setTitle("未连接 TokenDance")
                .setMessage("请先在「设置 - AI 服务」中连接 TokenDance 词元跳动。")
                .setPositiveButton("去设置",(d,w)->{setResult(RESULT_OK,new Intent().putExtra("open_ai_settings",true));finish();})
                .setNegativeButton("取消",null)
                .show();
            return;
        }
        WorkCancellation cancellation = new WorkCancellation();
        android.app.Dialog pd = AiDialogs.loading(this, "正在生成总结", TokenDanceClient.getModel(this), cancellation, () -> {});

        String documentId = id;
        android.content.SharedPreferences results = getSharedPreferences("document_tasks", MODE_PRIVATE);
        String generation = store.prefs.getString(LocalBackup.GENERATION, "");
        TokenDanceClient.summarizeDocument(getApplicationContext(), content, cancellation, new TokenDanceClient.ChatCallback() {
            @Override public void onResponse(String result) {
                DataStore latest = new DataStore(getApplicationContext());
                if (latest.material(documentId) == null
                        || !generation.equals(latest.prefs.getString(LocalBackup.GENERATION, ""))) return;
                results.edit().putString("summary:" + documentId, result).apply();
                if (isFinishing() || isDestroyed()) return;
                pd.dismiss();
                showTaskResults();
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                pd.dismiss();
                new AiDialogs(DocumentActivity.this).setTitle("总结失败").setMessage(message).setPositiveButton("好的",null).show();
            }
        });
    }

    private void offerTranscriptSupplement(JSONObject recording) {
        if (!TokenDanceClient.isConnected(this)) {
            new AiDialogs(this).setTitle("请先连接 AI")
                .setMessage("连接 TokenDance 后即可用 AI 校对录音转写。")
                .setPositiveButton("去设置", (dialog, which) -> {
                    setResult(RESULT_OK, new Intent().putExtra("open_ai_settings", true));
                    finish();
                }).setNegativeButton("取消", null).show();
            return;
        }
        if (supplementInProgress.contains(id)) {
            toast("AI 正在校对这份转写");
            return;
        }
        java.io.File audio = recording == null ? null : new java.io.File(recording.optString("path"));
        boolean canListen = audio != null && audio.isFile()
            && TokenDanceClient.onlineSpeechReady(this);
        LinearLayout options = Ui.col(this);
        Ui.pad(options, 18);
        options.addView(Ui.label(this, canListen
            ? "听录音校对会把音频发送到所选转写服务，再用已配置的 AI 校对文字。仅校对文字会发送当前正文。"
            : "AI 会根据当前正文和术语校对。打开语音设置中的联网转写后，可用原录音复核。"));
        Ui.gap(options, 8);
        EditText hints = Ui.input(this, "可选填写人名、专业术语或主题", "");
        hints.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(300)});
        options.addView(hints);
        AiDialogs dialog = new AiDialogs(this, "录音转写");
        dialog.setTitle("AI 补充校对").setView(options).setNegativeButton("取消", null);
        if (canListen) {
            dialog.setPositiveButton("听录音校对", (shown, which) -> runTranscriptSupplement(audio, hints.getText().toString().trim()));
            dialog.setNeutralButton("仅校对文字", (shown, which) -> runTranscriptSupplement(null, hints.getText().toString().trim()));
        } else {
            dialog.setPositiveButton("校对文字", (shown, which) -> runTranscriptSupplement(null, hints.getText().toString().trim()));
        }
        dialog.show();
    }

    private String supplementKey(DataStore data, String documentId) {
        return "supplement:" + data.prefs.getString(LocalBackup.GENERATION, "") + ":" + documentId;
    }

    private void runTranscriptSupplement(java.io.File audio, String hints) {
        String documentId = id;
        if (!supplementInProgress.add(documentId)) return;
        Context context = getApplicationContext();
        DataStore initial = new DataStore(context);
        JSONObject source = initial.material(documentId);
        if (source == null) {
            supplementInProgress.remove(documentId);
            return;
        }
        String original = source.optString("content");
        if (audio == null && original.trim().isEmpty()) {
            supplementInProgress.remove(documentId);
            toast("没有可校对的文字");
            return;
        }
        String key = supplementKey(initial, documentId);
        android.content.SharedPreferences results = getSharedPreferences("document_tasks", MODE_PRIVATE);
        WorkCancellation cancellation = new WorkCancellation();
        Dialog progress = AiDialogs.loading(this, "AI 正在补充校对", audio == null ? "正在校对文字" : "正在读取原录音",
            cancellation, () -> supplementInProgress.remove(documentId));
        TokenDanceClient.ChatCallback completed = new TokenDanceClient.ChatCallback() {
            @Override public void onResponse(String corrected) {
                supplementInProgress.remove(documentId);
                DataStore latest = new DataStore(context);
                if (latest.material(documentId) != null && key.equals(supplementKey(latest, documentId))) {
                    JSONObject draft = DataStore.object("original", original, "corrected", corrected);
                    results.edit().putString(key, draft.toString()).apply();
                }
                if (isFinishing() || isDestroyed()) return;
                progress.dismiss();
                showTaskResults();
            }

            @Override public void onError(String message) {
                supplementInProgress.remove(documentId);
                if (isFinishing() || isDestroyed()) return;
                progress.dismiss();
                new AiDialogs(DocumentActivity.this).setTitle("校对未完成").setMessage(message)
                    .setPositiveButton("关闭", null).show();
            }
        };
        if (audio == null) {
            TokenDanceClient.supplementTranscript(context, original, "", hints, cancellation, completed);
            return;
        }
        TokenDanceClient.transcribeAudio(context, audio, TokenDanceClient.getSpeechModel(context), cancellation, stage -> {
            if (!isFinishing() && !isDestroyed()) AiDialogs.updateDetail(progress, stage);
        }, new TokenDanceClient.ChatCallback() {
            @Override public void onResponse(String heard) {
                if (!isFinishing() && !isDestroyed()) AiDialogs.updateDetail(progress, "正在结合上下文校对");
                TokenDanceClient.supplementTranscript(context, original, heard, hints, cancellation, completed);
            }
            @Override public void onError(String message) { completed.onError(message); }
        });
    }

    private boolean showTranscriptSupplement(android.content.SharedPreferences results) {
        String key = supplementKey(store, id);
        String pending = results.getString(key, "");
        if (pending.isEmpty()) return false;
        JSONObject draft;
        try {
            draft = new JSONObject(pending);
        } catch (org.json.JSONException malformed) {
            results.edit().remove(key).apply();
            return false;
        }
        String corrected = draft.optString("corrected");
        LinearLayout body = Ui.col(this);
        Ui.pad(body, 18);
        body.addView(Ui.label(this, "请回听确认补充与原意一致。"));
        Ui.gap(body, 8);
        TextView text = Ui.text(this, corrected, 16, Ui.INK, false);
        text.setTextIsSelectable(true);
        body.addView(text);
        summaryDialog = new AiDialogs(this, "录音转写").setTitle("AI 校对预览").setView(Ui.scroll(this, body))
            .setPositiveButton("保存校对稿", (dialog, which) -> {
                store = new DataStore(this);
                JSONObject doc = store.material(id);
                if (doc == null || !key.equals(supplementKey(store, id))) return;
                if (!draft.optString("original").equals(doc.optString("content"))) {
                    toast("正文已有修改。可复制校对稿，或针对最新版重新校对。");
                    return;
                }
                DataStore.put(doc, "transcript_before_ai", doc.optString("content"));
                DataStore.put(doc, "content", corrected);
                DataStore.put(doc, "date", LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm")));
                store.save();
                results.edit().remove(key).apply();
                content = corrected;
                render();
                toast("已保存校对稿");
            }).setNeutralButton("复制", (dialog, which) -> copyText("AI 校对稿", corrected))
            .setNegativeButton("暂不使用", (dialog, which) -> results.edit().remove(key).apply()).show();
        return true;
    }

    private void showTaskResults() {
        if (!resumed || editing || id == null || (summaryDialog != null && summaryDialog.isShowing())) return;
        android.content.SharedPreferences results = getSharedPreferences("document_tasks", MODE_PRIVATE);
        if (showTranscriptSupplement(results)) return;
        String imported = results.getString("import:" + id, "");
        if (!imported.isEmpty()) {
            results.edit().remove("import:" + id).apply();
            String combined = content.trim().isEmpty() ? imported : content + "\n\n" + imported;
            if (combined.length() > DocumentImport.MAX_TEXT) {
                toast("合并后的正文过长，请先精简当前文档");
                return;
            }
            content = combined;
            beginEditing();
            toast("正文已追加，请检查后保存");
            return;
        }
        String key = "summary:" + id;
        String result = results.getString(key, "");
        if (result.isEmpty()) return;
        LinearLayout box = Ui.col(this);
        Ui.pad(box, 18);
        AiRichText.addContent(this, box, result);
        summaryDialog = new AiDialogs(this).setTitle("AI 总结").setView(Ui.scroll(this, box))
            .setPositiveButton("追加到文档", (dialog, which) -> {
                store = new DataStore(this);
                JSONObject doc = store.material(id);
                if (doc == null) return;
                content = ImageSummary.displayContent(store, doc) + "\n\n---\n【AI 总结】\n" + result;
                DataStore.put(doc, "content", content);
                DataStore.put(doc, "date", LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm")));
                store.save();
                results.edit().remove(key).apply();
                render();
                toast("已追加到文档");
            })
            .setNeutralButton("复制", (dialog, which) -> {
                copyText("AI 总结", result);
                results.edit().remove(key).apply();
            })
            .setNegativeButton("关闭", (dialog, which) -> results.edit().remove(key).apply()).show();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        showTaskResults();
    }

    @Override protected void onPause() {
        resumed = false;
        super.onPause();
    }
    @Override public void onBackPressed(){back();}

    private void pickDocument() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/plain", "text/markdown", "text/x-markdown", DocumentImport.WORD});
        try {
            startActivityForResult(intent, IMPORT_DOCUMENT);
        } catch (ActivityNotFoundException unavailable) {
            toast("找不到可打开文件的应用");
        }
    }

    private void importDocument(android.net.Uri uri) {
        importProgress = AiDialogs.loading(this, "正在读取文档", "导入后可编辑并保存正文", false);
        Context context = getApplicationContext();
        String documentId = id;
        String generation = store.prefs.getString(LocalBackup.GENERATION, "");
        BackgroundWork.run(context, "导入文档", () -> {
            try {
                String imported = DocumentImport.read(context, uri);
                runOnUiThread(() -> {
                    DataStore latest = new DataStore(context);
                    if (latest.material(documentId) == null
                            || !generation.equals(latest.prefs.getString(LocalBackup.GENERATION, ""))) return;
                    context.getSharedPreferences("document_tasks", MODE_PRIVATE).edit()
                        .putString("import:" + documentId, imported).apply();
                    if (isFinishing() || isDestroyed()) return;
                    importProgress.dismiss();
                    importProgress = null;
                    showTaskResults();
                });
            } catch (IOException | SecurityException failure) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    importProgress.dismiss();
                    importProgress = null;
                    toast(failure instanceof SecurityException || failure instanceof FileNotFoundException
                        ? "无法读取所选文件，请重新选择" : failure.getMessage());
                });
            }
        });
    }

    @Override protected void onDestroy() {
        if (importProgress != null) importProgress.dismiss();
        if (summaryDialog != null) summaryDialog.dismiss();
        super.onDestroy();
    }

    void export(String format){exportFormat=format;exportText=title+"\n\n"+content;Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);intent.setType(format.equals("pdf")?"application/pdf":"text/plain");intent.putExtra(Intent.EXTRA_TITLE,title.replaceAll("[\\\\/:*?\"<>|]","_")+"."+format);startActivityForResult(intent,EXPORT_DOCUMENT);}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (request == IMPORT_DOCUMENT) {
            if (id != null) importDocument(data.getData());
            return;
        }
        if (request != EXPORT_DOCUMENT) return;
        android.net.Uri destination = data.getData();
        String text = exportText;
        boolean pdf = exportFormat.equals("pdf");
        Context context = getApplicationContext();
        BackgroundWork.run(context, "导出文档", () -> {
            String message = "文档已导出";
            try (OutputStream out = context.getContentResolver().openOutputStream(destination, "wt")) {
                if (out == null) throw new IOException();
                if (pdf) writePdf(out, text);
                else out.write(text.getBytes(StandardCharsets.UTF_8));
            } catch (Exception failure) {
                message = "导出失败，请重试";
            }
            String status = message;
            runOnUiThread(() -> Toast.makeText(context, status, Toast.LENGTH_LONG).show());
        });
    }
    static void writePdf(OutputStream out,String text)throws IOException{
        TextPaint paint=new TextPaint(Paint.ANTI_ALIAS_FLAG);paint.setTextSize(13);paint.setColor(Ui.INK);StaticLayout layout=StaticLayout.Builder.obtain(text,0,text.length(),paint,499).setIncludePad(false).setLineSpacing(5,1).build();
        PdfDocument pdf=new PdfDocument();try{
            int line=0,pageNumber=1;
            while(line<layout.getLineCount()){
                int start=layout.getLineTop(line),end=line;while(end<layout.getLineCount()&&layout.getLineBottom(end)-start<=730)end++;
                if(end==line)end++;
                PdfDocument.Page page=pdf.startPage(new PdfDocument.PageInfo.Builder(595,842,pageNumber++).create());Canvas canvas=page.getCanvas();canvas.save();canvas.translate(48,48);canvas.clipRect(0,0,499,layout.getLineTop(end)-start);canvas.translate(0,-start);layout.draw(canvas);canvas.restore();pdf.finishPage(page);line=end;
            }pdf.writeTo(out);
        }finally{pdf.close();}
    }
    void toast(String text){Toast.makeText(this,text,Toast.LENGTH_SHORT).show();}
}

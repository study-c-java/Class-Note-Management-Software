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
    private Dialog importProgress;
    EditText titleInput,bodyInput;
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        store=new DataStore(this);Ui.scale=store.prefs.getFloat("font",1f);Ui.accent=store.prefs.getInt("accent",Ui.DEFAULT_ACCENT);
        id=getIntent().getStringExtra("id");course=getIntent().getStringExtra("course");if(course==null)course="";
        if(saved!=null){id=saved.getString("id");course=saved.getString("course","");title=saved.getString("title","");content=saved.getString("content","");editing=saved.getBoolean("editing");exportText=saved.getString("exportText","");exportFormat=saved.getString("format","txt");}
        else if(id!=null){JSONObject doc=store.material(id);if(doc==null){finish();return;}title=doc.optString("title");content=DocumentText.withoutStatusText(doc.optString("content"));course=doc.optString("course");}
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
        JSONObject recording = store.recordingForTranscript(id);
        if (recording != null) {
            TextView openRecording = Ui.textAction(this, "查看原录音 ›", () -> {
                setResult(RESULT_OK, new Intent().putExtra("open_recording_id", recording.optString("id")));
                finish();
            });
            openRecording.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            page.addView(openRecording);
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
        root.addView(Ui.scroll(this,page),new LinearLayout.LayoutParams(-1,0,1));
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
        root.addView(editorScroll, new LinearLayout.LayoutParams(-1, 0, 1));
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
    void back(){if(editing){capture();JSONObject original=id==null?null:store.material(id);boolean dirty=original==null?!(title.isEmpty()&&content.isEmpty()):!title.equals(original.optString("title"))||!content.equals(DocumentText.withoutStatusText(original.optString("content")));if(dirty){new AlertDialog.Builder(this).setTitle("尚有未保存的修改").setMessage("保存文档后再返回，或放弃本次修改。").setNegativeButton("继续编辑",null).setNeutralButton("放弃修改",(d,w)->finish()).setPositiveButton("保存",(d,w)->save()).show();return;}}finish();}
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
        android.app.Dialog pd = AiDialogs.loading(this, "正在生成总结", TokenDanceClient.getModel(this), false);

        TokenDanceClient.summarizeDocument(getApplicationContext(), content, new TokenDanceClient.ChatCallback() {
            @Override public void onResponse(String result) {
                if (isFinishing() || isDestroyed()) return;
                pd.dismiss();
                LinearLayout box=Ui.col(DocumentActivity.this);
                Ui.pad(box,18);
                AiRichText.addContent(DocumentActivity.this,box,result);
                new AiDialogs(DocumentActivity.this)
                    .setTitle("AI 总结")
                    .setView(Ui.scroll(DocumentActivity.this,box))
                    .setPositiveButton("追加到文档",(d,w)->{
                        content+="\n\n---\n【AI 总结】\n"+result;
                        JSONObject doc=store.material(id);
                        if(doc!=null){
                            DataStore.put(doc,"content",content);
                            DataStore.put(doc,"date",LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm")));
                            store.save();
                        }
                        render();
                        toast("已追加到文档");
                    })
                    .setNeutralButton("复制",(d,w)->copyText("AI 总结", result))
                    .setNegativeButton("关闭",null)
                    .show();
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                pd.dismiss();
                new AiDialogs(DocumentActivity.this).setTitle("总结失败").setMessage(message).setPositiveButton("好的",null).show();
            }
        });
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
        new Thread(() -> {
            try {
                String imported = DocumentImport.read(context, uri);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    importProgress.dismiss();
                    importProgress = null;
                    String combined = content.trim().isEmpty() ? imported : content + "\n\n" + imported;
                    if (combined.length() > DocumentImport.MAX_TEXT) {
                        toast("合并后的正文过长，请先精简当前文档");
                        return;
                    }
                    content = combined;
                    beginEditing();
                    toast("正文已追加，请检查后保存");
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
        }, "document-import").start();
    }

    @Override protected void onDestroy() {
        if (importProgress != null) importProgress.dismiss();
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
        try(OutputStream out=getContentResolver().openOutputStream(data.getData())){if(out==null)throw new IOException();if(exportFormat.equals("pdf"))writePdf(out,exportText);else out.write(exportText.getBytes(StandardCharsets.UTF_8));toast("文档已导出");}catch(Exception e){toast("导出失败，请重试");}}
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

package com.keji.notes;

import android.app.*;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Editable week grid: semester, weekday, periods and teaching-week range. */
final class TimetablePage {
    static final String[] DAYS={"周一","周二","周三","周四","周五","周六","周日"};
    private static final Pattern ROOM_CODE = Pattern.compile(
        "^(.*?)(?:\\s*[·•]\\s*|\\s+)?((?:[A-Za-z]+-?|[0-9]+-)?[0-9]{2,}[A-Za-z0-9-]*)(?:教室|机房|室)?$");
    private static final Pattern BUILDING_LETTER = Pattern.compile("(?:^|\\s)([A-Za-z])$");
    static LocalDate sessionDate=null;
    static LocalDate date(MainActivity a){
        if(sessionDate!=null)return sessionDate;
        sessionDate=LocalDate.now();
        a.store.prefs.edit().putString("calendarDate",sessionDate.toString()).apply();
        return sessionDate;
    }
    static LocalDate monday(LocalDate d){return d.minusDays(d.getDayOfWeek().getValue()-1);}
    static int week(JSONObject term,LocalDate d){return (int)ChronoUnit.WEEKS.between(LocalDate.parse(term.optString("start")),monday(d))+1;}
    static void selectDate(MainActivity a,LocalDate d){
        sessionDate=d;
        a.store.prefs.edit().putString("calendarDate",d.toString()).apply();
        a.show(1);
    }
    static void render(MainActivity a,LinearLayout body){
        JSONObject term=a.store.semester();LocalDate selected=date(a);LocalDate today=LocalDate.now();int week=week(term,selected);

        LinearLayout controls = Ui.card(a);
        controls.setPadding(Ui.dp(a, 8), Ui.dp(a, 4), Ui.dp(a, 8), Ui.dp(a, 4));
        LinearLayout weekRow = Ui.row(a);
        weekRow.addView(weekArrow(a, "‹", "上一周", () -> selectDate(a, selected.minusWeeks(1))));
        boolean teachingWeek = week >= 1 && week <= term.optInt("weeks", 20);
        String weekTitle = (teachingWeek ? "第 " + week + " 周" : "学期外")
            + "  ·  " + selected.getMonthValue() + "月" + selected.getDayOfMonth() + "日";
        TextView dateButton = Ui.textAction(a, weekTitle, () -> chooseDate(a, selected, d -> selectDate(a, d)));
        dateButton.setContentDescription("选择日期，" + weekTitle);
        weekRow.addView(dateButton, new LinearLayout.LayoutParams(0, -2, 1));
        weekRow.addView(weekArrow(a, "›", "下一周", () -> selectDate(a, selected.plusWeeks(1))));
        controls.addView(weekRow);
        Ui.divider(controls);
        LinearLayout options = Ui.row(a);
        TextView semester = Ui.textAction(a, term.optString("name") + "  ▾", () -> chooseSemester(a));
        semester.setSingleLine();
        semester.setEllipsize(android.text.TextUtils.TruncateAt.END);
        semester.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        semester.setContentDescription("选择学期，" + term.optString("name"));
        options.addView(semester, new LinearLayout.LayoutParams(0, -2, 1));
        if (!selected.equals(today)) options.addView(Ui.textAction(a, "今天", () -> selectDate(a, today)));
        options.addView(Ui.textAction(a, "作息与排版", () -> layout(a)));
        controls.addView(options);
        Ui.addCard(body, controls);
        grid(a,body,selected,term,week);
        a.section("本学期课程");
        boolean any=false;
        for(int i=0;i<a.store.courses.length();i++){
            JSONObject c=a.store.courses.optJSONObject(i);if(!c.optString("semester").equals(term.optString("id")))continue;any=true;
            LinearLayout card=Ui.card(a);card.addView(Ui.text(a,c.optString("name"),18,Ui.INK,true));Ui.gap(card,6);
            card.addView(Ui.label(a,description(a,c)));card.addView(Ui.label(a,c.optString("place")+" · "+c.optString("teacher")));Ui.gap(card,10);
            Ui.cardAction(card, a.store.count(c.optString("id")) + " 份资料", "查看详情  →",
                "查看课程详情 " + c.optString("name"), () -> a.courseDetail(c));
            enableCourseDeletion(a, card, c);
            Ui.addCard(body, card);
        }
        if(!any)body.addView(Ui.label(a,"本学期暂无课程"));
        boolean title=false;for(int i=a.store.materials.length()-1;i>=0;i--){JSONObject m=a.store.materials.optJSONObject(i);if(m.optString("course").isEmpty()){if(!title){a.section("未分类资料");title=true;}a.materialCard(body,m);}}
    }

    private static void enableCourseDeletion(MainActivity activity, View card, JSONObject course) {
        card.setOnLongClickListener(view -> {
            activity.confirmCourseDeletion(course);
            return true;
        });
    }

    private static TextView weekArrow(MainActivity activity, String symbol, String label, Runnable action) {
        TextView button = Ui.textAction(activity, symbol, action);
        button.setTextSize(22 * Ui.scale);
        button.setMinWidth(Ui.dp(activity, 44));
        button.setContentDescription(label);
        return button;
    }
    static String description(MainActivity a,JSONObject c){
        String[] slots=a.store.slots().split("\n");int first=c.optInt("first",1),last=c.optInt("last",2);
        String hours=first>0&&last<=slots.length?slots[first-1].split("-")[0]+"–"+slots[last-1].split("-")[1]:"请调整节次";
        return DAYS[Math.max(0,Math.min(6,c.optInt("day",1)-1))]+" 第"+first+"–"+last+"节 · "+hours+" · "+c.optString("fromWeek","1")+"–"+c.optString("toWeek","20")+"周";
    }
    static void grid(MainActivity a,LinearLayout parent,LocalDate selected,JSONObject term,int week){
        int days = a.store.prefs.getInt("gridDays", 7);
        int rowHeight = Ui.dp(a, a.store.prefs.getInt("rowHeight", 86));
        int timeWidth = Ui.dp(a, 36);
        int header = Ui.dp(a, 50);
        int width = a.getResources().getDisplayMetrics().widthPixels - parent.getPaddingLeft() - parent.getPaddingRight();
        int dayWidth = width - timeWidth;
        String[] slots = a.store.slots().split("\n");
        FrameLayout grid=new FrameLayout(a);grid.setLayoutParams(new LinearLayout.LayoutParams(width,header+slots.length*rowHeight));
        grid.setBackground(Ui.shape(a.store.prefs.getInt("gridBg",0xffe9edf7),Ui.dp(a,12)));
        LocalDate monday=monday(selected);
        TextView month=Ui.text(a,selected.getMonthValue()+"\n月",12,Ui.accent,true);
        month.setGravity(Gravity.CENTER);
        month.setBackground(Ui.shape(Ui.tint(),Ui.dp(a,8)));
        month.setOnClickListener(v->chooseDate(a,selected,d->selectDate(a,d)));
        position(grid,month,0,0,timeWidth,header);
        LocalDate today=LocalDate.now();
        for(int d=0;d<days;d++){
            LocalDate day=monday.plusDays(d);
            boolean isToday=day.equals(today);
            boolean isSelected=day.equals(selected);
            String titleText=(isToday?"今":DAYS[d].substring(1))+"\n"+day.getDayOfMonth();
            int textColor=isSelected?Color.WHITE:(isToday?Ui.accent:Ui.MUTED);
            TextView label=Ui.text(a,titleText,12,textColor,isToday||isSelected);
            label.setGravity(Gravity.CENTER);
            if(isToday && isSelected){
                label.setBackground(Ui.shape(Ui.accent,Ui.dp(a,10)));
            }else if(isSelected){
                label.setBackground(Ui.shape(Ui.INK,Ui.dp(a,10)));
            }else if(isToday){
                label.setBackground(Ui.shape(0x28338c82,Ui.dp(a,10)));
            }
            label.setOnClickListener(v->selectDate(a,day));
            int left = timeWidth + d * dayWidth / days;
            int right = timeWidth + (d + 1) * dayWidth / days;
            position(grid, label, left + 2, 0, right - left - 4, header - 4);
        }
        for(int s=0;s<slots.length;s++){
            final int period=s+1;final int periodIndex=s;String[] hours=slots[s].split("-");
            TextView label=Ui.text(a,period+"\n"+hours[0]+"\n"+hours[1],9,Ui.MUTED,false);
            label.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);
            label.setBackground(Ui.shape(0x0a000000,Ui.dp(a,4)));
            label.setOnClickListener(v->editSlotTime(a,periodIndex));
            position(grid,label,0,header+s*rowHeight+5,timeWidth,rowHeight);
            View line=new View(a);line.setBackgroundColor(0x18ffffff);position(grid,line,timeWidth,header+s*rowHeight,width-timeWidth,1);
            for(int d=1;d<=days;d++){
                final int weekday=d;
                LocalDate cellDay=monday.plusDays(d-1);
                boolean isTodayCol=cellDay.equals(today);
                View cell=new View(a);
                cell.setBackground(Ui.shape(isTodayCol?0x14338c82:0x06000000,Ui.dp(a,4)));
                cell.setClickable(true);
                cell.setFocusable(true);
                cell.setOnClickListener(v->editCourseAt(a,weekday,period));
                int left = timeWidth + (d - 1) * dayWidth / days;
                int right = timeWidth + d * dayWidth / days;
                position(grid, cell, left + 1, header + s * rowHeight + 1, right - left - 2, rowHeight - 2);
            }
        }
        for(int i=0;i<a.store.courses.length();i++){
            JSONObject c=a.store.courses.optJSONObject(i);int day=c.optInt("day",1),first=c.optInt("first",1),last=c.optInt("last",2);
            if (!c.optString("semester").equals(term.optString("id")) || day < 1 || day > days
                || first < 1 || last < first || last > slots.length
                || week < c.optInt("fromWeek", 1) || week > c.optInt("toWeek", 20)) continue;
            int left = timeWidth + (day - 1) * dayWidth / days;
            int right = timeWidth + day * dayWidth / days;
            int inset = Ui.dp(a, 2);
            int periods = last - first + 1;
            int height = periods * rowHeight - inset * 2;
            View block = courseBlock(a, c, periods, height);
            block.setOnClickListener(v -> a.courseDetail(c));
            enableCourseDeletion(a, block, c);
            position(grid, block, left + inset, header + (first - 1) * rowHeight + inset,
                right - left - inset * 2, height);
        }
        final GestureDetector detector=new GestureDetector(a,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onFling(MotionEvent e1,MotionEvent e2,float vx,float vy){
                if(e1==null||e2==null)return false;
                float dx=e2.getX()-e1.getX(),dy=e2.getY()-e1.getY();
                if(Math.abs(dx)>Math.abs(dy)&&Math.abs(dx)>Ui.dp(a,35)&&Math.abs(vx)>150){
                    if(dx<0)selectDate(a,selected.plusWeeks(1));
                    else selectDate(a,selected.minusWeeks(1));
                    return true;
                }
                return false;
            }
        });
        HorizontalScrollView horizontal=new HorizontalScrollView(a){
            @Override public boolean dispatchTouchEvent(MotionEvent ev){
                detector.onTouchEvent(ev);
                return super.dispatchTouchEvent(ev);
            }
        };
        horizontal.setHorizontalScrollBarEnabled(false);
        horizontal.addView(grid);
        parent.addView(horizontal);
        if(days==5){Ui.gap(parent,8);parent.addView(Ui.label(a,"当前仅显示工作日；周末课程可在下方查看，或切换为 7 天。"));}
    }
    static final String[][] TEMPLATES = {
        {"高校常规 45分钟制（上午5节 · 下午5节 · 晚2节）", "08:00-08:45\n08:50-09:35\n09:55-10:40\n10:45-11:30\n11:35-12:20\n13:30-14:15\n14:20-15:05\n15:20-16:05\n16:10-16:55\n17:05-17:50\n19:00-19:45\n19:50-20:35"},
        {"高校大节课 50分钟制（大课连堂）", "08:00-08:50\n09:00-09:50\n10:10-11:00\n11:10-12:00\n14:00-14:50\n15:00-15:50\n16:10-17:00\n17:10-18:00\n19:00-19:50\n20:00-20:50"},
        {"夏令时作息（下午推迟至 14:30）", "08:00-08:45\n08:55-09:40\n10:00-10:45\n10:55-11:40\n11:45-12:30\n14:30-15:15\n15:25-16:10\n16:25-17:10\n17:20-18:05\n19:30-20:15\n20:25-21:10"},
        {"冬令时紧凑作息（下午 13:30 开始）", "08:00-08:45\n08:55-09:40\n10:00-10:45\n10:55-11:40\n13:30-14:15\n14:25-15:10\n15:25-16:10\n16:20-17:05\n18:30-19:15\n19:25-20:10"}
    };
    static void chooseTemplate(MainActivity a, EditText target) {
        String[] names = new String[TEMPLATES.length];
        for (int i = 0; i < TEMPLATES.length; i++) names[i] = TEMPLATES[i][0];
        new AlertDialog.Builder(a).setTitle("选择作息时间模板").setItems(names, (d, which) -> {
            target.setText(TEMPLATES[which][1]);
            a.toast("已载入：" + TEMPLATES[which][0].split("（")[0]);
        }).setNegativeButton("取消", null).show();
    }
    static void editSlotTime(MainActivity a,int index){
        String[] slots=a.store.slots().split("\n");if(index<0||index>=slots.length)return;
        String[] parts=slots[index].split("-");String startVal=parts.length>0?parts[0].trim():"08:00";String endVal=parts.length>1?parts[1].trim():"08:45";
        LinearLayout form=Ui.col(a);Ui.pad(form,18);
        form.addView(Ui.label(a,"修改第 "+(index+1)+" 节作息时间（格式：HH:mm）"));Ui.gap(form,6);
        EditText startInput=Ui.input(a,"开始时间 (HH:mm)",startVal);EditText endInput=Ui.input(a,"结束时间 (HH:mm)",endVal);
        form.addView(startInput);form.addView(endInput);Ui.gap(form,12);
        form.addView(Ui.button(a,"⚡ 整体修改时间段 / 选择模板",false,()->layout(a)));
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("第 "+(index+1)+" 节时间段").setView(form)
            .setNegativeButton("取消",null).setPositiveButton("保存本节",null).create();
        dialog.setOnShowListener(v->dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(w->{
            String s=startInput.getText().toString().trim(),e=endInput.getText().toString().trim();String regex="([01][0-9]|2[0-3]):[0-5][0-9]";
            if(!s.matches(regex)||!e.matches(regex)){a.toast("请按 HH:mm 格式填写时间，例如 08:00");return;}
            int sSec=LocalTime.parse(s).toSecondOfDay(),eSec=LocalTime.parse(e).toSecondOfDay();
            if(sSec>=eSec){a.toast("结束时间必须晚于开始时间");return;}
            slots[index]=s+"-"+e;a.store.prefs.edit().putString("slots_"+a.store.semester().optString("id"),String.join("\n",slots)).apply();
            dialog.dismiss();a.toast("第 "+(index+1)+" 节时间已更新");a.show(1);
        }));
        dialog.show();
    }
    static LinearLayout courseBlock(Context a, JSONObject course, int periods, int height) {
        int color = parseColor(course.optString("color"), Ui.accent);
        int ink = contrast(color);
        String place = course.optString("place").trim();
        String teacher = course.optString("teacher").trim();
        LinearLayout block = Ui.col(a);
        block.setGravity(Gravity.CENTER);
        block.setPadding(Ui.dp(a, 2), Ui.dp(a, 3), Ui.dp(a, 2), Ui.dp(a, 3));
        block.setBackground(Ui.shape(color, Ui.dp(a, 8)));

        boolean expanded = periods > 1;
        int roomHeight = place.isEmpty() ? 0 : Ui.dp(a, expanded ? 32 : 19);
        int teacherHeight = expanded && !teacher.isEmpty() ? Ui.dp(a, 19) : 0;
        int nameHeight = Math.min(Ui.dp(a, expanded ? 62 : 42),
            height - block.getPaddingTop() - block.getPaddingBottom() - roomHeight - teacherHeight);
        TextView name = courseLabel(a, course.optString("name"), 12, ink, true, expanded ? 4 : 3);
        block.addView(name, new LinearLayout.LayoutParams(-1, nameHeight));
        if (roomHeight > 0) {
            TextView room = courseLabel(a, roomLabel(place, expanded), 11, ink, true, expanded ? 2 : 1);
            block.addView(room, new LinearLayout.LayoutParams(-1, roomHeight));
        }
        if (teacherHeight > 0) {
            TextView instructor = courseLabel(a, teacher, 10, ink, false, 1);
            block.addView(instructor, new LinearLayout.LayoutParams(-1, teacherHeight));
        }
        String accessibility = course.optString("name");
        if (!place.isEmpty()) accessibility += "，教室 " + place;
        if (!teacher.isEmpty()) accessibility += "，教师 " + teacher;
        block.setContentDescription(accessibility);
        return block;
    }

    private static TextView courseLabel(Context a, String value, int size, int color, boolean bold, int lines) {
        TextView label = Ui.text(a, value, size, color, bold);
        label.setGravity(Gravity.CENTER);
        label.setIncludeFontPadding(false);
        label.setLineSpacing(0, 1f);
        label.setMaxLines(lines);
        label.setEllipsize(TextUtils.TruncateAt.END);
        int min = Ui.dp(a, 8);
        int max = Math.max(min + 1, Math.round(label.getTextSize()));
        label.setAutoSizeTextTypeUniformWithConfiguration(min, max, 1, TypedValue.COMPLEX_UNIT_PX);
        return label;
    }

    static String roomLabel(String place, boolean expanded) {
        Matcher room = ROOM_CODE.matcher(place.trim());
        if (!room.matches()) return place.trim();
        String building = room.group(1).trim();
        String identifier = room.group(2);
        Matcher letter = BUILDING_LETTER.matcher(building);
        if (Character.isDigit(identifier.charAt(0)) && letter.find()) {
            identifier = letter.group(1) + identifier;
            building = building.substring(0, letter.start()).trim();
        }
        return expanded && !building.isEmpty() ? identifier + "\n" + building : identifier;
    }

    static void position(FrameLayout parent,View child,int x,int y,int w,int h){FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(w,h);p.leftMargin=x;p.topMargin=y;parent.addView(child,p);}
    static int parseColor(String value,int fallback){try{return Color.parseColor(value);}catch(Exception e){return fallback;}}
    static int contrast(int c){return Color.red(c)*0.299+Color.green(c)*0.587+Color.blue(c)*0.114>165?Ui.INK:Color.WHITE;}
    static Spinner spinner(MainActivity a,LinearLayout form,String label,String[] values,int selected){form.addView(Ui.label(a,label));Spinner s=new Spinner(a);s.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,values));s.setSelection(Math.max(0,Math.min(values.length-1,selected)));form.addView(s);return s;}
    static String[] numbers(int total,String suffix){String[] values=new String[total];for(int i=0;i<total;i++)values[i]=(i+1)+suffix;return values;}
    static void editCourseAt(MainActivity a,int day,int period){JSONObject draft=DataStore.object("day",""+day,"first",""+period,"last",""+period);editCourse(a,draft,null);}
    static void editCourse(MainActivity a,JSONObject existing,MainActivity.CourseCallback callback){
        JSONObject c=existing==null?new JSONObject():existing;boolean editing=c.has("id");JSONObject term=a.store.semester();
        LinearLayout form=Ui.col(a);Ui.pad(form,18);form.addView(Ui.label(a,"所属学期："+term.optString("name")));
        EditText name=Ui.input(a,"课程名称（必填）",c.optString("name")),place=Ui.input(a,"上课地点",c.optString("place")),teacher=Ui.input(a,"任课老师",c.optString("teacher"));form.addView(name);form.addView(place);form.addView(teacher);
        Spinner day=spinner(a,form,"上课星期",DAYS,c.optInt("day",date(a).getDayOfWeek().getValue())-1);
        int total=a.store.slots().split("\n").length;Spinner first=spinner(a,form,"开始节次",numbers(total," 节"),c.optInt("first",1)-1),last=spinner(a,form,"结束节次",numbers(total," 节"),c.optInt("last",2)-1);
        Spinner from=spinner(a,form,"开始教学周",numbers(term.optInt("weeks",20)," 周"),c.optInt("fromWeek",1)-1),to=spinner(a,form,"结束教学周",numbers(term.optInt("weeks",20)," 周"),c.optInt("toWeek",term.optInt("weeks",20))-1);
        form.addView(Ui.label(a,"课程颜色（#RRGGBB，可直接填写或点选）"));EditText color=Ui.input(a,"#338C82",c.optString("color","#338C82"));form.addView(color);palette(a,form,color);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(editing?"修改课程":"添加课程 / 课表").setView(Ui.scroll(a,form)).setNegativeButton("取消",null).setPositiveButton("保存",null).create();
        dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(w->{
            if(name.getText().toString().trim().isEmpty()){name.setError("请输入课程名称");return;}
            if(first.getSelectedItemPosition()>last.getSelectedItemPosition()||from.getSelectedItemPosition()>to.getSelectedItemPosition()){a.toast("结束节次和结束周不能早于开始");return;}
            String hex=color.getText().toString().trim();if(!hex.matches("#[0-9a-fA-F]{6}")){color.setError("请填写 #RRGGBB 格式");return;}
            for(int i=0;i<a.store.courses.length();i++){JSONObject other=a.store.courses.optJSONObject(i);if(other.optString("id").equals(c.optString("id"))||!other.optString("semester").equals(term.optString("id"))||other.optInt("day")!=day.getSelectedItemPosition()+1)continue;
                if(first.getSelectedItemPosition()+1<=other.optInt("last")&&last.getSelectedItemPosition()+1>=other.optInt("first")&&from.getSelectedItemPosition()+1<=other.optInt("toWeek")&&to.getSelectedItemPosition()+1>=other.optInt("fromWeek")){a.toast("与“"+other.optString("name")+"”的时间重叠，请调整节次或教学周");return;}}
            if(!editing)DataStore.put(c,"id",UUID.randomUUID().toString());
            DataStore.put(c,"name",name.getText().toString().trim());DataStore.put(c,"place",place.getText().toString());DataStore.put(c,"teacher",teacher.getText().toString());DataStore.put(c,"semester",term.optString("id"));DataStore.put(c,"day",""+(day.getSelectedItemPosition()+1));DataStore.put(c,"first",""+(first.getSelectedItemPosition()+1));DataStore.put(c,"last",""+(last.getSelectedItemPosition()+1));DataStore.put(c,"fromWeek",""+(from.getSelectedItemPosition()+1));DataStore.put(c,"toWeek",""+(to.getSelectedItemPosition()+1));DataStore.put(c,"color",hex);
            if(!editing)a.store.courses.put(c);a.store.save();dialog.dismiss();if(callback!=null)callback.selected(c.optString("id"));else a.show(1);
        }));dialog.show();
    }
    static void palette(MainActivity a,LinearLayout parent,EditText target){LinearLayout row=Ui.row(a);for(String hex:new String[]{"#338C82","#B66455","#7560DB","#3879AC","#F4AA42"}){TextView swatch=Ui.text(a,"●",24,Color.parseColor(hex),true);swatch.setGravity(Gravity.CENTER);swatch.setOnClickListener(v->target.setText(hex));row.addView(swatch,new LinearLayout.LayoutParams(0,Ui.dp(a,44),1));}parent.addView(row);}
    interface DateCallback{void selected(LocalDate date);}
    static void chooseDate(MainActivity a,LocalDate date,DateCallback callback){
        try {
            Locale.setDefault(Locale.SIMPLIFIED_CHINESE);
            android.content.res.Configuration config = a.getResources().getConfiguration();
            config.setLocale(Locale.SIMPLIFIED_CHINESE);
            a.getResources().updateConfiguration(config, a.getResources().getDisplayMetrics());

            LocalDate today = LocalDate.now();
            DatePickerDialog dialog = new DatePickerDialog(a,
                (view, y, m, d) -> callback.selected(LocalDate.of(y, m + 1, d)),
                date.getYear(), date.getMonthValue() - 1, date.getDayOfMonth());
            dialog.setTitle("选择日期 (今天: " + today + ")");
            dialog.setButton(DialogInterface.BUTTON_POSITIVE, "确定", (d, which) -> {
                DatePicker dp = dialog.getDatePicker();
                callback.selected(LocalDate.of(dp.getYear(), dp.getMonth() + 1, dp.getDayOfMonth()));
            });
            dialog.setButton(DialogInterface.BUTTON_NEGATIVE, "取消", (d, which) -> {});
            dialog.setButton(DialogInterface.BUTTON_NEUTRAL, "回到今天 (" + today.getDayOfMonth() + "日)", (d, which) -> {
                callback.selected(today);
            });
            dialog.show();
        } catch (Exception e) {
            a.toast("无法打开日期选择器");
        }
    }
    static void chooseSemester(MainActivity a){String[] names=new String[a.store.semesters.length()+2];for(int i=0;i<a.store.semesters.length();i++)names[i]=a.store.semesters.optJSONObject(i).optString("name");names[names.length-2]="＋ 新建学期";names[names.length-1]="修改当前学期";
        new AlertDialog.Builder(a).setTitle("选择学期").setItems(names,(d,n)->{if(n>=a.store.semesters.length()){editSemester(a,n==a.store.semesters.length()?null:a.store.semester());return;}JSONObject term=a.store.semesters.optJSONObject(n);a.store.prefs.edit().putString("semester",term.optString("id")).apply();LocalDate now=LocalDate.now();int week=week(term,now);selectDate(a,week>=1&&week<=term.optInt("weeks",20)?now:LocalDate.parse(term.optString("start")));}).show();
    }
    static void editSemester(MainActivity a,JSONObject existing){
        LinearLayout form=Ui.col(a);Ui.pad(form,18);EditText name=Ui.input(a,"学期名称",existing==null?"":existing.optString("name"));form.addView(name);
        LocalDate[] start={existing==null?monday(LocalDate.now()):LocalDate.parse(existing.optString("start"))};
        TextView date=Ui.button(a,"第一周周一："+start[0],false,()->{});date.setOnClickListener(v->chooseDate(a,start[0],selected->{start[0]=monday(selected);date.setText("第一周周一："+start[0]);}));form.addView(date);
        EditText weeks=Ui.input(a,"教学周数（1–30）",existing==null?"20":existing.optString("weeks"));weeks.setInputType(InputType.TYPE_CLASS_NUMBER);form.addView(weeks);form.addView(Ui.label(a,"开学日期会自动对齐到所选日期所在周的周一。"));
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(existing==null?"新建学期":"修改学期").setView(form).setNegativeButton("取消",null).setPositiveButton("保存",null).create();dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(w->{int total;try{total=Integer.parseInt(weeks.getText().toString());}catch(Exception e){total=0;}if(name.getText().toString().trim().isEmpty()||total<1||total>30){a.toast("请填写学期名称与 1–30 的教学周数");return;}
            if(existing!=null)for(int i=0;i<a.store.courses.length();i++){JSONObject c=a.store.courses.optJSONObject(i);if(c.optString("semester").equals(existing.optString("id"))&&c.optInt("toWeek")>total){a.toast("已有课程超过此周数，请先修改课程教学周");return;}}
            JSONObject term=existing==null?new JSONObject():existing;if(existing==null)DataStore.put(term,"id",UUID.randomUUID().toString());DataStore.put(term,"name",name.getText().toString().trim());DataStore.put(term,"start",start[0].toString());DataStore.put(term,"weeks",""+total);if(existing==null)a.store.semesters.put(term);a.store.save();a.store.prefs.edit().putString("semester",term.optString("id")).apply();dialog.dismiss();selectDate(a,start[0]);}));dialog.show();
    }
    static void layout(MainActivity a){
        LinearLayout form=Ui.col(a);Ui.pad(form,18);
        form.addView(Ui.text(a,"作息时间模板与整体修改",17,Ui.INK,true));Ui.gap(form,6);
        form.addView(Ui.label(a,"可一键载入标准模板，或在下方直接编辑全天各节次时间"));Ui.gap(form,10);
        EditText slots=Ui.input(a,"08:00-08:45",a.store.slots());slots.setMinLines(7);
        form.addView(Ui.button(a,"⚡ 选择常用作息模板  ▾",true,()->chooseTemplate(a,slots)));Ui.gap(form,12);
        form.addView(Ui.label(a,"节次时间：每行一节，格式 HH:mm-HH:mm（支持1–16节）"));
        form.addView(slots);Ui.gap(form,12);
        Spinner days=spinner(a,form,"每周显示列数",new String[]{"7 天 · 周一至周日","5 天 · 仅工作日"},a.store.prefs.getInt("gridDays",7)==7?0:1);
        Spinner height=spinner(a,form,"每节课的高度",new String[]{"紧凑 · 68","标准 · 86","宽松 · 110"},a.store.prefs.getInt("rowHeight",86)==68?0:a.store.prefs.getInt("rowHeight",86)==110?2:1);
        Spinner background=spinner(a,form,"课表底色",new String[]{"雾蓝","浅紫","米白"},a.store.prefs.getInt("gridBg",0xffe9edf7)==0xffeeeafa?1:a.store.prefs.getInt("gridBg",0xffe9edf7)==0xfff6f1e7?2:0);
        AlertDialog d=new AlertDialog.Builder(a).setTitle("作息时间与排版设置").setView(Ui.scroll(a,form)).setNegativeButton("取消",null).setPositiveButton("保存全部时间",null).create();d.setOnShowListener(v->d.getButton(-1).setOnClickListener(w->{
            String value=slots.getText().toString().trim();String[] times=value.split("\n");if(times.length<1||times.length>16){a.toast("节次数应为 1–16");return;}int previous=-1;
            for(String time:times){if(!time.matches("([01][0-9]|2[0-3]):[0-5][0-9]-([01][0-9]|2[0-3]):[0-5][0-9]")){slots.setError("请按 HH:mm-HH:mm 格式填写每一行");return;}String[] pair=time.split("-");int start=LocalTime.parse(pair[0]).toSecondOfDay(),end=LocalTime.parse(pair[1]).toSecondOfDay();if(start>=end||start<previous){slots.setError("各节次须按时间先后排列，且不能重叠");return;}previous=end;}
            for(int i=0;i<a.store.courses.length();i++){JSONObject c=a.store.courses.optJSONObject(i);if(c.optString("semester").equals(a.store.semester().optString("id"))&&c.optInt("last")>times.length){a.toast("现有课程占用第 "+c.optInt("last")+" 节，请先调整课程");return;}}
            a.store.prefs.edit().putString("slots_"+a.store.semester().optString("id"),value).putInt("gridDays",days.getSelectedItemPosition()==0?7:5).putInt("rowHeight",new int[]{68,86,110}[height.getSelectedItemPosition()]).putInt("gridBg",new int[]{0xffe9edf7,0xffeeeafa,0xfff6f1e7}[background.getSelectedItemPosition()]).apply();d.dismiss();a.toast("作息时间与排版已保存");a.show(1);
        }));d.show();
    }
}

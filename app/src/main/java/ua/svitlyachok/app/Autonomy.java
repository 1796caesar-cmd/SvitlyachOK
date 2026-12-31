package ua.svitlyachok.app;

import android.app.*;
import android.content.SharedPreferences;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.InputFilter;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;

/** User-entered battery readings. No station credentials, requests or background work. */
final class Autonomy {
    private static final String ENABLED="manual_autonomy_enabled", KEY="manual_autonomy_readings_v1", CAP="manual_autonomy_capacity_wh", RUNS="manual_autonomy_sessions_v2";
    private static final Locale UK=new Locale("uk","UA");
    static boolean enabled(android.content.Context a){return Store.prefs(a).getBoolean(ENABLED,true);}
    static final class Reading {
        final String id,session; final long time; final int percent;
        Reading(String id,String session,long time,int percent){this.id=id;this.session=session;this.time=time;this.percent=percent;}
    }
    static ArrayList<Reading> read(android.content.Context a){
        ArrayList<Reading> result=new ArrayList<>();
        try{
            JSONArray rows=new JSONArray(Store.prefs(a).getString(KEY,"[]"));
            for(int i=0;i<rows.length();i++){
                JSONObject o=rows.optJSONObject(i);if(o==null)continue;
                String id=o.optString("id"),s=o.optString("session");long t=o.optLong("time");int p=o.optInt("percent",-1);
                if(!id.isEmpty()&&!s.isEmpty()&&t>0&&p>=0&&p<=100)result.add(new Reading(id,s,t,p));
            }
        }catch(JSONException ignored){}
        result.sort(Comparator.comparingLong(r->r.time));return result;
    }
    static LinkedHashMap<String,AutonomySession> runs(android.content.Context a){
        LinkedHashMap<String,AutonomySession> result=new LinkedHashMap<>();
        try{
            JSONArray rows=new JSONArray(Store.prefs(a).getString(RUNS,"[]"));
            for(int i=0;i<rows.length();i++){
                JSONObject o=rows.optJSONObject(i);if(o==null)continue;
                try{
                    AutonomySession run=new AutonomySession(o.optString("id"),o.optLong("from"),o.optLong("to"));
                    result.put(run.id,run);
                }catch(IllegalArgumentException ignored){}
            }
        }catch(JSONException ignored){}
        return result;
    }
    private static AutonomySession active(Map<String,AutonomySession> runs){
        AutonomySession result=null;
        for(AutonomySession r:runs.values())if(r.active()&&(result==null||r.from>result.from))result=r;
        return result;
    }
    static String activeId(android.content.Context c){AutonomySession r=active(runs(c));return r==null?"":r.id;}
    private static void write(MainActivity a,List<Reading> readings,Map<String,AutonomySession> runs){write(a,readings,runs,null,0);}
    private static void write(MainActivity a,List<Reading> readings,Map<String,AutonomySession> runs,String starting,long startTime){
        SharedPreferences.Editor editor=seriesEditor(a,readings,runs);
        if(starting!=null)AutonomyLoadStore.start(a,editor,starting,startTime);
        editor.apply();
        AutonomyForecast.sync(a);
    }
    private static SharedPreferences.Editor seriesEditor(MainActivity a,List<Reading> readings,Map<String,AutonomySession> runs){
        JSONArray rows=new JSONArray(),series=new JSONArray();
        for(Reading r:readings)try{rows.put(new JSONObject().put("id",r.id).put("session",r.session).put("time",r.time).put("percent",r.percent));}catch(JSONException e){throw new IllegalStateException(e);}
        for(AutonomySession r:runs.values())try{series.put(new JSONObject().put("id",r.id).put("from",r.from).put("to",r.to));}catch(JSONException e){throw new IllegalStateException(e);}
        return Store.prefs(a).edit().putString(KEY,rows.toString()).putString(RUNS,series.toString());
    }
    private static LinkedHashMap<String,ArrayList<Reading>> groups(List<Reading> readings,Map<String,AutonomySession> runs){
        HashMap<String,ArrayList<Reading>> byId=new HashMap<>();
        for(Reading r:readings)byId.computeIfAbsent(r.session,k->new ArrayList<>()).add(r);
        for(String id:runs.keySet())byId.computeIfAbsent(id,k->new ArrayList<>());
        for(ArrayList<Reading> list:byId.values())list.sort(Comparator.comparingLong(r->r.time));
        ArrayList<String> ids=new ArrayList<>(byId.keySet());
        ids.sort(Comparator.comparingLong((String id)->{
            AutonomySession run=runs.get(id);
            ArrayList<Reading> list=byId.get(id);
            return run!=null?run.from:list.isEmpty()?0:list.get(0).time;
        }).reversed().thenComparing(id->id));
        LinkedHashMap<String,ArrayList<Reading>> result=new LinkedHashMap<>();
        for(String id:ids)result.put(id,byId.get(id));
        return result;
    }
    private static List<ManualOutages.Interval> intervals(MainActivity a){return ManualOutages.intervals(a.events(),ManualOutages.marked(a),System.currentTimeMillis());}
    private static String match(MainActivity a,long time){
        for(ManualOutages.Interval o:intervals(a))if(!o.manual&&o.from<=time&&time<=o.to)return "off:"+o.from;
        // The displayed date/time is minute precision. Accept the first minute
        // of a detected outage, even when its event contains seconds.
        for(ManualOutages.Interval o:intervals(a))if(!o.manual&&o.from/60000==time/60000&&time<=o.to)return "off:"+o.from;
        return "";
    }
    private static ManualOutages.Interval interval(MainActivity a,String key){
        if(!key.startsWith("off:"))return null;
        for(ManualOutages.Interval o:intervals(a))if(key.equals("off:"+o.from))return o;
        return null;
    }
    private static String label(MainActivity a,String key,List<Reading> rows,Map<String,AutonomySession> runs){
        AutonomySession run=runs.get(key);
        if(run!=null)return a.date(run.from)+(run.active()?" · триває":" – "+a.date(run.to));
        ManualOutages.Interval o=interval(a,key);
        if(o!=null)return (o.manual?"Ручне відключення · ":"Відключення · ")+a.date(o.from)+(o.complete?" – "+a.date(o.to):" · триває за журналом");
        return "Ручний період · "+(rows.isEmpty()?"":a.date(rows.get(0).time));
    }
    private static String number(double n){return String.format(UK,"%.1f",n);}
    private static String rateText(double n){return Double.isFinite(n)?number(n)+" %/год":"—";}
    private static double rate(List<Reading> r){
        long[] times=new long[r.size()];int[] values=new int[r.size()];
        for(int i=0;i<r.size();i++){times[i]=r.get(i).time;values[i]=r.get(i).percent;}
        return AutonomyMath.trend(times,values,r.size());
    }
    private static final class ForecastInput {
        final long[] times;final int[] values;
        ForecastInput(MainActivity a,String session){
            ArrayList<Reading> readings=new ArrayList<>();
            for(Reading r:read(a))if(r.session.equals(session))readings.add(r);
            times=new long[readings.size()];values=new int[readings.size()];
            for(int i=0;i<readings.size();i++){times[i]=readings.get(i).time;values[i]=readings.get(i).percent;}
        }
        AutonomyMath.Suggestion at(long time){return AutonomyMath.suggest(time,times,values);}
    }
    private static String duration(long ms){return ms<0?"—":MainActivity.duration(ms);}
    static TextView smallButton(MainActivity a,String title,Runnable action){
        TextView b=a.button(title,false,action);b.setTextSize(14);b.setMinHeight(a.dp(40));return b;
    }
    static void settings(MainActivity a){
        LinearLayout card=a.section("🔋  Автономність",4);
        Switch toggle=new Switch(a);a.styleSwitch(toggle);toggle.setText("Увімкнути автономність");toggle.setTextSize(17);toggle.setTextColor(a.WHITE);toggle.setChecked(enabled(a));card.addView(toggle);
        toggle.setOnCheckedChangeListener((v,on)->{Store.prefs(a).edit().putBoolean(ENABLED,on).apply();if(!on)StationRecharge.interrupt(a);AutonomyReminder.reset(a);AutonomyForecast.sync(a);if(!on&&a.page==4)a.page=0;a.render();});
        if(enabled(a)){
            a.add(card,a.text("Попередження про заряд",16,a.WHITE,true),10);
            for(int level=1;level<=3;level++){
                final int tier=level;int value=AutonomyForecast.threshold(a,level);
                TextView warning=smallButton(a,ChargeLevels.name(level)+": "+(value>0?value+"%":"сповіщення вимкнено · "+AutonomyForecast.colorThreshold(a,level)+"%"),()->lowWarning(a,tier));
                warning.setTextColor(a.chargeColor(level));a.add(card,warning,6);
            }
            int cap=Store.prefs(a).getInt(CAP,0);a.add(card,smallButton(a,cap>0?"Ємність станції: "+cap+" Вт·год":"Ємність станції (необов’язково)",()->capacity(a)),7);StationRechargeUi.settings(a,card);
        }
    }
    private static void lowWarning(MainActivity a,int level){
        Modal modal=new Modal(a,ChargeLevels.name(level));
        modal.add(a.text("Сповіщення під час відключення за розрахунковим зарядом. 0% — вимкнути сповіщення (колір зберігає останній поріг). Пороги мають зменшуватися від низького до критичного.",14,a.MUTED,false),10);
        ValueWheel wheel=new ValueWheel(a,100,AutonomyForecast.threshold(a,level),"Поріг заряду",true);
        modal.panel.addView(wheel,new LinearLayout.LayoutParams(-1,a.dp(132)));
        modal.actions("Зберегти",()->{if(!AutonomyForecast.setThreshold(a,level,wheel.getValue())){modal.error("Вкажіть поріг між сусідніми рівнями.");return;}modal.dialog.dismiss();a.render();});modal.show();
    }
    /** A local modal using the same raised blue tiles and yellow action as the main screen. */
    static final class Modal {
        final MainActivity a;final Dialog dialog;final LinearLayout panel;final TextView error;
        Modal(MainActivity a,String title){this(a,title,true);}
        Modal(MainActivity a,String title,boolean scrollPanel){
            this.a=a;
            dialog=new Dialog(a);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            panel=a.vertical();panel.setPadding(a.dp(16),a.dp(17),a.dp(16),a.dp(14));
            if(a.isGlass())panel.setBackground(AppTheme.dialog(a));else a.raised(panel,false,false);panel.setFocusableInTouchMode(true);
            panel.addView(a.text(title,20,a.WHITE,true));
            error=a.text("",13,0xffff9a9a,false);error.setVisibility(View.GONE);
            if(scrollPanel){
                ScrollView scroll=new ScrollView(a);
                scroll.setFillViewport(false);scroll.setVerticalScrollBarEnabled(false);scroll.setClipToPadding(false);
                scroll.addView(panel,new ScrollView.LayoutParams(-1,-2));
                dialog.setContentView(scroll);
            }else{
                // A list dialog has exactly one scrolling view; its header and footer stay fixed.
                panel.setClipChildren(true);panel.setClipToPadding(true);dialog.setContentView(panel);
            }
            dialog.setCanceledOnTouchOutside(true);
        }
        void add(View view,int top){a.add(panel,view,top);}
        void error(String text){error.setText(text);error.setVisibility(View.VISIBLE);error.announceForAccessibility(text);}
        void actions(String positive,Runnable save){
            add(error,5);
            LinearLayout row=a.horizontal();
            TextView cancel=a.button("Скасувати",false,dialog::dismiss),confirm=a.button(positive,true,save);
            cancel.setTextSize(15);confirm.setTextSize(15);
            LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,-2,1);left.rightMargin=a.dp(5);
            row.addView(cancel,left);LinearLayout.LayoutParams right=new LinearLayout.LayoutParams(0,-2,1);right.leftMargin=a.dp(5);row.addView(confirm,right);
            add(row,14);
        }
        void show(){
            panel.requestFocus();
            Window w=dialog.getWindow();
            if(w!=null){w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);w.setDimAmount(.55f);w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);}
            dialog.show();
            w=dialog.getWindow();
            if(w!=null){int width=Math.min(a.dp(420),a.getResources().getDisplayMetrics().widthPixels-a.dp(26));w.setLayout(Math.max(a.dp(200),width),-2);}
        }
    }
    private static GradientDrawable fieldBackground(MainActivity a,boolean focus){
        GradientDrawable g=new GradientDrawable();g.setColor(a.DARK);g.setCornerRadius(a.dp(12));g.setStroke(a.dp(focus?2:1),focus?a.YELLOW:a.EDGE);return g;
    }
    static EditText numberField(MainActivity a,int digits,int size,String description){
        EditText field=new EditText(a);
        field.setId(View.generateViewId());field.setSingleLine(true);field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(digits)});
        field.setTextColor(a.YELLOW);field.setHintTextColor(a.MUTED);field.setTextSize(size);field.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        field.setGravity(Gravity.CENTER);field.setPadding(a.dp(9),a.dp(5),a.dp(9),a.dp(5));field.setMinHeight(a.dp(54));field.setSelectAllOnFocus(true);field.setContentDescription(description);
        StateListDrawable state=new StateListDrawable();state.addState(new int[]{android.R.attr.state_focused},fieldBackground(a,true));state.addState(new int[]{},fieldBackground(a,false));field.setBackground(state);
        return field;
    }
    /** Scrollable native wheel, with the app's colors and no text-keyboard entry. */
    private static final class ValueWheel extends NumberPicker {
        private static String[] percentages(int max){String[] labels=new String[max+1];for(int i=0;i<=max;i++)labels[i]=i+"%";return labels;}
        ValueWheel(MainActivity a,int max,int selected,String description,boolean percentage){
            this(a,max,selected,description,percentage?percentages(max):null,!percentage);
        }
        ValueWheel(MainActivity a,int max,int selected,String description,String[] labels,boolean wrap){
            super(a);
            setId(View.generateViewId());
            setMinValue(0);setMaxValue(max);
            if(labels!=null)setDisplayedValues(labels);else setFormatter(n->String.format(Locale.ROOT,"%02d",n));
            setWrapSelectorWheel(wrap);setValue(selected);
            setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            setContentDescription(description);
            GradientDrawable band=new GradientDrawable();
            band.setColor(a.isLight()?0xffdbe5f0:a.isGraphite()?0xff394551:a.isGlass()?0xff42536e:0xff124c78);band.setCornerRadius(a.dp(8));band.setStroke(a.dp(1),a.EDGE);
            LayerDrawable background=new LayerDrawable(new Drawable[]{fieldBackground(a,false),band});
            background.setLayerInset(1,a.dp(4),0,a.dp(4),0);
            background.setLayerHeight(1,a.dp(43));
            background.setLayerGravity(1,Gravity.FILL_HORIZONTAL|Gravity.CENTER_VERTICAL);
            setBackground(background);
            if(android.os.Build.VERSION.SDK_INT>=29){
                setTextColor(a.YELLOW);
                setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,25,a.getResources().getDisplayMetrics()));
                setSelectionDividerHeight(0);
            }else{
                // On legacy Android the system paints the scrolling labels;
                // color the visible center editor without private API/reflection.
                for(int i=0;i<getChildCount();i++)if(getChildAt(i) instanceof EditText){
                    EditText editor=(EditText)getChildAt(i);editor.setTextColor(a.YELLOW);editor.setTextSize(25);
                }
            }
        }
        @Override public boolean dispatchTouchEvent(MotionEvent event){
            int action=event.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN&&getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
            boolean handled=super.dispatchTouchEvent(event);
            if((action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL||!handled)&&getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
            return handled;
        }
    }
    private static void capacity(MainActivity a){
        Modal modal=new Modal(a,"Ємність батареї");
        modal.add(a.text("Номінальна ємність, Вт·год",14,a.MUTED,false),12);
        EditText field=numberField(a,8,26,"Номінальна ємність у ват-годинах");field.setHint("1024");
        int stored=Store.prefs(a).getInt(CAP,0);if(stored>0)field.setText(String.valueOf(stored));
        modal.add(field,6);
        modal.add(a.text("Для приблизної оцінки витрат енергії. Порожнє поле вимикає розрахунок у ватах.",13,a.MUTED,false),9);
        modal.actions("Зберегти",()->{try{String s=field.getText().toString().trim();int wh=s.isEmpty()?0:Integer.parseInt(s);if(wh<0||wh>10000000)throw new IllegalArgumentException();Store.prefs(a).edit().putInt(CAP,wh).apply();modal.dialog.dismiss();a.render();}catch(IllegalArgumentException e){modal.error("Введіть коректну ємність");}});
        modal.show();
    }
    /** Bounded, clipped list, not a ScrollView nested inside another ScrollView. */
    static ScrollView scrollList(MainActivity a,Modal modal,LinearLayout list,int estimatedHeightDp,int reservedDp){
        android.graphics.Rect screen=new android.graphics.Rect();
        a.getWindow().getDecorView().getWindowVisibleDisplayFrame(screen);
        int available=screen.height()>0?screen.height():a.getResources().getDisplayMetrics().heightPixels;
        int limit=Math.max(a.dp(70),Math.min(a.dp(410),available-a.dp(reservedDp)));
        ScrollView scroll=new ScrollView(a);
        scroll.setFillViewport(false);scroll.setVerticalScrollBarEnabled(true);
        scroll.setClipChildren(true);scroll.setClipToPadding(true);
        list.setClipChildren(true);list.setClipToPadding(true);
        scroll.addView(list,new ScrollView.LayoutParams(-1,-2));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,Math.min(limit,a.dp(estimatedHeightDp)));
        lp.topMargin=a.dp(5);modal.panel.addView(scroll,lp);return scroll;
    }
    private static void chooseSeries(MainActivity a){chooseSeries(a,0);}
    private static void chooseSeries(MainActivity a,int scrollY){
        LinkedHashMap<String,AutonomySession> runs=runs(a);
        LinkedHashMap<String,ArrayList<Reading>> all=groups(read(a),runs);
        if(all.isEmpty())return;
        String selected=AutonomySeriesEdit.selection(a.autonomySession,activeId(a),all.keySet());
        Modal modal=new Modal(a,"Історія моніторингів",false);
        LinearLayout list=a.vertical();
        for(String id:all.keySet()){
            ArrayList<Reading> readings=all.get(id);
            LinearLayout row=a.horizontal();
            TextView choice=a.button(label(a,id,readings,runs)+"\n"+AutonomySeriesEdit.count(readings.size()),id.equals(selected),()->{
                selectSeries(a,id);modal.dialog.dismiss();a.render();
            });
            choice.setTextSize(13);choice.setMinHeight(a.dp(72));choice.setPadding(a.dp(6),a.dp(8),a.dp(6),a.dp(8));
            LinearLayout.LayoutParams main=new LinearLayout.LayoutParams(0,-2,1);main.rightMargin=a.dp(5);row.addView(choice,main);
            TextView remove=a.button("Видалити",false,()->confirmDeleteSeries(a,id,modal,list.getParent() instanceof ScrollView?((ScrollView)list.getParent()).getScrollY():0));
            remove.setTextSize(11);remove.setTextColor(a.red());remove.setMinHeight(a.dp(48));remove.setPadding(a.dp(3),a.dp(8),a.dp(3),a.dp(8));
            remove.setContentDescription("Видалити моніторинг "+label(a,id,readings,runs));
            row.addView(remove,new LinearLayout.LayoutParams(a.dp(68),-2));
            a.add(list,row,7);
        }
        ScrollView scroll=scrollList(a,modal,list,Math.max(84,all.size()*84),175);
        modal.add(a.button("Скасувати",false,modal.dialog::dismiss),10);modal.show();
        if(scrollY>0)scroll.post(()->scroll.scrollTo(0,scrollY));
    }
    private static void confirmDeleteSeries(MainActivity a,String id,Modal picker,int scrollY){
        LinkedHashMap<String,AutonomySession> runs=runs(a);
        ArrayList<Reading> rows=groups(read(a),runs).get(id);
        if(rows==null)return;
        AutonomySession run=runs.get(id);
        Modal confirm=new Modal(a,"Видалити моніторинг?");
        confirm.add(a.text(label(a,id,rows,runs)+"\n"+AutonomySeriesEdit.count(rows.size()),16,a.WHITE,true),9);
        confirm.add(a.text((run!=null&&run.active()?"Поточний моніторинг буде зупинено, а нагадування скасовано. ":"")
            +"Усі заміри й прив’язані до цієї серії дані пристроїв буде видалено. Дію не можна скасувати.",14,a.MUTED,false),8);
        confirm.actions("Видалити",()->{
            boolean wasActive=false;
            synchronized(AutonomyForecast.class){
                ArrayList<Reading> readings=read(a);
                LinkedHashMap<String,AutonomySession> current=runs(a);
                AutonomySession target=current.get(id);
                wasActive=target!=null&&target.active();
                int previous=readings.size();
                if(AutonomySeriesEdit.delete(id,readings,r->r.session,current)){
                    SharedPreferences.Editor editor=seriesEditor(a,readings,current);
                    AutonomyLoadStore.removeSeries(a,editor,id);
                    AutonomyLoadUi.removeSeries(a,editor,id);
                    editor.apply();
                    if(readings.size()!=previous)AutonomyForecast.seriesDeleted(a);else AutonomyForecast.sync(a);
                }
                a.autonomySession=AutonomySeriesEdit.selection(a.autonomySession,activeId(a),groups(readings,current).keySet());
            }
            if(wasActive)AutonomyReminder.reset(a);
            a.autonomyReadingsExpanded=false;a.autonomyComparisonExpanded=false;a.autonomySeriesLoadExpanded=false;
            confirm.dialog.dismiss();picker.dialog.dismiss();a.render();
            // Keep the refreshed picker available for managing more old series.
            chooseSeries(a,scrollY);
        });confirm.show();
    }
    private static void delete(MainActivity a,Reading r){
        Modal modal=new Modal(a,"Видалити замір?");
        modal.add(a.text(a.date(r.time)+" · "+r.percent+"%",17,a.WHITE,true),12);
        modal.actions("Видалити",()->{ArrayList<Reading> data=read(a);data.removeIf(x->x.id.equals(r.id));write(a,data,runs(a));modal.dialog.dismiss();a.render();});
        modal.show();
    }
    static void home(MainActivity a){
        String key=activeId(a);
        LinearLayout card=a.compactTile(a.body,false,6,6,0f),header=a.horizontal();
        TextView title=a.text("Прогноз станції",14,a.WHITE,true);header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        homeAction(a,header,"Пристрої",()->AutonomyLoadUi.quickDevices(a));
        homeActionDivider(a,header);
        homeAction(a,header,"Уточнити %",()->correctCharge(a));
        homeActionDivider(a,header);
        homeAction(a,header,key.isEmpty()?"Почати":"+ %",()->{if(key.isEmpty()){open(a,"");entry(a,Mode.START,null,"");}else entry(a,Mode.ADD,null,key);});
        card.addView(header);
        // A single read-only row: charge and time estimates centered within their columns.
        LinearLayout values=a.horizontal();values.setBaselineAligned(false);
        a.autonomyForecastValue=a.text("",27,a.YELLOW,true);
        a.center(a.autonomyForecastValue);
        a.autonomyForecastValue.setSingleLine(true);
        a.autonomyForecastValue.setHorizontallyScrolling(false);
        a.autonomyForecastValue.setAutoSizeTextTypeUniformWithConfiguration(12,27,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        values.addView(a.autonomyForecastValue,new LinearLayout.LayoutParams(0,-1,0.28f));
        homeActionDivider(a,values);
        a.autonomyForecastRemaining=a.text("",20,a.WHITE,true);
        a.center(a.autonomyForecastRemaining);
        a.autonomyForecastRemaining.setSingleLine(true);
        a.autonomyForecastRemaining.setHorizontallyScrolling(false);
        a.autonomyForecastRemaining.setAutoSizeTextTypeUniformWithConfiguration(10,20,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        values.addView(a.autonomyForecastRemaining,new LinearLayout.LayoutParams(0,-1,0.40f));
        a.autonomyForecastUntilDivider=homeActionDivider(a,values);
        a.autonomyForecastUntil=a.text("",20,a.WHITE,true);
        a.center(a.autonomyForecastUntil);
        a.autonomyForecastUntil.setSingleLine(true);
        a.autonomyForecastUntil.setHorizontallyScrolling(false);
        a.autonomyForecastUntil.setAutoSizeTextTypeUniformWithConfiguration(10,20,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        values.addView(a.autonomyForecastUntil,new LinearLayout.LayoutParams(0,-1,0.32f));
        card.addView(values,new LinearLayout.LayoutParams(-1,a.dp(35)));
        a.autonomyForecastMeter=new AppTheme.Meter(a);LinearLayout.LayoutParams meter=new LinearLayout.LayoutParams(-1,a.dp(6));meter.topMargin=a.dp(4);card.addView(a.autonomyForecastMeter,meter);
        a.autonomyForecastDetail=a.text("",12,a.MUTED,false);a.center(a.autonomyForecastDetail);a.autonomyForecastDetail.setMaxLines(2);a.autonomyForecastDetail.setEllipsize(android.text.TextUtils.TruncateAt.END);a.add(card,a.autonomyForecastDetail,1);
        AutonomyForecast.updateHome(a);
    }
    // Compact text-only actions on the home forecast; other screens keep their buttons.
    private static void homeAction(MainActivity a,LinearLayout header,String label,Runnable action){
        TextView v=a.text(label,12,a.WHITE,true);
        a.center(v);v.setSingleLine(true);v.setMinHeight(a.dp(32));
        v.setPadding(a.dp(4),a.dp(3),a.dp(4),a.dp(3));
        a.press(v,action);header.addView(v,new LinearLayout.LayoutParams(-2,-2));
    }
    private static View homeActionDivider(MainActivity a,LinearLayout header){
        View divider=new View(a);divider.setBackgroundColor(a.EDGE);
        divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.dp(1),a.dp(14));
        lp.gravity=Gravity.CENTER_VERTICAL;lp.leftMargin=a.dp(2);lp.rightMargin=a.dp(2);
        header.addView(divider,lp);return divider;
    }
    private static void correctCharge(MainActivity a){
        Modal modal=new Modal(a,"Уточнити заряд станції");
        modal.add(a.text("Вкажіть фактичний заряд зараз. Прогноз буде перераховано від цього значення.",14,a.MUTED,false),10);
        ValueWheel wheel=new ValueWheel(a,100,AutonomyForecast.correctionSuggestion(a),"Фактичний заряд, відсотки",true);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,a.dp(126));lp.topMargin=a.dp(8);modal.panel.addView(wheel,lp);
        modal.actions("Зберегти",()->{
            AutonomyForecast.correct(a,wheel.getValue());
            modal.dialog.dismiss();AutonomyForecast.updateHome(a);
        });
        modal.show();
    }
    private static void open(MainActivity a,String key){a.page=4;a.backgroundPage=false;a.diagnosticsPage=false;a.autonomySession=key;a.render();}
    private static void reminders(MainActivity a,LinearLayout card,AutonomySession running){
        Switch toggle=AutonomyLoadUi.toggle(a,"Нагадування внести дані",AutonomyReminder.checked(a));
        a.add(card,toggle,8);
        toggle.setOnCheckedChangeListener((v,on)->{AutonomyReminder.setChecked(a,on);a.render();});
        if(!toggle.isChecked())return;
        int selected=AutonomyReminderPlan.index(AutonomyReminder.minutes(a));
        a.add(card,smallButton(a,"Інтервал: "+AutonomyReminderPlan.LABELS[selected]+"  ▾",()->{
            Modal modal=new Modal(a,"Інтервал нагадування");
            ValueWheel choice=new ValueWheel(a,AutonomyReminderPlan.LABELS.length-1,selected,"Інтервал нагадування",AutonomyReminderPlan.LABELS,false);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,a.dp(132));lp.topMargin=a.dp(10);modal.panel.addView(choice,lp);
            modal.actions("Зберегти",()->{AutonomyReminder.setMinutes(a,AutonomyReminderPlan.MINUTES[choice.getValue()]);modal.dialog.dismiss();a.render();});
            modal.show();
        }),4);
        if(running==null){a.add(card,a.text("Очікує початку моніторингу",12,a.MUTED,false),5);return;}
        long next=AutonomyReminder.next(a);
        String error=AutonomyReminder.error(a);
        if(!error.isEmpty())a.add(card,a.text(error,12,0xffff9a9a,false),5);
        else if(next>0)a.add(card,a.text("Наступне нагадування: "+a.date(next),12,a.MUTED,false),5);
        if(!AutonomyReminder.notificationsAllowed(a))a.add(card,a.text("Сповіщення вимкнені. Перевірте дозволи Android і налаштування сповіщень.",12,a.YELLOW,false),6);
        if(android.os.Build.VERSION.SDK_INT>=31&&!AutonomyReminder.exact(a)){
            a.add(card,a.text("Android може затримувати нагадування без дозволу на точні будильники.",12,a.MUTED,false),6);
            a.add(card,smallButton(a,"Дозволити точні нагадування",()->{
                if(!a.launchSetting(new android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,a.appUri())))a.appDetails();
            }),5);
        }
    }
    static LinearLayout panel(MainActivity a,String title,String summary,boolean expanded,Runnable toggle){
        return panel(a,a.body,title,summary,expanded,toggle);
    }
    static LinearLayout panel(MainActivity a,LinearLayout parent,String title,String summary,boolean expanded,Runnable toggle){
        boolean nested=parent!=a.body;
        LinearLayout tile=nested?a.vertical():a.accordionTile(parent),heading=a.horizontal(),labels=a.vertical();
        if(nested){tile.setBackground(AppTheme.inset(a));tile.setPadding(a.dp(10),a.dp(9),a.dp(10),a.dp(9));a.add(parent,tile,7);}
        if(!nested)a.accordionHeading(heading);
        labels.addView(a.text(title,nested?16:18,a.WHITE,true));
        if(summary!=null&&!summary.isEmpty())a.add(labels,a.text(summary,13,a.MUTED,false),1);
        heading.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        heading.addView(a.text(expanded?"⌃":"⌄",24,a.YELLOW,true));tile.addView(heading);a.press(heading,toggle);
        if(!expanded)return null;
        LinearLayout card=a.vertical();a.add(tile,card,7);return card;
    }
    private static void selectSeries(MainActivity a,String id){
        if(!id.equals(a.autonomySession)){a.autonomyReadingsExpanded=false;a.autonomyComparisonExpanded=false;a.autonomySeriesLoadExpanded=false;}
        a.autonomySession=id;a.autonomyHistoryExpanded=true;a.autonomyResultsExpanded=true;
    }
    static void show(MainActivity a){
        LinkedHashMap<String,AutonomySession> runs=runs(a);
        LinkedHashMap<String,ArrayList<Reading>> all=groups(read(a),runs);
        AutonomySession running=active(runs);
        if(all.isEmpty())a.autonomySession="";
        else if(!all.containsKey(a.autonomySession))a.autonomySession=running!=null&&all.containsKey(running.id)?running.id:all.keySet().iterator().next();
        String selected=a.autonomySession;ArrayList<Reading> readings=all.getOrDefault(selected,new ArrayList<>());AutonomySession series=runs.get(selected);
        showOverview(a,all);
        LinearLayout status=panel(a,"Поточний моніторинг",running==null?"Не активний":"Триває · "+a.date(running.from),a.autonomyMonitorExpanded,()->{a.autonomyMonitorExpanded=!a.autonomyMonitorExpanded;a.render();});
        if(status!=null){
            if(running==null)a.add(status,a.button("Розпочати моніторинг",true,()->entry(a,Mode.START,null,"")),3);
            else{
                a.add(status,a.button("+ Додати замір заряду",true,()->entry(a,Mode.ADD,null,running.id)),3);
                a.add(status,a.button("Завершити моніторинг",false,()->entry(a,Mode.FINISH,null,running.id)),6);
                reminders(a,status,running);
            }
        }
        AutonomyLoadUi.profile(a,running==null?"":running.id);
        LinearLayout historical=panel(a,"Історія моніторингів","Серій: "+all.size(),a.autonomyHistoryExpanded,()->{a.autonomyHistoryExpanded=!a.autonomyHistoryExpanded;if(!a.autonomyHistoryExpanded){a.autonomyResultsExpanded=false;a.autonomyReadingsExpanded=false;a.autonomySeriesLoadExpanded=false;}a.render();});
        if(historical!=null){
            if(all.isEmpty())a.add(historical,a.text("Ще немає збережених серій.",14,a.MUTED,false),5);
            else{
                showHistory(a,historical,running,selected,readings,runs,series);
                String resultSummary=readings.isEmpty()?"Немає замірів":readings.get(readings.size()-1).percent+"% · "+rateText(rate(readings))+" · "+a.date(readings.get(readings.size()-1).time);
                LinearLayout result=panel(a,historical,"Результати та графік",resultSummary,a.autonomyResultsExpanded,()->{a.autonomyResultsExpanded=!a.autonomyResultsExpanded;a.render();});
                if(result!=null){
                    if(readings.isEmpty())a.add(result,a.text("Для розрахунку автономності потрібні щонайменше два заміри.",14,a.MUTED,false),5);
                    else showResults(a,result,selected,readings,series);
                }
                LinearLayout measured=panel(a,historical,"Заміри",AutonomySeriesEdit.count(readings.size()),a.autonomyReadingsExpanded,()->{a.autonomyReadingsExpanded=!a.autonomyReadingsExpanded;a.render();});
                if(measured!=null){if(readings.isEmpty())a.add(measured,a.text("Немає замірів",13,a.MUTED,false),5);else showReadings(a,measured,readings);}
                AutonomyLoadUi.seriesLoad(a,historical,all,runs,selected);
            }
        }
        AutonomyLoadUi.compare(a,all,selected);
        StationRechargeUi.show(a);
    }
    private static void showOverview(MainActivity a,Map<String,ArrayList<Reading>> all){
        long now=System.currentTimeMillis();
        Map<String,List<AutonomyComparison.Sample>> samples=new LinkedHashMap<>();
        for(Map.Entry<String,ArrayList<Reading>> entry:all.entrySet()){
            List<AutonomyComparison.Sample> points=new ArrayList<>();
            for(Reading r:entry.getValue())if(r.time<=now)points.add(new AutonomyComparison.Sample(r.time,r.percent));
            samples.put(entry.getKey(),points);
        }
        AutonomyComparison.Load current=AutonomyLoadStore.load(AutonomyLoadStore.profile(a));
        List<AutonomySummary.Row> rows=AutonomySummary.summarize(samples,AutonomyLoadStore.history(a),current);
        RechargeCycleMath.State charge=StationRecharge.enabled(a)?StationRecharge.view(a):null;
        double idle=charge==null?Double.NaN:charge.average();
        // This overview is always visible, independent of the expandable panels.
        LinearLayout tile=a.accordionTile(a.body);
        if(rows.isEmpty())a.add(tile,TimelinePanel.summaryText(a,"Недостатньо замірів для розрахунку за пристроями.",13,a.MUTED,false),4);
        else{
            a.add(tile,TimelinePanel.summaryText(a,"Середній розряд · час від 100%",12,a.MUTED,false),3);
            int cap=Store.prefs(a).getInt(CAP,0);
            boolean firstRow=true;
            for(AutonomySummary.Row r:rows){
                if(!firstRow)TimelinePanel.summaryLine(a,tile,6);
                firstRow=false;
                double rate=r.rate();
                a.add(tile,TimelinePanel.summaryText(a,AutonomyLoadUi.names(r.load)+(r.load.matches(current)?" · поточний набір":""),14,a.WHITE,true),5);
                LinearLayout metrics=a.horizontal();metrics.setBaselineAligned(false);
                TimelinePanel.summaryColumn(a,metrics,"",rateText(rate),a.YELLOW,16);
                TimelinePanel.summaryColumn(a,metrics,"","≈ "+duration(AutonomyMath.remaining(100,rate)),a.YELLOW,16);
                a.add(tile,metrics,3);
                String more="Серій: "+r.sessions.size();
                if(cap>0)more+=" · ≈ "+number(rate*cap/100)+" Вт від батареї";
                a.add(tile,TimelinePanel.summaryText(a,more,12,a.MUTED,false),3);
            }
            if(current.known&&!rows.get(0).load.matches(current))a.add(tile,TimelinePanel.summaryText(a,"Для поточного набору ще немає достатніх замірів.",12,a.MUTED,false),4);
        }
        if(charge!=null){
            double charging=AutonomySummary.averageTopUp(charge);
            TimelinePanel.summaryLine(a,tile,6);
            a.add(tile,TimelinePanel.summaryText(a,"Середній час між підзаряджаннями",12,a.MUTED,false),0);
            LinearLayout metrics=a.horizontal();metrics.setBaselineAligned(false);metrics.setGravity(Gravity.TOP);
            TimelinePanel.summaryColumn(a,metrics,"100% → 95%",Double.isFinite(idle)?duration(Math.round(idle)):"немає врахованих циклів",Double.isFinite(idle)?a.YELLOW:a.MUTED,16);
            TimelinePanel.summaryColumn(a,metrics,"95% → 100%",Double.isFinite(charging)?"≈ "+duration(Math.round(charging)):"—",Double.isFinite(charging)?a.YELLOW:a.MUTED,16);
            a.add(tile,metrics,4);
            if(Double.isFinite(charging))a.add(tile,TimelinePanel.summaryText(a,"Циклів: "+charge.count(),12,a.WHITE,false),4);
        }
    }
    private static void showHistory(MainActivity a,LinearLayout card,AutonomySession running,String selected,ArrayList<Reading> readings,Map<String,AutonomySession> runs,AutonomySession series){
        TextView choose=a.button(label(a,selected,readings,runs)+" · "+AutonomySeriesEdit.count(readings.size())+"  ▾",false,()->chooseSeries(a));choose.setTextSize(13);
        a.add(card,choose,5);
        if(running!=null&&!selected.equals(running.id))a.add(card,smallButton(a,"Показати поточну серію",()->{selectSeries(a,running.id);a.render();}),5);
        long lastDay=series!=null?series.to:readings.isEmpty()?0:readings.get(readings.size()-1).time;
        ManualOutages.Interval legacy=interval(a,selected);if(series==null&&legacy!=null)lastDay=legacy.to;
        if((series==null||!series.active())&&lastDay>=AutonomyTime.dayStart(System.currentTimeMillis(),TimeZone.getDefault())){
            a.add(card,smallButton(a,"+ Додати попередній замір до цієї серії",()->entry(a,Mode.ADD,null,selected)),6);
        }
        if(series!=null&&!series.active())a.add(card,a.text("Завершено: "+a.date(series.to)+" · "+duration(series.to-series.from),13,a.MUTED,false),6);
    }
    private static void showResults(MainActivity a,LinearLayout card,String selected,ArrayList<Reading> readings,AutonomySession series){
        Reading f=readings.get(0),l=readings.get(readings.size()-1);double rate=rate(readings);
        card.addView(a.text(l.percent+"%",33,a.YELLOW,true));
        a.add(card,a.text("Останній замір: "+a.date(l.time),13,a.MUTED,false),3);
        a.add(card,a.text("Середній розряд: "+rateText(rate),18,a.WHITE,true),8);
        a.add(card,a.text("Період замірів: "+duration(l.time-f.time)+" · "+f.percent+"% → "+l.percent+"%",14,a.WHITE,false),5);
        long remain=AutonomyMath.remaining(l.percent,rate);
        ManualOutages.Interval off=interval(a,selected);
        String current=match(a,System.currentTimeMillis());
        boolean ongoing=series!=null?series.active()&&!current.isEmpty():off!=null&&!off.complete&&!off.manual&&selected.equals(current);
        if(remain>=0){
            a.add(card,a.text("Залишок на момент заміру: "+duration(remain),17,a.WHITE,true),5);
            if(Double.isFinite(rate))a.add(card,a.text("Від 100%: ≈ "+duration(AutonomyMath.remaining(100,rate)),14,a.WHITE,false),4);
            a.add(card,a.text("Прогноз до 0%: "+a.date(l.time+remain),14,a.WHITE,false),4);
            long target=ongoing?scheduledEnd(a,System.currentTimeMillis()):-1;
            if(target>l.time&&Double.isFinite(rate))a.add(card,a.text("До "+TimelinePanel.fmt(target,"HH:mm")+" за графіком: ≈ "+number(AutonomyMath.at(l.percent,rate,target-l.time))+"%",14,a.YELLOW,true),5);
            int cap=Store.prefs(a).getInt(CAP,0);if(cap>0&&Double.isFinite(rate))a.add(card,a.text("Витрати від батареї: ≈ "+number(rate*cap/100)+" Вт (за номінальною ємністю)",14,a.WHITE,false),5);
        }else a.add(card,a.text("Потрібно два заміри зі зниженням заряду після останнього його зростання.",13,a.MUTED,false),5);
        a.add(card,a.text("Прогноз орієнтовний, без урахування змін навантаження та похибки індикатора заряду.",12,a.MUTED,false),8);
        if(readings.size()>1)a.add(card,new BatteryGraph(a,readings),10);
    }
    private static void showReadings(MainActivity a,LinearLayout history,ArrayList<Reading> readings){
        for(int i=readings.size()-1;i>=0;i--){
            Reading r=readings.get(i);LinearLayout row=a.horizontal();
            String desc=a.date(r.time)+" · "+r.percent+"%";
            if(i>0){Reading p=readings.get(i-1);double rr=AutonomyMath.rate(p.percent,r.percent,r.time-p.time);desc+="\n"+(r.percent>p.percent?"Заряд зріс":r.percent==p.percent?"Без змін":rateText(rr));}
            row.addView(a.text(desc,15,a.WHITE,false),new LinearLayout.LayoutParams(0,-2,1));
            row.addView(smallButton(a,"✎",()->entry(a,Mode.EDIT,r,r.session)),new LinearLayout.LayoutParams(a.dp(44),-2));row.addView(smallButton(a,"×",()->delete(a,r)),new LinearLayout.LayoutParams(a.dp(44),-2));a.add(history,row,7);
        }
    }
    private static long scheduledEnd(MainActivity a,long now){
        try{
            SharedPreferences p=Store.prefs(a);String group=p.getString("outage_group","");
            if(!a.outageEnabled()||!group.equals(p.getString("outage_cache_group",""))||now-p.getLong("outage_cache_fetched",0)>OutageSchedule.MAX_AGE)return -1;
            String raw=p.getString("outage_cache_json","");long day=TimelinePanel.dayStart(now);
            List<OutageSchedule.Window> plan=OutageSchedule.parseDate(raw,group,day,true);
            Calendar c=TimelinePanel.cal(now);int min=c.get(Calendar.HOUR_OF_DAY)*60+c.get(Calendar.MINUTE);
            for(OutageSchedule.Window w:plan)if(!w.tentative&&w.from<=min&&min<w.to){
                if(w.to==1440)return -1; // Do not guess the end of a cross-midnight window.
                Calendar target=TimelinePanel.cal(day);target.add(Calendar.MINUTE,w.to);return target.getTimeInMillis();
            }
        }catch(Exception ignored){}return -1;
    }
    private enum Mode {START, ADD, EDIT, FINISH}
    private static void entry(MainActivity a,Mode mode,Reading old,String target){
        if(!enabled(a))return;
        Map<String,AutonomySession> existing=runs(a);
        AutonomySession series=existing.get(target);
        if(mode==Mode.START&&active(existing)!=null){open(a,active(existing).id);return;}
        if(mode==Mode.FINISH&&(series==null||!series.active()))return;
        String heading=mode==Mode.START?"Розпочати моніторинг":mode==Mode.FINISH?"Завершити моніторинг":mode==Mode.EDIT?"Змінити замір":"Додати замір";
        Modal modal=new Modal(a,heading);
        String chargeLabel=mode==Mode.START?"Початковий заряд":mode==Mode.FINISH?"Кінцевий заряд":"Заряд батареї";
        modal.add(a.text(chargeLabel,14,a.MUTED,true),12);
        CheckBox finalReading=new CheckBox(a);
        finalReading.setText("Зберегти кінцевий замір");finalReading.setTextColor(a.WHITE);finalReading.setTextSize(14);finalReading.setChecked(true);
        finalReading.setButtonTintList(new android.content.res.ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{a.YELLOW,a.MUTED}));
        if(mode==Mode.FINISH)modal.add(finalReading,4);
        ValueWheel charge=new ValueWheel(a,100,old==null?100:old.percent,chargeLabel+", відсотки",true);
        // The percent wheel stops at 0 and 100 rather than wrapping.
        LinearLayout.LayoutParams chargeLp=new LinearLayout.LayoutParams(-1,a.dp(126));chargeLp.topMargin=a.dp(6);modal.panel.addView(charge,chargeLp);
        TextView suggestion=a.text("",12,a.MUTED,false);
        if(mode!=Mode.EDIT)modal.add(suggestion,5);
        Calendar initial=Calendar.getInstance();if(old!=null)initial.setTimeInMillis(old.time);
        modal.add(a.text("Час заміру",14,a.MUTED,true),12);
        ValueWheel hour=new ValueWheel(a,23,initial.get(Calendar.HOUR_OF_DAY),"Години",false);
        ValueWheel minute=new ValueWheel(a,59,initial.get(Calendar.MINUTE),"Хвилини",false);
        LinearLayout clock=a.horizontal();clock.addView(hour,new LinearLayout.LayoutParams(0,a.dp(132),1));
        TextView colon=a.text(":",27,a.WHITE,true);a.center(colon);clock.addView(colon,new LinearLayout.LayoutParams(a.dp(24),-2));clock.addView(minute,new LinearLayout.LayoutParams(0,a.dp(132),1));
        modal.add(clock,6);
        boolean[] reminderDraft={AutonomyReminder.checked(a)};
        int[] reminderInterval={AutonomyReminderPlan.index(AutonomyReminder.minutes(a))};
        if(mode==Mode.START){
            Switch reminder=AutonomyLoadUi.toggle(a,"Нагадування внести дані",reminderDraft[0]);
            modal.add(reminder,10);
            LinearLayout options=a.vertical();
            TextView interval=smallButton(a,"Інтервал: "+AutonomyReminderPlan.LABELS[reminderInterval[0]]+"  ▾",()->{});
            a.press(interval,()->{
                Modal picker=new Modal(a,"Інтервал нагадування");
                ValueWheel choice=new ValueWheel(a,AutonomyReminderPlan.LABELS.length-1,reminderInterval[0],"Інтервал нагадування",AutonomyReminderPlan.LABELS,false);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,a.dp(132));lp.topMargin=a.dp(10);picker.panel.addView(choice,lp);
                picker.actions("Зберегти",()->{
                    reminderInterval[0]=choice.getValue();
                    interval.setText("Інтервал: "+AutonomyReminderPlan.LABELS[reminderInterval[0]]+"  ▾");
                    picker.dialog.dismiss();
                });picker.show();
            });
            a.add(options,interval,3);
            a.add(options,a.text("Відлік почнеться після збереження першого заміру.",12,a.MUTED,false),5);
            modal.add(options,3);options.setVisibility(reminderDraft[0]?View.VISIBLE:View.GONE);
            reminder.setOnCheckedChangeListener((v,on)->{reminderDraft[0]=on;options.setVisibility(on?View.VISIBLE:View.GONE);});
        }
        // The suggestion follows changes of time only until the user chooses
        // a charge manually. Opening and scrolling alone never saves a reading.
        boolean[] manuallyChanged={false},updating={false};
        ForecastInput forecast=new ForecastInput(a,target);
        if(mode==Mode.START)AutonomyForecast.sync(a);
        Runnable updateSuggestion=()->{
            if(mode==Mode.EDIT||manuallyChanged[0])return;
            long t;
            try{t=AutonomyTime.at(System.currentTimeMillis(),hour.getValue(),minute.getValue(),TimeZone.getDefault());}
            catch(IllegalArgumentException e){return;}
            AutonomyMath.Suggestion prediction=mode==Mode.START?AutonomyForecast.startSuggestion(a,t):forecast.at(t);
            updating[0]=true;charge.setValue(prediction.percent);updating[0]=false;
            suggestion.setText(prediction.estimated?"Прогноз на обраний час: "+prediction.percent+"%. Перевірте фактичний заряд.":prediction.hasPrior?"Попередній заряд: "+prediction.percent+"%. Уточніть фактичний.":mode==Mode.START?"Немає прогнозу на обраний час. Виберіть фактичний заряд.":"Немає попередніх замірів. Виберіть фактичний заряд.");
        };
        charge.setOnValueChangedListener((p,from,to)->{
            if(!updating[0]){manuallyChanged[0]=true;if(mode!=Mode.EDIT)suggestion.setText("Заряд вибрано вручну: "+to+"%");}
        });
        hour.setOnValueChangedListener((p,from,to)->updateSuggestion.run());
        minute.setOnValueChangedListener((p,from,to)->updateSuggestion.run());
        if(mode==Mode.FINISH)finalReading.setOnCheckedChangeListener((b,on)->{
            charge.setVisibility(on?View.VISIBLE:View.GONE);suggestion.setVisibility(on?View.VISIBLE:View.GONE);
        });
        updateSuggestion.run();
        modal.actions(mode==Mode.START?"Розпочати":mode==Mode.FINISH?"Завершити":"Зберегти",()->{
            Integer percent=mode==Mode.FINISH&&!finalReading.isChecked()?null:charge.getValue();
            long now=System.currentTimeMillis(),t;
            try{
                int h=hour.getValue(),m=minute.getValue();
                // A new reading always belongs to today's date. Editing a stored
                // reading does not move its day, including after midnight.
                t=AutonomyTime.at(old==null?now:old.time,h,m,TimeZone.getDefault());
            }catch(IllegalArgumentException e){modal.error("Вкажіть час у форматі 00:00–23:59");return;}
            if(t>now){modal.error("Час не може бути в майбутньому");return;}
            ArrayList<Reading> data=read(a);LinkedHashMap<String,AutonomySession> current=runs(a);
            String id=target;
            if(mode==Mode.START){
                if(active(current)!=null){modal.error("Спочатку завершіть поточний моніторинг");return;}
                id="run:"+UUID.randomUUID();current.put(id,new AutonomySession(id,t,0));
            }
            final String chosenId=id;AutonomySession run=current.get(chosenId);
            if(mode==Mode.FINISH){
                if(run==null||!run.active()){modal.error("Цю серію вже завершено");return;}
                long last=run.from;for(Reading r:data)if(r.session.equals(chosenId))last=Math.max(last,r.time);
                try{current.put(chosenId,run.finish(t,last));}catch(IllegalArgumentException e){modal.error("Час завершення має бути не раніше останнього заміру");return;}
            }else if(run!=null){
                try{current.put(chosenId,run.include(t));}catch(IllegalArgumentException e){modal.error("Час заміру не може бути пізніше завершення серії");return;}
            }
            if(percent!=null){
                boolean same=false;
                for(Reading r:data)if(r.session.equals(chosenId)&&r.time/60000==t/60000&&(old==null||!r.id.equals(old.id))){
                    if(mode==Mode.FINISH&&r.percent==percent){same=true;break;}
                    modal.error("На цей час уже є замір. Змініть його або виберіть інший час.");return;
                }
                if(!same){
                    if(old!=null)data.removeIf(r->r.id.equals(old.id));
                    data.add(new Reading(old==null?UUID.randomUUID().toString():old.id,chosenId,t,percent));
                }
            }
            write(a,data,current,mode==Mode.START?chosenId:null,t);
            if(mode==Mode.START){
                a.autonomyMonitorExpanded=true;
                Store.prefs(a).edit().putBoolean(AutonomyReminder.CHECKED,reminderDraft[0])
                    .putInt(AutonomyReminder.INTERVAL,AutonomyReminderPlan.MINUTES[reminderInterval[0]]).apply();
            }
            if(mode==Mode.START||mode==Mode.FINISH||mode==Mode.ADD&&chosenId.equals(activeId(a)))AutonomyReminder.reset(a);
            selectSeries(a,chosenId);modal.dialog.dismiss();a.render();
        });modal.show();
    }
    static final class BatteryGraph extends View {
        final MainActivity a;final List<Reading> rows;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        BatteryGraph(MainActivity a,List<Reading> rows){super(a);this.a=a;this.rows=rows;setContentDescription("Графік введених відсотків заряду за часом");setMinimumHeight(a.dp(145));}
        @Override protected void onMeasure(int w,int h){setMeasuredDimension(MeasureSpec.getSize(w),a.dp(150));}
        @Override protected void onDraw(Canvas c){
            float left=a.dp(36),right=getWidth()-a.dp(12),top=a.dp(12),bottom=getHeight()-a.dp(27);if(right<=left)return;
            p.setTextSize(a.dp(10));p.setStrokeWidth(a.dp(1));
            for(int pc:new int[]{0,25,50,75,100}){float y=AutonomyMath.chargeY(pc,top,bottom);p.setColor(a.EDGE);c.drawLine(left,y,right,y,p);p.setColor(a.MUTED);c.drawText(pc+"%",a.dp(1),y+a.dp(3),p);}
            long first=rows.get(0).time,last=rows.get(rows.size()-1).time;float px=0,py=0;
            for(int i=0;i<rows.size();i++){Reading r=rows.get(i);float x=left+(right-left)*(r.time-first)/(float)Math.max(1,last-first),y=AutonomyMath.chargeY(r.percent,top,bottom);p.setColor(a.YELLOW);p.setStrokeWidth(a.dp(2));if(i>0)c.drawLine(px,py,x,y,p);c.drawCircle(x,y,a.dp(3),p);px=x;py=y;}
            p.setColor(a.MUTED);p.setTextSize(a.dp(10));String f=TimelinePanel.fmt(first,"dd.MM HH:mm"),l=TimelinePanel.fmt(last,"dd.MM HH:mm");c.drawText(f,left,getHeight()-a.dp(7),p);c.drawText(l,Math.max(left,right-p.measureText(l)),getHeight()-a.dp(7),p);
        }
    }
}


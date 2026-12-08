package ua.svitlyachok.app;

import android.app.AlertDialog;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.view.animation.LinearInterpolator;
import android.view.Gravity;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.view.View;
import android.widget.*;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.text.SimpleDateFormat;
import java.util.*;

/** Independent published schedule; never used as the measured power state. */
final class OutageSchedule {
    static final String OFFICIAL="https://www.ztoe.com.ua/unhooking-search.php";
    static final String DATA="https://raw.githubusercontent.com/yaroslav2901/OE_OUTAGE_DATA/main/data/Zhytomyroblenergo.json";
    static final String[] GROUPS={"1.1","1.2","2.1","2.2","3.1","3.2","4.1","4.2","5.1","5.2","6.1","6.2"};
    static final long MAX_AGE=30*60*1000L;
    private final MainActivity a;
    private final SharedPreferences p;
    private TextView label, meta, settingsStatus, refreshIcon;
    private View refreshTarget;
    private ObjectAnimator refreshAnimation;
    private LinearLayout windows;
    private String shownGroup="";
    private String inFlight="";
    private String error="";
    private long lastAttempt=0;
    private boolean closed;
    private long nextTick=0;
    private String renderedDay="";
    private boolean renderedTomorrow;
    private int dayOffset=0;
    private long selectedDate(){return TimelinePanel.plus(TimelinePanel.dayStart(System.currentTimeMillis()),dayOffset);}
    static long tomorrow(long now){return TimelinePanel.plus(TimelinePanel.dayStart(now),1);}
    // A valid empty list means a published day with no planned outages, not missing data.
    static ArrayList<Window> tomorrowPlan(String raw,String group,long now){
        try{return parseDate(raw,group,tomorrow(now),false);}catch(Exception ignored){return null;}
    }
    private boolean tomorrowAvailable(String group,long now){
        return valid(group)&&group.equals(p.getString("outage_cache_group",""))
            &&tomorrowPlan(p.getString("outage_cache_json",""),group,now)!=null;
    }
    OutageSchedule(MainActivity activity){a=activity;p=Store.prefs(a);}
    static boolean valid(String group){return Arrays.asList(GROUPS).contains(group);}
    static String day(long millis){SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd",Locale.ROOT);f.setTimeZone(TimeZone.getTimeZone("Europe/Kyiv"));return f.format(new Date(millis));}
    static String localTime(long millis){SimpleDateFormat f=new SimpleDateFormat("HH:mm",Locale.ROOT);f.setTimeZone(TimeZone.getTimeZone("Europe/Kyiv"));return f.format(new Date(millis));}
    static int minutes(String value){String[] parts=value.split(":",-1);if(parts.length!=2)throw new IllegalArgumentException("Невірний час");int h=Integer.parseInt(parts[0]),m=Integer.parseInt(parts[1]);if(h<0||h>24||m<0||m>59||(h==24&&m!=0))throw new IllegalArgumentException("Невірний час");return h*60+m;}
    static String clock(int value){return String.format(Locale.ROOT,"%02d:%02d",value/60,value%60);}
    static final class Window {int from,to;boolean tentative;Window(int f,int t,boolean q){from=f;to=t;tentative=q;}}
    static ArrayList<Window> parse(String raw,String group,long now) throws Exception {
        if(!valid(group))throw new IOException("Невідома підчерга");
        return parseDate(raw,group,now,true);
    }
    static ArrayList<Window> parseDate(String raw,String group,long target,boolean requireToday) throws Exception {
        if(!valid(group))throw new IOException("Невідома підчерга");
        JSONObject root=new JSONObject(raw);
        if(!"Zhytomyr".equals(root.optString("regionId")))throw new IOException("Неправильний регіон");
        JSONObject fact=root.getJSONObject("fact");
        // The explicit dated entry, not the provider's potentially stale today pointer, is authoritative.
        JSONObject dates=fact.getJSONObject("data");String found=null;
        for(Iterator<String> it=dates.keys();it.hasNext();){String k=it.next();try{if(day(Long.parseLong(k)*1000L).equals(day(target))) {found=k;break;}}catch(NumberFormatException ignored){}}
        if(found==null)throw new IOException("Графік на цю дату ще не опубліковано");
        JSONObject hours=dates.getJSONObject(found).getJSONObject("GPV"+group);
        
        ArrayList<Window> merged=new ArrayList<>();
        for(int h=1;h<=24;h++){
            String k=Integer.toString(h);int from=(h-1)*60,to=h*60;
            String code=hours.getString(k);boolean tentative=false;
            switch(code){case "yes":continue;case "no":break;case "first":to=from+30;break;case "second":from=to-30;break;case "maybe":tentative=true;break;default:throw new IOException("Невідомий стан графіка");}
            Window last=merged.isEmpty()?null:merged.get(merged.size()-1);
            if(last!=null&&last.to==from&&last.tentative==tentative)last.to=to;else merged.add(new Window(from,to,tentative));
        }
        return merged;
    }
    static String durationMinutes(int minutes){
        int hours=minutes/60, rest=minutes%60;
        if(hours==0)return rest+" хв";
        return hours+" год"+(rest==0?"":" "+rest+" хв");
    }
    static int totalMinutes(List<Window> list,boolean tentative){
        int total=0;
        for(Window w:list)if(w.tentative==tentative)total+=w.to-w.from;
        return total;
    }
    private TextView centered(String text,int size,int color,boolean bold){
        TextView v=a.text(text,size,color,bold);a.center(v);return v;
    }
    private void message(String text){
        if(windows!=null){windows.removeAllViews();windows.setVisibility(View.GONE);}
        if(label!=null){label.setVisibility(View.VISIBLE);label.setText(text);}
    }
    private void display(List<Window> list){
        label.setVisibility(View.GONE);windows.removeAllViews();windows.setVisibility(View.VISIBLE);
        if(list.isEmpty())a.addWeighted(windows,centered("Відключень не заплановано",18,a.WHITE,true),5,1f);
        boolean dense=list.size()>7;
        boolean roomy=list.size()<=3;
        LinearLayout pair=null;
        for(int i=0;i<list.size();i++){
            Window w=list.get(i);
            LinearLayout row=a.horizontal();a.raised(row,false,false);row.setElevation(a.dp(3));row.setPadding(a.dp(dense?4:10),a.dp(dense?2:roomy?7:4),a.dp(dense?4:10),a.dp(dense?2:roomy?7:4));
            int timeSize=dense?14:roomy?25:22;
            TextView time=centered(clock(w.from)+" – "+clock(w.to),timeSize,w.tentative?a.MUTED:a.YELLOW,true);time.setMaxLines(1);time.setHorizontallyScrolling(false);time.setAutoSizeTextTypeUniformWithConfiguration(dense?9:12,timeSize,1,android.util.TypedValue.COMPLEX_UNIT_SP);row.addView(time,new LinearLayout.LayoutParams(0,a.dp(dense?21:roomy?37:32),1));
            TextView dur=a.text((w.tentative?"? ":"")+durationMinutes(w.to-w.from),dense?10:roomy?17:15,a.WHITE,false);dur.setSingleLine(true);dur.setGravity(android.view.Gravity.END|android.view.Gravity.CENTER_VERTICAL);row.addView(dur,new LinearLayout.LayoutParams(-2,-2));
            if(dense){if(i%2==0){pair=a.horizontal();a.addWeighted(windows,pair,3,1f);}LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);lp.leftMargin=a.dp(i%2==0?0:3);pair.addView(row,lp);if(i==list.size()-1&&i%2==0)pair.addView(new View(a),new LinearLayout.LayoutParams(0,1,1));}
            else a.addWeighted(windows,row,roomy?7:4,1f);
        }
        LinearLayout summary=a.horizontal();TextView title=a.text("Усього за графіком:",15,a.WHITE,true);summary.addView(title,new LinearLayout.LayoutParams(0,-2,1));TextView total=a.text(durationMinutes(totalMinutes(list,false)),22,a.YELLOW,true);total.setGravity(android.view.Gravity.END);summary.addView(total);a.add(windows,summary,9);
        int possible=totalMinutes(list,true);if(possible>0)a.add(windows,centered("? Додатково можливі: "+durationMinutes(possible),12,a.MUTED,true),3);
    }
    private static byte[] request(String url) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setUseCaches(false);c.setConnectTimeout(10000);c.setReadTimeout(12000);
        c.setRequestProperty("User-Agent","SvitlyachOK/Android");c.setRequestProperty("Cache-Control","no-cache, no-store");c.setRequestProperty("Pragma","no-cache");
        try{if(c.getResponseCode()!=200)throw new IOException("HTTP "+c.getResponseCode());try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>2_000_000)throw new IOException("Завеликий файл графіка");out.write(b,0,n);}return out.toByteArray();}}finally{c.disconnect();}
    }
    static boolean hasDate(String raw,String group,long date){try{parseDate(raw,group,date,false);return true;}catch(Exception e){return false;}}
    static boolean hasCurrentDay(String raw,String group,long now){return hasDate(raw,group,now)||hasDate(raw,group,tomorrow(now));}
    static String source(String raw){try{return new JSONObject(raw).optString("svit_source","OE_OUTAGE_DATA");}catch(Exception e){return "—";}}
    private static String official(String group,long now)throws Exception{
        byte[] bytes=request(OFFICIAL+"?_="+now);
        // The operator normally declares Windows-1251; accept UTF-8 if the site switches encoding.
        String html=new String(bytes,java.nio.charset.StandardCharsets.UTF_8);
        if(!html.contains("Підчерга")&&!html.contains("Черга"))html=new String(bytes,java.nio.charset.Charset.forName("windows-1251"));
        Map<java.time.LocalDate,boolean[]> plans=OfficialScheduleParser.parse(html,group);
        JSONObject dates=new JSONObject();java.time.ZoneId zone=java.time.ZoneId.of("Europe/Kyiv");
        java.time.LocalDate today=java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        for(Map.Entry<java.time.LocalDate,boolean[]> e:plans.entrySet()){
            if(!e.getKey().equals(today)&&!e.getKey().equals(today.plusDays(1)))continue;
            JSONObject hours=new JSONObject();boolean[] slots=e.getValue();for(int h=0;h<24;h++)hours.put(Integer.toString(h+1),OfficialScheduleParser.hourCode(slots[h*2],slots[h*2+1]));
            dates.put(Long.toString(e.getKey().atStartOfDay(zone).toEpochSecond()),new JSONObject().put("GPV"+group,hours));
        }
        String raw=new JSONObject().put("regionId","Zhytomyr").put("svit_source","Житомиробленерго").put("fact",new JSONObject().put("today",today.atStartOfDay(zone).toEpochSecond()).put("data",dates)).toString();
        if(!hasCurrentDay(raw,group,now))throw new IOException("На сайті немає графіка на потрібні дати");return raw;
    }
    static String download(String group) throws Exception {
        long now=System.currentTimeMillis();String primaryError;
        try{return official(group,now);}catch(Exception e){primaryError=e.getMessage();}
        try{String raw=new String(request(DATA+"?_="+now),java.nio.charset.StandardCharsets.UTF_8);
            if(!hasCurrentDay(raw,group,now))throw new IOException("Резерв містить застарілі дати");
            return new JSONObject(raw).put("svit_source","OE_OUTAGE_DATA (резерв)").toString();
        }catch(Exception e){throw new IOException("Житомиробленерго: "+primaryError+"; резерв: "+e.getMessage(),e);}
    }
    void close(){closed=true;detach();}
    void detach(){stopRefreshAnimation();label=null;meta=null;windows=null;settingsStatus=null;refreshIcon=null;refreshTarget=null;}
    private void stopRefreshAnimation(){if(refreshAnimation!=null){refreshAnimation.cancel();refreshAnimation=null;}if(refreshIcon!=null)refreshIcon.setRotation(0);}
    private void updateRefreshAnimation(){
        if(refreshIcon==null)return;
        if(inFlight.isEmpty()){stopRefreshAnimation();return;}
        if(refreshAnimation!=null)return;
        refreshAnimation=ObjectAnimator.ofFloat(refreshIcon,View.ROTATION,0f,360f);
        refreshAnimation.setDuration(900);refreshAnimation.setInterpolator(new LinearInterpolator());refreshAnimation.setRepeatCount(ValueAnimator.INFINITE);refreshAnimation.start();
    }
    private void showRefreshTime(String time,String description){if(meta==null)return;meta.setText(time);if(refreshTarget!=null)refreshTarget.setContentDescription("Оновити графік. "+description);}

    void showHome(LinearLayout parent){
        detach();if(!p.getBoolean("show_outage_schedule",true))return;
        shownGroup=p.getString("outage_group","");long now=System.currentTimeMillis();String today=day(now);if(!today.equals(renderedDay))dayOffset=0;renderedDay=today;renderedTomorrow=tomorrowAvailable(shownGroup,now);
        LinearLayout card=a.compactTile(parent,false,9,11,1.45f);LinearLayout header=a.horizontal();TextView heading=a.text("Графік відключень",19,a.WHITE,true);header.addView(heading,new LinearLayout.LayoutParams(0,-2,1));LinearLayout refreshButton=a.horizontal();refreshButton.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);refreshButton.setMinimumHeight(a.dp(44));refreshButton.setPadding(a.dp(5),0,a.dp(3),0);
        refreshIcon=a.text("⟳",27,a.YELLOW,true);a.center(refreshIcon);refreshButton.addView(refreshIcon,new LinearLayout.LayoutParams(a.dp(34),a.dp(36)));
        meta=a.text("—",13,a.MUTED,false);meta.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);refreshButton.addView(meta);header.addView(refreshButton);refreshTarget=refreshButton;
        a.press(refreshButton,()->refresh(true));showRefreshTime("—","Графік ще не завантажено");updateRefreshAnimation();card.addView(header);
        LinearLayout choices=a.horizontal();for(int i=0;i<2;i++){final int offset=i;TextView b=a.button((i==0?"Сьогодні":"Завтра")+(dayOffset==i&&valid(shownGroup)?" · "+shownGroup:""),dayOffset==i,()->{dayOffset=offset;a.render();});b.setMinHeight(a.dp(32));b.setPadding(a.dp(4),a.dp(3),a.dp(4),a.dp(3));b.setTextSize(13);b.setSingleLine(true);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(a.dp(2),0,a.dp(2),0);choices.addView(b,lp);}a.add(card,choices,3);
        if(!valid(shownGroup)){a.addWeighted(card,centered("Оберіть підчергу в налаштуваннях",16,a.MUTED,false),6,1f);return;}
        label=centered("Завантаження графіка…",15,a.YELLOW,true);a.addWeighted(card,label,5,1f);windows=a.vertical();windows.setVisibility(View.GONE);a.addWeighted(card,windows,3,1f);refresh(false);
    }
    void tick(){long now=System.currentTimeMillis();if(now<nextTick)return;nextTick=now+30_000L;if(label==null)return;if(!day(now).equals(renderedDay)){dayOffset=0;a.render();return;}if(renderedTomorrow!=tomorrowAvailable(shownGroup,now)){a.render();return;}long interval=ScheduleJob.interval(a)*60000L;if(now-p.getLong("outage_cache_fetched",0L)>=interval||!cacheValid(p.getString("outage_group","")))refresh(false);}
    private boolean cacheValid(String group){try{if(!group.equals(p.getString("outage_cache_group","")))return false;String raw=p.getString("outage_cache_json","");return new JSONObject(raw).has("svit_source")&&hasCurrentDay(raw,group,System.currentTimeMillis());}catch(Exception ignored){return false;}}
    private boolean renderCache(){
        if(label==null||meta==null)return false;
        try{String raw=p.getString("outage_cache_json","");if(!shownGroup.equals(p.getString("outage_cache_group","")))return false;display(parseDate(raw,shownGroup,selectedDate(),false));long time=p.getLong("outage_cache_fetched",0L);showRefreshTime(localTime(time)+(System.currentTimeMillis()-time>MAX_AGE?" ⚠":""),"Джерело: "+source(raw)+". Останнє успішне оновлення графіка о "+localTime(time));return true;}catch(Exception ignored){return false;}
    }
    private void settingsInfo(){if(settingsStatus==null)return;String group=p.getString("outage_group","");if(!inFlight.isEmpty()){settingsStatus.setText("Оновлення графіка…");return;}if(p.getLong("outage_cache_fetched",0)>lastAttempt&&p.getString(ScheduleJob.ERROR,"").isEmpty())error="";String status=cacheValid(group)?"Останнє оновлення: "+localTime(p.getLong("outage_cache_fetched",0L)):"Графік ще не завантажено";String problem=error.isEmpty()?p.getString(ScheduleJob.ERROR,""):error;settingsStatus.setText(status+(cacheValid(group)?"\nДжерело: "+source(p.getString("outage_cache_json","")):"")+(problem.isEmpty()?"":"\n"+problem));}
    private void refresh(boolean force){
        String group=p.getString("outage_group","");if(closed||!valid(group)){if(force)Toast.makeText(a,"Спочатку оберіть підчергу",Toast.LENGTH_SHORT).show();return;}
        boolean cached=cacheValid(group);if(label!=null&&group.equals(shownGroup)){cached=renderCache();if(!cached){long fetched=p.getLong("outage_cache_fetched",0L);if(dayOffset==1&&cacheValid(group)&&fetched>0)showRefreshTime(localTime(fetched),"Останнє успішне оновлення графіка о "+localTime(fetched));else showRefreshTime("—","Графік ще не завантажено");}}
        long now=System.currentTimeMillis();if(!force&&cacheValid(group)&&now-p.getLong("outage_cache_fetched",0)<ScheduleJob.interval(a)*60000L){if(label!=null&&!cached)message(dayOffset==1?"Графік на завтра ще не опубліковано":"Графік на сьогодні ще не опубліковано");settingsInfo();return;}
        if(!inFlight.isEmpty()){if(label!=null&&!cached)message("Оновлення графіка…");updateRefreshAnimation();settingsInfo();return;}
        if(!force&&now-lastAttempt<60_000){if(label!=null&&!cached)message("Графік недоступний");settingsInfo();return;}
        inFlight=group;updateRefreshAnimation();lastAttempt=now;error="";if(label!=null&&!cached)message("Оновлення графіка…");settingsInfo();
        new Thread(()->{String raw=null,fail=null;try{raw=download(group);}catch(Exception e){fail=e.getMessage()==null?"Помилка мережі":e.getMessage();}
            final String data=raw,problem=fail;a.runOnUiThread(()->{inFlight="";stopRefreshAnimation();if(closed)return;if(!group.equals(p.getString("outage_group",""))){lastAttempt=0;if(label!=null||settingsStatus!=null)refresh(true);return;}
                if(problem==null){if(p.getLong("outage_cache_fetched",0)<=now)ScheduleJob.accept(a,group,data);error="";}else if(p.getLong("outage_cache_fetched",0)<=now){error="Не вдалося оновити: "+problem;ScheduleJob.manualFailed(a,group,error);}
                if(label!=null&&group.equals(shownGroup)&&renderedTomorrow!=tomorrowAvailable(group,System.currentTimeMillis()))a.render();
                if(label!=null&&group.equals(shownGroup)){boolean ok=renderCache();if(!ok)message(problem==null?(dayOffset==1?"Графік на завтра ще не опубліковано":"Графік на сьогодні ще не опубліковано"):"Графік недоступний");else if(problem!=null)showRefreshTime(localTime(p.getLong("outage_cache_fetched",0L))+" ⚠",error);}
                settingsInfo();if(force&&(settingsStatus!=null||refreshTarget!=null))Toast.makeText(a,problem==null?"Графік оновлено":"Не вдалося оновити графік",Toast.LENGTH_SHORT).show();
            });},"outage-schedule").start();
    }
    void showSettings(LinearLayout form){
        // Preserve the effective queue from old address mode, not an obsolete manual choice.
        if(!"queue".equals(p.getString("outage_mode","queue"))){String current=p.getString("outage_group","");p.edit().putString("outage_mode","queue").putString("outage_queue_choice",current).remove("outage_address").remove("outage_selected_address").remove("outage_selected_group").apply();}
        Switch enabled=new Switch(a);enabled.setText("Показувати на головній");enabled.setTextColor(a.WHITE);enabled.setTextSize(16);enabled.setChecked(p.getBoolean("show_outage_schedule",true));enabled.setOnCheckedChangeListener((v,on)->p.edit().putBoolean("show_outage_schedule",on).apply());a.add(form,enabled,8);
        String current=p.getString("outage_group","");TextView q=a.button(valid(current)?"Підчерга "+current+"  ▾":"Оберіть підчергу  ▾",false,()->{});a.press(q,()->new AlertDialog.Builder(a).setTitle("Оберіть підчергу").setItems(GROUPS,(d,i)->{String group=GROUPS[i],old=p.getString("outage_group","");SharedPreferences.Editor edit=p.edit().putString("outage_mode","queue").putString("outage_group",group).putString("outage_queue_choice",group).remove("outage_address").remove("outage_selected_address").remove("outage_selected_group");if(!old.equals(group)){edit.remove("outage_cache_json").remove("outage_cache_group").remove("outage_cache_fetched").remove(ScheduleJob.RETRY_AT).remove(ScheduleJob.ERROR);error="";lastAttempt=0;}edit.apply();ScheduleJob.sync(a);q.setText("Підчерга "+group+"  ▾");settingsInfo();if(!old.equals(group))refresh(true);}).show());a.add(form,q,8);
        a.add(form,a.button("⟳  Оновити графік",true,()->refresh(true)),10);
        ScheduleJob.settings(a,form);
        settingsStatus=centered("",12,a.MUTED,false);a.add(form,settingsStatus,6);settingsInfo();
    }
}

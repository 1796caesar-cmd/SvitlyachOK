package ua.svitlyachok.app;

import android.app.AlertDialog;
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
    static final String DATA="https://raw.githubusercontent.com/yaroslav2901/OE_OUTAGE_DATA/main/data/Zhytomyroblenergo.json";
    static final String[] GROUPS={"1.1","1.2","2.1","2.2","3.1","3.2","4.1","4.2","5.1","5.2","6.1","6.2"};
    static final long MAX_AGE=30*60*1000L;
    private final MainActivity a;
    private final SharedPreferences p;
    private TextView label, meta;
    private String shownGroup="";
    private String inFlight="";
    private String error="";
    private long lastAttempt=0;
    private boolean closed;
    private OutageAddressPicker picker;
    OutageSchedule(MainActivity activity){a=activity;p=Store.prefs(a);}
    static boolean valid(String group){return Arrays.asList(GROUPS).contains(group);}
    static String day(long millis){SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd",Locale.ROOT);f.setTimeZone(TimeZone.getTimeZone("Europe/Kyiv"));return f.format(new Date(millis));}
    static String localTime(long millis){SimpleDateFormat f=new SimpleDateFormat("HH:mm",Locale.ROOT);f.setTimeZone(TimeZone.getTimeZone("Europe/Kyiv"));return f.format(new Date(millis));}
    static int minutes(String value){String[] parts=value.split(":",-1);if(parts.length!=2)throw new IllegalArgumentException("Невірний час");int h=Integer.parseInt(parts[0]),m=Integer.parseInt(parts[1]);if(h<0||h>24||m<0||m>59||(h==24&&m!=0))throw new IllegalArgumentException("Невірний час");return h*60+m;}
    static String clock(int value){return String.format(Locale.ROOT,"%02d:%02d",value/60,value%60);}
    static final class Window {int from,to;boolean tentative;Window(int f,int t,boolean q){from=f;to=t;tentative=q;}}
    static String parse(String raw,String group,long now) throws Exception {
        if(!valid(group))throw new IOException("Невідома підчерга");
        JSONObject root=new JSONObject(raw);
        if(!"Zhytomyr".equals(root.optString("regionId")))throw new IOException("Неправильний регіон");
        JSONObject fact=root.getJSONObject("fact");long today=fact.getLong("today");
        if(!day(today*1000L).equals(day(now)))throw new IOException("Графік ще не опубліковано на сьогодні");
        JSONObject hours=fact.getJSONObject("data").getJSONObject(Long.toString(today)).getJSONObject("GPV"+group);
        JSONObject zones=root.getJSONObject("preset").getJSONObject("time_zone");
        ArrayList<Window> merged=new ArrayList<>();
        for(int h=1;h<=24;h++){
            String k=Integer.toString(h);int from=minutes(zones.getJSONArray(k).getString(1)),to=minutes(zones.getJSONArray(k).getString(2));
            if(from!=(h-1)*60||to!=h*60)throw new IOException("Невірні інтервали графіка");
            String code=hours.getString(k);boolean tentative=false;
            switch(code){case "yes":continue;case "no":break;case "first":to=from+30;break;case "second":from=to-30;break;case "maybe":tentative=true;break;default:throw new IOException("Невідомий стан графіка");}
            Window last=merged.isEmpty()?null:merged.get(merged.size()-1);
            if(last!=null&&last.to==from&&last.tentative==tentative)last.to=to;else merged.add(new Window(from,to,tentative));
        }
        StringBuilder out=new StringBuilder();
        for(Window w:merged){if(out.length()>0)out.append('\n');out.append(clock(w.from)).append(" – ").append(clock(w.to));if(w.tentative)out.append(" (можливо)");}
        if(out.length()==0)out.append("За опублікованим графіком відключень немає");
        return out.toString();
    }
    static String download() throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(DATA).openConnection();c.setConnectTimeout(12000);c.setReadTimeout(15000);c.setRequestProperty("User-Agent","SvitlyachOK");c.setRequestProperty("Cache-Control","no-cache");
        try{if(c.getResponseCode()!=200)throw new IOException("HTTP "+c.getResponseCode());try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>2_000_000)throw new IOException("Завеликий файл графіка");out.write(b,0,n);}return out.toString("UTF-8");}}finally{c.disconnect();}
    }
    void close(){closed=true;label=null;meta=null;if(picker!=null)picker.close();}
    void detach(){label=null;meta=null;}
    void showHome(LinearLayout parent){
        detach();if(!p.getBoolean("show_outage_schedule",true))return;
        shownGroup=p.getString("outage_group","");
        LinearLayout card=a.tile(parent,false);card.addView(a.text("⚡  Графік відключень на сьогодні",19,a.WHITE,true));
        if(!valid(shownGroup)){a.add(card,a.text("Оберіть підчергу або адресу в налаштуваннях.",14,a.MUTED,false),8);a.add(card,a.button("Вибрати графік",true,this::showSettings),12);return;}
        String address=p.getString("outage_address","");
        a.add(card,a.text((address.isEmpty()?"":address+" · ")+"Підчерга "+shownGroup,14,a.MUTED,false),7);
        label=a.text("Завантаження графіка…",18,a.YELLOW,true);a.add(card,label,12);
        meta=a.text("",12,a.MUTED,false);a.add(card,meta,7);
        a.add(card,a.button("⟳  Оновити",false,()->refresh(true)),12);
        refresh(false);
    }
    private boolean renderCache(){
        if(label==null||meta==null)return false;
        try{String raw=p.getString("outage_cache_json","");if(!shownGroup.equals(p.getString("outage_cache_group","")))return false;label.setText(parse(raw,shownGroup,System.currentTimeMillis()));long time=p.getLong("outage_cache_fetched",0L);meta.setText("Оновлено о "+localTime(time)+(System.currentTimeMillis()-time>MAX_AGE?" · збережений графік":""));return true;}catch(Exception ignored){return false;}
    }
    private void refresh(boolean force){
        if(closed||label==null||!valid(shownGroup))return;boolean cached=renderCache();long now=System.currentTimeMillis();String group=shownGroup;
        if(!force&&cached&&now-p.getLong("outage_cache_fetched",0)<MAX_AGE)return;
        if(!inFlight.isEmpty()){if(!cached)label.setText("Оновлення графіка…");return;}
        if(!force&&now-lastAttempt<60_000&&!error.isEmpty()){if(!cached)label.setText("Графік недоступний");meta.setText(error);return;}
        inFlight=group;lastAttempt=now;error="";if(!cached)label.setText("Оновлення графіка…");else meta.setText("Оновлення графіка…");
        new Thread(()->{
            String raw=null,fail=null;try{raw=download();parse(raw,group,System.currentTimeMillis());}catch(Exception e){fail=e.getMessage()==null?"Помилка мережі":e.getMessage();}
            final String data=raw,problem=fail;
            a.runOnUiThread(()->{inFlight="";if(closed)return;if(!group.equals(p.getString("outage_group",""))){lastAttempt=0;if(label!=null)refresh(false);return;}
                if(problem==null){p.edit().putString("outage_cache_json",data).putString("outage_cache_group",group).putLong("outage_cache_fetched",System.currentTimeMillis()).apply();error="";}else error="Не вдалося оновити: "+problem;
                if(label!=null&&group.equals(shownGroup)){boolean ok=renderCache();if(!ok)label.setText("Графік недоступний");if(problem!=null)meta.setText((ok?meta.getText()+"\n":"")+error);}
            });
        },"outage-schedule").start();
    }
    void showSettings(){
        LinearLayout form=a.vertical();form.setPadding(a.dp(16),a.dp(8),a.dp(16),a.dp(16));form.setBackgroundColor(a.BG);
        Switch enabled=new Switch(a);enabled.setText("Показувати на головній");enabled.setTextColor(a.WHITE);enabled.setChecked(p.getBoolean("show_outage_schedule",true));a.add(form,enabled,6);
        RadioGroup modes=new RadioGroup(a);modes.setOrientation(RadioGroup.VERTICAL);RadioButton queue=new RadioButton(a),address=new RadioButton(a);queue.setId(View.generateViewId());address.setId(View.generateViewId());queue.setText("За чергою");address.setText("За адресою");for(RadioButton radio:new RadioButton[]{queue,address}){radio.setTextColor(a.WHITE);radio.setButtonTintList(ColorStateList.valueOf(a.YELLOW));modes.addView(radio);}a.add(form,modes,10);
        LinearLayout qBox=a.vertical(),addrBox=a.vertical();String[] selected={p.getString("outage_queue_choice",p.getString("outage_group","")),p.getString("outage_selected_address",""),p.getString("outage_selected_group","")};
        TextView q=a.button(valid(selected[0])?"Підчерга "+selected[0]+"  ▾":"Оберіть підчергу  ▾",false,()->{});a.press(q,()->new AlertDialog.Builder(a).setTitle("Оберіть підчергу").setItems(GROUPS,(d,i)->{selected[0]=GROUPS[i];q.setText("Підчерга "+selected[0]+"  ▾");}).show());a.add(qBox,q,4);
        TextView addr=a.text(addressLabel(selected),15,a.WHITE,true);a.add(addrBox,addr,4);a.add(addrBox,a.button("Вибрати адресу зі списку",true,()->{if(picker!=null)picker.close();picker=new OutageAddressPicker(a,(location,group)->{selected[1]=location;selected[2]=group;addr.setText(addressLabel(selected));});picker.show();}),10);
        a.add(addrBox,a.text("РЕМ → населений пункт → вулиця → будинок. Підчерга визначається за даними Житомиробленерго.",12,a.MUTED,false),7);
        a.add(form,qBox,8);a.add(form,addrBox,8);
        modes.setOnCheckedChangeListener((g,id)->{qBox.setVisibility(id==queue.getId()?View.VISIBLE:View.GONE);addrBox.setVisibility(id==address.getId()?View.VISIBLE:View.GONE);});modes.check("address".equals(p.getString("outage_mode","queue"))?address.getId():queue.getId());
        ScrollView scroll=new ScrollView(a);scroll.addView(form);AlertDialog dialog=new AlertDialog.Builder(a).setTitle("Графік відключень").setView(scroll).setNegativeButton("Скасувати",null).create();
        a.add(form,a.button("Зберегти",true,()->{boolean byAddress=address.isChecked();String group=byAddress?selected[2]:selected[0];if(enabled.isChecked()&&(!valid(group)||(byAddress&&selected[1].isEmpty()))){Toast.makeText(a,"Спочатку оберіть "+(byAddress?"адресу":"підчергу"),Toast.LENGTH_SHORT).show();return;}String old=p.getString("outage_group","");SharedPreferences.Editor edit=p.edit().putBoolean("show_outage_schedule",enabled.isChecked()).putString("outage_mode",byAddress?"address":"queue").putString("outage_group",group).putString("outage_address",byAddress?selected[1]:"").putString("outage_queue_choice",selected[0]).putString("outage_selected_address",selected[1]).putString("outage_selected_group",selected[2]);if(!old.equals(group)){edit.remove("outage_cache_json").remove("outage_cache_group").remove("outage_cache_fetched");error="";lastAttempt=0;}edit.apply();dialog.dismiss();a.render();}),16);
        dialog.show();
    }
    private String addressLabel(String[] selected){return valid(selected[2])&&!selected[1].isEmpty()?selected[1]+" · підчерга "+selected[2]:"Адресу ще не вибрано";}
}

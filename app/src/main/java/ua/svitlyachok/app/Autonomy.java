package ua.svitlyachok.app;

import android.app.*;
import android.content.SharedPreferences;
import android.graphics.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;

/** User-entered battery readings. No station credentials, requests or background work. */
final class Autonomy {
    private static final String ENABLED="manual_autonomy_enabled", KEY="manual_autonomy_readings_v1", CAP="manual_autonomy_capacity_wh";
    private static final Locale UK=new Locale("uk","UA");
    static boolean enabled(MainActivity a){return Store.prefs(a).getBoolean(ENABLED,true);}
    static final class Reading {
        final String id,session; final long time; final int percent;
        Reading(String id,String session,long time,int percent){this.id=id;this.session=session;this.time=time;this.percent=percent;}
    }
    private static ArrayList<Reading> read(MainActivity a){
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
    private static void write(MainActivity a,List<Reading> readings){
        JSONArray rows=new JSONArray();
        for(Reading r:readings)try{rows.put(new JSONObject().put("id",r.id).put("session",r.session).put("time",r.time).put("percent",r.percent));}catch(JSONException e){throw new IllegalStateException(e);}
        Store.prefs(a).edit().putString(KEY,rows.toString()).apply();
    }
    private static LinkedHashMap<String,ArrayList<Reading>> groups(List<Reading> readings){
        LinkedHashMap<String,ArrayList<Reading>> result=new LinkedHashMap<>();
        for(int i=readings.size()-1;i>=0;i--){Reading r=readings.get(i);result.computeIfAbsent(r.session,k->new ArrayList<>()).add(0,r);}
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
    private static String label(MainActivity a,String key,List<Reading> rows){
        ManualOutages.Interval o=interval(a,key);
        if(o!=null)return (o.manual?"Ручне відключення · ":"Відключення · ")+a.date(o.from)+(o.complete?" – "+a.date(o.to):" · триває за журналом");
        return "Ручний період · "+(rows.isEmpty()?"":a.date(rows.get(0).time));
    }
    private static String number(double n){return String.format(UK,"%.1f",n);}
    private static String rateText(double n){return Double.isFinite(n)?number(n)+" %/год":"—";}
    private static double rate(List<Reading> r){
        if(r.size()<2)return Double.NaN;
        // Start a fresh discharge trend after any rise in indicated charge.
        int start=0;for(int i=1;i<r.size();i++)if(r.get(i).percent>r.get(i-1).percent)start=i;
        Reading f=r.get(start),l=r.get(r.size()-1);
        return AutonomyMath.rate(f.percent,l.percent,l.time-f.time);
    }
    private static String duration(long ms){return ms<0?"—":MainActivity.duration(ms);}
    private static TextView smallButton(MainActivity a,String title,Runnable action){
        TextView b=a.button(title,false,action);b.setTextSize(14);b.setMinHeight(a.dp(40));return b;
    }
    static void settings(MainActivity a){
        LinearLayout card=a.tile(a.body,false);
        Switch toggle=new Switch(a);toggle.setText("Автономність");toggle.setTextSize(17);toggle.setTextColor(a.WHITE);toggle.setChecked(enabled(a));card.addView(toggle);
        toggle.setOnCheckedChangeListener((v,on)->{Store.prefs(a).edit().putBoolean(ENABLED,on).apply();if(!on&&a.statisticsCategory==3)a.statisticsCategory=0;a.render();});
        if(enabled(a)){int cap=Store.prefs(a).getInt(CAP,0);a.add(card,smallButton(a,cap>0?"Ємність станції: "+cap+" Вт·год":"Ємність станції (необов’язково)",()->capacity(a)),7);}
    }
    private static void capacity(MainActivity a){
        EditText field=new EditText(a);field.setInputType(InputType.TYPE_CLASS_NUMBER);field.setHint("Наприклад, 1024");
        int stored=Store.prefs(a).getInt(CAP,0);if(stored>0)field.setText(String.valueOf(stored));
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("Ємність батареї, Вт·год").setMessage("Для приблизної оцінки витрат енергії. Порожнє поле вимикає розрахунок у ватах.").setView(field).setNegativeButton("Скасувати",null).setPositiveButton("Зберегти",null).create();
        dialog.setOnShowListener(x->dialog.getButton(-1).setOnClickListener(v->{try{String s=field.getText().toString().trim();int wh=s.isEmpty()?0:Integer.parseInt(s);if(wh<0||wh>10000000)throw new IllegalArgumentException();Store.prefs(a).edit().putInt(CAP,wh).apply();dialog.dismiss();a.render();}catch(IllegalArgumentException e){field.setError("Введіть коректну ємність");}}));dialog.show();
    }
    static void home(MainActivity a){
        long now=System.currentTimeMillis();String key=match(a,now);
        ArrayList<Reading> r=groups(read(a)).get(key);
        LinearLayout card=a.compactTile(a.body,false,6,6,0f);
        LinearLayout row=a.horizontal();String title="Автономність";
        if(r!=null&&!r.isEmpty()){Reading last=r.get(r.size()-1);title=last.percent+"% · "+TimelinePanel.fmt(last.time,"HH:mm");long ms=AutonomyMath.remaining(last.percent,rate(r));if(ms>=0)title+=" · ≈ "+duration(ms);}
        TextView t=a.text(title,15,a.YELLOW,true);t.setContentDescription(title+"; відкрити автономність");row.addView(t,new LinearLayout.LayoutParams(0,-2,1));a.press(t,()->{a.page=2;a.statisticsCategory=3;a.autonomySession=key;a.render();});
        TextView add=smallButton(a,"+ %",()->{a.autonomySession=key;edit(a,null);});row.addView(add,new LinearLayout.LayoutParams(-2,-2));card.addView(row);
    }
    static void show(MainActivity a){
        LinkedHashMap<String,ArrayList<Reading>> all=groups(read(a));
        a.add(a.body,a.button("+ Ввести заряд батареї",true,()->edit(a,null)),9);
        if(all.isEmpty()){a.add(a.body,a.text("Введіть щонайменше два заміри одного періоду розряду, щоб отримати прогноз.",14,a.MUTED,false),10);return;}
        String current=match(a,System.currentTimeMillis());
        if(!all.containsKey(a.autonomySession))a.autonomySession=all.containsKey(current)?current:all.keySet().iterator().next();
        ArrayList<String> keys=new ArrayList<>(all.keySet());
        String selected=a.autonomySession;ArrayList<Reading> readings=all.get(selected);
        TextView choose=a.button(label(a,selected,readings)+"  ▾",false,()->{
            String[] labels=new String[keys.size()];for(int i=0;i<keys.size();i++)labels[i]=label(a,keys.get(i),all.get(keys.get(i)));
            new AlertDialog.Builder(a).setTitle("Період розряду").setSingleChoiceItems(labels,keys.indexOf(selected),(d,i)->{a.autonomySession=keys.get(i);d.dismiss();a.render();}).setNegativeButton("Скасувати",null).show();
        });choose.setTextSize(13);a.add(a.body,choose,8);
        Reading f=readings.get(0),l=readings.get(readings.size()-1);double rate=rate(readings);
        LinearLayout card=a.tile(a.body,false);card.addView(a.text(l.percent+"%",33,a.YELLOW,true));
        a.add(card,a.text("Останній замір: "+a.date(l.time),13,a.MUTED,false),3);
        a.add(card,a.text("Середній розряд: "+rateText(rate),18,a.WHITE,true),8);
        a.add(card,a.text("Період замірів: "+duration(l.time-f.time)+" · "+f.percent+"% → "+l.percent+"%",14,a.WHITE,false),5);
        long remain=AutonomyMath.remaining(l.percent,rate);
        ManualOutages.Interval off=interval(a,selected);
        boolean ongoing=off!=null&&!off.complete&&!off.manual&&selected.equals(current);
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
        LinearLayout history=a.tile(a.body,false);history.addView(a.text("Заміри",19,a.WHITE,true));
        for(int i=readings.size()-1;i>=0;i--){
            Reading r=readings.get(i);LinearLayout row=a.horizontal();
            String desc=a.date(r.time)+" · "+r.percent+"%";
            if(i>0){Reading p=readings.get(i-1);double rr=AutonomyMath.rate(p.percent,r.percent,r.time-p.time);desc+="\n"+(r.percent>p.percent?"Заряд зріс":r.percent==p.percent?"Без змін":rateText(rr));}
            row.addView(a.text(desc,15,a.WHITE,false),new LinearLayout.LayoutParams(0,-2,1));
            row.addView(smallButton(a,"✎",()->edit(a,r)),new LinearLayout.LayoutParams(a.dp(44),-2));row.addView(smallButton(a,"×",()->new AlertDialog.Builder(a).setTitle("Видалити замір?").setMessage(a.date(r.time)+" · "+r.percent+"%").setNegativeButton("Скасувати",null).setPositiveButton("Видалити",(d,w)->{ArrayList<Reading> data=read(a);data.removeIf(x->x.id.equals(r.id));write(a,data);a.render();}).show()),new LinearLayout.LayoutParams(a.dp(44),-2));a.add(history,row,7);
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
    private static void edit(MainActivity a,Reading old){
        LinearLayout form=new LinearLayout(a);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(a.dp(20),a.dp(8),a.dp(20),a.dp(6));
        EditText field=new EditText(a);field.setInputType(InputType.TYPE_CLASS_NUMBER);field.setHint("0–100");if(old!=null)field.setText(String.valueOf(old.percent));
        TextView label=new TextView(a);label.setText("Заряд, %");form.addView(label);form.addView(field);
        Calendar chosen=Calendar.getInstance();chosen.setTimeInMillis(old==null?System.currentTimeMillis():old.time);chosen.set(Calendar.SECOND,0);chosen.set(Calendar.MILLISECOND,0);
        Button day=new Button(a),time=new Button(a);form.addView(day);form.addView(time);
        TextView periodLabel=new TextView(a);periodLabel.setText("Період розряду");form.addView(periodLabel);
        Spinner session=new Spinner(a);form.addView(session);
        ArrayList<String> ids=new ArrayList<>();
        final String NEW="new";
        Runnable refresh=()->{
            String previous=session.getSelectedItemPosition()>=0&&session.getSelectedItemPosition()<ids.size()?ids.get(session.getSelectedItemPosition()):old==null?a.autonomySession:old.session;
            day.setText("Дата: "+new java.text.SimpleDateFormat("dd.MM.yyyy",UK).format(chosen.getTime()));
            time.setText("Час: "+new java.text.SimpleDateFormat("HH:mm",UK).format(chosen.getTime()));
            ids.clear();ArrayList<String> names=new ArrayList<>();
            String auto=match(a,chosen.getTimeInMillis());
            if(!auto.isEmpty()){ids.add(auto);names.add("За журналом · "+label(a,auto,Collections.emptyList()));}
            LinkedHashMap<String,ArrayList<Reading>> g=groups(read(a));
            for(Map.Entry<String,ArrayList<Reading>> e:g.entrySet())if(!ids.contains(e.getKey())){ids.add(e.getKey());names.add(label(a,e.getKey(),e.getValue()));}
            ids.add(NEW);names.add("Новий ручний період");
            ArrayAdapter<String> adapter=new ArrayAdapter<>(a,android.R.layout.simple_spinner_item,names);adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);session.setAdapter(adapter);
            int pos=ids.indexOf(previous);
            if(old==null&&(!auto.isEmpty()&&!previous.startsWith("manual:")||auto.isEmpty()&&previous.startsWith("off:"))||pos<0)pos=!auto.isEmpty()?0:ids.indexOf(NEW);
            session.setSelection(pos);
        };
        day.setOnClickListener(v->{DatePickerDialog picker=new DatePickerDialog(a,(p,y,m,d)->{chosen.set(y,m,d);refresh.run();},chosen.get(Calendar.YEAR),chosen.get(Calendar.MONTH),chosen.get(Calendar.DAY_OF_MONTH));picker.getDatePicker().setMaxDate(System.currentTimeMillis());picker.show();});
        time.setOnClickListener(v->new TimePickerDialog(a,(p,h,m)->{chosen.set(Calendar.HOUR_OF_DAY,h);chosen.set(Calendar.MINUTE,m);refresh.run();},chosen.get(Calendar.HOUR_OF_DAY),chosen.get(Calendar.MINUTE),true).show());
        refresh.run();
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(old==null?"Додати замір":"Змінити замір").setView(form).setNegativeButton("Скасувати",null).setPositiveButton("Зберегти",null).create();
        dialog.setOnShowListener(x->dialog.getButton(-1).setOnClickListener(v->{
            int percent;try{percent=Integer.parseInt(field.getText().toString().trim());if(percent<0||percent>100)throw new NumberFormatException();}catch(NumberFormatException e){field.setError("Введіть від 0 до 100");return;}
            long t=chosen.getTimeInMillis();if(t>System.currentTimeMillis()){Toast.makeText(a,"Час заміру не може бути в майбутньому",Toast.LENGTH_LONG).show();return;}
            int pos=session.getSelectedItemPosition();if(pos<0||pos>=ids.size())return;String s=ids.get(pos);
            if(s.equals(NEW))s="manual:"+UUID.randomUUID();
            final String target=s;ArrayList<Reading> data=read(a);
            for(Reading r:data)if(r.session.equals(target)&&r.time/60000==t/60000&&(old==null||!r.id.equals(old.id))){Toast.makeText(a,"На цей час уже є замір. Відредагуйте його.",Toast.LENGTH_LONG).show();return;}
            if(old!=null)data.removeIf(r->r.id.equals(old.id));data.add(new Reading(old==null?UUID.randomUUID().toString():old.id,target,t,percent));write(a,data);a.autonomySession=target;dialog.dismiss();a.render();
        }));dialog.show();
    }
    static final class BatteryGraph extends View {
        final MainActivity a;final List<Reading> rows;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        BatteryGraph(MainActivity a,List<Reading> rows){super(a);this.a=a;this.rows=rows;setContentDescription("Графік введених відсотків заряду за часом");setMinimumHeight(a.dp(145));}
        @Override protected void onMeasure(int w,int h){setMeasuredDimension(MeasureSpec.getSize(w),a.dp(150));}
        @Override protected void onDraw(Canvas c){
            float left=a.dp(36),right=getWidth()-a.dp(12),top=a.dp(12),bottom=getHeight()-a.dp(27);if(right<=left)return;
            p.setTextSize(a.dp(10));p.setStrokeWidth(a.dp(1));
            for(int pc:new int[]{0,25,50,75,100}){float y=bottom-(bottom-top)*pc/100f;p.setColor(a.EDGE);c.drawLine(left,y,right,y,p);p.setColor(a.MUTED);c.drawText(pc+"%",a.dp(1),y+a.dp(3),p);}
            long first=rows.get(0).time,last=rows.get(rows.size()-1).time;float px=0,py=0;
            for(int i=0;i<rows.size();i++){Reading r=rows.get(i);float x=left+(right-left)*(r.time-first)/(float)Math.max(1,last-first),y=bottom-(bottom-top)*r.percent/100f;p.setColor(a.YELLOW);p.setStrokeWidth(a.dp(2));if(i>0)c.drawLine(px,py,x,y,p);c.drawCircle(x,y,a.dp(3),p);px=x;py=y;}
            p.setColor(a.MUTED);p.setTextSize(a.dp(10));String f=TimelinePanel.fmt(first,"dd.MM HH:mm"),l=TimelinePanel.fmt(last,"dd.MM HH:mm");c.drawText(f,left,getHeight()-a.dp(7),p);c.drawText(l,Math.max(left,right-p.measureText(l)),getHeight()-a.dp(7),p);
        }
    }
}

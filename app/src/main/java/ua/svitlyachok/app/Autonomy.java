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
    private static final String ENABLED="manual_autonomy_enabled", KEY="manual_autonomy_readings_v1", CAP="manual_autonomy_capacity_wh", RUNS="manual_autonomy_sessions_v2";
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
    private static LinkedHashMap<String,AutonomySession> runs(MainActivity a){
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
    private static void write(MainActivity a,List<Reading> readings,Map<String,AutonomySession> runs){
        JSONArray rows=new JSONArray(),series=new JSONArray();
        for(Reading r:readings)try{rows.put(new JSONObject().put("id",r.id).put("session",r.session).put("time",r.time).put("percent",r.percent));}catch(JSONException e){throw new IllegalStateException(e);}
        for(AutonomySession r:runs.values())try{series.put(new JSONObject().put("id",r.id).put("from",r.from).put("to",r.to));}catch(JSONException e){throw new IllegalStateException(e);}
        Store.prefs(a).edit().putString(KEY,rows.toString()).putString(RUNS,series.toString()).apply();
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
        toggle.setOnCheckedChangeListener((v,on)->{Store.prefs(a).edit().putBoolean(ENABLED,on).apply();if(!on&&a.page==4)a.page=0;a.render();});
        if(enabled(a)){int cap=Store.prefs(a).getInt(CAP,0);a.add(card,smallButton(a,cap>0?"Ємність станції: "+cap+" Вт·год":"Ємність станції (необов’язково)",()->capacity(a)),7);}
    }
    private static void capacity(MainActivity a){
        EditText field=new EditText(a);field.setInputType(InputType.TYPE_CLASS_NUMBER);field.setHint("Наприклад, 1024");
        int stored=Store.prefs(a).getInt(CAP,0);if(stored>0)field.setText(String.valueOf(stored));
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("Ємність батареї, Вт·год").setMessage("Для приблизної оцінки витрат енергії. Порожнє поле вимикає розрахунок у ватах.").setView(field).setNegativeButton("Скасувати",null).setPositiveButton("Зберегти",null).create();
        dialog.setOnShowListener(x->dialog.getButton(-1).setOnClickListener(v->{try{String s=field.getText().toString().trim();int wh=s.isEmpty()?0:Integer.parseInt(s);if(wh<0||wh>10000000)throw new IllegalArgumentException();Store.prefs(a).edit().putInt(CAP,wh).apply();dialog.dismiss();a.render();}catch(IllegalArgumentException e){field.setError("Введіть коректну ємність");}}));dialog.show();
    }
    static void home(MainActivity a){
        Map<String,AutonomySession> runs=runs(a);AutonomySession running=active(runs);
        String key=running==null?"":running.id;
        ArrayList<Reading> r=groups(read(a),runs).get(key);
        LinearLayout card=a.compactTile(a.body,false,6,6,0f);
        LinearLayout row=a.horizontal();String title=running==null?"Автономність":"Моніторинг заряду";
        if(r!=null&&!r.isEmpty()){Reading last=r.get(r.size()-1);title=last.percent+"% · "+TimelinePanel.fmt(last.time,"HH:mm");long ms=AutonomyMath.remaining(last.percent,rate(r));if(ms>=0)title+=" · ≈ "+duration(ms);}
        TextView t=a.text(title,15,a.YELLOW,true);t.setContentDescription(title+"; відкрити автономність");row.addView(t,new LinearLayout.LayoutParams(0,-2,1));a.press(t,()->open(a,key));
        TextView add=smallButton(a,running==null?"Почати":"+ %",()->{if(running==null){open(a,"");entry(a,Mode.START,null,"");}else entry(a,Mode.ADD,null,key);});row.addView(add,new LinearLayout.LayoutParams(-2,-2));card.addView(row);
    }
    private static void open(MainActivity a,String key){a.page=4;a.backgroundPage=false;a.diagnosticsPage=false;a.autonomySession=key;a.render();}
    static void show(MainActivity a){
        LinkedHashMap<String,AutonomySession> runs=runs(a);
        LinkedHashMap<String,ArrayList<Reading>> all=groups(read(a),runs);
        AutonomySession running=active(runs);
        LinearLayout status=a.tile(a.body,running!=null);
        if(running==null){
            status.addView(a.text("Моніторинг не активний",17,a.MUTED,true));
            a.add(status,a.button("Розпочати моніторинг",true,()->entry(a,Mode.START,null,"")),8);
        }else{
            status.addView(a.text("Моніторинг триває",18,0xff9ee8a5,true));
            a.add(status,a.text("Початок: "+a.date(running.from),13,a.MUTED,false),4);
            a.add(status,a.button("+ Додати замір заряду",true,()->entry(a,Mode.ADD,null,running.id)),8);
            a.add(status,a.button("Завершити моніторинг",false,()->entry(a,Mode.FINISH,null,running.id)),6);
        }
        if(all.isEmpty()){
            a.add(a.body,a.text("Після початку серії введіть заряд станції. Для розрахунку автономності потрібні щонайменше два заміри.",14,a.MUTED,false),10);
            return;
        }
        if(!all.containsKey(a.autonomySession))a.autonomySession=running!=null?running.id:all.keySet().iterator().next();
        ArrayList<String> keys=new ArrayList<>(all.keySet());
        String selected=a.autonomySession;ArrayList<Reading> readings=all.get(selected);AutonomySession series=runs.get(selected);
        TextView choose=a.button(label(a,selected,readings,runs)+"  ▾",false,()->{
            String[] labels=new String[keys.size()];for(int i=0;i<keys.size();i++)labels[i]=label(a,keys.get(i),all.get(keys.get(i)),runs);
            new AlertDialog.Builder(a).setTitle("Історія серій замірів").setSingleChoiceItems(labels,keys.indexOf(selected),(d,i)->{a.autonomySession=keys.get(i);d.dismiss();a.render();}).setNegativeButton("Скасувати",null).show();
        });choose.setTextSize(13);
        a.add(a.body,a.text("Серія замірів",15,a.WHITE,true),12);a.add(a.body,choose,5);
        if(running!=null&&!selected.equals(running.id))a.add(a.body,smallButton(a,"Показати поточну серію",()->{a.autonomySession=running.id;a.render();}),5);
        if(series==null||!series.active()){
            a.add(a.body,smallButton(a,"+ Додати попередній замір до цієї серії",()->entry(a,Mode.ADD,null,selected)),6);
        }
        if(series!=null&&!series.active())a.add(a.body,a.text("Завершено: "+a.date(series.to)+" · "+duration(series.to-series.from),13,a.MUTED,false),6);
        if(readings.isEmpty()){a.add(a.body,a.text("У цій серії ще немає замірів.",14,a.MUTED,false),8);return;}
        Reading f=readings.get(0),l=readings.get(readings.size()-1);double rate=rate(readings);
        LinearLayout card=a.tile(a.body,false);card.addView(a.text(l.percent+"%",33,a.YELLOW,true));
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
        LinearLayout history=a.tile(a.body,false);history.addView(a.text("Заміри",19,a.WHITE,true));
        for(int i=readings.size()-1;i>=0;i--){
            Reading r=readings.get(i);LinearLayout row=a.horizontal();
            String desc=a.date(r.time)+" · "+r.percent+"%";
            if(i>0){Reading p=readings.get(i-1);double rr=AutonomyMath.rate(p.percent,r.percent,r.time-p.time);desc+="\n"+(r.percent>p.percent?"Заряд зріс":r.percent==p.percent?"Без змін":rateText(rr));}
            row.addView(a.text(desc,15,a.WHITE,false),new LinearLayout.LayoutParams(0,-2,1));
            row.addView(smallButton(a,"✎",()->entry(a,Mode.EDIT,r,r.session)),new LinearLayout.LayoutParams(a.dp(44),-2));row.addView(smallButton(a,"×",()->new AlertDialog.Builder(a).setTitle("Видалити замір?").setMessage(a.date(r.time)+" · "+r.percent+"%").setNegativeButton("Скасувати",null).setPositiveButton("Видалити",(d,w)->{ArrayList<Reading> data=read(a);data.removeIf(x->x.id.equals(r.id));write(a,data,runs(a));a.render();}).show()),new LinearLayout.LayoutParams(a.dp(44),-2));a.add(history,row,7);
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
        LinearLayout form=new LinearLayout(a);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(a.dp(20),a.dp(8),a.dp(20),a.dp(6));
        EditText field=new EditText(a);field.setInputType(InputType.TYPE_CLASS_NUMBER);field.setHint(mode==Mode.FINISH?"Необов’язково":"0–100");if(old!=null)field.setText(String.valueOf(old.percent));
        TextView label=new TextView(a);label.setText(mode==Mode.START?"Початковий заряд, %":mode==Mode.FINISH?"Кінцевий заряд, % (необов’язково)":"Заряд, %");form.addView(label);form.addView(field);
        Calendar chosen=Calendar.getInstance();
        long initial=old!=null?old.time:System.currentTimeMillis();
        chosen.setTimeInMillis(initial);chosen.set(Calendar.SECOND,0);chosen.set(Calendar.MILLISECOND,0);
        Button day=new Button(a),time=new Button(a);form.addView(day);form.addView(time);
        Runnable refresh=()->{
            day.setText("Дата: "+new java.text.SimpleDateFormat("dd.MM.yyyy",UK).format(chosen.getTime()));
            time.setText("Час: "+new java.text.SimpleDateFormat("HH:mm",UK).format(chosen.getTime()));
        };
        day.setOnClickListener(v->{DatePickerDialog picker=new DatePickerDialog(a,(p,y,m,d)->{chosen.set(y,m,d);refresh.run();},chosen.get(Calendar.YEAR),chosen.get(Calendar.MONTH),chosen.get(Calendar.DAY_OF_MONTH));picker.getDatePicker().setMaxDate(System.currentTimeMillis());picker.show();});
        time.setOnClickListener(v->new TimePickerDialog(a,(p,h,m)->{chosen.set(Calendar.HOUR_OF_DAY,h);chosen.set(Calendar.MINUTE,m);refresh.run();},chosen.get(Calendar.HOUR_OF_DAY),chosen.get(Calendar.MINUTE),true).show());
        refresh.run();
        String heading=mode==Mode.START?"Розпочати моніторинг":mode==Mode.FINISH?"Завершити моніторинг":mode==Mode.EDIT?"Змінити замір":"Додати замір";
        if(mode==Mode.FINISH){TextView note=new TextView(a);note.setText("Можна завершити без нового заміру. Попередні показники залишаться в історії.");form.addView(note);}
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(heading).setView(form).setNegativeButton("Скасувати",null).setPositiveButton(mode==Mode.START?"Розпочати":mode==Mode.FINISH?"Завершити":"Зберегти",null).create();
        dialog.setOnShowListener(x->dialog.getButton(-1).setOnClickListener(v->{
            String value=field.getText().toString().trim();Integer percent=null;
            if(mode!=Mode.FINISH||!value.isEmpty()){
                try{int p=Integer.parseInt(value);if(p<0||p>100)throw new NumberFormatException();percent=p;}catch(NumberFormatException e){field.setError("Введіть від 0 до 100");return;}
            }
            long t=chosen.getTimeInMillis();if(t>System.currentTimeMillis()){message(a,"Час не може бути в майбутньому");return;}
            ArrayList<Reading> data=read(a);LinkedHashMap<String,AutonomySession> current=runs(a);
            String id=target;
            if(mode==Mode.START){
                if(active(current)!=null){message(a,"Спочатку завершіть поточний моніторинг");return;}
                id="run:"+UUID.randomUUID();current.put(id,new AutonomySession(id,t,0));
            }
            final String chosenId=id;AutonomySession run=current.get(chosenId);
            if(mode==Mode.FINISH){
                if(run==null||!run.active()){message(a,"Цю серію вже завершено");return;}
                long last=run.from;for(Reading r:data)if(r.session.equals(chosenId))last=Math.max(last,r.time);
                try{current.put(chosenId,run.finish(t,last));}catch(IllegalArgumentException e){message(a,"Час завершення має бути не раніше останнього заміру");return;}
            }else if(run!=null){
                try{current.put(chosenId,run.include(t));}catch(IllegalArgumentException e){message(a,"Час заміру не може бути пізніше завершення серії");return;}
            }
            if(percent!=null){
                boolean same=false;
                for(Reading r:data)if(r.session.equals(chosenId)&&r.time/60000==t/60000&&(old==null||!r.id.equals(old.id))){
                    if(mode==Mode.FINISH&&r.percent==percent){same=true;break;}
                    message(a,"На цей час уже є замір. Змініть його або виберіть інший час.");return;
                }
                if(!same){
                    if(old!=null)data.removeIf(r->r.id.equals(old.id));
                    data.add(new Reading(old==null?UUID.randomUUID().toString():old.id,chosenId,t,percent));
                }
            }
            write(a,data,current);a.autonomySession=chosenId;dialog.dismiss();a.render();
        }));dialog.show();
    }
    private static void message(MainActivity a,String message){Toast.makeText(a,message,Toast.LENGTH_LONG).show();}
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

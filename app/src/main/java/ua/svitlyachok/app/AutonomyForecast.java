package ua.svitlyachok.app;

import android.app.*;
import android.content.*;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;
import java.util.*;
import org.json.*;

/** Entirely passive estimate from user input and the existing confirmed power
 * state. No station connection, additional polling or background service. */
final class AutonomyForecast {
    private static final String KEY="manual_autonomy_outage_forecast_v1", THRESHOLD="manual_autonomy_low_percent", ALERT="manual_autonomy_alert_outage";
    private static final int NOTICE=0x53564132;
    private static final class State {
        long outage;int initial=100;
        final List<AutonomyComparison.Change> changes=new ArrayList<>();
    }
    static final class Result {
        final AutonomyForecastMath.Estimate estimate;final AutonomyComparison.Load load;final int initial;final long anchor;
        Result(AutonomyForecastMath.Estimate estimate,AutonomyComparison.Load load,int initial,long anchor){this.estimate=estimate;this.load=load;this.initial=initial;this.anchor=anchor;}
    }
    static int threshold(Context c){return Math.max(0,Math.min(100,Store.prefs(c).getInt(THRESHOLD,20)));}
    static void setThreshold(Context c,int value){Store.prefs(c).edit().putInt(THRESHOLD,Math.max(0,Math.min(100,value))).apply();if(value==0)dismiss(c);sync(c);}
    private static State read(Context c){
        State state=new State();
        try{
            JSONObject o=new JSONObject(Store.prefs(c).getString(KEY,"{}"));
            state.outage=o.optLong("outage");state.initial=Math.max(0,Math.min(100,o.optInt("initial",100)));
            JSONArray list=o.optJSONArray("changes");if(list!=null)for(int i=0;i<list.length();i++){
                JSONObject change=list.getJSONObject(i);Map<String,String> map=new LinkedHashMap<>();
                JSONObject names=change.getJSONObject("devices");Iterator<String> namesIt=names.keys();while(namesIt.hasNext()){String id=namesIt.next();map.put(id,names.getString(id));}
                state.changes.add(new AutonomyComparison.Change(change.getLong("at"),new AutonomyComparison.Load(change.optBoolean("known"),map)));
            }
        }catch(JSONException ignored){}
        return state;
    }
    private static void save(Context c,State state){
        try{
            JSONArray changes=new JSONArray();
            for(AutonomyComparison.Change ch:state.changes)changes.put(new JSONObject().put("at",ch.at).put("known",ch.load.known).put("devices",new JSONObject(ch.load.devices)));
            Store.prefs(c).edit().putString(KEY,new JSONObject().put("outage",state.outage).put("initial",state.initial).put("changes",changes).toString()).apply();
        }catch(JSONException ignored){}
    }
    private static Store.Event last(List<Store.Event> events){return events.isEmpty()?null:events.get(events.size()-1);}
    private static boolean monitoring(Context c){return Store.prefs(c).getBoolean("monitor_enabled",false);}
    /** Called by the existing monitor's confirmed status and minute heartbeat,
      * and after any manual change. No notification while state is unknown. */
    static synchronized void sync(Context c){
        if(!Autonomy.enabled(c)||!monitoring(c)){dismiss(c);return;}
        List<Store.Event> events=Store.events(c);Store.Event e=last(events);
        if(e==null||e.online){dismiss(c);return;}
        long now=System.currentTimeMillis();
        if(e.time>now)return;
        State state=read(c);
        if(state.outage!=e.time&&!MonitorService.visibleConnected)return;
        List<Autonomy.Reading> readings=Autonomy.read(c);
        AutonomyComparison.Load current=AutonomyLoadStore.load(AutonomyLoadStore.profile(c));
        boolean changed=false;
        if(state.outage!=e.time||state.changes.isEmpty()){
            state=new State();state.outage=e.time;
            state.changes.add(new AutonomyComparison.Change(e.time,current));changed=true;dismiss(c);
        }else{
            AutonomyComparison.Change previous=state.changes.get(state.changes.size()-1);
            if(!previous.load.same(current)){
                long at=Math.max(now,previous.at);
                if(at==previous.at)state.changes.remove(state.changes.size()-1);
                state.changes.add(new AutonomyComparison.Change(at,current));changed=true;
            }
        }
        // A manually entered starting measurement may be backdated to just
        // before the outage. Never inherit the previous outage's charge.
        String active=Autonomy.activeId(c);
        long onlineSince=events.size()>1?events.get(events.size()-2).time:0;
        int initial=state.initial;
        for(Autonomy.Reading r:readings)if(!active.isEmpty()&&r.session.equals(active)&&r.time>=onlineSince&&r.time<=e.time)initial=r.percent;
        if(initial!=state.initial){state.initial=initial;changed=true;}
        if(changed)save(c,state);
        if(!MonitorService.visibleConnected){dismiss(c);return;}
        int threshold=threshold(c);
        if(threshold==0||Store.prefs(c).getLong(ALERT,0)==e.time)return;
        Result result=calculate(c,state,readings,now);
        if(result.estimate.low(threshold)&&notice(c,result,e.time)){
            Store.prefs(c).edit().putLong(ALERT,e.time).apply();
        }
    }
    private static Result calculate(Context c,State state,List<Autonomy.Reading> readings,long now){
        Map<String,List<AutonomyComparison.Change>> history=AutonomyLoadStore.history(c);
        Map<String,List<AutonomyComparison.Sample>> groups=new LinkedHashMap<>();
        long anchor=state.outage;int percent=state.initial;
        for(Autonomy.Reading r:readings)if(r.time<=now){
            groups.computeIfAbsent(r.session,k->new ArrayList<>()).add(new AutonomyComparison.Sample(r.time,r.percent));
            // Latest actual reading within this outage, even if the manual
            // series was completed. Match minute-resolution manual input.
            if(r.time/60000>=state.outage/60000&&r.time>=anchor/60000*60000){
                anchor=Math.max(state.outage,r.time);percent=r.percent;
            }
        }
        List<AutonomyComparison.Segment> segments=new ArrayList<>();
        for(Map.Entry<String,List<AutonomyComparison.Sample>> group:groups.entrySet())segments.addAll(AutonomyComparison.segments(group.getKey(),group.getValue(),history.getOrDefault(group.getKey(),Collections.emptyList())));
        AutonomyComparison.Load load=state.changes.isEmpty()?AutonomyLoadStore.load(AutonomyLoadStore.profile(c)):state.changes.get(state.changes.size()-1).load;
        return new Result(AutonomyForecastMath.estimate(percent,anchor,now,state.changes,segments),load,percent,anchor);
    }
    static synchronized Result current(Context c){
        if(!Autonomy.enabled(c)||!monitoring(c)||!MonitorService.visibleConnected)return null;
        List<Store.Event> events=Store.events(c);Store.Event e=last(events);State state=read(c);
        if(e==null||e.online||state.outage!=e.time)return null;
        return calculate(c,state,Autonomy.read(c),System.currentTimeMillis());
    }
    static void updateHome(MainActivity a){
        if(a.autonomyForecastValue==null||a.autonomyForecastDetail==null)return;
        sync(a);Result result=current(a);
        if(result==null){a.autonomyForecastValue.setText("—");a.autonomyForecastDetail.setText("Очікуємо підтвердження відключення");return;}
        AutonomyForecastMath.Estimate e=result.estimate;
        String rate=Double.isFinite(e.rate)?String.format(new Locale("uk","UA"),"%.1f %%/год",e.rate):"потрібні заміри";
        if(e.known()){
            a.autonomyForecastValue.setText("≈ "+Math.round(e.percent)+"%  ·  "+(e.remaining>=0?"≈ "+MainActivity.duration(e.remaining):"час невідомий"));
        }else{
            a.autonomyForecastValue.setText("—%  ·  час невідомий");
        }
        a.autonomyForecastValue.setTextColor(e.low(threshold(a))?0xffff9a9a:a.YELLOW);
        String detail=e.known()?"Розрахунково · "+rate:"Від "+result.initial+"% · "+(Double.isFinite(e.rate)?"уточніть заряд":"немає замірів для цього набору");
        a.autonomyForecastDetail.setText(detail+" · "+(result.load.known?result.load.devices.isEmpty()?"без пристроїв":android.text.TextUtils.join(", ",result.load.devices.values()):"пристрої не задано"));
    }
    static void monitorStopped(Context c){dismiss(c);}
    private static void dismiss(Context c){NotificationManager nm=c.getSystemService(NotificationManager.class);if(nm!=null)nm.cancel(NOTICE);}
    private static boolean notice(Context c,Result result,long outage){
        if(!Store.prefs(c).getBoolean("notify",true)||(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED))return false;
        NotificationManager nm=c.getSystemService(NotificationManager.class);if(nm==null||!nm.areNotificationsEnabled())return false;
        boolean sound=Store.prefs(c).getBoolean("sound",true);
        String channel="manual_autonomy_low_v1"+(sound?"":"_silent");
        if(nm.getNotificationChannel(channel)==null){
            NotificationChannel ch=new NotificationChannel(channel,"Низький розрахунковий заряд"+(sound?"":" (без звуку)"),NotificationManager.IMPORTANCE_HIGH);
            ch.setSound(sound?Uri.parse("android.resource://"+c.getPackageName()+"/"+R.raw.modern_schedule):null,new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());nm.createNotificationChannel(ch);
        }
        if(nm.getNotificationChannel(channel).getImportance()==NotificationManager.IMPORTANCE_NONE)return false;
        if(!Autonomy.enabled(c)||!monitoring(c)||!MonitorService.visibleConnected)return false;
        Store.Event e=last(Store.events(c));if(e==null||e.online||e.time!=outage)return false;
        PendingIntent tap=PendingIntent.getActivity(c,49805,new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        String body="За замірами залишилося приблизно "+Math.round(result.estimate.percent)+"%."+(result.estimate.remaining>=0?" До 0% — близько "+MainActivity.duration(result.estimate.remaining)+".":"")+" Перевірте станцію.";
        try{nm.notify(NOTICE,new Notification.Builder(c,channel).setSmallIcon(R.drawable.ic_notice).setColor(0xffffd324).setContentTitle("Низький розрахунковий заряд").setContentText(body).setStyle(new Notification.BigTextStyle().bigText(body)).setContentIntent(tap).setAutoCancel(true).build());return true;}catch(RuntimeException ex){return false;}
    }
}

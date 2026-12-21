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
    private static final int ASSUMED=0, RECHARGE=1, MANUAL=2, UNKNOWN=3;
    private static final class State {
        long outage;int initial=100,source=ASSUMED;
        final List<AutonomyComparison.Change> changes=new ArrayList<>();
    }
    static final class Result {
        final AutonomyForecastMath.Estimate estimate;final AutonomyComparison.Load load;final int initial,startPercent,source;final long anchor;
        Result(AutonomyForecastMath.Estimate estimate,AutonomyComparison.Load load,int initial,long anchor,int startPercent,int source){this.estimate=estimate;this.load=load;this.initial=initial;this.anchor=anchor;this.startPercent=startPercent;this.source=source;}
    }
    static int threshold(Context c){return Math.max(0,Math.min(100,Store.prefs(c).getInt(THRESHOLD,20)));}
    static void setThreshold(Context c,int value){Store.prefs(c).edit().putInt(THRESHOLD,Math.max(0,Math.min(100,value))).apply();if(value==0)dismiss(c);sync(c);}
    private static State read(Context c){
        State state=new State();
        try{
            JSONObject o=new JSONObject(Store.prefs(c).getString(KEY,"{}"));
            state.outage=o.optLong("outage");state.initial=Math.max(0,Math.min(100,o.optInt("initial",100)));state.source=o.optInt("source",state.initial==100?ASSUMED:MANUAL);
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
            Store.prefs(c).edit().putString(KEY,new JSONObject().put("outage",state.outage).put("initial",state.initial).put("source",state.source).put("changes",changes).toString()).apply();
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
        if(state.outage!=e.time){
            state=new State();state.outage=e.time;changed=true;dismiss(c);
        }
        // A switch is only a hypothesis about the whole outage until a manual
        // series starts. Recorded readings/series are never retroactively relabelled.
        boolean tracked=hasManualTracking(c,readings,e.time,now);
        if(AutonomyForecastMath.reviseLoads(state.changes,e.time,now,tracked,current))changed=true;
        // A manually entered starting measurement may be backdated to just
        // before the outage. Never inherit the previous outage's charge.
        long onlineSince=events.size()>1?events.get(events.size()-2).time:0;
        onlineSince=Math.max(onlineSince,StationRecharge.lastFullBefore(c,e.time));
        // Reconcile the frozen automatic start, including if UI and the monitor
        // processed the OFF event concurrently. A real manual anchor wins.
        if(state.source!=MANUAL){
            int measured=StationRecharge.initial(c,e.time);
            if(measured>=0&&(state.initial!=measured||state.source!=RECHARGE)){
                state.initial=measured;state.source=RECHARGE;changed=true;
            }else if(measured<0&&StationRecharge.hasOutage(c,e.time)){
                // If the operator excludes a cycle or changes the threshold,
                // never keep using a frozen automatic estimate based on it.
                int replacement=StationRecharge.initialUnknown(c,e.time)?UNKNOWN:ASSUMED;
                if(state.source!=replacement||state.initial!=100){state.source=replacement;state.initial=100;changed=true;}
            }
        }
        int manual=manualStart(activeSamples(c,readings),onlineSince,e.time);
        if(manual>=0&&(manual!=state.initial||state.source!=MANUAL)){
            state.initial=manual;state.source=MANUAL;changed=true;
        }
        if(changed)save(c,state);
        if(!MonitorService.visibleConnected){dismiss(c);return;}
        int threshold=threshold(c);
        if(threshold==0||Store.prefs(c).getLong(ALERT,0)==e.time)return;
        Result result=calculate(c,state,readings,now);
        if(result.estimate.low(threshold)&&notice(c,result,e.time)){
            Store.prefs(c).edit().putLong(ALERT,e.time).apply();
        }
    }
    private static boolean hasManualTracking(Context c,List<Autonomy.Reading> readings,long outage,long now){
        for(AutonomySession run:Autonomy.runs(c).values())if(AutonomyForecastMath.overlapsOutage(run,outage,now))return true;
        // Retain real anchors from old versions without explicit session records.
        for(Autonomy.Reading r:readings)if(r.time<=now&&r.time/60000>=outage/60000)return true;
        return false;
    }
    private static int manualStart(List<AutonomyComparison.Sample> samples,long since,long at){
        long latest=Long.MIN_VALUE;int percent=-1;
        for(AutonomyComparison.Sample r:samples)if(r.time>=since&&r.time<=at&&r.time>=latest&&r.percent>=0&&r.percent<=100){latest=r.time;percent=r.percent;}
        return percent;
    }
    private static List<AutonomyComparison.Sample> activeSamples(Context c,List<Autonomy.Reading> readings){
        String active=Autonomy.activeId(c);List<AutonomyComparison.Sample> result=new ArrayList<>();
        for(Autonomy.Reading r:readings)if(!active.isEmpty()&&active.equals(r.session))result.add(new AutonomyComparison.Sample(r.time,r.percent));
        return result;
    }
    private static List<AutonomyComparison.Segment> segments(Context c,List<Autonomy.Reading> readings,long now){
        Map<String,List<AutonomyComparison.Change>> history=AutonomyLoadStore.history(c);
        Map<String,List<AutonomyComparison.Sample>> groups=new LinkedHashMap<>();
        for(Autonomy.Reading r:readings)if(r.time<=now)groups.computeIfAbsent(r.session,k->new ArrayList<>()).add(new AutonomyComparison.Sample(r.time,r.percent));
        List<AutonomyComparison.Segment> segments=new ArrayList<>();
        for(Map.Entry<String,List<AutonomyComparison.Sample>> group:groups.entrySet())segments.addAll(AutonomyComparison.segments(group.getKey(),group.getValue(),history.getOrDefault(group.getKey(),Collections.emptyList())));
        return segments;
    }
    private static Result calculate(Context c,State state,List<Autonomy.Reading> readings,long now){
        long anchor=state.outage;int percent=state.source==UNKNOWN?-1:state.initial;
        for(Autonomy.Reading r:readings)if(r.time<=now){
            // Latest actual reading within this outage, even if the manual
            // series was completed. Match minute-resolution manual input.
            if(r.time/60000>=state.outage/60000&&r.time>=anchor/60000*60000){
                anchor=Math.max(state.outage,r.time);percent=r.percent;
            }
        }
        AutonomyComparison.Load load=state.changes.isEmpty()?AutonomyLoadStore.load(AutonomyLoadStore.profile(c)):state.changes.get(state.changes.size()-1).load;
        return new Result(AutonomyForecastMath.estimate(percent<0?Double.NaN:percent,anchor,now,state.changes,segments(c,readings,now)),load,percent,anchor,state.source==UNKNOWN?-1:state.initial,state.source);
    }
    private static Result standby(Context c){
        long now=System.currentTimeMillis();
        Store.Event e=last(Store.events(c));
        List<Autonomy.Reading> readings=Autonomy.read(c);
        AutonomyComparison.Load load=AutonomyLoadStore.load(AutonomyLoadStore.profile(c));
        // If the last recorded status is OFF but no outage anchor is available,
        // do not fall back to a misleading standby charge of 100%.
        if(e!=null&&!e.online&&monitoring(c))return new Result(
                new AutonomyForecastMath.Estimate(Double.NaN,AutonomyForecastMath.rate(load,segments(c,readings,now))),
                load,-1,now,-1,UNKNOWN);
        long since=e==null?0:e.time;int auto=-1;boolean uncertain=false;
        if(e!=null&&e.online){since=Math.max(since,StationRecharge.lastFullBefore(c,now));auto=StationRecharge.standby(c,now);uncertain=StationRecharge.standbyUnknown(c,now);}
        int manual=manualStart(activeSamples(c,readings),since,now);
        int percent=manual>=0?manual:auto>=0?auto:uncertain?-1:100;
        int source=manual>=0?MANUAL:auto>=0?RECHARGE:uncertain?UNKNOWN:ASSUMED;
        AutonomyForecastMath.Estimate estimate=percent<0?new AutonomyForecastMath.Estimate(Double.NaN,AutonomyForecastMath.rate(load,segments(c,readings,now))):AutonomyForecastMath.standby(percent,load,segments(c,readings,now));
        return new Result(estimate,load,percent,now,percent,source);
    }
    /** Use the same discharge calculation for the screen and the time picker.
      * The 95% standby bound only determines the initial anchor; it must never
      * limit the subsequent discharge. A known OFF anchor survives link loss,
      * but the UI describes the result as conditional until reconnection. */
    private static Result currentAt(Context c,long at){
        if(!Autonomy.enabled(c)||!monitoring(c)||at>System.currentTimeMillis())return null;
        Store.Event e=last(Store.events(c));State state=read(c);
        if(e==null||e.online||state.outage!=e.time||e.time/60000>at/60000)return null;
        return calculate(c,state,Autonomy.read(c),Math.max(at,e.time));
    }
    static synchronized Result current(Context c){
        return currentAt(c,System.currentTimeMillis());
    }
    /** Suggest, but never save, the first measurement of a new manual session. */
    static synchronized AutonomyMath.Suggestion startSuggestion(Context c,long at){
        long now=System.currentTimeMillis();
        Result result=currentAt(c,at);
        if(result!=null){
            if(result.estimate.known())return new AutonomyMath.Suggestion((int)Math.round(result.estimate.percent),true,true);
            // A known starting charge is useful even when there is no matching
            // discharge history. Do not present it as a current estimate.
            if(result.initial>=0&&(result.source!=ASSUMED||result.initial!=100))return new AutonomyMath.Suggestion(result.initial,true,false);
        }else if(at<=now&&at/60000==now/60000&&monitoring(c)&&MonitorService.visibleConnected){
            Store.Event e=last(Store.events(c));
            if(e!=null&&e.online){
                Result idle=standby(c);
                if(idle.initial>=0&&idle.source!=ASSUMED)return new AutonomyMath.Suggestion(idle.initial,true,idle.source==RECHARGE);
            }
        }
        return new AutonomyMath.Suggestion(100,false,false);
    }
    static void updateHome(MainActivity a){
        if(a.autonomyForecastValue==null||a.autonomyForecastDetail==null||!Autonomy.enabled(a))return;
        sync(a);Result result=current(a);
        boolean live=result!=null;
        if(!live)result=standby(a);
        AutonomyForecastMath.Estimate e=result.estimate;
        String rate=Double.isFinite(e.rate)?String.format(new Locale("uk","UA"),"%.1f %%/год",e.rate):"потрібні заміри";
        String remaining=e.remaining>=0?"≈ "+MainActivity.duration(e.remaining):"час невідомий";
        String detail;
        if(live){
            if(e.known())a.autonomyForecastValue.setText("≈ "+Math.round(e.percent)+"%  ·  "+remaining);
            else a.autonomyForecastValue.setText("—%  ·  час невідомий");
            String start=result.startPercent<0?"Старт невідомий":"Старт "+(result.source==RECHARGE?"≈ ":"")+result.startPercent+"%"+(result.source==ASSUMED?" (умовно)":result.source==MANUAL?" (замір)":"");
            detail=(!MonitorService.visibleConnected?"За останнім статусом · ":"")+start+" · "+(e.known()?rate:result.initial<0?"внесіть замір":Double.isFinite(e.rate)?"уточніть заряд":"немає замірів для набору");
        }else{
            // Explicitly conditional, not a live reading of station charge.
            // No countdown or low-charge coloring while grid state isn't confirmed OFF.
            a.autonomyForecastValue.setText(result.initial<0?"—%  ·  час невідомий":"Від "+result.initial+"%  ·  "+remaining);
            Store.Event last=last(Store.events(a));
            String status=monitoring(a)&&MonitorService.visibleConnected&&last!=null?
                    (last.online?"Світло є":"Очікуємо прогноз відключення"):"Статус світла невідомий";
            detail=status+" · "+(result.source==UNKNOWN?"внесіть заряд":result.source==ASSUMED&&StationRecharge.enabled(a)?"100% умовно · "+rate:result.source==RECHARGE?"за підзаряджаннями · "+rate:rate);
        }
        a.autonomyForecastValue.setTextColor(live&&MonitorService.visibleConnected&&e.low(threshold(a))?0xffff9a9a:a.YELLOW);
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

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
    private static final String CORRECTIONS="manual_autonomy_corrections_v1";
    private static final int NOTICE=0x53564132;
    private static final int ASSUMED=0, RECHARGE=1, MANUAL=2, UNKNOWN=3, CARRY=4, CHARGING=5;
    private static final class State {
        long outage,manualAt,carryAt,carryOff;
        int initial=100,source=ASSUMED,manualPercent=-1;
        double exact=100,carryPercent=-1;
        boolean preserveLoadChanges=false;
        final List<AutonomyComparison.Change> changes=new ArrayList<>();
    }
    static final class Result {
        final AutonomyForecastMath.Estimate estimate;final AutonomyComparison.Load load;final int initial,startPercent,source;final long anchor;
        Result(AutonomyForecastMath.Estimate estimate,AutonomyComparison.Load load,int initial,long anchor,int startPercent,int source){this.estimate=estimate;this.load=load;this.initial=initial;this.anchor=anchor;this.startPercent=startPercent;this.source=source;}
    }
    private static final String LEVEL_PREFIX="manual_autonomy_threshold_v2_", COLOR_PREFIX="manual_autonomy_color_threshold_v2_", ALERT_MASK="manual_autonomy_alert_mask_v2", ALERT_AT="manual_autonomy_alert_at_v2";
    static int threshold(Context c,int tier){
        int fallback=ChargeLevels.defaultThreshold(tier);
        if(tier==1){int legacy=Store.prefs(c).getInt(THRESHOLD,20);if(legacy==0||legacy>10&&legacy<=100)fallback=legacy;}
        return Math.max(0,Math.min(100,Store.prefs(c).getInt(LEVEL_PREFIX+tier,fallback)));
    }
    private static int[] thresholds(Context c){return new int[]{threshold(c,1),threshold(c,2),threshold(c,3)};}
    static int colorThreshold(Context c,int tier){
        int current=threshold(c,tier);
        return current>0?current:Store.prefs(c).getInt(COLOR_PREFIX+tier,ChargeLevels.defaultThreshold(tier));
    }
    static int colorLevel(Context c,double percent){return ChargeLevels.level(percent,new int[]{colorThreshold(c,1),colorThreshold(c,2),colorThreshold(c,3)});}
    static boolean setThreshold(Context c,int tier,int value){
        if(tier<1||tier>3||value<0||value>100)return false;
        int[] values=thresholds(c);values[tier-1]=value;
        int[] colors={colorThreshold(c,1),colorThreshold(c,2),colorThreshold(c,3)};if(value>0)colors[tier-1]=value;
        if(!ChargeLevels.ordered(values)||!ChargeLevels.ordered(colors))return false;
        Store.prefs(c).edit().putInt(LEVEL_PREFIX+tier,value).putInt(COLOR_PREFIX+tier,colors[tier-1]).apply();sync(c);return true;
    }
    private static State read(Context c){
        State state=new State();
        try{
            JSONObject o=new JSONObject(Store.prefs(c).getString(KEY,"{}"));
            state.outage=o.optLong("outage");state.initial=Math.max(0,Math.min(100,o.optInt("initial",100)));state.source=o.optInt("source",state.initial==100?ASSUMED:MANUAL);
            state.manualAt=o.optLong("manualAt");state.manualPercent=o.optInt("manualPercent",-1);
            state.exact=o.optDouble("exact",state.initial);state.preserveLoadChanges=o.optBoolean("preserveLoadChanges",false);
            state.carryAt=o.optLong("carryAt");state.carryOff=o.optLong("carryOff");state.carryPercent=o.optDouble("carryPercent",-1);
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
            Store.prefs(c).edit().putString(KEY,new JSONObject().put("outage",state.outage).put("initial",state.initial).put("source",state.source).put("manualAt",state.manualAt).put("manualPercent",state.manualPercent).put("exact",state.exact).put("carryAt",state.carryAt).put("carryOff",state.carryOff).put("carryPercent",state.carryPercent).put("preserveLoadChanges",state.preserveLoadChanges).put("changes",changes).toString()).apply();
        }catch(JSONException ignored){}
    }
    private static Store.Event last(List<Store.Event> events){return events.isEmpty()?null:events.get(events.size()-1);}
    private static boolean monitoring(Context c){return Store.prefs(c).getBoolean("monitor_enabled",false);}
    /** Called by the existing monitor's confirmed status and minute heartbeat,
      * and after any manual change. No notification while state is unknown. */
    static synchronized void sync(Context c){
        if(!Autonomy.enabled(c)||!monitoring(c)){dismiss(c);UnknownChargeNotice.observe(c,false,false,false);return;}
        List<Store.Event> events=Store.events(c);Store.Event e=last(events);
        if(e==null){dismiss(c);return;}
        long now=System.currentTimeMillis();
        if(e.time>now)return;
        State state=read(c);
        State previous=state;
        List<Autonomy.Reading> readings=Autonomy.read(c);
        boolean captured=captureCarry(c,state,events,readings,e.time);
        if(e.online){if(captured)save(c,state);dismiss(c);return;}
        if(state.outage!=e.time&&!MonitorService.visibleConnected){if(captured)save(c,state);return;}
        AutonomyComparison.Load current=AutonomyLoadStore.load(AutonomyLoadStore.profile(c));
        boolean changed=captured;
        if(state.outage!=e.time){
            state=new State();state.outage=e.time;state.carryAt=previous.carryAt;state.carryOff=previous.carryOff;state.carryPercent=previous.carryPercent;
            changed=true;dismiss(c);
        }
        // A switch is only a hypothesis about the whole outage until a manual
        // series starts. Recorded readings/series are never retroactively relabelled.
        boolean tracked=state.preserveLoadChanges||hasManualTracking(c,readings,e.time,now);
        if(AutonomyForecastMath.reviseLoads(state.changes,e.time,now,tracked,current))changed=true;
        // Choose the newest known anchor: actual, calculated restoration,
        // or observed full charge. A charge start is no longer a reason to
        // discard a known percentage; project its progress instead.
        Anchor actual=bestAnchor(c,readings,events,previous,e.time);
        int initial=100,source=ASSUMED;double exact=100;
        if(actual!=null){
            double projected=state.source==actual.source&&state.manualAt==actual.time&&state.manualPercent==(int)Math.round(actual.percent)&&
                    (actual.source==MANUAL||actual.source==CARRY)?
                    state.exact:projectActual(c,actual,events,previous,readings,e.time);
            if(Double.isFinite(projected)){exact=projected;initial=(int)Math.round(projected);source=actual.source;}
            else source=UNKNOWN;
        }else{
            int measured=StationRecharge.initial(c,e.time);
            if(measured>=0){initial=measured;exact=measured;source=RECHARGE;}
            else if(StationRecharge.initialUnknown(c,e.time))source=UNKNOWN;
        }
        long manualAt=actual!=null&&source!=UNKNOWN?actual.time:0;
        int manualPercent=actual!=null&&source!=UNKNOWN?(int)Math.round(actual.percent):-1;
        if(state.initial!=initial||state.source!=source||state.manualAt!=manualAt||state.manualPercent!=manualPercent||Double.compare(state.exact,exact)!=0){
            state.initial=initial;state.exact=exact;state.source=source;state.manualAt=manualAt;state.manualPercent=manualPercent;changed=true;
        }
        if(changed)save(c,state);
        if(!MonitorService.visibleConnected){dismiss(c);return;}
        Result result=calculate(c,state,readings,now);
        int tier=ChargeLevels.alertLevel(result.estimate.percent,thresholds(c));
        if(tier==0)return;
        android.content.SharedPreferences prefs=Store.prefs(c);
        int sent=prefs.getLong(ALERT_AT,0)==e.time?prefs.getInt(ALERT_MASK,0):prefs.getLong(ALERT,0)==e.time?1:0;
        if((sent&(1<<(tier-1)))==0&&notice(c,result,e.time,tier)){
            prefs.edit().putLong(ALERT_AT,e.time).putInt(ALERT_MASK,sent|ChargeLevels.sentMask(tier)).apply();
        }
    }
    /** Explicit user choice: change the estimate from the outage boundary,
     * or retain elapsed load history and append one change at the time of saving. */
    static synchronized void changeDevices(Context c,List<AutonomyLoadStore.Device> devices,boolean fromStart){
        // Capture the previous selection before changing the active profile.
        sync(c);
        long now=System.currentTimeMillis();
        List<Store.Event> events=Store.events(c);Store.Event e=last(events);
        State state=read(c);
        AutonomyLoadStore.saveProfile(c,devices,Autonomy.activeId(c),now,fromStart);
        if(e!=null&&!e.online&&e.time<=now&&state.outage==e.time){
            AutonomyComparison.Load selected=AutonomyLoadStore.load(devices);
            if(fromStart){
                state.changes.clear();state.changes.add(new AutonomyComparison.Change(e.time,selected));
            }else{
                AutonomyForecastMath.reviseLoads(state.changes,e.time,now,true,selected);
            }
            // A subsequent periodic sync must not replace a deliberate history
            // with the current selection when there is no manual measurement series.
            state.preserveLoadChanges=true;save(c,state);
        }
        sync(c);
    }
    private static boolean hasManualTracking(Context c,List<Autonomy.Reading> readings,long outage,long now){
        for(AutonomySession run:Autonomy.runs(c).values())if(AutonomyForecastMath.overlapsOutage(run,outage,now))return true;
        // Retain real anchors from old versions without explicit session records.
        for(Autonomy.Reading r:readings)if(r.time<=now&&r.time/60000>=outage/60000)return true;
        return false;
    }
    private static final class Anchor {
        final long time;final double percent;final int source;
        Anchor(long time,int percent){this(time,percent,MANUAL);}
        Anchor(long time,double percent,int source){this.time=time;this.percent=percent;this.source=source;}
    }
    private static Anchor latestActual(Context c,List<Autonomy.Reading> readings,long at){
        Anchor latest=null;
        for(Autonomy.Reading r:readings)if(r.time<=at&&(latest==null||r.time>=latest.time))latest=new Anchor(r.time,r.percent);
        try{
            JSONArray rows=new JSONArray(Store.prefs(c).getString(CORRECTIONS,"[]"));
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.optJSONObject(i);if(row==null)continue;
                long time=row.optLong("time");int percent=row.optInt("percent",-1);
                if(time>0&&time<=at&&percent>=0&&percent<=100&&(latest==null||time>=latest.time))latest=new Anchor(time,percent);
            }
        }catch(JSONException ignored){}
        return latest;
    }
    // Capture the estimated battery at the exact restoration boundary,
    // before the next OFF overwrites the preceding outage's load history.
    private static boolean captureCarry(Context c,State state,List<Store.Event> events,List<Autonomy.Reading> readings,long at){
        if(state.outage<=0)return false;
        for(int i=0;i+1<events.size();i++){
            Store.Event off=events.get(i),on=events.get(i+1);
            if(off.online||!on.online||off.time!=state.outage||on.time>at)continue;
            double percent=calculate(c,state,readings,on.time).estimate.percent;
            if(!Double.isFinite(percent))return false;
            if(state.carryAt==on.time&&Double.compare(state.carryPercent,percent)==0)return false;
            state.carryAt=on.time;state.carryOff=off.time;state.carryPercent=percent;return true;
        }
        return false;
    }
    private static boolean recordedCarry(State state,List<Store.Event> events,long at){
        if(state.carryAt<=0||state.carryAt>at||state.carryPercent<0||state.carryPercent>100||!Double.isFinite(state.carryPercent))return false;
        for(int i=0;i+1<events.size();i++)if(!events.get(i).online&&events.get(i).time==state.carryOff&&events.get(i+1).online&&events.get(i+1).time==state.carryAt)return true;
        return false;
    }
    private static Anchor bestAnchor(Context c,List<Autonomy.Reading> readings,List<Store.Event> events,State state,long at){
        Anchor result=latestActual(c,readings,at);
        if(recordedCarry(state,events,at)&&(result==null||state.carryAt>result.time))result=new Anchor(state.carryAt,state.carryPercent,CARRY);
        if(StationRecharge.enabled(c)){
            RechargeCycleMath.State charge=StationRecharge.view(c);
            long full=0;
            for(long t:new long[]{charge.full,charge.outageFull})if(t<=at)full=Math.max(full,t);
            for(RechargeCycleMath.Cycle cycle:charge.cycles)if(cycle.to<=at)full=Math.max(full,cycle.to);
            if(full>0&&(result==null||full>result.time))result=new Anchor(full,100,RECHARGE);
        }
        return result;
    }
    private static ChargeForecastMath.Rates chargeRates(Context c,RechargeCycleMath.State charge,List<Autonomy.Reading> readings,List<Store.Event> events,long at){
        TreeMap<Long,Integer> actual=new TreeMap<>();
        for(Autonomy.Reading r:readings)if(r.time>0&&r.time<=at&&r.percent>=0&&r.percent<=100)actual.put(r.time,r.percent);
        try{
            JSONArray rows=new JSONArray(Store.prefs(c).getString(CORRECTIONS,"[]"));
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.optJSONObject(i);if(row==null)continue;
                long t=row.optLong("time");int p=row.optInt("percent",-1);
                if(t>0&&t<=at&&p>=0&&p<=100)actual.put(t,p);
            }
        }catch(JSONException ignored){}
        ChargeForecastMath.Learning history=new ChargeForecastMath.Learning();
        ChargeForecastMath.Learning current=new ChargeForecastMath.Learning();
        for(RechargeCycleMath.Cycle raw:charge.cycles){
            if(raw.to>at||charge.excluded(raw)||raw.missing>charge.gapLimit)continue;
            learnCharge(history,actual,events,raw.from,raw.to);
        }
        if(charge.charging>0&&charge.charging<=at)learnCharge(current,actual,events,charge.charging,at);
        return current.rates(history);
    }
    private static void learnCharge(ChargeForecastMath.Learning learning,TreeMap<Long,Integer> actual,List<Store.Event> events,long from,long to){
        Map.Entry<Long,Integer> previous=null;
        for(Map.Entry<Long,Integer> point:actual.subMap(from,true,to,true).entrySet()){
            if(previous!=null){
                boolean interrupted=false;
                for(Store.Event e:events)if(!e.online&&e.time>=previous.getKey()&&e.time<=point.getKey()){interrupted=true;break;}
                if(!interrupted)learning.add(previous.getValue(),point.getValue(),point.getKey()-previous.getKey());
            }
            previous=point;
        }
    }
    /** Advance a real measurement over the recorded grid intervals. Standby
      * uses the learned slow idle loss, not the outage load. When the load
      * history of an older OFF interval is unavailable it is only an estimate
      * for the currently selected devices. */
    private static double projectActual(Context c,Anchor actual,List<Store.Event> events,State state,List<Autonomy.Reading> readings,long at){
        RechargeCycleMath.State charge=StationRecharge.enabled(c)?StationRecharge.view(c):new RechargeCycleMath.State();
        double average=charge.averageBefore(at);
        ChargeForecastMath.Rates rates=chargeRates(c,charge,readings,events,at);
        List<AutonomyComparison.Segment> history=segments(c,readings,at);
        AutonomyComparison.Load load=AutonomyLoadStore.load(AutonomyLoadStore.profile(c));
        long cursor=actual.time,off=0;boolean online=true;
        double percent=actual.percent;
        for(Store.Event e:events){
            if(e.time>at)break;
            if(e.time<=cursor){online=e.online;off=online?0:e.time;continue;}
            percent=advanceActual(c,percent,cursor,e.time,online,off,state,history,load,average,charge,rates,at);
            cursor=e.time;online=e.online;off=online?0:e.time;
        }
        return advanceActual(c,percent,cursor,at,online,off,state,history,load,average,charge,rates,at);
    }
    private static double advanceActual(Context c,double percent,long from,long to,boolean online,long off,State state,List<AutonomyComparison.Segment> history,AutonomyComparison.Load load,double average,RechargeCycleMath.State charge,ChargeForecastMath.Rates rates,long at){
        if(to<=from||!Double.isFinite(percent))return percent;
        if(online){
            // Observe existing local power samples; only confirmed high-power
            // intervals count as charging. No additional polling.
            if(StationRecharge.enabled(c)&&charge.charging>0&&charge.charging<=from&&charge.fresh(at)){
                return ChargeForecastMath.increase(percent,to-from,rates);
            }
            if(StationRecharge.enabled(c)&&charge.lastChargeStart>0&&charge.lastChargeStart<=to){
                List<PowerMath.Sample> samples=PowerSamples.read(c,Sockets.primary(c),from,to,at);
                return ChargeForecastMath.online(percent,from,to,average,charge.threshold,rates,samples);
            }
            return RechargeCycleMath.State.idleFrom(percent,to-from,average);
        }
        // Manual historical readings have minute resolution.
        if(from/60000L==to/60000L)return percent;
        List<AutonomyComparison.Change> changes=state.outage==off&&!state.changes.isEmpty()?state.changes:
                Collections.singletonList(new AutonomyComparison.Change(from,load));
        return AutonomyForecastMath.estimate(percent,from,to,changes,history).percent;
    }
    static synchronized void correct(Context c,int percent){
        if(percent<0||percent>100)throw new IllegalArgumentException("Invalid charge");
        try{
            JSONArray old=new JSONArray(Store.prefs(c).getString(CORRECTIONS,"[]")),rows=new JSONArray();
            for(int i=Math.max(0,old.length()-199);i<old.length();i++){JSONObject row=old.optJSONObject(i);if(row!=null)rows.put(row);}
            rows.put(new JSONObject().put("time",System.currentTimeMillis()).put("percent",percent));
            Store.prefs(c).edit().putString(CORRECTIONS,rows.toString()).apply();
        }catch(JSONException ex){throw new IllegalStateException(ex);}
        sync(c);checkUnknown(c);
    }
    /** Do not keep cached percentages trained on readings which were deleted.
     * Rebuild the most recent outage anchor using only remaining history and
     * independently saved corrections/charging data; keep its load timeline. */
    static synchronized void seriesDeleted(Context c){
        State state=read(c);
        state.carryAt=0;state.carryOff=0;state.carryPercent=-1;
        state.manualAt=0;state.manualPercent=-1;
        if(state.outage>0){
            List<Store.Event> events=Store.events(c);
            List<Autonomy.Reading> readings=Autonomy.read(c);
            Anchor anchor=bestAnchor(c,readings,events,state,state.outage);
            double percent=anchor==null?Double.NaN:projectActual(c,anchor,events,state,readings,state.outage);
            if(Double.isFinite(percent)){
                state.exact=percent;state.initial=(int)Math.round(percent);state.source=anchor.source;
                state.manualAt=anchor.time;state.manualPercent=(int)Math.round(anchor.percent);
            }else{
                int measured=anchor==null?StationRecharge.initial(c,state.outage):-1;
                if(measured>=0){state.exact=measured;state.initial=measured;state.source=RECHARGE;}
                else{state.exact=100;state.initial=100;state.source=UNKNOWN;}
            }
        }
        save(c,state);sync(c);checkUnknown(c);
    }
    static synchronized int correctionSuggestion(Context c){
        sync(c);Result r=current(c);if(r==null)r=standby(c);
        if(r.estimate.known())return (int)Math.round(r.estimate.percent);
        Anchor actual=latestActual(c,Autonomy.read(c),System.currentTimeMillis());
        return actual==null?100:(int)Math.round(actual.percent);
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
        long anchor=state.outage;double percent=state.source==UNKNOWN?Double.NaN:state.exact;
        Anchor actual=latestActual(c,readings,now);
        if(actual!=null&&actual.time/60000>=state.outage/60000){anchor=Math.max(state.outage,actual.time);percent=actual.percent;}
        AutonomyComparison.Load load=state.changes.isEmpty()?AutonomyLoadStore.load(AutonomyLoadStore.profile(c)):state.changes.get(state.changes.size()-1).load;
        return new Result(AutonomyForecastMath.estimate(percent,anchor,now,state.changes,segments(c,readings,now)),load,Double.isFinite(percent)?(int)Math.round(percent):-1,anchor,state.source==UNKNOWN?-1:state.initial,state.source);
    }
    private static Result standby(Context c){
        long now=System.currentTimeMillis();
        List<Store.Event> events=Store.events(c);Store.Event e=last(events);
        List<Autonomy.Reading> readings=Autonomy.read(c);
        AutonomyComparison.Load load=AutonomyLoadStore.load(AutonomyLoadStore.profile(c));
        // If the last recorded status is OFF but no outage anchor is available,
        // do not fall back to a misleading standby charge of 100%.
        if(e!=null&&!e.online&&monitoring(c))return new Result(
                new AutonomyForecastMath.Estimate(Double.NaN,AutonomyForecastMath.rate(load,segments(c,readings,now))),
                load,-1,now,-1,UNKNOWN);
        int auto=-1;boolean uncertain=false;
        if(e!=null&&e.online){auto=StationRecharge.standby(c,now);uncertain=StationRecharge.standbyUnknown(c,now);}
        State state=read(c);
        Anchor actual=bestAnchor(c,readings,events,state,now);
        double projected=actual==null?Double.NaN:projectActual(c,actual,events,state,readings,now);
        if(actual!=null&&!Double.isFinite(projected))uncertain=true;
        int percent=Double.isFinite(projected)?(int)Math.round(projected):auto>=0?auto:uncertain?-1:100;
        int source=Double.isFinite(projected)?actual.source:auto>=0?RECHARGE:uncertain?UNKNOWN:ASSUMED;
        if(e!=null&&e.online&&StationRecharge.enabled(c)&&StationRecharge.view(c).charging>0&&percent>=0&&source!=ASSUMED)source=CHARGING;
        AutonomyForecastMath.Estimate estimate=new AutonomyForecastMath.Estimate(percent<0?Double.NaN:Double.isFinite(projected)?projected:percent,
                AutonomyForecastMath.rate(load,segments(c,readings,now)));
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
                if(idle.initial>=0&&idle.source!=ASSUMED)return new AutonomyMath.Suggestion(idle.initial,true,idle.source!=ASSUMED);
            }
        }
        return new AutonomyMath.Suggestion(100,false,false);
    }
    /** Use the same instant and remaining time for both parts of the forecast. */
    private static String homeTime(String prefix,long now,long remaining){
        String duration=remaining==0?"0 хв":MainActivity.shortDuration(remaining);
        String text=(prefix.isEmpty()?"":prefix+" ")+"≈ "+duration;
        if(remaining<0||remaining>Long.MAX_VALUE-now)return text;
        long end=now+remaining;
        String clock=OutageSchedule.localTime(end);
        long today=TimelinePanel.dayStart(now),endDay=TimelinePanel.dayStart(end);
        if(endDay==TimelinePanel.plus(today,1))clock+=" завтра";
        else if(endDay!=today){
            java.text.SimpleDateFormat date=new java.text.SimpleDateFormat("dd.MM",Locale.ROOT);
            date.setTimeZone(TimeZone.getTimeZone("Europe/Kyiv"));clock+=" "+date.format(new Date(end));
        }
        return text+" │ до ≈ "+clock;
    }
    static void updateHome(MainActivity a){
        if(a.autonomyForecastValue==null||a.autonomyForecastDetail==null||!Autonomy.enabled(a))return;
        sync(a);Result result=current(a);
        boolean live=result!=null;
        if(!live)result=standby(a);
        AutonomyForecastMath.Estimate e=result.estimate;
        List<Store.Event> statusEvents=Store.events(a);
        Store.Event statusEvent=last(statusEvents);
        long now=System.currentTimeMillis();
        UnknownChargeNotice.observe(a,monitoring(a),MonitorService.visibleConnected&&statusEvent!=null&&statusEvent.time<=now,e.known());
        RechargeCycleMath.State chargingState=!live&&statusEvent!=null&&statusEvent.online&&statusEvent.time<=now
                &&monitoring(a)&&Power.enabled(a)&&StationRecharge.enabled(a)?StationRecharge.view(a):null;
        boolean charging=chargingState!=null&&chargingState.charging>0&&chargingState.charging<=now;
        boolean chargeConfirmed=charging&&MonitorService.visibleConnected&&chargingState.fresh(now);
        boolean chargeKnown=e.known()&&result.source!=ASSUMED;
        long chargeRemaining=chargeConfirmed&&chargeKnown
                ?ChargeForecastMath.remainingToFull(e.percent,chargeRates(a,chargingState,Autonomy.read(a),statusEvents,now)):-1;
        String rate=Double.isFinite(e.rate)?String.format(new Locale("uk","UA"),"%.1f %%/год",e.rate):"потрібні заміри";
        String remaining=e.known()&&e.remaining>=0?homeTime("",now,e.remaining):"час невідомий";
        String detail,charge;
        if(live){
            charge=e.known()?"≈ "+Math.round(e.percent)+"%":"—%";
            String start=result.startPercent<0?"Старт невідомий":"Старт "+(result.source==RECHARGE||result.source==CARRY?"≈ ":"")+result.startPercent+"%"+(result.source==ASSUMED?" (умовно)":result.source==MANUAL?" (замір)":"");
            detail=(!MonitorService.visibleConnected?"За останнім статусом · ":"")+start+" · "+(e.known()?rate:result.initial<0?"внесіть замір":Double.isFinite(e.rate)?"уточніть заряд":"немає замірів для набору");
        }else if(charging){
            // During charging, the main time answers a different question:
            // how long until full, not how long it could run on its battery.
            charge=chargeKnown?"≈ "+Math.round(e.percent)+"%":"—%";
            remaining=chargeRemaining<0?"До 100%: розрахунок прогнозу…":homeTime("До 100%:",now,chargeRemaining);
            detail=!chargeConfirmed?"Заряджання не підтверджено"
                    :chargingState.lowSince>0?"Світло є · перевіряємо завершення заряджання"
                    :"Світло є · заряджається";
            if(chargeConfirmed)detail+=" · "+(!chargeKnown?"уточніть заряд":chargeRemaining<0?"потрібна статистика заряджань":"за статистикою");
        }else{
            // Explicitly conditional, not a live reading of station charge.
            // The status text stays conditional; colors track the estimated percentage during charging too.
            charge=result.initial<0?"—%":"Від "+(result.source==MANUAL||result.source==CARRY||result.source==CHARGING?"≈ ":"")+result.initial+"%";
            Store.Event last=last(Store.events(a));
            String status=monitoring(a)&&MonitorService.visibleConnected&&last!=null?
                    (last.online?"Світло є · якщо зникне зараз":"Очікуємо прогноз відключення"):"Статус світла невідомий";
            detail=status+" · "+(result.source==CHARGING?"заряджається · за статистикою · "+rate:result.source==CARRY?"за попереднім відключенням · "+rate:result.source==UNKNOWN?"внесіть заряд":result.source==ASSUMED&&StationRecharge.enabled(a)?"100% умовно · "+rate:result.source==RECHARGE?"за підзаряджаннями · "+rate:result.source==MANUAL?"за останнім заміром · "+rate:rate);
        }
        double shownPercent=charging&&!chargeKnown?Double.NaN:live?(e.known()?e.percent:Double.NaN):result.initial>=0?(e.known()?e.percent:result.initial):Double.NaN;
        int color=a.chargeColor(colorLevel(a,shownPercent));
        a.autonomyForecastValue.setTextColor(color);
        a.autonomyForecastValue.setText(charge);
        // Both separators are identical views, not font-dependent glyphs.
        int split=remaining.indexOf(" │ ");
        String duration=split<0?remaining:remaining.substring(0,split);
        String until=split<0?"":remaining.substring(split+3);
        if(a.autonomyForecastRemaining!=null)a.autonomyForecastRemaining.setText(duration);
        if(a.autonomyForecastUntil!=null){
            a.autonomyForecastUntil.setText(until);
            a.autonomyForecastUntil.setVisibility(until.isEmpty()?android.view.View.GONE:android.view.View.VISIBLE);
        }
        if(a.autonomyForecastUntilDivider!=null)a.autonomyForecastUntilDivider.setVisibility(until.isEmpty()?android.view.View.GONE:android.view.View.VISIBLE);
        if(a.autonomyForecastMeter!=null)a.autonomyForecastMeter.setPercent(shownPercent,color);
        a.autonomyForecastDetail.setText(detail+" · "+(result.load.known?result.load.devices.isEmpty()?"без пристроїв":android.text.TextUtils.join(", ",result.load.devices.values()):"пристрої не задано"));
    }
    static synchronized void checkUnknown(Context c){
        boolean enabled=Autonomy.enabled(c)&&monitoring(c);
        Store.Event e=enabled?last(Store.events(c)):null;
        boolean confirmed=enabled&&MonitorService.visibleConnected&&e!=null&&e.time<=System.currentTimeMillis();
        Result result=confirmed?(e.online?standby(c):current(c)):null;
        UnknownChargeNotice.observe(c,enabled,confirmed,result!=null&&result.estimate.known());
    }
    static void monitorStopped(Context c){dismiss(c);checkUnknown(c);}
    private static void dismiss(Context c){NotificationManager nm=c.getSystemService(NotificationManager.class);if(nm!=null)nm.cancel(NOTICE);}
    private static boolean notice(Context c,Result result,long outage,int tier){
        if(!Store.prefs(c).getBoolean("notify",true)||(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED))return false;
        NotificationManager nm=c.getSystemService(NotificationManager.class);if(nm==null||!nm.areNotificationsEnabled())return false;
        boolean sound=Store.prefs(c).getBoolean("sound",true);
        String channel="manual_autonomy_low_v1"+(sound?"":"_silent");
        if(nm.getNotificationChannel(channel)==null){
            NotificationChannel ch=new NotificationChannel(channel,"Низький розрахунковий заряд"+(sound?"":" (без звуку)"),NotificationManager.IMPORTANCE_HIGH);
            ch.setSound(sound?Uri.parse("android.resource://"+c.getPackageName()+"/"+R.raw.modern_schedule):null,new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());nm.createNotificationChannel(ch);
        }
        channel=NightMode.delivery(c,nm,channel);if(channel==null)return false;
        if(!Autonomy.enabled(c)||!monitoring(c)||!MonitorService.visibleConnected)return false;
        Store.Event e=last(Store.events(c));if(e==null||e.online||e.time!=outage)return false;
        PendingIntent tap=PendingIntent.getActivity(c,49805,new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        String body="За замірами залишилося приблизно "+Math.round(result.estimate.percent)+"%."+(result.estimate.remaining>=0?" До 0% — близько "+MainActivity.duration(result.estimate.remaining)+".":"")+" Перевірте станцію.";
        try{nm.notify(NOTICE,new Notification.Builder(c,channel).setSmallIcon(R.drawable.ic_notice).setColor(tier==3?0xffff525b:tier==2?0xffff952e:0xffffcf3c).setContentTitle(ChargeLevels.name(tier)).setContentText(body).setStyle(new Notification.BigTextStyle().bigText(body)).setContentIntent(tap).setAutoCancel(true).build());return true;}catch(RuntimeException ex){return false;}
    }
}

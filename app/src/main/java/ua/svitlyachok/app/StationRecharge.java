package ua.svitlyachok.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.*;

/** Observes existing power readings and grid events; never requests telemetry or controls the station. */
final class StationRecharge {
    static final String ENABLED="station_recharge_enabled_v1", WATTS="station_recharge_watts_v1", SUMMARY="station_recharge_summary_v1";
    private static final String STATE="station_recharge_state_v1", HISTORY_CONFIG="station_recharge_history_v3", HISTORY_AT="station_recharge_history_at_v2", HISTORY_ROWS="station_recharge_history_rows_v2";
    static final String LOSS_MINUTES="station_recharge_loss_minutes_v2";
    private static final AtomicBoolean importing=new AtomicBoolean();
    static boolean enabled(Context c){return Store.prefs(c).getBoolean(ENABLED,true);}
    static int threshold(Context c){return Math.max(RechargeCycleMath.MIN_WATTS,Math.min(RechargeCycleMath.MAX_WATTS,Store.prefs(c).getInt(WATTS,RechargeCycleMath.DEFAULT_WATTS)));}
    static int gapMinutes(Context c){return Math.max(0,Math.min(60,Store.prefs(c).getInt(LOSS_MINUTES,5)));}
    private static long tolerance(Context c){return gapMinutes(c)*60_000L;}
    private static boolean tracking(Context c){return enabled(c)&&Autonomy.enabled(c)&&Power.enabled(c)&&Store.prefs(c).getBoolean("monitor_enabled",false);}
    private static String key(String id){return Sockets.key(id,STATE);}
    private static RechargeCycleMath.State read(Context c,String id){
        RechargeCycleMath.State s=new RechargeCycleMath.State();
        s.threshold=threshold(c);s.gapLimit=tolerance(c);if(id.isEmpty())return s;
        try{
            JSONObject o=new JSONObject(Store.prefs(c).getString(key(id),"{}"));
            s.threshold=o.optInt("threshold",threshold(c));s.kind=o.optInt("kind");s.outagePercent=o.optInt("outagePercent",-1);
            s.full=o.optLong("full");s.lastSample=o.optLong("last");s.lastGap=o.optLong("gap");s.charging=o.optLong("charging");s.lastChargeStart=Math.max(s.charging,o.optLong("lastChargeStart"));
            s.lowSince=o.optLong("low");s.idle=o.optLong("idle");s.outageAt=o.optLong("outageAt");s.outageFull=o.optLong("outageFull");
            s.continuous=o.optBoolean("continuous");s.afterOutage=o.optBoolean("afterOutage");s.outageUncertain=o.optBoolean("outageUncertain");s.outageBasis=o.has("outageBasis")?o.optBoolean("outageBasis"):s.outagePercent>=0;s.unverified=o.optBoolean("unverified");s.lossAt=o.optLong("lossAt");s.dataAt=o.optLong("dataAt");s.missing=o.optLong("missing");
            JSONArray rows=o.optJSONArray("cycles");
            if(rows!=null)for(int i=Math.max(0,rows.length()-RechargeCycleMath.MAX_HISTORY);i<rows.length();i++){
                JSONObject r=rows.optJSONObject(i);if(r==null)continue;
                long from=r.optLong("from"),to=r.optLong("to"),idle=r.optLong("idle");
                if(from>0&&to>from&&r.optInt("watts",RechargeCycleMath.DEFAULT_WATTS)==threshold(c))s.add(new RechargeCycleMath.Cycle(from,to,idle,r.optInt("kind"),r.optInt("watts",RechargeCycleMath.DEFAULT_WATTS),r.optLong("missing")));
            }
            JSONArray excluded=o.optJSONArray("excluded");
            if(excluded!=null)for(int i=0;i<excluded.length();i++){
                JSONObject x=excluded.optJSONObject(i);if(x==null)continue;
                long from=x.optLong("from"),to=x.optLong("to");
                if(from>0&&to>from)s.exclusions.add(new RechargeCycleMath.Exclusion(from,to));
            }
            JSONArray topUps=o.optJSONArray("topUps");
            if(topUps!=null)for(int i=0;i<topUps.length();i++){
                JSONObject x=topUps.optJSONObject(i);if(x==null)continue;
                long from=x.optLong("from"),to=x.optLong("to");
                if(from>0&&to>from)s.topUps.add(new RechargeCycleMath.Exclusion(from,to));
            }
        }catch(JSONException ignored){}
        for(RechargeCycleMath.Cycle r:s.cycles)s.lastChargeStart=Math.max(s.lastChargeStart,r.from);
        s.configure(threshold(c));s.configureGap(tolerance(c));return s;
    }
    private static String summary(RechargeCycleMath.State s){
        return s.charging+":"+s.lowSince+":"+s.full+":"+s.continuous+":"+s.afterOutage+":"+s.cycles.size()+":"+s.outageAt+":"+s.outagePercent+":"+s.lossAt+":"+s.dataAt+":"+s.missing+":"+s.exclusions.size()+":"+s.topUps.size();
    }
    private static void save(Context c,String id,RechargeCycleMath.State s,String previous){
        if(id.isEmpty())return;
        try{
            JSONArray rows=new JSONArray();
            for(RechargeCycleMath.Cycle r:s.cycles)rows.put(new JSONObject().put("from",r.from).put("to",r.to).put("idle",r.idle).put("kind",r.kind).put("watts",r.watts).put("missing",r.missing));
            JSONArray excluded=new JSONArray();for(RechargeCycleMath.Exclusion x:s.exclusions)excluded.put(new JSONObject().put("from",x.from).put("to",x.to));
            JSONArray topUps=new JSONArray();for(RechargeCycleMath.Exclusion x:s.topUps)topUps.put(new JSONObject().put("from",x.from).put("to",x.to));
            JSONObject o=new JSONObject().put("threshold",s.threshold).put("kind",s.kind).put("outagePercent",s.outagePercent)
                .put("full",s.full).put("last",s.lastSample).put("gap",s.lastGap).put("charging",s.charging).put("lastChargeStart",s.lastChargeStart).put("low",s.lowSince)
                .put("idle",s.idle).put("outageAt",s.outageAt).put("outageFull",s.outageFull).put("continuous",s.continuous)
                .put("afterOutage",s.afterOutage).put("outageUncertain",s.outageUncertain).put("outageBasis",s.outageBasis).put("unverified",s.unverified).put("lossAt",s.lossAt).put("dataAt",s.dataAt).put("missing",s.missing).put("cycles",rows).put("excluded",excluded).put("topUps",topUps);
            SharedPreferences.Editor ed=Store.prefs(c).edit().putString(key(id),o.toString());
            if(!summary(s).equals(previous))ed.putLong(SUMMARY,Store.prefs(c).getLong(SUMMARY,0)+1);
            ed.apply();
        }catch(JSONException ignored){}
    }
    static synchronized void setEnabled(Context c,boolean on){
        if(enabled(c)==on)return;
        interrupt(c);Store.prefs(c).edit().putBoolean(ENABLED,on).apply();
    }
    static synchronized void setThreshold(Context c,int watts){
        if(watts<RechargeCycleMath.MIN_WATTS||watts>RechargeCycleMath.MAX_WATTS)throw new IllegalArgumentException();
        if(threshold(c)==watts)return;
        String id=Sockets.primary(c);RechargeCycleMath.State s=read(c,id);String previous=summary(s);
        s.configure(watts);Store.prefs(c).edit().putInt(WATTS,watts).apply();save(c,id,s,previous);
    }
    static synchronized void setGapMinutes(Context c,int minutes){
        if(minutes<0||minutes>60)throw new IllegalArgumentException();
        if(gapMinutes(c)==minutes)return;
        String id=Sockets.primary(c);RechargeCycleMath.State s=read(c,id);String previous=summary(s);
        s.configureGap(minutes*60_000L);Store.prefs(c).edit().putInt(LOSS_MINUTES,minutes).apply();save(c,id,s,previous);
    }
    static synchronized void coverage(Context c,boolean live){
        String id=Sockets.primary(c);if(id.isEmpty()||!tracking(c))return;
        RechargeCycleMath.State s=read(c,id);
        if((live&&s.lossAt==0)||(!live&&s.lossAt!=0))return;
        List<TimelinePanel.Mark> marks=TimelinePanel.marks(c);
        long at=marks.isEmpty()?System.currentTimeMillis():marks.get(marks.size()-1).t;
        String before=summary(s);
        if(live)s.restored(at);else s.lost(at);
        save(c,id,s,before);
    }
    static synchronized void powerBreak(Context c,String id,long at){
        if(id.isEmpty()||!id.equals(Sockets.primary(c))||!tracking(c))return;
        RechargeCycleMath.State s=read(c,id);String before=summary(s);s.breakData(at);
        if(!summary(s).equals(before))save(c,id,s,before);
    }
    static boolean importing(){return importing.get();}
    static long historyAt(Context c){return Store.prefs(c).getLong(Sockets.key(Sockets.primary(c),HISTORY_AT),0);}
    static int historyRows(Context c){return Store.prefs(c).getInt(Sockets.key(Sockets.primary(c),HISTORY_ROWS),0);}
    private static String config(Context c){return "voltage-short-v1:"+threshold(c)+":"+gapMinutes(c);}
    static void requestHistory(Context context,boolean force){
        Context c=context.getApplicationContext();String id=Sockets.primary(c);
        if(id.isEmpty()||!enabled(c)||!Autonomy.enabled(c))return;
        if(!force&&config(c).equals(Store.prefs(c).getString(Sockets.key(id,HISTORY_CONFIG),"")))return;
        if(!importing.compareAndSet(false,true))return;
        Thread worker=new Thread(()->{
            synchronized(StationRecharge.class){
                try{if(id.equals(Sockets.primary(c))&&enabled(c)&&Autonomy.enabled(c))rebuild(c,id);}
                catch(RuntimeException ex){android.util.Log.w("SvitlyachOK","Cannot rebuild recharge history",ex);}
                finally{importing.set(false);}
            }
        },"station-recharge-history");
        worker.start();
    }
    private static void rebuild(Context c,String id){
        long now=System.currentTimeMillis(),from=now-RechargeHistoryMath.WINDOW;
        RechargeCycleMath.State old=read(c,id);
        List<RechargeHistoryMath.Signal> signals=new ArrayList<>();
        List<Store.Event> events=Store.events(c);
        Map<String,VoltageOutagePolicy.Evidence> voltage=VoltageOutages.classify(c,events,ManualOutages.marked(c));
        for(int i=0;i<events.size();i++){
            Store.Event e=events.get(i);
            if(e.time>now)continue;
            if(!e.online&&i+1<events.size()&&events.get(i+1).time<=now&&shortVoltagePair(events,i,voltage)){
                Store.Event on=events.get(++i);
                signals.add(new RechargeHistoryMath.Signal(e.time,RechargeHistoryMath.SHORT_OFF));
                signals.add(new RechargeHistoryMath.Signal(on.time,RechargeHistoryMath.SHORT_ON,Double.NaN,on.time-e.time));
            }else signals.add(new RechargeHistoryMath.Signal(e.time,e.online?RechargeHistoryMath.ON:RechargeHistoryMath.OFF));
        }
        for(TimelinePanel.Mark m:TimelinePanel.marks(c))if(m.t<=now)
            signals.add(new RechargeHistoryMath.Signal(m.t,m.live?RechargeHistoryMath.RESTORED:RechargeHistoryMath.LOST));
        int rows=0;
        for(PowerMath.Sample r:PowerSamples.read(c,id,from,now,now)){
            if(r.t<from||r.t>now)continue;
            if(Double.isFinite(r.watts)&&r.watts>=0&&r.gap>0){
                signals.add(new RechargeHistoryMath.Signal(r.t,RechargeHistoryMath.POWER,r.watts,r.gap));rows++;
            }else signals.add(new RechargeHistoryMath.Signal(r.t,RechargeHistoryMath.BREAK));
        }
        if(rows>0){
            RechargeCycleMath.State replay=RechargeHistoryMath.replay(from,now,threshold(c),tolerance(c),signals,old.cycles,old.exclusions,old.topUps);
            // Keep evidence of an interrupted charge even when no completed
            // cycle remains. Do not resurrect it across threshold changes.
            if(old.threshold==replay.threshold&&old.lastChargeStart<from)replay.lastChargeStart=Math.max(replay.lastChargeStart,old.lastChargeStart);
            save(c,id,replay,summary(old));
        }else save(c,id,old,summary(old));
        // Persist the configuration so later launches do not re-import the same period.
        Store.prefs(c).edit().putString(Sockets.key(id,HISTORY_CONFIG),config(c))
                .putLong(Sockets.key(id,HISTORY_AT),now).putInt(Sockets.key(id,HISTORY_ROWS),rows)
                .putLong(SUMMARY,Store.prefs(c).getLong(SUMMARY,0)+1).apply();
    }
    static synchronized void interrupt(Context c){interrupt(c,Sockets.primary(c));}
    static synchronized void interrupt(Context c,String id){
        if(id.isEmpty()||!Store.prefs(c).contains(key(id)))return;
        RechargeCycleMath.State s=read(c,id);if(s.lastSample==0&&!s.continuous&&s.charging==0)return;String before=summary(s);s.interrupt();save(c,id,s,before);
    }
    private static boolean shortVoltagePair(List<Store.Event> events,int i,Map<String,VoltageOutagePolicy.Evidence> voltage){
        if(i<0||i+1>=events.size())return false;
        Store.Event off=events.get(i),on=events.get(i+1);
        return !off.online&&on.online&&RechargeHistoryMath.shortVoltagePair(off.time,on.time,
                VoltageOutages.evidence(voltage,events,i)!=null);
    }
    private static boolean latestShortVoltage(Context c,List<Store.Event> events){
        int i=events.size()-2;if(i<0)return false;
        Store.Event off=events.get(i),on=events.get(i+1);
        if(off.online||!on.online||!RechargeHistoryMath.shortVoltagePair(off.time,on.time,true))return false;
        return shortVoltagePair(events,i,VoltageOutages.classify(c,events,ManualOutages.marked(c)));
    }
    static synchronized void grid(Context c,String id,boolean online,long at){
        if(!tracking(c)||id.isEmpty()||!id.equals(Sockets.primary(c)))return;
        if(online){
            // While OFF, retain the conservative forecast. Only a completed
            // correlated pair permits replay to restore the preceding cycle.
            if(latestShortVoltage(c,Store.events(c)))requestHistory(c,true);
            return;
        }
        RechargeCycleMath.State s=read(c,id);String before=summary(s);
        s.outage(at);save(c,id,s,before);
    }
    static synchronized void sample(Context c,String id,double watts,long at,long gap){
        if(id.isEmpty()||!id.equals(Sockets.primary(c))||!tracking(c))return;
        List<Store.Event> events=Store.events(c);if(events.isEmpty())return;
        Store.Event grid=events.get(events.size()-1);
        if(!grid.online||at<grid.time)return;
        RechargeCycleMath.State s=read(c,id);String before=summary(s);
        // If the monitor was enabled after a loss or restarted while the grid was off,
        // reconcile that recorded loss before accepting readings after restoration.
        if(events.size()>1){
            Store.Event off=events.get(events.size()-2);
            if(!off.online){
                boolean needsReconcile=off.time>s.outageAt&&(s.lastSample>0||s.full>0)&&(s.lastSample==0||off.time>=s.lastSample);
                if((needsReconcile||s.outageAt==off.time)&&latestShortVoltage(c,events)){
                    if(s.outageAt==off.time){requestHistory(c,true);if(importing())return;}
                    // If already repaired, accept the reading without treating
                    // the brief correlated event as a new outage.
                }else if(needsReconcile)s.outage(off.time);
            }
        }
        s.sample(at,watts,gap);save(c,id,s,before);
    }
    static synchronized boolean setExcluded(Context c,String id,long from,long to,boolean value){
        if(id.isEmpty()||!id.equals(Sockets.primary(c))||from<=0||to<=from)return false;
        RechargeCycleMath.State s=read(c,id);boolean found=false;
        for(RechargeCycleMath.Cycle r:s.cycles)if(r.from<to&&from<r.to){found=true;break;}
        if(!found)return false;
        String before=summary(s);
        if(s.setExcluded(from,to,value))save(c,id,s,before);
        return true;
    }
    static synchronized boolean setTopUp(Context c,String id,long from,long to,boolean value){
        if(id.isEmpty()||!id.equals(Sockets.primary(c))||from<=0||to<=from)return false;
        RechargeCycleMath.State s=read(c,id);boolean found=false;
        for(RechargeCycleMath.Cycle r:s.cycles)if(r.from<to&&from<r.to){found=true;break;}
        if(!found)return false;
        String before=summary(s);
        if(s.setTopUp(from,to,value))save(c,id,s,before);
        return true;
    }
    static synchronized boolean hasOutage(Context c,long at){return enabled(c)&&view(c).outageAt==at;}
    static synchronized RechargeCycleMath.State view(Context c){return read(c,Sockets.primary(c));}
    static synchronized int initial(Context c,long at){return enabled(c)?view(c).initial(at):-1;}
    static synchronized boolean initialUnknown(Context c,long at){RechargeCycleMath.State s=view(c);return enabled(c)&&s.outageAt==at&&s.outageUncertain;}
    static synchronized boolean standbyUnknown(Context c,long at){
        if(!tracking(c)||!MonitorService.visibleConnected)return false;
        RechargeCycleMath.State s=view(c);return s.estimate(at)<0&&(s.charging!=0||s.afterOutage||s.unverified||s.count()>0||s.excludedCount()>0);
    }
    static synchronized int standby(Context c,long at){
        return tracking(c)&&MonitorService.visibleConnected?view(c).estimate(at):-1;
    }
    static synchronized long lastFullBefore(Context c,long at){
        if(!enabled(c))return 0;
        RechargeCycleMath.State s=view(c);
        long f=s.outageAt==at?s.outageFull:s.full;
        return f>0&&f<=at?f:0;
    }
}

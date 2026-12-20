package ua.svitlyachok.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;
import org.json.*;

/** Observes existing power readings and grid events; never requests telemetry or controls the station. */
final class StationRecharge {
    static final String ENABLED="station_recharge_enabled_v1", WATTS="station_recharge_watts_v1", SUMMARY="station_recharge_summary_v1";
    private static final String STATE="station_recharge_state_v1";
    static boolean enabled(Context c){return Store.prefs(c).getBoolean(ENABLED,true);}
    static int threshold(Context c){return Math.max(RechargeCycleMath.MIN_WATTS,Math.min(RechargeCycleMath.MAX_WATTS,Store.prefs(c).getInt(WATTS,RechargeCycleMath.DEFAULT_WATTS)));}
    private static boolean tracking(Context c){return enabled(c)&&Autonomy.enabled(c)&&Power.enabled(c)&&Store.prefs(c).getBoolean("monitor_enabled",false);}
    private static String key(String id){return Sockets.key(id,STATE);}
    private static RechargeCycleMath.State read(Context c,String id){
        RechargeCycleMath.State s=new RechargeCycleMath.State();
        s.threshold=threshold(c);if(id.isEmpty())return s;
        try{
            JSONObject o=new JSONObject(Store.prefs(c).getString(key(id),"{}"));
            s.threshold=o.optInt("threshold",threshold(c));s.kind=o.optInt("kind");s.outagePercent=o.optInt("outagePercent",-1);
            s.full=o.optLong("full");s.lastSample=o.optLong("last");s.lastGap=o.optLong("gap");s.charging=o.optLong("charging");
            s.lowSince=o.optLong("low");s.idle=o.optLong("idle");s.outageAt=o.optLong("outageAt");s.outageFull=o.optLong("outageFull");
            s.continuous=o.optBoolean("continuous");s.afterOutage=o.optBoolean("afterOutage");s.outageUncertain=o.optBoolean("outageUncertain");s.unverified=o.optBoolean("unverified");
            JSONArray rows=o.optJSONArray("cycles");
            if(rows!=null)for(int i=Math.max(0,rows.length()-RechargeCycleMath.MAX_HISTORY);i<rows.length();i++){
                JSONObject r=rows.optJSONObject(i);if(r==null)continue;
                long from=r.optLong("from"),to=r.optLong("to"),idle=r.optLong("idle");
                if(from>0&&to>from)s.cycles.add(new RechargeCycleMath.Cycle(from,to,idle,r.optInt("kind"),r.optInt("watts",RechargeCycleMath.DEFAULT_WATTS)));
            }
        }catch(JSONException ignored){}
        s.configure(threshold(c));return s;
    }
    private static String summary(RechargeCycleMath.State s){
        return s.charging+":"+s.lowSince+":"+s.full+":"+s.continuous+":"+s.afterOutage+":"+s.cycles.size()+":"+s.outageAt+":"+s.outagePercent;
    }
    private static void save(Context c,String id,RechargeCycleMath.State s,String previous){
        if(id.isEmpty())return;
        try{
            JSONArray rows=new JSONArray();
            for(RechargeCycleMath.Cycle r:s.cycles)rows.put(new JSONObject().put("from",r.from).put("to",r.to).put("idle",r.idle).put("kind",r.kind).put("watts",r.watts));
            JSONObject o=new JSONObject().put("threshold",s.threshold).put("kind",s.kind).put("outagePercent",s.outagePercent)
                .put("full",s.full).put("last",s.lastSample).put("gap",s.lastGap).put("charging",s.charging).put("low",s.lowSince)
                .put("idle",s.idle).put("outageAt",s.outageAt).put("outageFull",s.outageFull).put("continuous",s.continuous)
                .put("afterOutage",s.afterOutage).put("outageUncertain",s.outageUncertain).put("unverified",s.unverified).put("cycles",rows);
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
    static synchronized void interrupt(Context c){interrupt(c,Sockets.primary(c));}
    static synchronized void interrupt(Context c,String id){
        if(id.isEmpty()||!Store.prefs(c).contains(key(id)))return;
        RechargeCycleMath.State s=read(c,id);if(s.lastSample==0&&!s.continuous&&s.charging==0)return;String before=summary(s);s.interrupt();save(c,id,s,before);
    }
    static synchronized void grid(Context c,String id,boolean online,long at){
        if(online||!tracking(c)||id.isEmpty()||!id.equals(Sockets.primary(c)))return;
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
            if(!off.online&&off.time>s.outageAt&&(s.lastSample>0||s.full>0)&&(s.lastSample==0||off.time>=s.lastSample)){
                s.outage(off.time);
            }
        }
        s.sample(at,watts,gap);save(c,id,s,before);
    }
    static synchronized RechargeCycleMath.State view(Context c){return read(c,Sockets.primary(c));}
    static synchronized int initial(Context c,long at){return enabled(c)?view(c).initial(at):-1;}
    static synchronized boolean initialUnknown(Context c,long at){RechargeCycleMath.State s=view(c);return enabled(c)&&s.outageAt==at&&s.outageUncertain;}
    static synchronized boolean standbyUnknown(Context c,long at){
        if(!tracking(c)||!MonitorService.visibleConnected)return false;
        RechargeCycleMath.State s=view(c);return s.estimate(at)<0&&(s.charging!=0||s.afterOutage||s.unverified||s.count()>0);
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

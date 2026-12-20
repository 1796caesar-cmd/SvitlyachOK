package ua.svitlyachok.app;

import android.content.Context;
import org.json.*;
import java.util.*;

/** Read-only active power from the same Tuya snapshots/reports as voltage. */
final class Power {
    static final String ENABLED="power_monitor_enabled",SHOW_HOME="power_show_home";
    static boolean enabled(Context c){return Store.prefs(c).getBoolean(ENABLED,true);}
    static boolean showHome(Context c){return enabled(c)&&Store.prefs(c).getBoolean(SHOW_HOME,true);}
    static synchronized void setEnabled(Context c,boolean enabled){Store.prefs(c).edit().putBoolean(ENABLED,enabled).apply();if(!enabled){StationRecharge.interrupt(c);reset(c);}}
    private static final Map<String,PowerMath.Sample> current=new HashMap<>();
    private static final Map<String,Long> blocked=new HashMap<>();
    static long gap(Context c){int seconds=Voltage.interval(c);return seconds==0?300000L:Math.min(PowerMath.MAX_GAP,Math.max(60000L,(2L*seconds+30)*1000L));}
    static synchronized long received(Context c,String id){PowerMath.Sample s=current.get(id);return s==null?0:s.t;}
    static synchronized double value(Context c,String id){PowerMath.Sample s=current.get(id);return !enabled(c)||s==null||System.currentTimeMillis()-s.t>s.gap?Double.NaN:s.watts;}
    static String format(double watts){return Double.isFinite(watts)?String.format(new Locale("uk","UA"),"%.1f Вт",watts):"— Вт";}
    static synchronized void invalidate(Context c,String id,long at,boolean force){
        if(id==null||id.isEmpty())return;
        PowerMath.Sample old=current.remove(id);long t=Math.min(System.currentTimeMillis(),at>0?at:System.currentTimeMillis());
        blocked.put(id,Math.max(t,blocked.getOrDefault(id,0L)));
        if(old!=null||force){PowerSamples.record(c,id,t,Double.NaN,0);StationRecharge.powerBreak(c,id,t);}
    }
    static synchronized void reset(Context c){long now=System.currentTimeMillis();for(Sockets.Device d:Sockets.all(c))invalidate(c,d.id,now,true);current.clear();}
    static synchronized boolean sample(Context c,String id,double watts,long t){
        if(!enabled(c)||!Double.isFinite(watts)||watts<0||watts>100000||!Store.prefs(c).getBoolean("monitor_enabled",false)||Sockets.get(c,id)==null)return false;
        long now=System.currentTimeMillis();if(t<=0||t>now+60000L||now-t>300000L)return false;t=Math.min(t,now);
        if(t<=blocked.getOrDefault(id,0L))return false;
        PowerMath.Sample old=current.get(id);if(old!=null&&t<=old.t)return t==old.t;
        PowerMath.Sample s=new PowerMath.Sample(t,watts,gap(c));current.put(id,s);PowerSamples.record(c,id,t,watts,s.gap);StationRecharge.sample(c,id,watts,t,s.gap);return true;
    }
    static final class Decoder {
        int dp=-1,scale=1;String code="cur_power";double unit=1;
        void configure(JSONObject strategy){
            if(strategy==null)return;JSONArray rows=strategy.optJSONArray("dpStatusRelationDTOS");if(rows==null)return;
            for(int i=0;i<rows.length();i++){
                JSONObject r=rows.optJSONObject(i);if(r==null||!("cur_power".equals(r.optString("statusCode"))||"cur_power".equals(r.optString("dpCode"))))continue;
                dp=r.optInt("dpId",-1);code=r.optString("dpCode","cur_power");if(code.isEmpty())code="cur_power";
                try{Object d=r.opt("valueDesc");JSONObject desc=d instanceof JSONObject?(JSONObject)d:new JSONObject(String.valueOf(d));scale=Math.max(0,Math.min(6,desc.optInt("scale",1)));unit="kw".equalsIgnoreCase(desc.optString("unit"))?1000:1;}catch(Exception ignored){}return;
            }
        }
        boolean match(String key){return "cur_power".equals(key)||code.equals(key)||(dp>=0&&Integer.toString(dp).equals(key));}
        double decode(Object raw){if(!(raw instanceof Number)&&!(raw instanceof String))return Double.NaN;try{return Double.parseDouble(raw.toString())*unit/Math.pow(10,scale);}catch(NumberFormatException e){return Double.NaN;}}
        boolean report(Context c,String id,Object obj,long fallback,boolean mqtt){
            if(!enabled(c))return false;
            if(obj instanceof JSONArray){JSONArray a=(JSONArray)obj;boolean found=false;for(int i=0;i<a.length();i++)found=report(c,id,a.opt(i),fallback,mqtt)||found;return found;}
            if(!(obj instanceof JSONObject))return false;JSONObject o=(JSONObject)obj;
            String name=o.optString("code",o.optString("dpCode",o.optString("statusCode",o.optString("dpId",""))));Object raw=match(name)?o.opt("value"):null;
            if(raw==null){Iterator<String> keys=o.keys();while(keys.hasNext()){String k=keys.next();if(match(k)){raw=o.opt(k);break;}}}
            if(raw==null)return false;
            long now=System.currentTimeMillis(),t=o.optLong("t",o.optLong("time",0));if(t<=0)t=mqtt?fallback:now;if(t>0&&t<100000000000L)t*=1000L;if(t<=0)t=now;
            sample(c,id,decode(raw),t);
            // A recognized but stale/invalid report must not fall back to an untimed duplicate.
            return true;
        }
    }
}

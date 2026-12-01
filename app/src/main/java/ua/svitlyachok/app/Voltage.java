package ua.svitlyachok.app;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.util.*;

/** Voltage telemetry is independent of power/coverage history. Never infer an outage from it. */
final class Voltage {
    static final String ENABLED="voltage_alerts", LOW="voltage_low", HIGH="voltage_high", HISTORY="voltage_history", VALUE="voltage_value", TIME="voltage_time", ZONE="voltage_zone", DEVICE="voltage_device";
    static final int DEFAULT_LOW=207, DEFAULT_HIGH=253, UNKNOWN=-2;
    static int low(Context c){return Store.prefs(c).getInt(LOW,DEFAULT_LOW);}
    static int high(Context c){return Store.prefs(c).getInt(HIGH,DEFAULT_HIGH);}
    static int zone(double v,int low,int high){return v<low?-1:v>high?1:0;}
    static String format(double v){return String.format(new Locale("uk","UA"),"%.1f В",v);}
    static String title(int z){return z<0?"⚠ Знижена напруга":z>0?"⚠ Підвищена напруга":"✓ Напруга в нормі";}
    static void reset(SharedPreferences.Editor ed,boolean history){ed.remove(VALUE).remove(TIME).remove(ZONE).remove(DEVICE);if(history)ed.remove(HISTORY);}
    static synchronized void unavailable(Context c){SharedPreferences p=Store.prefs(c);if(p.contains(VALUE)||p.contains(ZONE))p.edit().remove(VALUE).remove(TIME).remove(ZONE).apply();}
    static double value(Context c){SharedPreferences p=Store.prefs(c);return p.getString("device_id","").equals(p.getString(DEVICE,"?"))?p.getFloat(VALUE,Float.NaN):Double.NaN;}
    static final class Event {final long time;final double volts;final int zone,limit;Event(long t,double v,int z,int l){time=t;volts=v;zone=z;limit=l;}}
    static synchronized ArrayList<Event> events(Context c){ArrayList<Event> list=new ArrayList<>();try{JSONArray arr=new JSONArray(Store.prefs(c).getString(HISTORY,"[]"));for(int i=0;i<arr.length();i++){JSONObject e=arr.getJSONObject(i);list.add(new Event(e.getLong("t"),e.getDouble("v"),e.getInt("z"),e.optInt("limit")));}}catch(JSONException ignored){}return list;}
    static synchronized void sample(Context c,String id,double v,long t,boolean alert){
        if(!Double.isFinite(v)||v<=0||v>500)return;
        SharedPreferences p=Store.prefs(c);if(!p.getBoolean("monitor_enabled",false)||!id.equals(p.getString("device_id","")))return;
        boolean same=id.equals(p.getString(DEVICE,""));long previousTime=same?p.getLong(TIME,0):0;
        if(t<previousTime)return;
        if(t==previousTime&&same&&Float.compare(p.getFloat(VALUE,Float.NaN),(float)v)==0&&(!alert||p.contains(ZONE)))return;
        int low=low(c),high=high(c),z=zone(v,low,high),old=same?p.getInt(ZONE,UNKNOWN):UNKNOWN;
        SharedPreferences.Editor ed=p.edit().putString(DEVICE,id).putFloat(VALUE,(float)v).putLong(TIME,t);
        boolean enabled=p.getBoolean(ENABLED,true);
        boolean changed=alert&&enabled&&old!=z&&(z!=0||old==1||old==-1);
        if(alert)ed.putInt(ZONE,enabled?z:UNKNOWN);
        if(changed){int limit=z<0?low:z>0?high:0;ArrayList<Event> list=events(c);list.add(new Event(t,v,z,limit));list.sort(Comparator.comparingLong(e->e.time));JSONArray arr=new JSONArray();for(Event e:list){try{arr.put(new JSONObject().put("t",e.time).put("v",e.volts).put("z",e.zone).put("limit",e.limit));}catch(JSONException ignored){}}ed.putString(HISTORY,arr.toString());}
        ed.apply();
        if(changed)PushService.notice(c,PushService.VOLTAGE,title(z),format(v)+(z<0?" · нижній поріг "+low+" В":z>0?" · верхній поріг "+high+" В":" · у межах "+low+"–"+high+" В"));
    }
    /** Tuya shares voltage as a scaled integer. Discover the DP rather than assuming DP 20. */
    static final class Decoder {
        int dp=-1,scale=1;String code="cur_voltage";
        void configure(JSONObject strategy){if(strategy==null)return;JSONArray rows=strategy.optJSONArray("dpStatusRelationDTOS");if(rows==null)return;for(int i=0;i<rows.length();i++){JSONObject r=rows.optJSONObject(i);if(r==null||!("cur_voltage".equals(r.optString("statusCode"))||"cur_voltage".equals(r.optString("dpCode"))))continue;dp=r.optInt("dpId",-1);code=r.optString("dpCode","cur_voltage");try{Object d=r.opt("valueDesc");JSONObject desc=d instanceof JSONObject?(JSONObject)d:new JSONObject(String.valueOf(d));scale=Math.max(0,Math.min(6,desc.optInt("scale",1)));}catch(Exception ignored){}return;}}
        boolean match(String name){return "cur_voltage".equals(name)||code.equals(name)||(dp>=0&&Integer.toString(dp).equals(name));}
        double decode(Object raw){if(!(raw instanceof Number)&&!(raw instanceof String))return Double.NaN;try{double n=Double.parseDouble(raw.toString())/Math.pow(10,scale);return Double.isFinite(n)&&n>0&&n<=500?n:Double.NaN;}catch(NumberFormatException e){return Double.NaN;}}
        void report(Context c,String id,Object obj,long fallback,boolean alert){
            if(obj instanceof JSONArray){JSONArray a=(JSONArray)obj;for(int i=0;i<a.length();i++)report(c,id,a.opt(i),fallback,alert);return;}
            if(!(obj instanceof JSONObject))return;JSONObject o=(JSONObject)obj;
            String name=o.optString("code",o.optString("dpCode",o.optString("statusCode",o.optString("dpId",""))));
            Object raw=match(name)?o.opt("value"):null;
            if(raw==null){Iterator<String> keys=o.keys();while(keys.hasNext()){String k=keys.next();if(match(k)){raw=o.opt(k);break;}}}
            if(raw==null)return;long now=System.currentTimeMillis(), explicit=o.optLong("t",o.optLong("time",0)),t=explicit>0?explicit:fallback;if(t>0&&t<100000000000L)t*=1000L;if(t<=0||t>now+60000)t=now;
            // REST snapshots may contain cached values with no measurement time. Only use these
            // to initialise the display; never let them overwrite a newer MQTT reading or trigger alarms.
            if(!alert&&explicit<=0){if(Double.isFinite(value(c)))return;t=0;}
            sample(c,id,decode(raw),t,(alert||explicit>0)&&t>0&&now-t<=300000L);
        }
    }
}

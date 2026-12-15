package ua.svitlyachok.app;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.util.*;

/** Voltage telemetry is independent of power/coverage history. Never infer an outage from it. */
final class Voltage {
    static final String ENABLED="voltage_alerts", LOW="voltage_low", HIGH="voltage_high", HISTORY="voltage_history", VALUE="voltage_value", TIME="voltage_time", ZONE="voltage_zone", DEVICE="voltage_device";
    static final String RECEIVED="voltage_received", LAST_TIMED="voltage_last_timed", INTERVAL="voltage_interval_seconds";
    static final int[] INTERVALS={10,30,60,120,300,600,0};
    static final int DEFAULT_INTERVAL=30;
    static int interval(Context c){int n=Store.prefs(c).getInt(INTERVAL,DEFAULT_INTERVAL);for(int v:INTERVALS)if(v==n)return n;return DEFAULT_INTERVAL;}
    static String intervalLabel(int n){switch(n){case 0:return "Вручну та через MQTT";case 10:return "10 секунд";case 30:return "30 секунд";case 60:return "1 хвилина";case 120:return "2 хвилини";case 300:return "5 хвилин";case 600:return "10 хвилин";default:return "30 секунд";}}
    static final int DEFAULT_LOW=207, DEFAULT_HIGH=253, UNKNOWN=-2;
    static synchronized void migrate(Context c){SharedPreferences p=Store.prefs(c);if(p.getBoolean("voltage_multi_migrated",false))return;String id=Sockets.primary(c);if(id.isEmpty())return;SharedPreferences.Editor ed=p.edit();Map<String,?> all=p.getAll();for(String base:new String[]{ENABLED,LOW,HIGH,HISTORY,VALUE,TIME,ZONE,DEVICE,RECEIVED,LAST_TIMED}){Object v=all.get(base);String k=Sockets.key(id,base);if(p.contains(k))continue;if(v instanceof String)ed.putString(k,(String)v);else if(v instanceof Integer)ed.putInt(k,(Integer)v);else if(v instanceof Long)ed.putLong(k,(Long)v);else if(v instanceof Float)ed.putFloat(k,(Float)v);else if(v instanceof Boolean)ed.putBoolean(k,(Boolean)v);}ed.putBoolean("voltage_multi_migrated",true).apply();}
    static String key(Context c,String id,String base){migrate(c);return Sockets.key(id,base);}
    static int low(Context c){return low(c,Sockets.primary(c));}
    static int high(Context c){return high(c,Sockets.primary(c));}
    static int low(Context c,String id){return Store.prefs(c).getInt(key(c,id,LOW),DEFAULT_LOW);}
    static int high(Context c,String id){return Store.prefs(c).getInt(key(c,id,HIGH),DEFAULT_HIGH);}
    static boolean enabled(Context c,String id){return Store.prefs(c).getBoolean(key(c,id,ENABLED),true);}
    static long received(Context c,String id){return Store.prefs(c).getLong(key(c,id,RECEIVED),0);}
    static int zone(double v,int low,int high){return v<low?-1:v>high?1:0;}
    static String format(double v){return String.format(new Locale("uk","UA"),"%.1f В",v);}
    static String title(int z){return z<0?"⚠ Знижена напруга":z>0?"⚠ Підвищена напруга":"✓ Напруга в нормі";}
    static synchronized void unavailable(Context c){unavailable(c,Sockets.primary(c));}
    static synchronized void unavailable(Context c,String id){Power.invalidate(c,id,System.currentTimeMillis(),false);SharedPreferences p=Store.prefs(c);String k=key(c,id,VALUE);if(p.contains(k)||p.contains(key(c,id,ZONE)))p.edit().remove(k).remove(key(c,id,TIME)).remove(key(c,id,RECEIVED)).remove(key(c,id,LAST_TIMED)).remove(key(c,id,ZONE)).apply();}
    static synchronized void clearCurrent(Context c){Power.reset(c);for(Sockets.Device d:Sockets.all(c)){SharedPreferences.Editor ed=Store.prefs(c).edit();for(String k:new String[]{VALUE,TIME,RECEIVED,LAST_TIMED})ed.remove(key(c,d.id,k));ed.apply();}}
    static double value(Context c){return value(c,Sockets.primary(c));}
    static double value(Context c,String id){SharedPreferences p=Store.prefs(c);return id.equals(p.getString(key(c,id,DEVICE),"?"))?p.getFloat(key(c,id,VALUE),Float.NaN):Double.NaN;}
    static final class Event {final String id;final long time;final double volts;final int zone,limit;Event(String i,long t,double v,int z,int l){id=i;time=t;volts=v;zone=z;limit=l;}}
    static synchronized ArrayList<Event> events(Context c,String id){ArrayList<Event> list=new ArrayList<>();try{JSONArray arr=new JSONArray(Store.prefs(c).getString(key(c,id,HISTORY),"[]"));for(int i=0;i<arr.length();i++){JSONObject e=arr.getJSONObject(i);list.add(new Event(id,e.getLong("t"),e.getDouble("v"),e.getInt("z"),e.optInt("limit")));}}catch(JSONException ignored){}return list;}
    static synchronized ArrayList<Event> events(Context c){ArrayList<Event> list=new ArrayList<>();for(Sockets.Device d:Sockets.all(c))list.addAll(events(c,d.id));list.sort(Comparator.comparingLong(e->e.time));return list;}
    static synchronized boolean sample(Context c,String id,double v,long t,boolean alert,boolean snapshot){
        if(!Double.isFinite(v)||v<=0||v>500)return false;
        SharedPreferences p=Store.prefs(c);if(!p.getBoolean("monitor_enabled",false)||Sockets.get(c,id)==null)return false;
        boolean same=id.equals(p.getString(key(c,id,DEVICE),""));long previousTime=same?p.getLong(key(c,id,LAST_TIMED),p.getLong(key(c,id,TIME),0)):0;
        long received=System.currentTimeMillis();
        if(t>0&&t<previousTime)return false;
        if(t>0&&t==previousTime&&same&&Float.compare(p.getFloat(key(c,id,VALUE),Float.NaN),(float)v)==0&&(!alert||p.contains(key(c,id,ZONE)))){
            p.edit().putLong(key(c,id,RECEIVED),received).apply();
            if(snapshot&&fresh(t,received))VoltageSamples.recordIfMissing(c,id,received,v);
            return true;
        }
        int low=low(c,id),high=high(c,id),z=zone(v,low,high),old=same?p.getInt(key(c,id,ZONE),UNKNOWN):UNKNOWN;
        SharedPreferences.Editor ed=p.edit().putString(key(c,id,DEVICE),id).putFloat(key(c,id,VALUE),(float)v).putLong(key(c,id,TIME),t).putLong(key(c,id,RECEIVED),received);
        if(t>0)ed.putLong(key(c,id,LAST_TIMED),t);else if(!same)ed.remove(key(c,id,LAST_TIMED));
        boolean enabled=enabled(c,id);
        boolean changed=alert&&enabled&&old!=z&&(z!=0||old==1||old==-1);
        if(alert)ed.putInt(key(c,id,ZONE),enabled?z:UNKNOWN);
        if(changed){int limit=z<0?low:z>0?high:0;ArrayList<Event> list=events(c,id);list.add(new Event(id,t,v,z,limit));list.sort(Comparator.comparingLong(e->e.time));JSONArray arr=new JSONArray();for(Event e:list){try{arr.put(new JSONObject().put("t",e.time).put("v",e.volts).put("z",e.zone).put("limit",e.limit));}catch(JSONException ignored){}}ed.putString(key(c,id,HISTORY),arr.toString());}
        ed.apply();
        if(fresh(t,received)){
            VoltageSamples.record(c,id,Math.min(t>0?t:received,received),v);
            if(snapshot&&t>0)VoltageSamples.recordIfMissing(c,id,received,v);
        }
        if(changed)PushService.notice(c,PushService.VOLTAGE,Sockets.name(c,id)+" · "+title(z),format(v)+(z<0?" · нижній поріг "+low+" В":z>0?" · верхній поріг "+high+" В":" · у межах "+low+"–"+high+" В"));
        return true;
    }
    private static boolean fresh(long t,long received){return t<=0||(t<=received+60000L&&received-t<=300000L);}
    /** Tuya shares voltage as a scaled integer. Discover the DP rather than assuming DP 20. */
    static final class Decoder {
        final Power.Decoder power=new Power.Decoder();
        int dp=-1,scale=1;String code="cur_voltage";
        void configure(JSONObject strategy){power.configure(strategy);if(strategy==null)return;JSONArray rows=strategy.optJSONArray("dpStatusRelationDTOS");if(rows==null)return;for(int i=0;i<rows.length();i++){JSONObject r=rows.optJSONObject(i);if(r==null||!("cur_voltage".equals(r.optString("statusCode"))||"cur_voltage".equals(r.optString("dpCode"))))continue;dp=r.optInt("dpId",-1);code=r.optString("dpCode","cur_voltage");try{Object d=r.opt("valueDesc");JSONObject desc=d instanceof JSONObject?(JSONObject)d:new JSONObject(String.valueOf(d));scale=Math.max(0,Math.min(6,desc.optInt("scale",1)));}catch(Exception ignored){}return;}}
        boolean match(String name){return "cur_voltage".equals(name)||code.equals(name)||(dp>=0&&Integer.toString(dp).equals(name));}
        double decode(Object raw){if(!(raw instanceof Number)&&!(raw instanceof String))return Double.NaN;try{double n=Double.parseDouble(raw.toString())/Math.pow(10,scale);return Double.isFinite(n)&&n>0&&n<=500?n:Double.NaN;}catch(NumberFormatException e){return Double.NaN;}}
        boolean reportPair(Context c,String id,Object status,Object dps,long fallback,boolean alert){
            boolean watts=power.report(c,id,status,fallback,alert)||power.report(c,id,dps,fallback,alert);
            boolean volts=report(c,id,status,fallback,alert)||report(c,id,dps,fallback,alert);
            return volts||(watts&&Double.isFinite(Power.value(c,id)));
        }
        boolean report(Context c,String id,Object obj,long fallback,boolean alert){
            if(obj instanceof JSONArray){JSONArray a=(JSONArray)obj;boolean found=false;for(int i=0;i<a.length();i++)found=report(c,id,a.opt(i),fallback,alert)||found;return found;}
            if(!(obj instanceof JSONObject))return false;JSONObject o=(JSONObject)obj;
            String name=o.optString("code",o.optString("dpCode",o.optString("statusCode",o.optString("dpId",""))));
            Object raw=match(name)?o.opt("value"):null;
            if(raw==null){Iterator<String> keys=o.keys();while(keys.hasNext()){String k=keys.next();if(match(k)){raw=o.opt(k);break;}}}
            if(raw==null)return false;
            long now=System.currentTimeMillis(),explicit=o.optLong("t",o.optLong("time",0)),t=explicit>0?explicit:(alert?fallback:0L);
            if(t>0&&t<100000000000L)t*=1000L;
            if(t>now+60000L)t=0L;
            if(alert&&t<=0)t=now;
            return sample(c,id,decode(raw),t,t>0&&now-t<=300000L,!alert);
        }
    }
}

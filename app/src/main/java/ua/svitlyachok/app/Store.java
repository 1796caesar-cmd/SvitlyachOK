package ua.svitlyachok.app;
import android.content.*;
import org.json.*;
import java.util.*;

final class Store {
    static android.content.SharedPreferences prefs(Context c){return c.getSharedPreferences("svitlyachok",0);}
    static final String CONNECTION_HISTORY="connection_notice_history", CONNECTION_START="connection_history_start";
    static final class ConnectionEvent {final long time;final boolean restored;final String title,body;ConnectionEvent(long t,boolean r,String a,String b){time=t;restored=r;title=a;body=b;}}
    static synchronized void beginConnectionHistory(Context c){if(!prefs(c).contains(CONNECTION_START))prefs(c).edit().putLong(CONNECTION_START,System.currentTimeMillis()).apply();}
    static synchronized ArrayList<ConnectionEvent> connections(Context c){ArrayList<ConnectionEvent> list=new ArrayList<>();try{JSONArray arr=new JSONArray(prefs(c).getString(CONNECTION_HISTORY,"[]"));for(int i=0;i<arr.length();i++){JSONObject e=arr.getJSONObject(i);list.add(new ConnectionEvent(e.getLong("t"),e.getBoolean("restored"),e.getString("title"),e.optString("body")));}}catch(JSONException ignored){}return list;}
    static synchronized void connectionNotice(Context c,boolean restored,String title,String body){beginConnectionHistory(c);try{JSONArray arr=new JSONArray(prefs(c).getString(CONNECTION_HISTORY,"[]"));arr.put(new JSONObject().put("t",System.currentTimeMillis()).put("restored",restored).put("title",title).put("body",body==null?"":body));prefs(c).edit().putString(CONNECTION_HISTORY,arr.toString()).apply();}catch(JSONException ignored){}}
    // Notification history is deliberately separate from real power events and statistics.
    static final String SCHEDULE_HISTORY="schedule_notice_history_v1";
    static final class ScheduleEvent {
        final long time;final String title,body;
        ScheduleEvent(long t,String a,String b){time=t;title=a;body=b;}
    }
    static synchronized ArrayList<ScheduleEvent> schedules(Context c){
        ArrayList<ScheduleEvent> result=new ArrayList<>();
        try{
            JSONArray arr=new JSONArray(prefs(c).getString(SCHEDULE_HISTORY,"[]"));
            for(int i=0;i<arr.length();i++){
                JSONObject e=arr.optJSONObject(i);if(e==null)continue;
                long t=e.optLong("t",0);String title=e.optString("title");
                if(t>0&&!title.isEmpty())result.add(new ScheduleEvent(t,title,e.optString("body","")));
            }
        }catch(JSONException ignored){}
        return result;
    }
    static synchronized void scheduleNotice(Context c,String title,String body){
        try{
            JSONArray arr=new JSONArray(prefs(c).getString(SCHEDULE_HISTORY,"[]"));
            arr.put(new JSONObject().put("t",System.currentTimeMillis()).put("title",title).put("body",body==null?"":body));
            prefs(c).edit().putString(SCHEDULE_HISTORY,arr.toString()).apply();
        }catch(JSONException ignored){}
    }
    static final class Event { final long time; final boolean online, snapshot; Event(long t,boolean o,boolean s){time=t;online=o;snapshot=s;} }
    static synchronized ArrayList<Event> events(Context c){
        ArrayList<Event> a=new ArrayList<>();
        try { JSONArray arr=new JSONArray(prefs(c).getString("events","[]")); for(int i=0;i<arr.length();i++){JSONObject e=arr.getJSONObject(i); a.add(new Event(e.getLong("t"),e.getBoolean("on"),e.optBoolean("snapshot")));} } catch(JSONException ignored){}
        return a;
    }
    static synchronized boolean add(Context c,long t,boolean on,boolean snapshot){
        ArrayList<Event> a=events(c); for(Event e:a)if(e.time==t&&e.online==on)return false;
        a.add(new Event(t,on,snapshot)); a.sort(Comparator.comparingLong(e->e.time));
        JSONArray arr=new JSONArray(); Boolean last=null;
        for(Event e:a){if(last!=null&&last==e.online)continue;try{arr.put(new JSONObject().put("t",e.time).put("on",e.online).put("snapshot",e.snapshot));}catch(JSONException ignored){} last=e.online;}
        prefs(c).edit().putString("events",arr.toString()).apply(); return true;
    }
    static long[] stats(ArrayList<Event> a,long start,long end){long total=0,count=0,known=0; for(int i=0;i<a.size();i++){Event e=a.get(i);long finish=i+1<a.size()?a.get(i+1).time:end;long overlap=Math.max(0,Math.min(end,finish)-Math.max(start,e.time));known+=overlap;if(!e.online){total+=overlap;if(e.time>=start&&e.time<end)count++;}} return new long[]{total,count,known};}
}

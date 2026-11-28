package ua.svitlyachok.app;
import android.content.*;
import org.json.*;
import java.util.*;

final class Store {
    static android.content.SharedPreferences prefs(Context c){return c.getSharedPreferences("svitlyachok",0);}
    static String key(boolean demo){return demo?"demo_events":"events";}
    static final class Event { final long time; final boolean online; Event(long t,boolean o){time=t;online=o;} }
    static synchronized ArrayList<Event> events(Context c, boolean demo){
        ArrayList<Event> a=new ArrayList<>();
        try { JSONArray arr=new JSONArray(prefs(c).getString(key(demo),"[]")); for(int i=0;i<arr.length();i++){JSONObject e=arr.getJSONObject(i); a.add(new Event(e.getLong("t"),e.getBoolean("on")));} } catch(JSONException ignored){}
        return a;
    }
    static synchronized boolean add(Context c,boolean demo,long t,boolean on){
        ArrayList<Event> a=events(c,demo); for(Event e:a)if(e.time==t&&e.online==on)return false;
        a.add(new Event(t,on)); a.sort(Comparator.comparingLong(e->e.time));
        JSONArray arr=new JSONArray(); Boolean last=null;
        for(Event e:a){if(last!=null&&last==e.online)continue;try{arr.put(new JSONObject().put("t",e.time).put("on",e.online));}catch(JSONException ignored){} last=e.online;}
        prefs(c).edit().putString(key(demo),arr.toString()).apply(); return true;
    }
    static long[] stats(ArrayList<Event> a,long start,long end){long total=0,count=0,known=0; for(int i=0;i<a.size();i++){Event e=a.get(i);long finish=i+1<a.size()?a.get(i+1).time:end;long overlap=Math.max(0,Math.min(end,finish)-Math.max(start,e.time));known+=overlap;if(!e.online){total+=overlap;if(e.time>=start&&e.time<end)count++;}} return new long[]{total,count,known};}
}

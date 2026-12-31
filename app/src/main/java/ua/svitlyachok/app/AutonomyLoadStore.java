package ua.svitlyachok.app;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.util.*;

/** Persistent current selection and historical snapshots; explicit corrections never alter current switches. */
final class AutonomyLoadStore {
    private static final String PROFILE="manual_autonomy_load_profile_v1", HISTORY="manual_autonomy_load_history_v1";
    static final class Device {
        final String id,name;final boolean on;
        Device(String id,String name,boolean on){this.id=id;this.name=name;this.on=on;}
    }
    static ArrayList<Device> profile(Context c){
        ArrayList<Device> out=new ArrayList<>();
        try{
            JSONArray arr=new JSONArray(Store.prefs(c).getString(PROFILE,"[]"));
            for(int i=0;i<arr.length();i++){JSONObject o=arr.optJSONObject(i);if(o==null)continue;
                String id=o.optString("id"),name=o.optString("name");
                if(!id.isEmpty()&&!name.isEmpty())out.add(new Device(id,name,o.optBoolean("on")));
            }
        }catch(JSONException ignored){}
        return out;
    }
    static AutonomyComparison.Load load(List<Device> devices){
        LinkedHashMap<String,String> on=new LinkedHashMap<>();for(Device d:devices)if(d.on)on.put(d.id,d.name);
        return new AutonomyComparison.Load(!devices.isEmpty(),on);
    }
    static LinkedHashMap<String,List<AutonomyComparison.Change>> history(Context c){
        LinkedHashMap<String,List<AutonomyComparison.Change>> result=new LinkedHashMap<>();
        try{
            JSONArray arr=new JSONArray(Store.prefs(c).getString(HISTORY,"[]"));
            for(int i=0;i<arr.length();i++){
                JSONObject row=arr.optJSONObject(i);if(row==null)continue;
                String run=row.optString("run");long at=row.optLong("at");
                if(run.isEmpty()||at<=0)continue;
                JSONArray devices=row.optJSONArray("devices");LinkedHashMap<String,String> map=new LinkedHashMap<>();
                if(devices!=null)for(int j=0;j<devices.length();j++){JSONObject o=devices.optJSONObject(j);if(o==null)continue;String id=o.optString("id"),name=o.optString("name");if(!id.isEmpty()&&!name.isEmpty())map.put(id,name);}
                result.computeIfAbsent(run,k->new ArrayList<>()).add(new AutonomyComparison.Change(at,new AutonomyComparison.Load(row.optBoolean("known"),map)));
            }
        }catch(JSONException ignored){}
        for(List<AutonomyComparison.Change> rows:result.values())rows.sort(Comparator.comparingLong(ch->ch.at));
        return result;
    }
    private static String encodeProfile(List<Device> devices){
        JSONArray arr=new JSONArray();
        for(Device d:devices)try{arr.put(new JSONObject().put("id",d.id).put("name",d.name).put("on",d.on));}catch(JSONException e){throw new IllegalStateException(e);}
        return arr.toString();
    }
    private static String encodeHistory(Map<String,List<AutonomyComparison.Change>> all){
        JSONArray arr=new JSONArray();
        for(Map.Entry<String,List<AutonomyComparison.Change>> e:all.entrySet())for(AutonomyComparison.Change ch:e.getValue())try{
            JSONArray devices=new JSONArray();
            for(Map.Entry<String,String> d:ch.load.devices.entrySet())devices.put(new JSONObject().put("id",d.getKey()).put("name",d.getValue()));
            arr.put(new JSONObject().put("run",e.getKey()).put("at",ch.at).put("known",ch.load.known).put("devices",devices));
        }catch(JSONException ex){throw new IllegalStateException(ex);}
        return arr.toString();
    }
    /** Update the reusable selection, and append a timestamped snapshot only
     * if an actual load change occurred during an active series. */
    static void saveProfile(Context c,List<Device> devices,String active,long now){saveProfile(c,devices,active,now,false);}
    static void saveProfile(Context c,List<Device> devices,String active,long now,boolean fromStart){
        SharedPreferences.Editor editor=Store.prefs(c).edit().putString(PROFILE,encodeProfile(devices));
        if(active!=null&&!active.isEmpty()){
            Map<String,List<AutonomyComparison.Change>> all=history(c);
            List<AutonomyComparison.Change> events=all.computeIfAbsent(active,k->new ArrayList<>());
            AutonomyComparison.Load next=load(devices);
            AutonomySession run=fromStart?Autonomy.runs(c).get(active):null;
            if(run!=null&&run.active()){
                events.clear();events.add(new AutonomyComparison.Change(run.from,next));
                editor.putString(HISTORY,encodeHistory(all));
            }else if(events.isEmpty()||!events.get(events.size()-1).load.same(next)){
                long at=events.isEmpty()?now:Math.max(now,events.get(events.size()-1).at);
                // Multiple changes at exactly the same instant belong to a single state.
                if(!events.isEmpty()&&events.get(events.size()-1).at==at)events.remove(events.size()-1);
                events.add(new AutonomyComparison.Change(at,next));
                editor.putString(HISTORY,encodeHistory(all));
            }
        }
        editor.apply();
    }
    /** Save the starting configuration atomically with the new monitoring session. */
    static void start(Context c,SharedPreferences.Editor editor,String id,long time){
        Map<String,List<AutonomyComparison.Change>> all=history(c);
        ArrayList<AutonomyComparison.Change> changes=new ArrayList<>();changes.add(new AutonomyComparison.Change(time,load(profile(c))));
        all.put(id,changes);editor.putString(HISTORY,encodeHistory(all));
    }
    /** Remove only the deleted session's snapshots, atomically with its readings. */
    static void removeSeries(Context c,SharedPreferences.Editor editor,String id){
        Map<String,List<AutonomyComparison.Change>> all=history(c);
        if(all.remove(id)!=null)editor.putString(HISTORY,encodeHistory(all));
    }
    private static boolean historical(Context c,String id){
        if(id==null||id.isEmpty())return false;
        AutonomySession run=Autonomy.runs(c).get(id);
        return run==null||!run.active();
    }
    /** User attribution of old measurements which have no known load. */
    static boolean assignLegacy(Context c,String id,long time,AutonomyComparison.Load selected){
        if(!historical(c,id))return false;
        Map<String,List<AutonomyComparison.Change>> all=history(c);
        List<AutonomyComparison.Change> updated=AutonomyLoadEdit.assign(all.get(id),time,selected);
        if(updated==null)return false;
        all.put(id,updated);Store.prefs(c).edit().putString(HISTORY,encodeHistory(all)).apply();return true;
    }
    /** Explicit correction of an old snapshot. Preserve all other times and
     * device sets. Do not write to PROFILE or change manual SOC samples. */
    static boolean editHistorical(Context c,String id,long at,AutonomyComparison.Load expected,AutonomyComparison.Load selected){
        if(!historical(c,id))return false;
        Map<String,List<AutonomyComparison.Change>> all=history(c);
        List<AutonomyComparison.Change> updated=AutonomyLoadEdit.edit(all.get(id),at,expected,selected);
        if(updated==null)return false;
        all.put(id,updated);Store.prefs(c).edit().putString(HISTORY,encodeHistory(all)).apply();return true;
    }
}


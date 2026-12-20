package ua.svitlyachok.app;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.util.*;

/** One primary socket for power events; additional sockets only for voltage. */
final class Sockets {
    static final String LIST="voltage_sockets";
    static final class Device {
        final String id,owner,name;
        Device(String i,String o,String n){id=i;owner=o;name=n==null||n.trim().isEmpty()?i:n;}
    }
    static String primary(Context c){return Store.prefs(c).getString("device_id","");}
    static ArrayList<Device> all(Context c){
        SharedPreferences p=Store.prefs(c);ArrayList<Device> out=new ArrayList<>();String main=primary(c);
        if(!main.isEmpty())out.add(new Device(main,p.getString("tuya_owner",""),p.getString("name","Розетка")));
        try{JSONArray arr=new JSONArray(p.getString(LIST,"[]"));for(int i=0;i<arr.length();i++){JSONObject d=arr.getJSONObject(i);String id=d.getString("id");if(!id.isEmpty()&&!id.equals(main))out.add(new Device(id,d.getString("owner"),d.getString("name")));}}catch(JSONException ignored){}
        return out;
    }
    static Device get(Context c,String id){for(Device d:all(c))if(d.id.equals(id))return d;return null;}
    static String name(Context c,String id){Device d=get(c,id);return d==null?Store.prefs(c).getString(key(id,"name"),id):d.name;}
    static String key(String id,String base){return "socket:"+id+":"+base;}
    static void save(Context c,List<Device> all){
        if(all.isEmpty())return;Device main=all.get(0);String prior=primary(c);if(!prior.equals(main.id))StationRecharge.interrupt(c,prior);SharedPreferences.Editor ed=Store.prefs(c).edit();JSONArray arr=new JSONArray();
        for(int i=0;i<all.size();i++){Device d=all.get(i);ed.putString(key(d.id,"name"),d.name);if(i>0)try{arr.put(new JSONObject().put("id",d.id).put("owner",d.owner).put("name",d.name));}catch(JSONException ignored){}}
        ed.putString("device_id",main.id).putString("tuya_owner",main.owner).putString("name",main.name).putString(LIST,arr.toString()).apply();
    }
    static void add(Context c,Device d){ArrayList<Device> a=all(c);if(get(c,d.id)!=null)return;a.add(d);save(c,a);}
    static void rename(Context c,String id,String name){ArrayList<Device> a=all(c);for(int i=0;i<a.size();i++){Device d=a.get(i);if(d.id.equals(id)){a.set(i,new Device(id,d.owner,name));save(c,a);return;}}}
    static void remove(Context c,String id){if(primary(c).equals(id))return;ArrayList<Device> a=all(c);a.removeIf(d->d.id.equals(id));save(c,a);Voltage.unavailable(c,id);}
    static void promote(Context c,String id){Voltage.migrate(c);ArrayList<Device> a=all(c);Device d=get(c,id);if(d==null||primary(c).equals(id))return;a.removeIf(x->x.id.equals(id));a.add(0,d);save(c,a);}
    static int color(int i){int[] colors={0xffffd324,0xff59bfff,0xffa6e178,0xffe3a1ff,0xffffa36f,0xff56ded2};return colors[i%colors.length];}
}

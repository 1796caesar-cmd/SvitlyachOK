package ua.svitlyachok.app;

import android.content.Context;
import java.util.*;

/** Read-only association with saved primary-socket voltage alerts.
 * User corrections override automatic suggestions, and raw events stay intact. */
final class VoltageOutages {
    static final String IGNORED="voltage_outage_dismissed_pairs_v1";
    static final int COLOR=0xffffa36f;
    static Set<String> ignored(Context c){return new HashSet<>(Store.prefs(c).getStringSet(IGNORED,Collections.emptySet()));}
    static synchronized void dismiss(Context c,long from,long to,boolean dismissed){
        Set<String> keys=ignored(c);String key=ManualOutages.key(from,to);
        if(dismissed)keys.add(key);else keys.remove(key);
        Store.prefs(c).edit().putStringSet(IGNORED,keys).apply();
    }
    static Map<String,VoltageOutagePolicy.Evidence> classify(Context c,List<Store.Event> events,Set<String> manual){
        String primary=Sockets.primary(c);Map<String,VoltageOutagePolicy.Evidence> result=new HashMap<>();
        if(primary.isEmpty()||events.size()<3)return result;
        Set<String> dismissed=ignored(c);
        List<VoltageOutagePolicy.Evidence> points=new ArrayList<>();
        // Use stored limits at the time of the actual measurement, not today's settings.
        for(Voltage.Event event:Voltage.events(c,primary))if(event.time>0)
            points.add(new VoltageOutagePolicy.Evidence(event.time,event.volts,event.zone,event.limit));
        points.sort(Comparator.comparingLong(e->e.time));
        for(int i=1;i+1<events.size();i++){
            Store.Event before=events.get(i-1),off=events.get(i),on=events.get(i+1);
            if(!before.online||off.online||!on.online)continue;
            String key=ManualOutages.key(off.time,on.time);
            if(manual.contains(key)||dismissed.contains(key))continue;
            // A reconciled REST snapshot only says when a state was observed.
            // Do not automatically exclude events with unconfirmed boundaries.
            VoltageOutagePolicy.Evidence evidence=VoltageOutagePolicy.match(off.time,on.time,!off.snapshot&&!on.snapshot,points);
            if(evidence!=null)result.put(key,evidence);
        }
        return result;
    }
    static VoltageOutagePolicy.Evidence evidence(Map<String,VoltageOutagePolicy.Evidence> automatic,List<Store.Event> events,int i){
        if(i<0||i+1>=events.size()||events.get(i).online||!events.get(i+1).online)return null;
        return automatic.get(ManualOutages.key(events.get(i).time,events.get(i+1).time));
    }
    static String detail(VoltageOutagePolicy.Evidence e){return Voltage.format(e.volts)+" · "+(e.zone<0?"нижній":"верхній")+" поріг "+e.limit+" В · "+TimelinePanel.fmt(e.time,"HH:mm:ss");}
}

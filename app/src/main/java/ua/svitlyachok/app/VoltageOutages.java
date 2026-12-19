package ua.svitlyachok.app;

import android.content.Context;
import java.util.*;

/** Association with saved alerts on all selected sockets. User corrections
 * override automatic suggestions, and raw events stay intact. */
final class VoltageOutages {
    static final String IGNORED="voltage_outage_dismissed_pairs_v1", USER="voltage_outage_manual_pairs_v1";
    static final int COLOR=0xffffa36f;
    static Set<String> ignored(Context c){return new HashSet<>(Store.prefs(c).getStringSet(IGNORED,Collections.emptySet()));}
    static Set<String> userMarked(Context c){return new HashSet<>(Store.prefs(c).getStringSet(USER,Collections.emptySet()));}
    static void dismiss(Context c,long from,long to,boolean dismissed){
        synchronized(ManualOutages.class){
            Set<String> keys=ignored(c),user=userMarked(c);String key=ManualOutages.key(from,to);
            if(dismissed){keys.add(key);user.remove(key);}else keys.remove(key);
            Store.prefs(c).edit().putStringSet(IGNORED,keys).putStringSet(USER,user).apply();
        }
    }
    /** The user's attribution can be applied to any completed pair, including
     * an old snapshot-based or long outage with no recorded voltage evidence. */
    static boolean setManual(Context c,long from,long to){
        synchronized(ManualOutages.class){
            if(!ManualOutages.validPair(Store.events(c),from,to))return false;
            String key=ManualOutages.key(from,to);
            Set<String> user=userMarked(c),manual=ManualOutages.marked(c),dismissed=ignored(c);
            user.add(key);manual.remove(key);dismissed.remove(key);
            Store.prefs(c).edit().putStringSet(USER,user).putStringSet(ManualOutages.KEY,manual).putStringSet(IGNORED,dismissed).apply();
            return true;
        }
    }
    static Map<String,VoltageOutagePolicy.Evidence> classify(Context c,List<Store.Event> events,Set<String> manual){
        if(events.size()<2)return new HashMap<>();
        Set<String> dismissed=ignored(c),user=userMarked(c);Map<String,String> names=new HashMap<>();
        Map<String,List<VoltageOutagePolicy.Evidence>> byDevice=new LinkedHashMap<>();
        // Use each saved device's own threshold history, including secondary sockets.
        // Never request fresh telemetry or infer an electrical cause with certainty.
        for(Voltage.Event event:Voltage.events(c))if(event.time>0){
            byDevice.computeIfAbsent(event.id,k->new ArrayList<>()).add(new VoltageOutagePolicy.Evidence(event.time,event.volts,event.zone,event.limit,names.computeIfAbsent(event.id,id->Sockets.name(c,id))));
        }
        for(List<VoltageOutagePolicy.Evidence> points:byDevice.values())points.sort(Comparator.comparingLong(e->e.time));
        List<VoltageOutagePolicy.Candidate> candidates=new ArrayList<>();
        for(int i=0;i+1<events.size();i++){
            Store.Event off=events.get(i),on=events.get(i+1);
            if(off.online||!on.online||(i>0&&!events.get(i-1).online))continue;
            if(i==0&&!off.snapshot)continue;
            String key=ManualOutages.key(off.time,on.time);
            // Also allow short observed OFF/ON pairs from snapshots. Their original
            // observation timestamps remain unchanged and are shown as approximate.
            for(List<VoltageOutagePolicy.Evidence> points:byDevice.values())
                for(VoltageOutagePolicy.Evidence evidence:VoltageOutagePolicy.candidates(off.time,on.time,points))
                    candidates.add(new VoltageOutagePolicy.Candidate(key,off.time,on.time,evidence));
        }
        Map<String,VoltageOutagePolicy.Evidence> result=VoltageOutagePolicy.assign(candidates);
        for(String key:manual)result.remove(key);
        for(String key:dismissed)result.remove(key);
        // Explicit voltage marks are independent of the automatic evidence and time limits.
        for(int i=0;i+1<events.size();i++){
            Store.Event off=events.get(i),on=events.get(i+1);
            if(off.online||!on.online||on.time<=off.time)continue;
            String key=ManualOutages.key(off.time,on.time);
            if(user.contains(key)&&!manual.contains(key)&&!dismissed.contains(key))result.put(key,VoltageOutagePolicy.Evidence.manual());
        }
        return result;
    }
    static VoltageOutagePolicy.Evidence evidence(Map<String,VoltageOutagePolicy.Evidence> automatic,List<Store.Event> events,int i){
        if(i<0||i+1>=events.size()||events.get(i).online||!events.get(i+1).online)return null;
        return automatic.get(ManualOutages.key(events.get(i).time,events.get(i+1).time));
    }
    static String description(VoltageOutagePolicy.Evidence e){
        if(e.userAssigned)return "Через напругу · позначено вручну";
        return "Ймовірно через напругу · "+(e.source.isEmpty()?"":e.source+" · ")+Voltage.format(e.volts)+" · "+(e.zone<0?"нижній":"верхній")+" поріг "+e.limit+" В · "+TimelinePanel.fmt(e.time,"HH:mm:ss");
    }
}

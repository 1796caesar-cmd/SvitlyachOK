package ua.svitlyachok.app;

import android.content.Context;
import java.util.*;

/** User corrections, separate from measured events; keyed by the complete OFF/ON pair. */
final class ManualOutages {
    static final String KEY="manual_outage_pairs";
    static final int COLOR=0xffb794f6;
    static final class Interval {
        final long from,to; final boolean manual,complete;
        Interval(long f,long t,boolean m,boolean c){from=f;to=t;manual=m;complete=c;}
    }
    static String key(long f,long t){return f+":"+t;}
    static Set<String> marked(Context c){return new HashSet<>(Store.prefs(c).getStringSet(KEY,Collections.emptySet()));}
    static boolean isMarked(Set<String> marks,List<Store.Event> events,int i){return i>=0&&i+1<events.size()&&!events.get(i).online&&events.get(i+1).online&&marks.contains(key(events.get(i).time,events.get(i+1).time));}
    static synchronized void set(Context c,long from,long to,boolean value){
        Set<String> marks=marked(c);String key=key(from,to);
        if(value){ArrayList<Store.Event> events=Store.events(c);boolean valid=false;for(int i=0;i+1<events.size();i++)if(!events.get(i).online&&events.get(i+1).online&&events.get(i).time==from&&events.get(i+1).time==to){valid=true;break;}if(!valid)return;marks.add(key);}else marks.remove(key);
        Store.prefs(c).edit().putStringSet(KEY,marks).apply();
    }
    static ArrayList<Interval> intervals(List<Store.Event> events,Set<String> marks,long now){ArrayList<Interval> out=new ArrayList<>();for(int i=0;i<events.size();i++){Store.Event e=events.get(i);if(e.online)continue;boolean complete=i+1<events.size()&&events.get(i+1).online;long to=complete?events.get(i+1).time:now;if(to>e.time)out.add(new Interval(e.time,to,complete&&isMarked(marks,events,i),complete));}return out;}
    static ArrayList<TimelinePanel.Segment> overlay(List<TimelinePanel.Segment> raw,List<Interval> intervals){
        ArrayList<TimelinePanel.Segment> out=new ArrayList<>();int index=0;
        for(TimelinePanel.Segment s:raw){long cursor=s.from;while(index<intervals.size()&&intervals.get(index).to<=cursor)index++;
            for(int j=index;j<intervals.size();j++){Interval v=intervals.get(j);if(v.from>=s.to)break;if(!v.manual||v.to<=cursor)continue;long f=Math.max(cursor,v.from),t=Math.min(s.to,v.to);if(f>cursor)append(out,cursor,f,s.color);append(out,f,t,COLOR);cursor=t;if(cursor>=s.to)break;}
            append(out,cursor,s.to,s.color);
        }return out;
    }
    private static void append(ArrayList<TimelinePanel.Segment> list,long from,long to,int color){if(to<=from)return;TimelinePanel.Segment last=list.isEmpty()?null:list.get(list.size()-1);if(last!=null&&last.color==color&&last.to==from)last.to=to;else list.add(new TimelinePanel.Segment(from,to,color));}
    static int count(List<Store.Event> events,Set<String> marks,long start,long end){int count=0;for(int i=0;i<events.size();i++){Store.Event e=events.get(i);if(!e.online&&e.time>=start&&e.time<end&&!isMarked(marks,events,i))count++;}return count;}
}

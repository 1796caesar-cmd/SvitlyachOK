package ua.svitlyachok.app;

import java.util.*;

/** Manual comparison of whole measured series; never feeds forecast training. */
final class AutonomySeriesComparison {
    static final class Series {
        final String id;
        final List<AutonomyComparison.Sample> samples;
        final AutonomyComparison.Load load;
        final boolean loadChanged;
        Series(String id,List<AutonomyComparison.Sample> points,List<AutonomyComparison.Change> history){
            this.id=id;
            ArrayList<AutonomyComparison.Sample> ordered=new ArrayList<>(points);
            ordered.sort(Comparator.comparingLong(s->s.time));
            samples=Collections.unmodifiableList(ordered);
            long first=ordered.isEmpty()?0:ordered.get(0).time,last=ordered.isEmpty()?0:ordered.get(ordered.size()-1).time;
            ArrayList<AutonomyComparison.Change> changes=new ArrayList<>(history);
            changes.sort(Comparator.comparingLong(c->c.at));
            AutonomyComparison.Load initial=null;boolean different=false;
            for(AutonomyComparison.Change c:changes){
                if(c.at<=first)initial=c.load;
                else if(c.at<=last&&(initial==null||!initial.same(c.load)))different=true;
            }
            load=initial==null?new AutonomyComparison.Load(false,Collections.emptyMap()):initial;
            loadChanged=different;
        }
        AutonomyComparison.Sample first(){return samples.get(0);}
        AutonomyComparison.Sample last(){return samples.get(samples.size()-1);}
        boolean valid(){return samples.size()>=2&&last().time>first().time;}
        long duration(){return valid()?last().time-first().time:0;}
        double rate(){
            long[] times=new long[samples.size()];int[] values=new int[samples.size()];
            for(int i=0;i<samples.size();i++){times[i]=samples.get(i).time;values[i]=samples.get(i).percent;}
            return AutonomyMath.trend(times,values,samples.size());
        }
        boolean matches(Series other){return other!=null&&!loadChanged&&!other.loadChanged&&load.matches(other.load);}
    }
    static List<Series> selected(List<Series> all,Set<String> ids){
        ArrayList<Series> result=new ArrayList<>();
        for(Series s:all)if(s.valid()&&ids.contains(s.id))result.add(s);
        return result;
    }
    static Set<String> matchingIds(List<Series> all,Series reference){
        LinkedHashSet<String> result=new LinkedHashSet<>();
        if(reference!=null)for(Series s:all)if(s.valid()&&s.matches(reference))result.add(s.id);
        return result;
    }
    static long span(List<Series> series){long result=0;for(Series s:series)result=Math.max(result,s.duration());return result;}
}

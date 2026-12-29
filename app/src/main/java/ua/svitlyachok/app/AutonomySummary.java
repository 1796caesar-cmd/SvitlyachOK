package ua.svitlyachok.app;

import java.util.*;

/** Read-only rollup of already measured segments, using the same weighted rate as the forecast. */
final class AutonomySummary {
    static final class Row {
        AutonomyComparison.Load load;
        double spent,elapsed;
        long latest;
        final Set<String> sessions=new HashSet<>();
        Row(AutonomyComparison.Load load){this.load=load;}
        double rate(){return elapsed>0?spent*AutonomyMath.HOUR/elapsed:Double.NaN;}
    }

    static List<Row> summarize(Map<String,List<AutonomyComparison.Sample>> readings,
                               Map<String,List<AutonomyComparison.Change>> history,
                               AutonomyComparison.Load current){
        Map<Set<String>,Row> grouped=new HashMap<>();
        for(Map.Entry<String,List<AutonomyComparison.Sample>> entry:readings.entrySet()){
            List<AutonomyComparison.Segment> segments=AutonomyComparison.segments(entry.getKey(),entry.getValue(),history.getOrDefault(entry.getKey(),Collections.emptyList()));
            for(AutonomyComparison.Segment segment:segments){
                // Forecast uses observed discharge with an identified, unchanged device set only.
                if(!segment.load.known||segment.spent()<=0||segment.duration()<=0)continue;
                Set<String> key=new HashSet<>(segment.load.devices.keySet());
                Row row=grouped.computeIfAbsent(key,k->new Row(segment.load));
                row.spent+=segment.spent();row.elapsed+=segment.duration();row.sessions.add(segment.session);
                if(segment.last().time>=row.latest){row.latest=segment.last().time;row.load=segment.load;}
            }
        }
        ArrayList<Row> result=new ArrayList<>(grouped.values());
        result.sort(Comparator.<Row,Boolean>comparing(row->!row.load.matches(current))
                .thenComparing(Comparator.comparingLong((Row row)->row.latest).reversed())
                .thenComparing(row->new TreeSet<>(row.load.devices.keySet()).toString()));
        return result;
    }

    /** Same accepted-cycle filter as State.average; don't mix recharge after a blackout. */
    static double averageTopUp(RechargeCycleMath.State state){
        double total=0;int count=0;
        for(RechargeCycleMath.Cycle raw:state.cycles){
            RechargeCycleMath.Cycle cycle=state.effective(raw);
            if(cycle.kind!=RechargeCycleMath.TOP_UP||cycle.watts!=state.threshold||cycle.idle<=0||
                    cycle.missing>state.gapLimit||state.excluded(raw)||cycle.to<=cycle.from)continue;
            total+=cycle.to-cycle.from;count++;
        }
        return count==0?Double.NaN:total/count;
    }
}

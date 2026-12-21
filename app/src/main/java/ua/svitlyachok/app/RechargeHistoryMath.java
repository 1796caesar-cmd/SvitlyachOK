package ua.svitlyachok.app;
import java.util.*;

/** Chronological replay of the existing three-day telemetry; no synthetic power readings. */
final class RechargeHistoryMath {
    static final int OFF=0,ON=1,SHORT_OFF=2,SHORT_ON=3,LOST=4,RESTORED=5,BREAK=6,POWER=7;
    static boolean shortVoltagePair(long off,long on,boolean correlated){
        return correlated&&off>0&&on>off&&on-off<RechargeCycleMath.SHORT_VOLTAGE_LIMIT;
    }
    static final long WINDOW=72*RechargeCycleMath.HOUR;
    static final class Signal {
        final long at,gap;final int type;final double watts;
        Signal(long at,int type){this(at,type,Double.NaN,0);}
        Signal(long at,int type,double watts,long gap){this.at=at;this.type=type;this.watts=watts;this.gap=gap;}
    }
    static RechargeCycleMath.State replay(long from,long now,int threshold,long tolerance,List<Signal> input,List<RechargeCycleMath.Cycle> prior){
        return replay(from,now,threshold,tolerance,input,prior,Collections.emptyList());
    }
    static RechargeCycleMath.State replay(long from,long now,int threshold,long tolerance,List<Signal> input,List<RechargeCycleMath.Cycle> prior,List<RechargeCycleMath.Exclusion> exclusions){
        return replay(from,now,threshold,tolerance,input,prior,exclusions,Collections.emptyList());
    }
    static RechargeCycleMath.State replay(long from,long now,int threshold,long tolerance,List<Signal> input,List<RechargeCycleMath.Cycle> prior,List<RechargeCycleMath.Exclusion> exclusions,List<RechargeCycleMath.Exclusion> topUps){
        RechargeCycleMath.State s=new RechargeCycleMath.State();s.threshold=threshold;s.configureGap(tolerance);s.exclusions.addAll(exclusions);s.topUps.addAll(topUps);
        // Only the active threshold is represented in history; retain its older completed intervals.
        for(RechargeCycleMath.Cycle c:prior)if(c.from<from&&c.watts==threshold)s.add(c);
        for(RechargeCycleMath.Cycle c:s.cycles)if(c.watts==threshold&&c.to<from&&c.to>s.full){s.full=c.to;s.unverified=true;}
        List<Signal> signals=new ArrayList<>(input);
        signals.sort(Comparator.comparingLong((Signal r)->r.at).thenComparingInt(r->r.type));
        Boolean online=null;long previousOff=0,loss=0;boolean previousShort=false;
        for(Signal r:signals){
            if(r.at>=from)break;
            if(r.type==OFF||r.type==SHORT_OFF){online=false;previousOff=r.at;previousShort=r.type==SHORT_OFF;}
            else if(r.type==ON||r.type==SHORT_ON)online=true;
            else if(r.type==LOST)loss=r.at;
            else if(r.type==RESTORED)loss=0;
        }
        if(Boolean.FALSE.equals(online)&&!previousShort){s.outage(previousOff);}
        if(loss>0)s.lost(loss);
        for(Signal r:signals){
            if(r.at<from||r.at>now)continue;
            switch(r.type){
                case OFF: online=false;s.outage(r.at);break;
                case ON: online=true;break;
                case SHORT_OFF: online=false;break;
                case SHORT_ON: online=true;s.shortVoltage(r.gap);break;
                case LOST: s.lost(r.at);break;
                case RESTORED: s.restored(r.at);break;
                case BREAK: if(Boolean.TRUE.equals(online))s.breakData(r.at);break;
                case POWER: if(Boolean.TRUE.equals(online))s.sample(r.at,r.watts,r.gap);break;
            }
        }
        // Keep an old, previously established 100→95 interval which began before the scan boundary,
        // when its first completion is still visible but its predecessor falls outside the window.
        for(int i=0;i<s.cycles.size();i++){
            RechargeCycleMath.Cycle c=s.cycles.get(i);
            if(c.kind!=RechargeCycleMath.UNKNOWN||c.watts!=threshold||c.from<from)continue;
            for(RechargeCycleMath.Cycle old:prior)if(old.watts==threshold&&old.kind==RechargeCycleMath.TOP_UP&&old.idle>0
                    &&old.from==c.from&&old.to==c.to&&old.from-old.idle<from&&old.missing<=tolerance){
                s.cycles.set(i,old);break;
            }
        }
        if(s.outageBasis)s.refreshFrozenEstimate();
        return s;
    }
}

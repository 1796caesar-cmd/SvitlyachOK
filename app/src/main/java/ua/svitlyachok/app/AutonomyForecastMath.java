package ua.svitlyachok.app;

import java.util.*;

/** Local, load-matched estimate. Percentages are percentage points, not watt-hours. */
final class AutonomyForecastMath {
    static double rate(AutonomyComparison.Load load,List<AutonomyComparison.Segment> segments){
        double spent=0,elapsed=0;
        for(AutonomyComparison.Segment s:segments)if(load.matches(s.load)&&s.spent()>0&&s.duration()>0){
            spent+=s.spent();elapsed+=s.duration();
        }
        return elapsed>0?spent*AutonomyMath.HOUR/elapsed:Double.NaN;
    }
    static final class Estimate {
        final double percent,rate;final long remaining;
        Estimate(double percent,double rate){
            this.percent=percent;this.rate=rate;
            double ms=percent/rate*AutonomyMath.HOUR;
            remaining=Double.isFinite(percent)&&percent==0?0:Double.isFinite(ms)&&ms>=0&&ms<Long.MAX_VALUE?Math.round(ms):-1;
        }
        boolean known(){return Double.isFinite(percent);}
        boolean low(int threshold){return threshold>0&&known()&&percent<=threshold;}
    }
    /** Propagate a manual/assumed anchor through each load interval. Do not
      * apply today's load retroactively or estimate across unmeasured loads. */
    static Estimate estimate(double percent,long anchor,long now,List<AutonomyComparison.Change> input,List<AutonomyComparison.Segment> segments){
        ArrayList<AutonomyComparison.Change> changes=new ArrayList<>(input);
        changes.sort(Comparator.comparingLong(c->c.at));
        AutonomyComparison.Load load=null;
        long cursor=anchor;
        if(now<anchor)return new Estimate(Double.NaN,Double.NaN);
        for(AutonomyComparison.Change c:changes){
            if(c.at>now)break;
            if(c.at<=anchor){load=c.load;continue;}
            if(c.at>cursor)percent=step(percent,c.at-cursor,load,segments);
            cursor=c.at;load=c.load;
        }
        double rate=load==null?Double.NaN:rate(load,segments);
        if(now>cursor)percent=step(percent,now-cursor,load,segments);
        return new Estimate(percent,rate);
    }
    private static double step(double percent,long ms,AutonomyComparison.Load load,List<AutonomyComparison.Segment> segments){
        if(ms<=0||percent==0)return percent;
        double rate=load==null?Double.NaN:rate(load,segments);
        return Double.isFinite(rate)?Math.max(0,percent-ms*rate/AutonomyMath.HOUR):Double.NaN;
    }
}

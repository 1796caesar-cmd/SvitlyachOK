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
    /** A standby forecast answers "how long from this charge"; no elapsed
      * wall-clock time is consumed before a confirmed outage. */
    static Estimate standby(int percent,AutonomyComparison.Load load,List<AutonomyComparison.Segment> segments){
        return new Estimate(Math.max(0,Math.min(100,percent)),rate(load,segments));
    }
    /** A pre-outage reading must belong to this online interval. No charge
      * is carried forward from an older, completed discharge. */
    static int startingPercent(List<AutonomyComparison.Sample> active,long since,long now,int fallback){
        long latest=Long.MIN_VALUE;int percent=Math.max(0,Math.min(100,fallback));
        for(AutonomyComparison.Sample s:active){
            if(s.time>=since&&s.time<=now&&s.time>=latest&&s.percent>=0&&s.percent<=100){
                latest=s.time;percent=s.percent;
            }
        }
        return percent;
    }
    /** A real manual series overlapping this outage keeps its measured
      * load history, even if that series has since been completed. */
    static boolean overlapsOutage(AutonomySession run,long outage,long now){
        return run.from<=now&&(run.active()||run.to/60000>=outage/60000);
    }
    /** Without a manual series the selected devices describe the entire
      * outage, not a verified physical load change at the instant of tapping
      * a switch. Once measurements exist, preserve piecewise history. */
    static boolean reviseLoads(List<AutonomyComparison.Change> changes,long outage,long now,boolean tracked,AutonomyComparison.Load selected){
        if(!tracked||changes.isEmpty()){
            if(changes.size()==1&&changes.get(0).at==outage&&sameSnapshot(changes.get(0).load,selected))return false;
            changes.clear();changes.add(new AutonomyComparison.Change(outage,selected));return true;
        }
        AutonomyComparison.Change previous=changes.get(changes.size()-1);
        if(sameSnapshot(previous.load,selected))return false;
        if(previous.load.same(selected)){
            // A name-only edit isn't a load change.
            changes.set(changes.size()-1,new AutonomyComparison.Change(previous.at,selected));return true;
        }
        long at=Math.max(Math.max(now,outage),previous.at);
        if(at==previous.at)changes.remove(changes.size()-1);
        changes.add(new AutonomyComparison.Change(at,selected));return true;
    }
    private static boolean sameSnapshot(AutonomyComparison.Load a,AutonomyComparison.Load b){
        return a.same(b)&&a.devices.equals(b.devices);
    }
    /** Propagate a manual/assumed anchor through each load interval. Use the chosen history policy; do not estimate across unknown loads. */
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

package ua.svitlyachok.app;

import java.util.List;

/** Estimate charge speed from completed charge sessions, using only local
 * power observations to distinguish charging from standby. */
final class ChargeForecastMath {
    static final class Rates {
        final double top,deep;
        Rates(double top,double deep){this.top=top;this.deep=deep;}
        double bulk(){return Double.isFinite(deep)&&deep>0?deep:top;}
        double tail(){return Double.isFinite(top)&&top>0?top:deep;}
    }
    /** Learn only from timestamped, real percentages. Current session wins
     * over historical data for each measured range. */
    static final class Learning {
        double bulkPoints,bulkMs,tailPoints,tailMs;
        void add(int from,int to,long ms){
            if(from<0||to>100||to<=from||ms<60_000L)return;
            double bulk=Math.max(0,Math.min(95,to)-from);
            double tail=Math.max(0,to-Math.max(95,from));
            // A crossing interval cannot identify separate speeds; assign
            // its average to the bulk range, not to the independently learned tail.
            if(bulk>0){bulkPoints+=to-from;bulkMs+=ms;}
            else if(tail>0){tailPoints+=tail;tailMs+=ms;}
        }
        Rates rates(Learning history){
            double deep=bulkMs>0?bulkPoints*3600000.0/bulkMs:history.bulkMs>0?history.bulkPoints*3600000.0/history.bulkMs:Double.NaN;
            double top=tailMs>0?tailPoints*3600000.0/tailMs:history.tailMs>0?history.tailPoints*3600000.0/history.tailMs:Double.NaN;
            return new Rates(top,deep);
        }
    }
    /** Approximate time to full using the same bulk/tail rates as increase().
     * Round up to whole minutes; -1 means there is no usable estimate. */
    static long remainingToFull(double percent,Rates rates){
        if(!Double.isFinite(percent)||percent<0||percent>100)return -1;
        if(percent==100)return 0;
        double hours=0;
        if(percent<95){
            double rate=rates.bulk();
            if(!Double.isFinite(rate)||rate<=0)return -1;
            hours+=(95-percent)/rate;
        }
        double tail=rates.tail();
        if(!Double.isFinite(tail)||tail<=0)return -1;
        hours+=(100-Math.max(95,percent))/tail;
        double minutes=Math.ceil(hours*60);
        return Double.isFinite(minutes)&&minutes>=0&&minutes<Long.MAX_VALUE/60000L
                ?Math.max(1L,(long)minutes)*60000L:-1;
    }
    static double increase(double percent,long ms,Rates rates){
        if(ms<=0||percent>=99.49)return percent;
        double hours=ms/3600000.0;
        if(percent<95){
            double rate=rates.bulk();
            if(!Double.isFinite(rate)||rate<=0)return percent;
            double used=Math.min(hours,(95-percent)/rate);
            percent+=used*rate;hours-=used;
        }
        double tail=rates.tail();
        if(hours>0&&Double.isFinite(tail)&&tail>0)percent+=hours*tail;
        // 100% is reserved for a detected completed charge or actual reading.
        return Math.min(99.49,percent);
    }
    static double online(double percent,long from,long to,double idleAverage,int threshold,Rates rates,List<PowerMath.Sample> samples){
        long cursor=from;
        boolean charged=false;
        for(int i=0;i<samples.size();i++){
            PowerMath.Sample sample=samples.get(i);
            if(sample.t>=to)break;
            if(!Double.isFinite(sample.watts)||sample.gap<=0||sample.watts<=threshold)continue;
            long next=i+1<samples.size()?samples.get(i+1).t:to;
            long start=Math.max(cursor,Math.max(from,sample.t));
            long end=Math.min(to,Math.min(next,sample.t+Math.min(PowerMath.MAX_GAP,sample.gap)));
            if(end<=start)continue;
            if(start>cursor)percent=RechargeCycleMath.State.idleFrom(percent,start-cursor,idleAverage);
            percent=increase(percent,end-start,rates);
            cursor=end;charged=true;
        }
        // Once high power has been observed, an uncovered tail is uncertain;
        // hold that estimate rather than falsely discharge during charging.
        return charged?percent:RechargeCycleMath.State.idleFrom(percent,to-from,idleAverage);
    }
}

package ua.svitlyachok.app;

/** Pure estimates using measured percentage points and elapsed time. No device I/O. */
final class AutonomyMath {
    /** Shared 0–100% vertical scale: a discharge descends on screen. */
    static float chargeY(int percent,float top,float bottom){return bottom-(bottom-top)*Math.max(0,Math.min(100,percent))/100f;}
    static final double HOUR=3600000.0;
    static double rate(int from,int to,long elapsedMs){
        return elapsedMs>0 && from>to ? (from-to)*HOUR/elapsedMs : Double.NaN;
    }
    /** Use the current discharge segment only (a rising reading starts a new trend). */
    static double trend(long[] times,int[] values,int count){
        if(count<2)return Double.NaN;
        int first=0;
        for(int i=1;i<count;i++)if(values[i]>values[i-1])first=i;
        return rate(values[first],values[count-1],times[count-1]-times[first]);
    }
    static final class Suggestion {
        final int percent;final boolean hasPrior,estimated;
        Suggestion(int percent,boolean hasPrior,boolean estimated){this.percent=percent;this.hasPrior=hasPrior;this.estimated=estimated;}
    }
    /** Readings must be sorted by time. Never use samples later than the requested time. */
    static Suggestion suggest(long time,long[] times,int[] values){
        int count=times.length;
        while(count>0&&times[count-1]>time)count--;
        if(count==0)return new Suggestion(100,false,false);
        int last=values[count-1];
        long elapsed=time-times[count-1];
        double predicted=at(last,trend(times,values,count),elapsed);
        if(elapsed==0||!Double.isFinite(predicted))return new Suggestion(last,true,false);
        return new Suggestion((int)Math.min(100,Math.max(0,Math.round(predicted))),true,true);
    }
    static long remaining(int percent,double rate){
        if(percent==0)return 0;
        if(!Double.isFinite(rate)||rate<=0)return -1;
        double ms=percent/rate*HOUR;
        return ms>=0&&ms<Long.MAX_VALUE?Math.round(ms):-1;
    }
    static double at(int percent,double rate,long elapsedMs){
        return Double.isFinite(rate)&&rate>0&&elapsedMs>=0?Math.max(0,percent-rate*elapsedMs/HOUR):Double.NaN;
    }
}

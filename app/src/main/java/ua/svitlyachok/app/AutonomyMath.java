package ua.svitlyachok.app;

/** Pure estimates using measured percentage points and elapsed time. No device I/O. */
final class AutonomyMath {
    static final double HOUR=3600000.0;
    static double rate(int from,int to,long elapsedMs){
        return elapsedMs>0 && from>to ? (from-to)*HOUR/elapsedMs : Double.NaN;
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

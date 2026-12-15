package ua.svitlyachok.app;

import java.util.*;

/** Integrate observed power between consecutive readings only. No extrapolation past the last reading. */
final class PowerMath {
    static final long MAX_GAP=21*60_000L;
    static final class Sample {
        final long t, gap; final double watts;
        Sample(long t,double watts,long gap){this.t=t;this.watts=watts;this.gap=gap;}
    }
    static final class Range {
        final long from,to;
        Range(long from,long to){this.from=from;this.to=to;}
    }
    static final class Total {
        long covered; double wh,max=Double.NaN;
        void add(double watts,long ms){if(ms<=0)return;covered+=ms;wh+=watts*ms/3_600_000.0;max=Double.isNaN(max)?watts:Math.max(max,watts);}
        void merge(Total other){covered+=other.covered;wh+=other.wh;if(!Double.isNaN(other.max))max=Double.isNaN(max)?other.max:Math.max(max,other.max);}
        double average(){return covered==0?Double.NaN:wh*3_600_000.0/covered;}
    }
    /** Ranges must be non-overlapping and ordered. Samples must be ordered. */
    static ArrayList<Total> integrate(List<Sample> samples,List<Range> ranges){
        ArrayList<Total> result=new ArrayList<>();for(Range r:ranges)result.add(new Total());int j=0;
        for(int i=0;i+1<samples.size();i++){
            Sample x=samples.get(i),y=samples.get(i+1);long dt=y.t-x.t;
            if(!Double.isFinite(x.watts)||x.watts<0||dt<=0||dt>Math.min(MAX_GAP,x.gap))continue;
            while(j<ranges.size()&&ranges.get(j).to<=x.t)j++;
            for(int k=j;k<ranges.size()&&ranges.get(k).from<y.t;k++){
                Range r=ranges.get(k);long ms=Math.min(y.t,r.to)-Math.max(x.t,r.from);result.get(k).add(x.watts,ms);
            }
        }
        return result;
    }
}

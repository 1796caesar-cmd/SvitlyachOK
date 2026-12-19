package ua.svitlyachok.app;

import java.util.*;

/** Conservative association, not a determination of the electrical cause. */
final class VoltageOutagePolicy {
    static final long MAX_DURATION=10*60_000L,LOOKBACK=2*60_000L;
    static final class Evidence {
        final long time;final double volts;final int zone,limit;
        Evidence(long t,double v,int z,int l){time=t;volts=v;zone=z;limit=l;}
        boolean abnormal(){return time>0&&Double.isFinite(volts)&&volts>0&&limit>0&&((zone==-1&&volts<limit)||(zone==1&&volts>limit));}
    }
    /** Last actual threshold event at/before loss. A normalization cancels
     * earlier evidence; readings on restoration cannot explain the loss. */
    static Evidence match(long from,long to,boolean confirmed,List<Evidence> sorted){
        if(!confirmed||from<=0||to<=from||to-from>MAX_DURATION)return null;
        int lo=0,hi=sorted.size();
        while(lo<hi){int mid=(lo+hi)>>>1;if(sorted.get(mid).time<=from)lo=mid+1;else hi=mid;}
        if(lo==0)return null;
        Evidence e=sorted.get(lo-1);
        return e.time>=from-LOOKBACK&&e.abnormal()?e:null;
    }
}

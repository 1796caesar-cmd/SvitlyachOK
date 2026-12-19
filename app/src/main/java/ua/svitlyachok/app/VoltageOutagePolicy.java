package ua.svitlyachok.app;

import java.util.*;

/** Conservative association, not a determination of the electrical cause. */
final class VoltageOutagePolicy {
    static final long MAX_DURATION=10*60_000L,LOOKBACK=2*60_000L,REPORT_LAG=60_000L;
    static final class Evidence {
        final long time;final double volts;final int zone,limit;final String source;final boolean userAssigned;
        Evidence(long t,double v,int z,int l){this(t,v,z,l,"",false);}
        Evidence(long t,double v,int z,int l,String source){this(t,v,z,l,source,false);}
        private Evidence(long t,double v,int z,int l,String name,boolean manual){time=t;volts=v;zone=z;limit=l;source=name;userAssigned=manual;}
        static Evidence manual(){return new Evidence(0,Double.NaN,0,0,"",true);}
        boolean abnormal(){return !userAssigned&&time>0&&Double.isFinite(volts)&&volts>0&&limit>0&&((zone==-1&&volts<limit)||(zone==1&&volts>limit));}
    }
    /** Work on one device's chronologically sorted alerts. A normalization on
     * a different socket must not invalidate a spike on this socket. */
    static List<Evidence> candidates(long from,long to,List<Evidence> sorted){
        List<Evidence> out=new ArrayList<>();
        if(from<=0||to<=from||to-from>MAX_DURATION)return out;
        int lo=0,hi=sorted.size();
        while(lo<hi){int mid=(lo+hi)>>>1;if(sorted.get(mid).time<from)lo=mid+1;else hi=mid;}
        // The last preceding alert needs to be abnormal, not followed by normalization.
        if(lo>0){
            Evidence e=sorted.get(lo-1);
            if(e.time>=from-LOOKBACK&&e.abnormal())out.add(e);
        }
        // For a sub-minute spike and relay operation, cloud timestamps can
        // place normalization just before the loss. Treat alerts in the same
        // displayed minute as possible matches, regardless of such ordering.
        for(int j=lo-1;j>=0;j--){
            Evidence e=sorted.get(j);if(e.time/60_000L!=from/60_000L)break;
            if(e.abnormal()&&!out.contains(e))out.add(e);
        }
        // A short observed interruption can have an abnormal reading anywhere
        // in the interval, including at restoration. Allow one minute for
        // reporting delays; this is correlation, not proof of cause.
        for(int j=lo;j<sorted.size();j++){
            Evidence e=sorted.get(j);if(e.time>to+REPORT_LAG)break;
            if(e.abnormal())out.add(e);
        }
        return out;
    }
    static long distance(long from,long to,Evidence e){return Math.min(Math.abs(e.time-from),Math.abs(e.time-to));}
    static final class Candidate {
        final String pair;final long from,to;final Evidence evidence;
        Candidate(String p,long f,long t,Evidence e){pair=p;from=f;to=t;evidence=e;}
        long distance(){return VoltageOutagePolicy.distance(from,to,evidence);}
        long startDistance(){return Math.abs(evidence.time-from);}
    }
    /** A threshold event cannot justify several separate outages. Choose
     * the closest unmatched event/pair first, without reusing readings. */
    static Map<String,Evidence> assign(List<Candidate> input){
        List<Candidate> sorted=new ArrayList<>(input);
        sorted.sort(Comparator.comparingLong(Candidate::distance).thenComparingLong(Candidate::startDistance).thenComparingLong(c->c.from));
        Map<String,Evidence> result=new HashMap<>();
        Set<Evidence> used=Collections.newSetFromMap(new IdentityHashMap<>());
        for(Candidate c:sorted)if(!result.containsKey(c.pair)&&used.add(c.evidence))result.put(c.pair,c.evidence);
        return result;
    }
}

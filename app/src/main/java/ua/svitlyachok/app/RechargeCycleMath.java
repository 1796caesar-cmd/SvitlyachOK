package ua.svitlyachok.app;

import java.util.*;

/** Pure, passive charge-cycle estimate. The 100% and 95% anchors are assumptions, not device readings. */
final class RechargeCycleMath {
    static final int DEFAULT_WATTS=500, MIN_WATTS=1, MAX_WATTS=100000, MAX_HISTORY=180;
    static final int UNKNOWN=0, TOP_UP=1, AFTER_OUTAGE=2;
    static final long SHORT_VOLTAGE_LIMIT=60_000L, END_STABLE=120_000L, HOUR=3_600_000L, DEFAULT_LOSS=5*60_000L;
    static final class Cycle {
        final long from,to,idle,missing;final int kind,watts;
        Cycle(long from,long to,long idle,int kind,int watts){this(from,to,idle,kind,watts,0);}
        Cycle(long from,long to,long idle,int kind,int watts,long missing){this.from=from;this.to=to;this.idle=idle;this.kind=kind;this.watts=watts;this.missing=missing;}
    }
    /** A physical charging interval, independent of the threshold used to find it. */
    static final class Exclusion {
        final long from,to;
        Exclusion(long from,long to){this.from=from;this.to=to;}
        boolean matches(long f,long t){return from<t&&f<to;}
    }
    static final class State {
        int threshold=DEFAULT_WATTS,kind=UNKNOWN,outagePercent=-1;
        long full,lastSample,lastGap,charging,lastChargeStart,lowSince,idle,outageAt,outageFull,lossAt,dataAt,missing;
        long gapLimit=DEFAULT_LOSS;
        boolean continuous=false,afterOutage=false,outageUncertain=false,unverified=false,outageBasis=false;
        final ArrayList<Cycle> cycles=new ArrayList<>();
        final ArrayList<Exclusion> exclusions=new ArrayList<>();
        // User decisions are independent of the automatic replay and power threshold.
        final ArrayList<Exclusion> topUps=new ArrayList<>();
        void interrupt(){
            unverified|=charging>0||full>0||afterOutage;
            continuous=false;lastSample=lastGap=charging=lowSince=idle=lossAt=dataAt=missing=0;kind=UNKNOWN;
        }
        void configure(int watts){
            if(threshold!=watts){interrupt();threshold=watts;cycles.clear();full=outageFull=lastChargeStart=0;outageBasis=false;outagePercent=-1;outageUncertain=outageAt>0;}
        }
        boolean excluded(Cycle c){for(Exclusion x:exclusions)if(x.matches(c.from,c.to))return true;return false;}
        boolean setExcluded(long from,long to,boolean value){
            if(from<=0||to<=from)return false;
            boolean existed=false;for(Exclusion x:exclusions)if(x.matches(from,to)){existed=true;break;}
            if(value){if(existed)return false;exclusions.add(new Exclusion(from,to));}
            else if(!exclusions.removeIf(x->x.matches(from,to)))return false;
            refreshFrozenEstimate();return true;
        }
        boolean manualTopUp(Cycle c){for(Exclusion x:topUps)if(x.matches(c.from,c.to))return true;return false;}
        boolean setTopUp(long from,long to,boolean value){
            if(from<=0||to<=from)return false;
            if(value){
                for(Exclusion x:topUps)if(x.matches(from,to))return false;
                topUps.add(new Exclusion(from,to));
            }else if(!topUps.removeIf(x->x.matches(from,to)))return false;
            refreshFrozenEstimate();return true;
        }
        // Preserve the original measured interval and classification. A manual
        // top-up can use the preceding known charge end, never an invented one.
        Cycle effective(Cycle c){
            if(!manualTopUp(c))return c;
            long idle=c.idle;
            if(idle<=0){
                long prev=0;
                for(Cycle r:cycles)if(r!=c&&r.to<=c.from&&r.to>prev)prev=r.to;
                if(prev>0&&prev<c.from)idle=c.from-prev;
            }
            return new Cycle(c.from,c.to,idle,TOP_UP,c.watts,c.missing);
        }
        private boolean candidate(Cycle c){c=effective(c);return c.kind==TOP_UP&&c.watts==threshold&&c.idle>0&&c.missing<=gapLimit;}
        int excludedCount(){int n=0;for(Cycle c:cycles)if(candidate(c)&&excluded(c))n++;return n;}
        int count(){int n=0;for(Cycle c:cycles)if(candidate(c)&&!excluded(c))n++;return n;}
        double average(){return averageBefore(Long.MAX_VALUE);}
        double averageBefore(long at){
            double total=0;int n=0;
            for(Cycle c:cycles)if(c.to<=at&&candidate(c)&&!excluded(c)){total+=effective(c).idle;n++;}
            return n==0?Double.NaN:total/n;
        }
        boolean fresh(long at){return lastSample>0&&lastGap>0&&at>=lastSample&&at-lastSample<=lastGap+gapLimit
                &&(lossAt==0||lossAt>=at)&&(dataAt==0||dataAt>=at);}
        void configureGap(long value){
            gapLimit=Math.max(0,value);
            if(missing>gapLimit)interrupt();
            refreshFrozenEstimate();
        }
        /** A tolerated connection/data gap is still explicitly approximate. */
        private void bridge(long ms){
            if(ms<=0)return;
            if(ms>gapLimit){interrupt();return;}
            missing=Math.max(missing,ms);
            if(charging>0)lowSince=0; // Never confirm a stable end during missing telemetry.
        }
        /** A completed, voltage-correlated sub-minute OFF/ON pair is
         * uncertain telemetry, not proof of a discharge. Honor the gap limit. */
        void shortVoltage(long duration){bridge(Math.max(1,duration));}
        void lost(long at){if(at>0&&lossAt==0)lossAt=at;}
        void restored(long at){
            if(lossAt>0&&at>=lossAt){long ms=at-lossAt;lossAt=0;bridge(ms);}
        }
        void breakData(long at){if(at>0&&dataAt==0)dataAt=at;}
        private void restoredData(long at){
            if(dataAt>0&&at>=dataAt){long ms=at-dataAt;dataAt=0;bridge(ms);}
        }
        void add(Cycle c){
            if(c.watts!=threshold)return;
            cycles.removeIf(r->r.watts==c.watts&&r.from==c.from&&r.to==c.to);
            cycles.add(c);
            cycles.sort(Comparator.comparingLong(r->r.to));
            while(cycles.size()>MAX_HISTORY)cycles.remove(0);
        }
        private boolean eligibleAt(long at){return continuous&&charging==0&&full>0&&at>=full&&fresh(at);}
        private static int percent(long at,long full,double avg){
            if(full<=0||at<full||!Double.isFinite(avg)||avg<=0)return -1;
            return (int)Math.round(Math.max(95,Math.min(100,100-5*(at-full)/avg)));
        }
        int estimate(long at){return eligibleAt(at)?percent(at,full,averageBefore(at)):-1;}
        // A measured charge is not forced back into the 95–100% band.
        // Standby drain can be modelled only using learned top-up intervals.
        static double idleFrom(double start,long elapsed,double avg){
            if(!Double.isFinite(start)||elapsed<=0||!Double.isFinite(avg)||avg<=0)return start;
            return Math.max(Math.min(95,start),start-5.0*elapsed/avg);
        }
        void refreshFrozenEstimate(){
            if(!outageBasis||outageAt<=0)return;
            boolean previouslyKnown=outagePercent>=0;
            outagePercent=percent(outageAt,outageFull,averageBefore(outageAt));
            outageUncertain=outagePercent<0&&(outageUncertain||previouslyKnown||excludedCount()>0);
        }
        /** Freeze the estimate at the actual recorded OFF boundary, before invalidating continuity. */
        void outage(long at){
            if(at<=0||at<=outageAt)return;
            outageBasis=eligibleAt(at);outagePercent=estimate(at);outageUncertain=outagePercent<0&&(charging!=0||afterOutage||unverified||count()>0||excludedCount()>0);outageAt=at;outageFull=full>0&&full<=at?full:0;
            interrupt();afterOutage=true;
        }
        /** Only fresh chronological readings from the primary socket with the grid online enter here. */
        void sample(long at,double watts,long gap){
            if(at<=0||at<=lastSample||gap<=0||!Double.isFinite(watts)||watts<0)return;
            // The actual recovery mark, not a possibly cached power timestamp, closes a known network loss.
            if(lossAt>0||(dataAt>0&&at<dataAt))return;
            restoredData(at);
            if(lastSample>0&&at-lastSample>lastGap)bridge(at-lastSample-lastGap);
            lastSample=at;lastGap=gap;
            if(watts>threshold){
                lowSince=0;
                if(charging==0){
                    charging=at;lastChargeStart=at;
                    idle=continuous&&full>0&&at>full&&!afterOutage?at-full:0;
                    kind=afterOutage?AFTER_OUTAGE:idle>0?TOP_UP:UNKNOWN;
                }
                return;
            }
            if(charging==0)return;
            if(lowSince==0){lowSince=at;return;}
            if(at-lowSince<END_STABLE)return;
            // Save the first lower observation as the approximate end, only after sustained readings.
            long end=lowSince;
            if(end>charging){
                add(new Cycle(charging,end,idle,kind,threshold,missing));
                full=end;continuous=true;afterOutage=false;unverified=false;missing=0;
            }
            charging=lowSince=idle=0;kind=UNKNOWN;
        }
        /** Distinguish automatic estimates from assumptions; do not change a frozen manual start. */
        int initial(long at){return outageAt==at?outagePercent:-1;}
    }
}

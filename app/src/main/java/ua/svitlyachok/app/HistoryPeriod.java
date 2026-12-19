package ua.svitlyachok.app;

import java.util.Calendar;
import java.util.TimeZone;

/** Calendar periods in the same time zone as the outage schedule. */
final class HistoryPeriod {
    static final int DAY=0,WEEK=1,MONTH=2,ALL=3;
    static final class Selection {
        int period=DAY, offset=0;
        void select(int value){if(value>=DAY&&value<=ALL){period=value;offset=0;}}
        void previous(){if(period!=ALL&&offset>Integer.MIN_VALUE/7)offset--;}
        void next(){if(period!=ALL&&offset<0)offset++;}
        Range range(long now){return HistoryPeriod.range(now,period,offset);}
    }
    static final class Range {
        final long from,to;
        Range(long from,long to){this.from=from;this.to=to;}
        boolean contains(long time){return time>=from&&time<to;}
    }
    static Range range(long now,int period,int offset){
        if(period==ALL)return new Range(Long.MIN_VALUE,Long.MAX_VALUE);
        offset=Math.min(0,offset);
        Calendar c=Calendar.getInstance(TimeZone.getTimeZone("Europe/Kyiv"));
        c.setTimeInMillis(now);c.set(Calendar.HOUR_OF_DAY,0);c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);
        if(period==WEEK){
            c.add(Calendar.DATE,-(c.get(Calendar.DAY_OF_WEEK)+5)%7);
            c.add(Calendar.DATE,offset*7);
            long start=c.getTimeInMillis();c.add(Calendar.DATE,7);return new Range(start,c.getTimeInMillis());
        }
        if(period==MONTH){
            c.set(Calendar.DAY_OF_MONTH,1);c.add(Calendar.MONTH,offset);
            long start=c.getTimeInMillis();c.add(Calendar.MONTH,1);return new Range(start,c.getTimeInMillis());
        }
        c.add(Calendar.DATE,offset);
        long start=c.getTimeInMillis();c.add(Calendar.DATE,1);return new Range(start,c.getTimeInMillis());
    }
}

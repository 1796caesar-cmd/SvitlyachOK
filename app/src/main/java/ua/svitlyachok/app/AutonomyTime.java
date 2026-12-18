package ua.svitlyachok.app;

import java.util.Calendar;
import java.util.TimeZone;

/** Date is supplied by the caller (today for a new reading; original day for edits). */
final class AutonomyTime {
    static long at(long day,int hour,int minute,TimeZone zone){
        if(hour<0||hour>23||minute<0||minute>59)
            throw new IllegalArgumentException("Invalid time");
        Calendar c=Calendar.getInstance(zone);
        c.setTimeInMillis(day);
        c.setLenient(false);
        c.set(Calendar.HOUR_OF_DAY,hour);
        c.set(Calendar.MINUTE,minute);
        c.set(Calendar.SECOND,0);
        c.set(Calendar.MILLISECOND,0);
        return c.getTimeInMillis();
    }
    static long dayStart(long day,TimeZone zone){
        Calendar c=Calendar.getInstance(zone);
        c.setTimeInMillis(day);
        c.set(Calendar.HOUR_OF_DAY,0);
        c.set(Calendar.MINUTE,0);
        c.set(Calendar.SECOND,0);
        c.set(Calendar.MILLISECOND,0);
        return c.getTimeInMillis();
    }
}

package ua.svitlyachok.app;

/** A user-controlled measurement series; zero end means still open.
 * Its local timestamps are independent of the electricity/connection log. */
final class AutonomySession {
    final String id;
    final long from,to;

    AutonomySession(String id,long from,long to){
        if(id==null||id.isEmpty()||from<=0||to<0||(to!=0&&to<from))
            throw new IllegalArgumentException("Invalid series");
        this.id=id;this.from=from;this.to=to;
    }
    boolean active(){return to==0;}
    boolean accepts(long time){return time>0&&(active()||time<=to);}
    AutonomySession include(long time){
        if(!accepts(time))throw new IllegalArgumentException("Reading after completion");
        return new AutonomySession(id,Math.min(from,time),to);
    }
    AutonomySession finish(long time,long lastReading){
        if(!active()||time<from||time<lastReading)
            throw new IllegalArgumentException("End precedes the latest reading, or series is closed");
        return new AutonomySession(id,from,time);
    }
}

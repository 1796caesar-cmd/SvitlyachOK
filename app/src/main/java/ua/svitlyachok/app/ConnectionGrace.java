package ua.svitlyachok.app;

/** Monotonic one-minute grace period; wall time is used only for the timeline. */
final class ConnectionGrace {
    static final long DELAY_MS=60000L;
    boolean visible;
    private long lossElapsed=-1L;
    long lossWall;
    boolean pending(){return lossElapsed>=0;}
    void lose(long elapsed,long wall){if(!pending()){lossElapsed=elapsed;lossWall=wall;}}
    long remaining(long elapsed){return pending()?Math.max(0L,DELAY_MS-(elapsed-lossElapsed)):DELAY_MS;}
    boolean expired(long elapsed){return pending()&&remaining(elapsed)==0;}
    void hide(){visible=false;}
    void confirm(){visible=true;lossElapsed=-1L;lossWall=0L;}
    void reset(){visible=false;lossElapsed=-1L;lossWall=0L;}
}

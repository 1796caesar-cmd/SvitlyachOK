package ua.svitlyachok.app;

/** Local wall-clock quiet hours and one-shot unknown-charge episode state. */
final class AlertPolicy {
    static final long UNKNOWN_GRACE=60_000L;
    private AlertPolicy(){}
    static boolean quiet(boolean enabled,int start,int end,int minute){
        if(!enabled||start<0||start>=1440||end<0||end>=1440||minute<0||minute>=1440||start==end)return false;
        return start<end?minute>=start&&minute<end:minute>=start||minute<end;
    }
    static final class Unknown {
        final long since;
        final boolean sent;
        Unknown(long since,boolean sent){this.since=since;this.sent=sent;}
        Unknown observe(long now,boolean enabled,boolean confirmed,boolean known){
            if(!enabled||(confirmed&&known))return new Unknown(0,false);
            if(!confirmed)return new Unknown(0,sent);
            if(sent)return this;
            return new Unknown(since>0&&since<=now?since:now,false);
        }
        boolean due(long now,boolean enabled,boolean confirmed,boolean known){
            return enabled&&confirmed&&!known&&!sent&&since>0&&now-since>=UNKNOWN_GRACE;
        }
    }
}

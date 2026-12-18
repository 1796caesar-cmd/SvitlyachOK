package ua.svitlyachok.app;

/** Pure reminder policy. The saved checkbox alone can never start an alarm. */
final class AutonomyReminderPlan {
    static final int[] MINUTES={10,30,60,120,180};
    static final String[] LABELS={"10 хв","30 хв","1 год","2 год","3 год"};
    static int index(int minutes){for(int i=0;i<MINUTES.length;i++)if(MINUTES[i]==minutes)return i;return 1;}
    static boolean eligible(boolean feature,boolean checked,String active){return feature&&checked&&active!=null&&!active.isEmpty();}
    static long after(long now,int minutes){return now+MINUTES[index(minutes)]*60000L;}
    static long due(boolean feature,boolean checked,String active,String scheduled,long saved,long now,int minutes,boolean reset){
        if(!eligible(feature,checked,active))return 0;
        return !reset&&active.equals(scheduled)&&saved>0?saved:after(now,minutes);
    }
    static boolean validEvent(boolean feature,boolean checked,String active,String scheduled,long saved,String eventSession,long eventDue){
        return eligible(feature,checked,active)&&saved>0&&saved==eventDue&&active.equals(scheduled)&&active.equals(eventSession);
    }
}

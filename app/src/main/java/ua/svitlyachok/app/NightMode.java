package ua.svitlyachok.app;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import java.util.Calendar;
import java.util.Locale;

/** Selects a silent delivery channel, without changing any existing sound choice. */
final class NightMode {
    static final String ENABLE="night_mode_enabled", START="night_mode_start_minute", END="night_mode_end_minute";
    static final String CHANNEL="svit_night_silent_v1";
    private NightMode(){}
    static boolean enabled(Context c){return Store.prefs(c).getBoolean(ENABLE,false);}
    static int start(Context c){return minute(Store.prefs(c).getInt(START,22*60),22*60);}
    static int end(Context c){return minute(Store.prefs(c).getInt(END,7*60),7*60);}
    private static int minute(int m,int def){return m>=0&&m<1440?m:def;}
    static String label(int m){return String.format(Locale.ROOT,"%02d:%02d",m/60,m%60);}
    static boolean active(Context c){
        Calendar t=Calendar.getInstance();
        return AlertPolicy.quiet(enabled(c),start(c),end(c),t.get(Calendar.HOUR_OF_DAY)*60+t.get(Calendar.MINUTE));
    }
    static void set(Context c,boolean on){Store.prefs(c).edit().putBoolean(ENABLE,on).apply();}
    static void setTimes(Context c,int from,int to){
        if(from==to||from<0||from>=1440||to<0||to>=1440)throw new IllegalArgumentException("Invalid quiet hours");
        Store.prefs(c).edit().putInt(START,from).putInt(END,to).apply();
    }
    /** First honor the user's existing per-event channel/notification settings. */
    static String delivery(Context c,NotificationManager nm,String normal){
        NotificationChannel original=nm.getNotificationChannel(normal);
        if(original==null||original.getImportance()==NotificationManager.IMPORTANCE_NONE)return null;
        if(!active(c))return normal;
        NotificationChannel silent=nm.getNotificationChannel(CHANNEL);
        if(silent==null){
            silent=new NotificationChannel(CHANNEL,"Нічний режим · без звуку",NotificationManager.IMPORTANCE_LOW);
            silent.setSound(null,null);silent.enableVibration(false);
            nm.createNotificationChannel(silent);
            silent=nm.getNotificationChannel(CHANNEL);
        }
        return silent!=null&&silent.getImportance()!=NotificationManager.IMPORTANCE_NONE?CHANNEL:null;
    }
}

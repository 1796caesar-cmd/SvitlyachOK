package ua.svitlyachok.app;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;

/** Local Android alarm. No network, station access, service or polling. */
public final class AutonomyReminder extends BroadcastReceiver {
    static final String CHECKED="manual_autonomy_reminder_enabled", INTERVAL="manual_autonomy_reminder_minutes";
    static final String DUE="manual_autonomy_reminder_due", SESSION="manual_autonomy_reminder_session", ERROR="manual_autonomy_reminder_error";
    static final String OPEN="svitlyachok.open_autonomy";
    private static final String ALARM="ua.svitlyachok.app.AUTONOMY_REMINDER", EXTRA_DUE="due", EXTRA_SESSION="session";
    private static final int REQUEST=49803, NOTICE=0x53564131;
    static boolean checked(Context c){return Store.prefs(c).getBoolean(CHECKED,false);}
    static int minutes(Context c){return AutonomyReminderPlan.MINUTES[AutonomyReminderPlan.index(Store.prefs(c).getInt(INTERVAL,30))];}
    static long next(Context c){return Store.prefs(c).getLong(DUE,0);}
    static String error(Context c){return Store.prefs(c).getString(ERROR,"");}
    static boolean exact(Context c){
        AlarmManager am=c.getSystemService(AlarmManager.class);
        return am!=null&&(Build.VERSION.SDK_INT<31||am.canScheduleExactAlarms());
    }
    static boolean notificationsAllowed(Context c){
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        if(nm==null||!Store.prefs(c).getBoolean("notify",true)||!nm.areNotificationsEnabled()||(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED))return false;
        NotificationChannel ch=nm.getNotificationChannel(channelId(c));return ch==null||ch.getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    static void setChecked(Context c,boolean value){Store.prefs(c).edit().putBoolean(CHECKED,value).apply();reset(c);}
    static void setMinutes(Context c,int value){Store.prefs(c).edit().putInt(INTERVAL,AutonomyReminderPlan.MINUTES[AutonomyReminderPlan.index(value)]).apply();reset(c);}
    static synchronized void reset(Context c){dismissNotice(c);update(c,true);}
    static synchronized void sync(Context c){update(c,false);}
    private static void update(Context c,boolean reset){
        String active=Autonomy.activeId(c);
        SharedPreferences p=Store.prefs(c);
        long due=AutonomyReminderPlan.due(Autonomy.enabled(c),checked(c),active,p.getString(SESSION,""),p.getLong(DUE,0),System.currentTimeMillis(),minutes(c),reset);
        if(due==0){cancel(c);return;}
        arm(c,active,due);
    }
    private static Intent alarmIntent(Context c){return new Intent(c,AutonomyReminder.class).setAction(ALARM);}
    private static void arm(Context c,String session,long due){
        SharedPreferences p=Store.prefs(c);
        p.edit().putString(SESSION,session).putLong(DUE,due).apply();
        PendingIntent pi=PendingIntent.getBroadcast(c,REQUEST,alarmIntent(c).putExtra(EXTRA_SESSION,session).putExtra(EXTRA_DUE,due),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        AlarmManager am=c.getSystemService(AlarmManager.class);
        if(am==null){p.edit().putString(ERROR,"Не вдалося запланувати нагадування").apply();return;}
        long at=Math.max(due,System.currentTimeMillis()+500L);
        try{
            if(exact(c)){am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi);p.edit().remove(ERROR).apply();return;}
        }catch(RuntimeException ignored){}
        // Without special alarm access, use Android's best-effort idle alarm.
        try{am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi);p.edit().remove(ERROR).apply();}
        catch(RuntimeException ignored){p.edit().putString(ERROR,"Не вдалося запланувати нагадування").apply();}

    }
    private static void dismissNotice(Context c){
        NotificationManager nm=c.getSystemService(NotificationManager.class);if(nm!=null)nm.cancel(NOTICE);
    }
    private static void cancel(Context c){
        PendingIntent pi=PendingIntent.getBroadcast(c,REQUEST,alarmIntent(c),PendingIntent.FLAG_NO_CREATE|PendingIntent.FLAG_IMMUTABLE);
        if(pi!=null){AlarmManager am=c.getSystemService(AlarmManager.class);if(am!=null)am.cancel(pi);pi.cancel();}
        SharedPreferences p=Store.prefs(c);
        if(p.contains(DUE)||p.contains(SESSION)||p.contains(ERROR))p.edit().remove(DUE).remove(SESSION).remove(ERROR).apply();
        dismissNotice(c);
    }
    private static String channelId(Context c){return "autonomy_reading_reminder_v1"+(Store.prefs(c).getBoolean("sound",true)?"":"_silent");}
    @Override public void onReceive(Context c,Intent intent){
        String action=intent.getAction();
        if(Intent.ACTION_BOOT_COMPLETED.equals(action)||Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)||
           (Build.VERSION.SDK_INT>=31&&AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED.equals(action))){
            sync(c);return;
        }
        if(!ALARM.equals(action))return;
        fire(c,intent);
    }
    private static synchronized void fire(Context c,Intent intent){
        SharedPreferences p=Store.prefs(c);String active=Autonomy.activeId(c);
        boolean feature=Autonomy.enabled(c),on=checked(c);
        if(!AutonomyReminderPlan.eligible(feature,on,active)){cancel(c);return;}
        long due=p.getLong(DUE,0);
        if(!AutonomyReminderPlan.validEvent(feature,on,active,p.getString(SESSION,""),due,intent.getStringExtra(EXTRA_SESSION),intent.getLongExtra(EXTRA_DUE,0))){
            // Stale event from a previous measurement, setting or series.
            return;
        }
        long now=System.currentTimeMillis();
        if(now<due){arm(c,active,due);return;}
        // Schedule only one future reminder, even if the phone was asleep for hours.
        arm(c,active,AutonomyReminderPlan.after(now,minutes(c)));
        if(!notificationsAllowed(c))return;
        // Recheck immediately before showing: no reminder for a finished series.
        if(!AutonomyReminderPlan.eligible(Autonomy.enabled(c),checked(c),Autonomy.activeId(c))||!active.equals(Autonomy.activeId(c)))return;
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        boolean sound=Store.prefs(c).getBoolean("sound",true);
        String channel=channelId(c);
        if(nm.getNotificationChannel(channel)==null){
            NotificationChannel ch=new NotificationChannel(channel,"Нагадування про замір заряду"+(sound?"":" (без звуку)"),NotificationManager.IMPORTANCE_HIGH);
            Uri uri=sound?Uri.parse("android.resource://"+c.getPackageName()+"/"+R.raw.modern_schedule):null;
            ch.setSound(uri,new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            nm.createNotificationChannel(ch);
        }
        NotificationChannel ch=nm.getNotificationChannel(channel);if(ch==null||ch.getImportance()==NotificationManager.IMPORTANCE_NONE)return;
        channel=NightMode.delivery(c,nm,channel);if(channel==null)return;
        Intent open=new Intent(c,MainActivity.class).putExtra(OPEN,true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap=PendingIntent.getActivity(c,REQUEST+1,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification notice=new Notification.Builder(c,channel).setSmallIcon(R.drawable.ic_notice)
            .setContentTitle("Час внести заряд батареї").setContentText("Додайте новий замір у розділі «Автономність».")
            .setContentIntent(tap).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER).setColor(0xffffd324).build();
        try{nm.notify(NOTICE,notice);}catch(RuntimeException ignored){}
    }
}


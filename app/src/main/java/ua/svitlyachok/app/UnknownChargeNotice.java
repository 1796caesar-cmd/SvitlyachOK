package ua.svitlyachok.app;

import android.app.*;
import android.content.*;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;

/** Warn once for a continuous, confirmed period without a percentage. */
final class UnknownChargeNotice {
    private static final String SINCE="autonomy_unknown_charge_since_v1", SENT="autonomy_unknown_charge_sent_v1";
    static final String OPEN="autonomy_unknown_open_home";
    private static final int NOTICE=0x53564133;
    private UnknownChargeNotice(){}
    static synchronized void observe(Context c,boolean enabled,boolean confirmed,boolean known){
        SharedPreferences p=Store.prefs(c);
        enabled=enabled&&p.getBoolean("notify",true);
        long now=System.currentTimeMillis();
        AlertPolicy.Unknown old=new AlertPolicy.Unknown(p.getLong(SINCE,0),p.getBoolean(SENT,false));
        AlertPolicy.Unknown next=old.observe(now,enabled,confirmed,known);
        if(next.due(now,enabled,confirmed,known)&&post(c))next=new AlertPolicy.Unknown(next.since,true);
        if(!enabled||(confirmed&&known)){
            if(old.sent||old.since>0){NotificationManager nm=c.getSystemService(NotificationManager.class);if(nm!=null)nm.cancel(NOTICE);}
        }
        if(old.since!=next.since||old.sent!=next.sent)p.edit().putLong(SINCE,next.since).putBoolean(SENT,next.sent).apply();
    }
    private static boolean post(Context c){
        if(!Autonomy.enabled(c)||!Store.prefs(c).getBoolean("monitor_enabled",false)||!MonitorService.visibleConnected||
           !Store.prefs(c).getBoolean("notify",true)||(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED))return false;
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        if(nm==null||!nm.areNotificationsEnabled())return false;
        boolean sound=Store.prefs(c).getBoolean("sound",true);
        String channel="manual_autonomy_unknown_v1"+(sound?"":"_silent");
        if(nm.getNotificationChannel(channel)==null){
            NotificationChannel ch=new NotificationChannel(channel,"Невідомий заряд станції"+(sound?"":" (без звуку)"),NotificationManager.IMPORTANCE_HIGH);
            ch.setSound(sound?Uri.parse("android.resource://"+c.getPackageName()+"/"+R.raw.modern_schedule):null,
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            nm.createNotificationChannel(ch);
        }
        channel=NightMode.delivery(c,nm,channel);if(channel==null)return false;
        String body="Не вдалося розрахувати відсоток заряду. На головній натисніть «Уточнити %».";
        Intent open=new Intent(c,MainActivity.class).putExtra(OPEN,true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap=PendingIntent.getActivity(c,49806,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        try{
            nm.notify(NOTICE,new Notification.Builder(c,channel).setSmallIcon(R.drawable.ic_notice).setColor(0xffffd324)
                .setContentTitle("Уточніть заряд станції").setContentText(body).setStyle(new Notification.BigTextStyle().bigText(body))
                .setContentIntent(tap).setAutoCancel(true).setOnlyAlertOnce(true).build());return true;
        }catch(RuntimeException ex){return false;}
    }
}

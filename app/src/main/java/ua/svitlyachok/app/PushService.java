package ua.svitlyachok.app;
import android.app.*;
import android.content.*;
import android.media.*;
import android.net.Uri;
import android.os.Build;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

final class PushService {
    static final int ON=0,OFF=1,LOW=2,HIGH=3,SCHEDULE=4,LOST=5,RESTORED=6;
    static final String[] TITLES={"Світло з’явилося","Світло зникло","Низький заряд Oukitel","Досягнення заряду Oukitel","Зміна графіка / попередження","Втрата моніторингу","Відновлення моніторингу"};
    static final int[] RAW={R.raw.modern_on,R.raw.modern_off,R.raw.modern_battery,R.raw.modern_high,R.raw.modern_schedule,R.raw.modern_lost,R.raw.modern_restored};
    private PushService() {}
    static String choice(Context c,int type){return Store.prefs(c).getString("sound_event_"+type,"modern");}
    static Uri soundUri(Context c,int type,String mode){if("silent".equals(mode))return null;if("modern".equals(mode))return Uri.parse("android.resource://"+c.getPackageName()+"/raw/"+c.getResources().getResourceEntryName(RAW[type]));if("system".equals(mode))return android.provider.Settings.System.DEFAULT_NOTIFICATION_URI;try{return Uri.parse(mode);}catch(Exception e){return android.provider.Settings.System.DEFAULT_NOTIFICATION_URI;}}
    static String channel(Context c,int type){String mode=Store.prefs(c).getBoolean("sound",true)?choice(c,type):"silent";String id="event_v1_"+type+"_"+UUID.nameUUIDFromBytes(mode.getBytes(StandardCharsets.UTF_8)).toString();NotificationManager n=c.getSystemService(NotificationManager.class);if(n.getNotificationChannel(id)==null){NotificationChannel ch=new NotificationChannel(id,TITLES[type]+("silent".equals(mode)?" (без звуку)":""),NotificationManager.IMPORTANCE_HIGH);ch.setGroup("svit_events");ch.setSound(soundUri(c,type,mode),new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());n.createNotificationChannel(ch);}return id;}
    static void channels(Context c){NotificationManager n=c.getSystemService(NotificationManager.class);n.createNotificationChannelGroup(new NotificationChannelGroup("svit_events","Події СвітлячОК"));for(int i=0;i<TITLES.length;i++)channel(c,i);}
    static boolean notice(Context c,String title,String body){return notice(c,SCHEDULE,title,body);}
    static boolean notice(Context c,int type,String title,String body){
        if(!Store.prefs(c).getBoolean("notify",true))return false;
        if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)return false;
        NotificationManager nm=c.getSystemService(NotificationManager.class);if(!nm.areNotificationsEnabled())return false;channels(c);String id=channel(c,type);NotificationChannel ch=nm.getNotificationChannel(id);if(ch==null||ch.getImportance()==NotificationManager.IMPORTANCE_NONE)return false;
        PendingIntent pi=PendingIntent.getActivity(c,0,new Intent(c,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder builder=new Notification.Builder(c,id).setSmallIcon(R.drawable.ic_notice).setContentTitle(title).setContentIntent(pi).setAutoCancel(true).setColor(0xffffd324);
        if(body!=null&&!body.isEmpty())builder.setContentText(body).setStyle(new Notification.BigTextStyle().bigText(body));
        try{nm.notify((int)(System.currentTimeMillis()&0x7fffffff),builder.build());return true;}catch(RuntimeException e){return false;}
    }
}

package ua.svitlyachok.app;
import android.app.*;
import android.content.*;
import android.media.*;
import android.net.Uri;
import android.os.Build;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

final class PushService {
    static final int ON=0,OFF=1,SCHEDULE=4,LOST=5,RESTORED=6,VOLTAGE=7;
    static final String[] TITLES={"Світло з’явилося","Світло зникло",null,null,"Зміна графіка / попередження","Втрата моніторингу","Відновлення моніторингу","Напруга в мережі"};
    static final int[] RAW={R.raw.modern_on,R.raw.modern_off,0,0,R.raw.modern_schedule,R.raw.modern_lost,R.raw.modern_restored,R.raw.modern_schedule};
    // Keep the original event IDs so existing sound selections and channels survive updates.
    static final int[] ACTIVE_TYPES={ON,OFF,SCHEDULE,LOST,RESTORED,VOLTAGE};
    private PushService() {}
    static void clearRetiredIntegration(Context c){
        // The removed module used a separate preference file and a dedicated encryption key.
        Store.prefs(c).edit().remove("sound_event_2").remove("sound_event_3").apply();
        c.deleteSharedPreferences("oukitel_module");
        try { java.security.KeyStore ks=java.security.KeyStore.getInstance("AndroidKeyStore");ks.load(null);if(ks.containsAlias("svitlyachok_oukitel_session_v1"))ks.deleteEntry("svitlyachok_oukitel_session_v1"); } catch(Exception ignored) {}
        NotificationManager n=c.getSystemService(NotificationManager.class);
        n.cancel(1902);
        for(android.service.notification.StatusBarNotification item:n.getActiveNotifications()){
            String id=item.getNotification().getChannelId();
            if(retiredChannel(id))n.cancel(item.getTag(),item.getId());
        }
        for(NotificationChannel channel:n.getNotificationChannels())if(retiredChannel(channel.getId()))n.deleteNotificationChannel(channel.getId());
    }
    private static boolean retiredChannel(String id){return id!=null&&(id.equals("oukitel_monitor")||id.startsWith("event_v1_2_")||id.startsWith("event_v1_3_"));}
    static String choice(Context c,int type){return Store.prefs(c).getString("sound_event_"+type,"modern");}
    static Uri soundUri(Context c,int type,String mode){if("silent".equals(mode))return null;if("modern".equals(mode))return Uri.parse("android.resource://"+c.getPackageName()+"/raw/"+c.getResources().getResourceEntryName(RAW[type]));if("system".equals(mode))return android.provider.Settings.System.DEFAULT_NOTIFICATION_URI;try{return Uri.parse(mode);}catch(Exception e){return android.provider.Settings.System.DEFAULT_NOTIFICATION_URI;}}
    static String channel(Context c,int type){String mode=Store.prefs(c).getBoolean("sound",true)?choice(c,type):"silent";String id="event_v1_"+type+"_"+UUID.nameUUIDFromBytes(mode.getBytes(StandardCharsets.UTF_8)).toString();NotificationManager n=c.getSystemService(NotificationManager.class);if(n.getNotificationChannel(id)==null){NotificationChannel ch=new NotificationChannel(id,TITLES[type]+("silent".equals(mode)?" (без звуку)":""),NotificationManager.IMPORTANCE_HIGH);ch.setGroup("svit_events");ch.setSound(soundUri(c,type,mode),new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());n.createNotificationChannel(ch);}return id;}
    static void channels(Context c){NotificationManager n=c.getSystemService(NotificationManager.class);n.createNotificationChannelGroup(new NotificationChannelGroup("svit_events","Події СвітлячОК"));for(int i:ACTIVE_TYPES)channel(c,i);}
    static boolean notice(Context c,String title,String body){return notice(c,SCHEDULE,title,body);}
    static boolean notice(Context c,int type,String title,String body){
        if(!Store.prefs(c).getBoolean("notify",true))return false;
        if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)return false;
        NotificationManager nm=c.getSystemService(NotificationManager.class);if(!nm.areNotificationsEnabled())return false;channels(c);String id=channel(c,type);NotificationChannel ch=nm.getNotificationChannel(id);if(ch==null||ch.getImportance()==NotificationManager.IMPORTANCE_NONE)return false;
        PendingIntent pi=PendingIntent.getActivity(c,0,new Intent(c,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        id=NightMode.delivery(c,nm,id);if(id==null)return false;
        Notification.Builder builder=new Notification.Builder(c,id).setSmallIcon(R.drawable.ic_notice).setContentTitle(title).setContentIntent(pi).setAutoCancel(true).setColor(0xffffd324);
        if(body!=null&&!body.isEmpty())builder.setContentText(body).setStyle(new Notification.BigTextStyle().bigText(body));
        try{nm.notify("event/"+UUID.randomUUID().toString(),0,builder.build());}catch(RuntimeException e){return false;}
        if(type==LOST||type==RESTORED)Store.connectionNotice(c,type==RESTORED,title,body);
        return true;
    }
}


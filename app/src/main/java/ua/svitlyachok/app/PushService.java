package ua.svitlyachok.app;
import android.app.*;
import android.content.*;
import android.os.Build;

final class PushService {
    private PushService() {}
    static void channels(Context c){NotificationManager n=c.getSystemService(NotificationManager.class); n.createNotificationChannel(new NotificationChannel("power_sound","Електропостачання",NotificationManager.IMPORTANCE_HIGH)); NotificationChannel silent=new NotificationChannel("power_silent","Електропостачання без звуку",NotificationManager.IMPORTANCE_DEFAULT);silent.setSound(null,null);n.createNotificationChannel(silent);}
    static void notice(Context c,String title,String body){
        if(!Store.prefs(c).getBoolean("notify",true))return;
        if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)return;
        channels(c); String channel=Store.prefs(c).getBoolean("sound",true)?"power_sound":"power_silent";
        PendingIntent pi=PendingIntent.getActivity(c,0,new Intent(c,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder builder=new Notification.Builder(c,channel).setSmallIcon(R.drawable.ic_notice).setContentTitle(title).setContentIntent(pi).setAutoCancel(true).setColor(0xffffd324);
        if(body!=null&&!body.isEmpty())builder.setContentText(body).setStyle(new Notification.BigTextStyle().bigText(body));
        Notification note=builder.build();
        c.getSystemService(NotificationManager.class).notify((int)(System.currentTimeMillis()&0x7fffffff),note);
    }
}

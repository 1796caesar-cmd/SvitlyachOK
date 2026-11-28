package ua.svitlyachok.app;
import android.app.*;
import android.content.*;
import android.os.Build;
import com.google.firebase.messaging.*;
import java.util.Map;

public class PushService extends FirebaseMessagingService {
    static void channels(Context c){NotificationManager n=c.getSystemService(NotificationManager.class); n.createNotificationChannel(new NotificationChannel("power_sound","Електропостачання",NotificationManager.IMPORTANCE_HIGH)); NotificationChannel silent=new NotificationChannel("power_silent","Електропостачання без звуку",NotificationManager.IMPORTANCE_DEFAULT);silent.setSound(null,null);n.createNotificationChannel(silent);}
    static void notice(Context c,String title,String body){
        if(!Store.prefs(c).getBoolean("notify",true))return;
        if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)return;
        channels(c); String channel=Store.prefs(c).getBoolean("sound",true)?"power_sound":"power_silent";
        PendingIntent pi=PendingIntent.getActivity(c,0,new Intent(c,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification note=new Notification.Builder(c,channel).setSmallIcon(R.drawable.ic_notice).setContentTitle(title).setContentText(body).setStyle(new Notification.BigTextStyle().bigText(body)).setContentIntent(pi).setAutoCancel(true).setColor(0xffffd324).build();
        c.getSystemService(NotificationManager.class).notify((int)(System.currentTimeMillis()&0x7fffffff),note);
    }
    @Override public void onNewToken(String token){Store.prefs(this).edit().putString("token",token).apply();}
    @Override public void onMessageReceived(RemoteMessage msg){Map<String,String>d=msg.getData();String s=d.get("state"); if(!"online".equals(s)&&!"offline".equals(s))return;
        String id=Store.prefs(this).getString("device_id",""); if(id.isEmpty()||!id.equals(d.get("device_id")))return;
        long t;try{t=Long.parseLong(d.get("time"));}catch(Exception e){return;} if(t<=0||t>System.currentTimeMillis()+300000)return;
        boolean on="online".equals(s); java.util.ArrayList<Store.Event> old=Store.events(this,false); Store.Event previous=old.isEmpty()?null:old.get(old.size()-1);
        if(!Store.add(this,false,t,on))return;
        if(previous!=null&&(t<=previous.time||previous.online==on))return;
        String time=new java.text.SimpleDateFormat("HH:mm",new java.util.Locale("uk","UA")).format(new java.util.Date(t));
        String body=(on?"Розетка знову онлайн о ":"Розетка офлайн з ")+time+". Ймовірна зміна електропостачання.";
        if(on&&previous!=null&&!previous.online)body+=" Без зв’язку: "+MainActivity.duration(t-previous.time)+".";
        notice(this,on?"Світло з’явилося?":"Світло зникло?",body);
    }
}

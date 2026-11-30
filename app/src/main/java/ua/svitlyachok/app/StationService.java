package ua.svitlyachok.app;
import android.app.*;
import android.content.*;
import android.os.*;
import java.util.ArrayList;
import org.json.JSONObject;

/** Optional station polling. Showing battery in the shade is independent of polling mode. */
public class StationService extends Service {
    private static final int ID=1902;
    private static final String CHANNEL="oukitel_monitor";
    private final Handler handler=new Handler(Looper.getMainLooper());
    private volatile boolean running;
    private boolean lastAllowed;

    private final Runnable tick=new Runnable(){public void run(){
        if(!running||!StationClient.background(StationService.this)){stopSelf();return;}
        if(StationClient.allowedBackground(StationService.this)&&(!StationPanel.visible||StationClient.seconds(StationService.this,false)==0))
            StationClient.refresh(StationService.this,()->running&&(!StationPanel.visible||StationClient.seconds(StationService.this,false)==0)&&StationClient.allowedBackground(StationService.this));
        handler.postDelayed(this,StationClient.seconds(StationService.this,true)*1000L);
    }};
    private final SharedPreferences.OnSharedPreferenceChangeListener listener=(p,k)->handler.post(()->{
        if(!running)return;
        if(StationClient.BACKGROUND.equals(k)||StationClient.INTERVAL.equals(k)||StationClient.SESSION.equals(k)||"smart_background".equals(k)){
            if(!StationClient.background(this)){stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();return;}
            lastAllowed=StationClient.allowedBackground(this);
            updateNote();handler.removeCallbacks(tick);handler.post(tick);
        }else if(StationClient.DATA.equals(k)||StationClient.ERROR.equals(k))updateNote();
    });
    private final SharedPreferences.OnSharedPreferenceChangeListener powerListener=(p,k)->{
        if("monitor_status".equals(k)||"events".equals(k)||"monitor_enabled".equals(k)||"device_id".equals(k)||TimelinePanel.KEY.equals(k))handler.post(()->{
            if(!running||!StationClient.background(this))return;
            // Even ordinary (non-smart) polling must hide the battery when power returns.
            updateNote();
            boolean allowed=StationClient.allowedBackground(this);
            if(allowed!=lastAllowed){lastAllowed=allowed;handler.removeCallbacks(tick);if(allowed)handler.post(tick);else handler.postDelayed(tick,StationClient.seconds(this,true)*1000L);}
        });
    };
    static void sync(Context c){if(StationClient.background(c)){try{c.startForegroundService(new Intent(c,StationService.class));}catch(RuntimeException e){StationClient.prefs(c).edit().putString(StationClient.ERROR,"Android не дозволив фоновий запуск. Відкрийте додаток.").apply();}}else c.stopService(new Intent(c,StationService.class));}
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public void onCreate(){super.onCreate();NotificationChannel ch=new NotificationChannel(CHANNEL,"Фоновий моніторинг Oukitel",NotificationManager.IMPORTANCE_LOW);ch.setSound(null,null);getSystemService(NotificationManager.class).createNotificationChannel(ch);StationClient.prefs(this).registerOnSharedPreferenceChangeListener(listener);Store.prefs(this).registerOnSharedPreferenceChangeListener(powerListener);}

    // Require a configured station, enabled background polling, a configured plug,
    // a live electricity monitor and an actual confirmed offline plug state.
    static boolean showCharge(Context c){
        if(!StationClient.background(c)||!MonitorService.connected)return false;
        SharedPreferences p=Store.prefs(c);
        if(!p.getBoolean("monitor_enabled",false)||p.getString("device_id","").isEmpty())return false;
        ArrayList<Store.Event> events=Store.events(c);
        return !events.isEmpty()&&!events.get(events.size()-1).online;
    }
    private Notification note(){
        boolean show=showCharge(this);
        String title="СвітлячОК";
        String s="Фонове оновлення станції";
        if(show){
            title="Станція Oukitel";
            JSONObject data=StationClient.cached(this);
            s=data.has("battery")?"Заряд: "+data.optInt("battery")+"%":"Очікуємо показники";
            if(StationClient.prefs(this).contains(StationClient.ERROR))s="Дані станції не оновлено";
        }else if(StationClient.prefs(this).getBoolean("smart_background",false))s="Очікуємо підтвердження відсутності світла";
        return new Notification.Builder(this,CHANNEL).setSmallIcon(show?android.R.drawable.ic_lock_idle_charging:R.drawable.ic_sun_unknown).setContentTitle(title).setContentText(s).setContentIntent(PendingIntent.getActivity(this,1902,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT)).setOnlyAlertOnce(true).setOngoing(true).setShowWhen(false).build();
    }
    private void updateNote(){if(running&&StationClient.background(this))getSystemService(NotificationManager.class).notify(ID,note());}
    @Override public int onStartCommand(Intent i,int flags,int startId){startForeground(ID,note());if(!StationClient.background(this)){stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();return START_NOT_STICKY;}if(!running){running=true;lastAllowed=StationClient.allowedBackground(this);handler.post(tick);}return START_STICKY;}
    @Override public void onDestroy(){running=false;handler.removeCallbacksAndMessages(null);StationClient.prefs(this).unregisterOnSharedPreferenceChangeListener(listener);Store.prefs(this).unregisterOnSharedPreferenceChangeListener(powerListener);stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();}
}

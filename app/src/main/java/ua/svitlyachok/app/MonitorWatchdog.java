package ua.svitlyachok.app;
import android.content.*;
import android.os.*;
final class MonitorWatchdog {
    private final MonitorService service;private final Handler handler=new Handler(Looper.getMainLooper());private long since=-1;private boolean running;
    private final Runnable tick=new Runnable(){public void run(){if(!running)return;service.refreshGrace();check();service.refreshShadeForecast();handler.postDelayed(this,5000);}};
    MonitorWatchdog(MonitorService s){service=s;}
    void start(){if(running)return;running=true;since=SystemClock.elapsedRealtime();handler.post(tick);}
    void stop(){running=false;handler.removeCallbacks(tick);if(!Store.prefs(service).getBoolean("monitor_enabled",false))clear();}
    static void reset(Context c){Store.prefs(c).edit().remove("monitor_loss_reported").remove("monitor_loss_since").apply();}
    private void clear(){reset(service);}
    private void check(){android.content.SharedPreferences p=Store.prefs(service);if(!p.getBoolean("monitor_enabled",false)){since=-1;clear();return;}boolean on=p.getBoolean("monitor_health_alerts",true);if(MonitorService.connected){since=-1;p.edit().remove("monitor_loss_since").apply();if(p.getBoolean("monitor_loss_reported",false)){p.edit().remove("monitor_loss_reported").apply();if(on)PushService.notice(service,PushService.RESTORED,"Зв’язок із моніторингом відновлено","Статус розетки знову перевірено.");}return;}long now=SystemClock.elapsedRealtime();if(since<0){since=now;p.edit().putLong("monitor_loss_since",System.currentTimeMillis()).apply();}if(on&&now-since>=300000&&!p.getBoolean("monitor_loss_reported",false)&&PushService.notice(service,PushService.LOST,"Втрачено зв’язок із моніторингом","Понад 5 хв без підтвердженого зв’язку. Статус світла невідомий.")){p.edit().putBoolean("monitor_loss_reported",true).apply();}}
}

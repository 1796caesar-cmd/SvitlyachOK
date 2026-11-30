package ua.svitlyachok.app;
import android.content.*;
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent i){if(!Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()))return;ScheduleJob.sync(c);StationService.sync(c);if(Store.prefs(c).getBoolean("monitor_enabled",false)&&TuyaClient.hasSession(c)){try{MonitorService.start(c);}catch(RuntimeException ignored){Store.prefs(c).edit().putString("monitor_status","Відкрийте додаток для запуску моніторингу").apply();}}}
}

package ua.svitlyachok.app;
import android.content.*;
public class ScheduleReminder extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent i){ScheduleJob.reminder(c);}
}

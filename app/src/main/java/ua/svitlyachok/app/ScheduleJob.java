package ua.svitlyachok.app;
import android.app.*;
import android.app.job.*;
import android.content.*;
import android.widget.*;
import android.view.View;
import java.util.*;
/** Android scheduled work, independent of the MQTT service. */
public class ScheduleJob extends JobService {
    static final String ENABLED="outage_background", ERROR="outage_background_error", INTERVAL="outage_background_minutes";
    static final int ID=1903;
    static final String NOTIFY_TOMORROW="outage_notify_tomorrow";
    // New marker: older versions could mark a notification as sent even if another event replaced it.
    private static final String TOMORROW_SENT="outage_tomorrow_sent_v2/";
    // Only actual posted publication/change notices enter schedule history.
    private static boolean scheduleNotice(Context c,String title,String body){
        if(!PushService.notice(c,PushService.SCHEDULE,title,body))return false;
        Store.scheduleNotice(c,title,body);return true;
    }
    // All callers share the same lock to prevent duplicate notifications.
    private static synchronized void notifyTomorrow(Context c,String group,String raw,long now){
        SharedPreferences p=Store.prefs(c);
        if(!p.getBoolean(NOTIFY_TOMORROW,true))return;
        List<OutageSchedule.Window> plan=OutageSchedule.tomorrowPlan(raw,group,now);
        if(plan==null)return;
        long tomorrow=OutageSchedule.tomorrow(now);
        String date=OutageSchedule.day(tomorrow),key=TOMORROW_SENT+group;
        if(date.equals(p.getString(key,"")))return;
        // Format in Kyiv, even if the device is set to another time zone.
        java.text.SimpleDateFormat dateFormat=new java.text.SimpleDateFormat("dd.MM.yyyy",Locale.ROOT);
        dateFormat.setTimeZone(TimeZone.getTimeZone("Europe/Kyiv"));
        String label=dateFormat.format(new Date(tomorrow));
        String body=label+" · підчерга "+group+"\n"+describe(plan);
        if(scheduleNotice(c,"Опубліковано графік на завтра",body))
            p.edit().putString(key,date).apply();
    }
    private static synchronized void notifyCachedTomorrow(Context c){
        SharedPreferences p=Store.prefs(c);
        String group=p.getString("outage_group",""),raw=p.getString("outage_cache_json","");
        if(!OutageSchedule.valid(group)||!group.equals(p.getString("outage_cache_group",""))||!OutageSchedule.trusted(raw))return;
        long now=System.currentTimeMillis();
        notifyTomorrow(c,group,raw,now);
    }
    static final String RETRY_AT="outage_retry_at";
    private static final int RETRY_ID=1905;
    private static final long RETRY_MS=60000L;
    private static final Object jobLock=new Object();
    private static long queuedDue;
    private static final java.util.concurrent.atomic.AtomicBoolean fetching=new java.util.concurrent.atomic.AtomicBoolean();
    private static final java.util.concurrent.atomic.AtomicBoolean recoveryRequested=new java.util.concurrent.atomic.AtomicBoolean();
    private final java.util.concurrent.ConcurrentHashMap<Integer,java.util.concurrent.atomic.AtomicBoolean> runs=new java.util.concurrent.ConcurrentHashMap<>();
    static int interval(Context c){int n=Store.prefs(c).getInt(INTERVAL,15);return n==30||n==60?n:15;}
    private static boolean enabled(Context c){SharedPreferences p=Store.prefs(c);return p.getBoolean(ENABLED,false)&&OutageSchedule.valid(p.getString("outage_group",""));}
    private static long nextDue(Context c){SharedPreferences p=Store.prefs(c);long retry=p.getLong(RETRY_AT,0);if(retry>0)return retry;long now=System.currentTimeMillis();String group=p.getString("outage_group","");if(!group.equals(p.getString("outage_cache_group",""))||!OutageSchedule.hasCurrentDay(p.getString("outage_cache_json",""),group,now)||!OutageSchedule.trusted(p.getString("outage_cache_json","")))return now;return p.getLong("outage_cache_fetched",0)+interval(c)*60000L;}
    private static void queueRetry(Context c,long delay,boolean replace){
        if(!enabled(c))return;
        synchronized(jobLock){
            JobScheduler js=c.getSystemService(JobScheduler.class);long due=System.currentTimeMillis()+delay;
            if(!replace&&js.getPendingJob(RETRY_ID)!=null&&(queuedDue==0||queuedDue<=due+1000))return;
            try{if(js.schedule(new JobInfo.Builder(RETRY_ID,new ComponentName(c,ScheduleJob.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setMinimumLatency(Math.max(0,delay)).build())==JobScheduler.RESULT_SUCCESS)queuedDue=due;}catch(RuntimeException ignored){}
        }
    }
    static void sync(Context c){
        SharedPreferences p=Store.prefs(c);JobScheduler js=c.getSystemService(JobScheduler.class);
        notifyCachedTomorrow(c);
        if(!enabled(c)){js.cancel(ID);js.cancel(RETRY_ID);p.edit().remove(RETRY_AT).apply();recoveryRequested.set(false);reminder(c);return;}
        JobInfo existing=js.getPendingJob(ID);long ms=interval(c)*60000L;
        if(existing==null||existing.getIntervalMillis()!=ms){try{int result=js.schedule(new JobInfo.Builder(ID,new ComponentName(c,ScheduleJob.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setPeriodic(ms).build());if(result!=JobScheduler.RESULT_SUCCESS)p.edit().putString(ERROR,"Android не запланував оновлення графіка").apply();}catch(RuntimeException e){p.edit().putString(ERROR,"Android не дозволив фонове оновлення графіка").apply();}}
        long now=System.currentTimeMillis(),due=nextDue(c);queueRetry(c,Math.max(0,due-now),false);
        reminder(c);
    }
    private static String reason(Exception e){String message=e.getMessage();return message==null?e.getClass().getSimpleName():message.replaceAll("https?://\\S+","[адреса]");}
    static void failed(Context c,String group,String message){
        SharedPreferences p=Store.prefs(c);if(!group.equals(p.getString("outage_group","")))return;
        SharedPreferences.Editor edit=p.edit().putString(ERROR,message);if(enabled(c))edit.putLong(RETRY_AT,System.currentTimeMillis()+RETRY_MS);edit.apply();
    }
    static void manualFailed(Context c,String group,String message){failed(c,group,message);if(enabled(c)&&Store.prefs(c).getLong(RETRY_AT,0)>0)queueRetry(c,RETRY_MS,false);}
    private static void refresh(Context c,java.util.function.BooleanSupplier cancelled){
        if(!enabled(c)||cancelled.getAsBoolean()||!fetching.compareAndSet(false,true))return;
        try{
            boolean force=recoveryRequested.getAndSet(false);
            if(!force&&System.currentTimeMillis()<nextDue(c))return;
            String group=Store.prefs(c).getString("outage_group","");long started=System.currentTimeMillis();
            try{String raw=OutageSchedule.download(group);synchronized(ScheduleJob.class){if(!cancelled.getAsBoolean()&&enabled(c)&&Store.prefs(c).getLong("outage_cache_fetched",0)<=started)accept(c,group,raw);}}
            catch(Exception e){synchronized(ScheduleJob.class){if(!cancelled.getAsBoolean()&&Store.prefs(c).getLong("outage_cache_fetched",0)<=started)failed(c,group,"Не вдалося оновити графік: "+reason(e));}}
        }finally{fetching.set(false);}
    }
    // While the user-enabled foreground monitor is running, do not wait for Android's
    // inexact periodic JobScheduler window. Keep JobScheduler as a process/Doze fallback.
    static void refreshFromMonitor(Context c,boolean recovered){
        if(!enabled(c))return;
        if(recovered)recoveryRequested.set(true);
        refresh(c,()->Thread.currentThread().isInterrupted());
        if(!fetching.get()){long due=nextDue(c);queueRetry(c,Math.max(1000,due-System.currentTimeMillis()),false);}
    }
    @Override public boolean onStartJob(JobParameters params){
        java.util.concurrent.atomic.AtomicBoolean cancelled=new java.util.concurrent.atomic.AtomicBoolean();
        runs.put(params.getJobId(),cancelled);
        new Thread(()->{
            try{refresh(this,cancelled::get);}finally{
                new android.os.Handler(getMainLooper()).post(()->{
                    if(!runs.remove(params.getJobId(),cancelled)||cancelled.get())return;
                    jobFinished(params,false);
                    long due=nextDue(this);
                    queueRetry(this,Math.max(1000,due-System.currentTimeMillis()),params.getJobId()==RETRY_ID);
                });
            }
        },"schedule-background").start();return true;
    }
    @Override public boolean onStopJob(JobParameters p){java.util.concurrent.atomic.AtomicBoolean cancelled=runs.remove(p.getJobId());if(cancelled!=null)cancelled.set(true);return enabled(this);}
    static String signature(List<OutageSchedule.Window> list){StringBuilder b=new StringBuilder();for(OutageSchedule.Window w:list)b.append(w.from).append('-').append(w.to).append(w.tentative?'?':'!').append(';');return b.toString();}
    static String describe(List<OutageSchedule.Window> list){if(list.isEmpty())return "Відключень немає";ArrayList<String> x=new ArrayList<>();for(OutageSchedule.Window w:list)x.add(OutageSchedule.clock(w.from)+"–"+OutageSchedule.clock(w.to)+(w.tentative?" (?)":""));return android.text.TextUtils.join(", ",x);}
    // Persistent per-date baseline and pending signature. Only two matching successful
    // observations can trigger a change; metadata and source migration never do.
    private static void observe(Context c,String group,String raw,long date,long now){
        SharedPreferences p=Store.prefs(c);List<OutageSchedule.Window> plan;
        try{plan=OutageSchedule.parseDate(raw,group,date,false);}catch(Exception ignored){return;}
        String key="outage_single_v1/"+OutageSchedule.day(date)+"/"+group+"/";
        String sig=signature(plan),body=describe(plan),baseline=p.getString(key+"base",null);
        SharedPreferences.Editor e=p.edit();
        if(baseline==null||!p.getBoolean("outage_notify_change",false)){
            e.putString(key+"base",sig).putString(key+"body",body).remove(key+"pending").apply();return;
        }
        if(sig.equals(baseline)){e.remove(key+"pending").apply();return;}
        if(!sig.equals(p.getString(key+"pending",null))){e.putString(key+"pending",sig).apply();return;}
        String dayLabel=OutageSchedule.day(date).equals(OutageSchedule.day(now))?"Сьогодні":"Завтра";
        if(scheduleNotice(c,"Графік відключень змінено",dayLabel+", "+TimelinePanel.fmt(date,"dd.MM.yyyy")+" · підчерга "+group+"\nБуло: "+p.getString(key+"body","")+"\nСтало: "+body))
            e.putString(key+"base",sig).putString(key+"body",body).remove(key+"pending").apply();
    }
    static synchronized void accept(Context c,String group,String raw){
        SharedPreferences p=Store.prefs(c);if(!group.equals(p.getString("outage_group","")))return;long now=System.currentTimeMillis();
        if(!OutageSchedule.trusted(raw)||!OutageSchedule.hasCurrentDay(raw,group,now)){failed(c,group,"Немає актуального графіка");return;}
        String previous=group.equals(p.getString("outage_cache_group",""))?p.getString("outage_cache_json",""):"";
        long oldRevision=OutageSchedule.revision(previous),newRevision=OutageSchedule.revision(raw);
        if(OutageSchedule.trusted(previous)&&oldRevision>0&&newRevision<oldRevision){failed(c,group,"Джерело повернуло старішу версію графіка");return;}
        String merged;
        try{merged=OutageSchedule.preserveMissing(raw,previous,group,now);}catch(Exception ex){failed(c,group,"Не вдалося обробити графік");return;}
        long previousFetched=p.getLong("outage_cache_fetched",0L);
        if(previousFetched>0&&OutageSchedule.trusted(previous))PlanArchive.save(c,group,previous,previousFetched);
        PlanArchive.save(c,group,merged,now);
        p.edit().putString("outage_cache_json",merged).putString("outage_cache_group",group).putLong("outage_cache_fetched",now).remove(ERROR).remove(RETRY_AT).apply();
        notifyTomorrow(c,group,raw,now);
        observe(c,group,raw,now,now);
        observe(c,group,raw,OutageSchedule.tomorrow(now),now);
        // Remove obsolete notification baselines without touching today's/tomorrow's.
        String cutoff="outage_single_v1/"+OutageSchedule.day(TimelinePanel.plus(TimelinePanel.dayStart(now),-2));
        SharedPreferences.Editor clean=p.edit();for(String key:p.getAll().keySet())if(key.startsWith("outage_single_v1/")&&key.compareTo(cutoff)<0)clean.remove(key);clean.apply();
        reminder(c);
    }
    static int lead(Context c){int n=Store.prefs(c).getInt("outage_remind_minutes",15);return n==30||n==60?n:15;}
    static long atMinute(int minute,long now){Calendar cal=Calendar.getInstance(TimeZone.getTimeZone("Europe/Kyiv"));cal.setTimeInMillis(now);cal.set(Calendar.HOUR_OF_DAY,0);cal.set(Calendar.MINUTE,0);cal.set(Calendar.SECOND,0);cal.set(Calendar.MILLISECOND,0);cal.add(Calendar.MINUTE,minute);return cal.getTimeInMillis();}
    static synchronized void reminder(Context c){AlarmManager am=c.getSystemService(AlarmManager.class);PendingIntent pi=PendingIntent.getBroadcast(c,1904,new Intent(c,ScheduleReminder.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);am.cancel(pi);SharedPreferences p=Store.prefs(c);if(!p.getBoolean("outage_remind",false))return;String group=p.getString("outage_group","");if(!group.equals(p.getString("outage_cache_group",""))||!OutageSchedule.trusted(p.getString("outage_cache_json","")))return;long now=System.currentTimeMillis();try{for(OutageSchedule.Window w:OutageSchedule.parse(p.getString("outage_cache_json",""),group,now)){if(w.tentative)continue;long start=atMinute(w.from,now),when=start-lead(c)*60000L;String key=OutageSchedule.day(now)+"/"+group+"/"+w.from;String dayKey=OutageSchedule.day(now)+"/"+group;Set<String> sent=dayKey.equals(p.getString("outage_reminder_day",""))?new HashSet<>(p.getStringSet("outage_reminder_sent",Collections.emptySet())):new HashSet<>();if(start<=now||sent.contains(key))continue;if(when<=now){sent.add(key);p.edit().putString("outage_reminder_day",dayKey).putStringSet("outage_reminder_sent",sent).apply();PushService.notice(c,PushService.SCHEDULE,"Наближається планове відключення",OutageSchedule.clock(w.from)+"–"+OutageSchedule.clock(w.to)+" · приблизно через "+Math.max(1,(start-now+59999)/60000)+" хв");continue;}am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,when,pi);break;}}catch(Exception ignored){}}
    static void settings(MainActivity a,LinearLayout form){SharedPreferences p=Store.prefs(a);Switch enabled=new Switch(a);enabled.setText("Фонове оновлення графіка");enabled.setTextColor(a.WHITE);enabled.setChecked(p.getBoolean(ENABLED,false));a.add(form,enabled,10);LinearLayout options=a.vertical();a.add(form,options,0);options.setVisibility(enabled.isChecked()?View.VISIBLE:View.GONE);enabled.setOnCheckedChangeListener((v,on)->{p.edit().putBoolean(ENABLED,on).apply();options.setVisibility(on?View.VISIBLE:View.GONE);sync(a);});TextView choice=a.button("Кожні "+interval(a)+" хв  ▾",false,()->{});a.add(options,choice,6);choice.setOnClickListener(v->new AlertDialog.Builder(a).setTitle("Інтервал оновлення").setItems(new String[]{"15 хв","30 хв","60 хв"},(d,i)->{p.edit().putInt(INTERVAL,new int[]{15,30,60}[i]).apply();choice.setText("Кожні "+interval(a)+" хв  ▾");sync(a);}).show());a.toggle(options,"Сповіщати про зміну графіка","outage_notify_change",false);a.add(options,a.text("Android може відкласти фоновий запит; зміни залежать від джерела графіка.",12,a.MUTED,false),4);Switch tomorrow=new Switch(a);tomorrow.setText("Сповіщати про графік на завтра");tomorrow.setTextSize(16);tomorrow.setTextColor(a.WHITE);tomorrow.setChecked(p.getBoolean(NOTIFY_TOMORROW,true));tomorrow.setOnCheckedChangeListener((v,on)->{p.edit().putBoolean(NOTIFY_TOMORROW,on).apply();if(on)notifyCachedTomorrow(a);});a.add(form,tomorrow,10);Switch remind=new Switch(a);remind.setText("Попереджати про відключення");remind.setTextColor(a.WHITE);remind.setChecked(p.getBoolean("outage_remind",false));a.add(form,remind,8);TextView before=a.button("За "+lead(a)+" хв  ▾",false,()->{});a.add(form,before,5);before.setVisibility(remind.isChecked()?View.VISIBLE:View.GONE);remind.setOnCheckedChangeListener((v,on)->{p.edit().putBoolean("outage_remind",on).apply();before.setVisibility(on?View.VISIBLE:View.GONE);reminder(a);});before.setOnClickListener(v->new AlertDialog.Builder(a).setTitle("За скільки попереджати").setItems(new String[]{"15 хв","30 хв","60 хв"},(d,i)->{p.edit().putInt("outage_remind_minutes",new int[]{15,30,60}[i]).apply();before.setText("За "+lead(a)+" хв  ▾");reminder(a);}).show());}
}

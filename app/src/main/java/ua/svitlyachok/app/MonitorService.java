package ua.svitlyachok.app;

import android.app.*;
import android.content.*;
import android.os.*;
import android.net.*;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.json.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public class MonitorService extends Service {
    private volatile boolean stopped;
    private final SecondaryVoltage secondary=new SecondaryVoltage(this);
    private volatile long lastConfirmedAt;
    // Cached state of the ongoing notification. The watchdog reuses its
    // existing timer; recalculating the estimate never contacts the station.
    private long shadeForecastMinute=-1,unknownCheckAt=-1;
    private boolean unknownWasEnabled,unknownWasLive;
    private boolean shadeOutage,shadeAutonomy;
    private Thread worker;
    private final MonitorWatchdog watchdog=new MonitorWatchdog(this);
    private volatile MqttClient client;
    static final String MQTT_OK="mqtt_last_success", REST_OK="tuya_last_success", REST_ERROR="tuya_last_error", REST_RETRY="tuya_retry_at", MQTT_RETRY="mqtt_retry_at";
    private static final long REST_RETRY_MS=30000L;
    private final AtomicLong networkEpoch=new AtomicLong();
    private final Object retryLock=new Object();
    private Network defaultNetwork;
    private boolean networkValidated;
    private ConnectivityManager.NetworkCallback networkCallback;
    private final ScheduledExecutorService scheduleExecutor=Executors.newSingleThreadScheduledExecutor(r->new Thread(r,"schedule-monitor"));
    private void networkChanged(boolean available){
        synchronized(retryLock){networkEpoch.incrementAndGet();retryLock.notifyAll();}
        if(available&&!stopped)try{scheduleExecutor.execute(()->ScheduleJob.refreshFromMonitor(this,true));}catch(RejectedExecutionException ignored){}
    }
    private void watchNetwork(){
        ConnectivityManager cm=getSystemService(ConnectivityManager.class);
        if(cm==null)return;
        defaultNetwork=cm.getActiveNetwork();NetworkCapabilities caps=defaultNetwork==null?null:cm.getNetworkCapabilities(defaultNetwork);
        networkValidated=caps!=null&&caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        networkCallback=new ConnectivityManager.NetworkCallback(){
            @Override public void onAvailable(Network n){if(!n.equals(defaultNetwork)){defaultNetwork=n;networkValidated=false;networkChanged(true);}}
            @Override public void onLost(Network n){if(n.equals(defaultNetwork)){defaultNetwork=null;networkValidated=false;networkChanged(false);}}
            @Override public void onCapabilitiesChanged(Network n,NetworkCapabilities c){if(!n.equals(defaultNetwork))return;boolean validated=c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);boolean recovered=validated&&!networkValidated;networkValidated=validated;if(recovered)networkChanged(true);}
        };
        try{cm.registerDefaultNetworkCallback(networkCallback);}catch(RuntimeException e){networkCallback=null;}
    }
    private void checkNetwork(long epoch)throws java.io.IOException{if(networkEpoch.get()!=epoch)throw new java.io.IOException("Мережа змінилася");}
    private void restSuccess(){Store.prefs(this).edit().putLong(REST_OK,System.currentTimeMillis()).remove(REST_ERROR).remove(REST_RETRY).apply();}
    private void restFailure(Exception e){String reason=e.getMessage();Store.prefs(this).edit().putString(REST_ERROR,reason==null?e.getClass().getSimpleName():reason.replaceAll("https?://\\S+","[адреса]")).putLong(REST_RETRY,System.currentTimeMillis()+REST_RETRY_MS).apply();}
    private void mqttSuccess(){Store.prefs(this).edit().putLong(MQTT_OK,System.currentTimeMillis()).remove(MQTT_RETRY).apply();}
    static final String CHANNEL="monitor_status";
    static volatile boolean connected=false;
    // Raw transport state is separate from the debounced status shown to the user.
    static volatile boolean visibleConnected=false;
    private final Handler graceHandler=new Handler(Looper.getMainLooper());
    private final ConnectionGrace grace=new ConnectionGrace();
    private String pendingStatus="Очікуємо відновлення зв’язку";
    private final Runnable graceExpired=this::refreshGrace;
    static final AtomicBoolean checkRequested=new AtomicBoolean(false);
    static final int[] BACKUP_SECONDS={30,60,120,180,300,600,900,1800,3600};
    static final int DEFAULT_BACKUP_SECONDS=300;
    static final String BACKUP_INTERVAL_KEY="tuya_backup_interval_seconds";
    static int backupSeconds(Context c){
        int value=Store.prefs(c).getInt(BACKUP_INTERVAL_KEY,DEFAULT_BACKUP_SECONDS);
        for(int allowed:BACKUP_SECONDS)if(value==allowed)return value;
        return DEFAULT_BACKUP_SECONDS;
    }
    static void requestCheck(){checkRequested.set(true);}
    private static final AtomicBoolean voltageRequested=new AtomicBoolean(false);
    private final ExecutorService voltageExecutor=Executors.newSingleThreadExecutor(r->new Thread(r,"tuya-voltage"));
    static volatile boolean voltageBusy=false;
    static volatile long voltageRequestAt=0;
    static volatile long voltageFinishedAt=0;
    static volatile String voltageResult="";
    static synchronized void requestVoltage(){SecondaryVoltage.manualRequest();if(voltageBusy||voltageRequested.get())return;voltageRequestAt=SystemClock.elapsedRealtime();voltageResult="";voltageRequested.set(true);}
    static synchronized boolean voltagePending(){if(voltageRequested.get()&&SystemClock.elapsedRealtime()-voltageRequestAt>60000L){voltageRequested.set(false);voltageResult="Немає зв’язку з Tuya";voltageFinishedAt=SystemClock.elapsedRealtime();}return voltageRequested.get()||voltageBusy;}
    static synchronized boolean beginVoltage(boolean automatic){voltagePending();if(voltageBusy)return false;if(!voltageRequested.getAndSet(false)&&!automatic)return false;voltageBusy=true;return true;}
    static synchronized void finishVoltage(String result){voltageResult=result;voltageFinishedAt=SystemClock.elapsedRealtime();voltageBusy=false;}
    private boolean readVoltage(String id,JSONObject device,long now){return voltage.reportPair(this,id,device.opt("status"),device.opt("dps"),now,false);}
    private String acceptVoltageSnapshot(String id,JSONObject device,long requestedAt) throws Exception {
        if(!active(id))return "Моніторинг зупинено";
        if(Math.max(Voltage.received(this,id),Power.received(this,id))>requestedAt)return "";
        if(!device.getBoolean("online")){Power.invalidate(this,id,System.currentTimeMillis(),false);return "Розетка офлайн";}
        ArrayList<Store.Event> events=Store.events(this);
        if(events.isEmpty()||!events.get(events.size()-1).online)return "Розетка офлайн"; // A newer MQTT or backup report arrived while REST was in flight.
        return readVoltage(id,device,System.currentTimeMillis())?"":"Tuya не повернула нових даних напруги";
    }
    String shortTime(long t){return new SimpleDateFormat("HH:mm:ss",new Locale("uk","UA")).format(new Date(t));}
    private Voltage.Decoder voltage=new Voltage.Decoder();
    boolean snapshot(TuyaClient api,String id,String owner,long epoch) throws Exception {
        JSONObject device=api.deviceSnapshot(id,owner);checkNetwork(epoch);boolean on=device.getBoolean("online");restSuccess();
        if(!active(id))return false;
        long now=System.currentTimeMillis();record(id,on,now,true);
        boolean read=on&&readVoltage(id,device,now);if(!on)Voltage.unavailable(this);
        status("MQTT підключено · перевірка Tuya: "+(on?"онлайн":"офлайн")+" · "+shortTime(now),true);
        return read;
    }
    static void start(Context c){c.startForegroundService(new Intent(c,MonitorService.class));}
    static void stop(Context c){c.stopService(new Intent(c,MonitorService.class));}
    @Override public IBinder onBind(Intent i){return null;}
    // Some Android skins replace the small status icon with the app logo in the shade.
    // Include a real large icon and a text symbol as independent fallbacks.
    private Bitmap shadeSun(int resource,int color){
        int size=Math.max(48,Math.round(48*getResources().getDisplayMetrics().density));
        Drawable d=getDrawable(resource).mutate();
        d.setTint(color);
        Bitmap bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        int pad=size/12;
        d.setBounds(pad,pad,size-pad,size-pad);
        d.draw(new Canvas(bitmap));
        return bitmap;
    }
    synchronized Notification note(boolean live, boolean checking){
        PendingIntent pi=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        String title=checking?"Перевіряємо статус…":"Статус світла невідомий";
        String body=checking?"":"Очікуємо відновлення зв’язку";
        int icon=R.drawable.ic_sun_unknown;
        int accent=0xff9db3cc;
        shadeOutage=false;
        shadeAutonomy=Autonomy.enabled(this);
        shadeForecastMinute=System.currentTimeMillis()/60000L;
        if(live){
            ArrayList<Store.Event> events=Store.events(this);
            if(!events.isEmpty()){
                Store.Event last=events.get(events.size()-1);
                title=last.online?"☀ Світло є":"☀̸ Світла немає";
                icon=last.online?R.drawable.ic_sun_on:R.drawable.ic_sun_off;
                accent=last.online?0xffffd324:0xff9db3cc;
                SimpleDateFormat clock=new SimpleDateFormat("HH:mm",new Locale("uk","UA"));
                if(last.online){
                    body="Станом на "+clock.format(new Date(lastConfirmedAt>0?lastConfirmedAt:System.currentTimeMillis()));
                }else{
                    shadeOutage=true;
                    // Keep the detected outage time, rather than the time of
                    // the latest backup check. Use two short visible lines.
                    title+=" "+clock.format(new Date(last.time));
                    body="";
                    if(shadeAutonomy&&Store.prefs(this).getBoolean("monitor_enabled",false)){
                        AutonomyForecast.Result forecast=AutonomyForecast.current(this);
                        if(forecast!=null&&forecast.estimate.known())
                            body="Станція ≈ "+Math.round(forecast.estimate.percent)+"%";
                    }
                }
            }
        }
        return new Notification.Builder(this,CHANNEL).setSmallIcon(icon).setLargeIcon(shadeSun(icon,accent)).setColor(accent)
                .setContentTitle(title).setContentText(body).setContentIntent(pi)
                .setShowWhen(false).setOngoing(true).setOnlyAlertOnce(true).build();
    }
    // No new service, alarm, or polling. During a confirmed outage, refresh
    // the local calculation once per minute (or when Autonomy is toggled).
    synchronized void refreshShadeForecast(){
        if(stopped)return;
        boolean enabled=Autonomy.enabled(this),monitor=Store.prefs(this).getBoolean("monitor_enabled",false);
        long minute=System.currentTimeMillis()/60000L;
        if(visibleConnected&&shadeOutage&&monitor&&(enabled!=shadeAutonomy||(enabled&&minute!=shadeForecastMinute))){
            if(enabled)AutonomyForecast.sync(this);
            getSystemService(NotificationManager.class).notify(1901,note(true,false));
        }
        // Same watchdog, local calculation only; also check while mains is on.
        long elapsed=SystemClock.elapsedRealtime();
        boolean feature=enabled&&monitor;
        if(unknownCheckAt<0||elapsed-unknownCheckAt>=60_000L||feature!=unknownWasEnabled||visibleConnected!=unknownWasLive){
            unknownCheckAt=elapsed;unknownWasEnabled=feature;unknownWasLive=visibleConnected;
            AutonomyForecast.checkUnknown(this);
        }
    }
    private void publishStatus(String s,boolean live){
        visibleConnected=live;
        StationRecharge.coverage(this,live);
        Store.prefs(this).edit().putString("monitor_status",s).apply();
        AutonomyForecast.sync(this);
        AutonomyForecast.checkUnknown(this);
        getSystemService(NotificationManager.class).notify(1901,note(live,false));
    }
    private void commitLoss(){
        if(grace.visible && grace.expired(SystemClock.elapsedRealtime())){
            long from=grace.lossWall;
            grace.hide();
            TimelinePanel.coverageAt(this,false,from);
            publishStatus(pendingStatus,false);
        }
    }
    synchronized void refreshGrace(){
        if(stopped||connected)return;
        commitLoss();
        graceHandler.removeCallbacks(graceExpired);
        if(grace.visible && grace.pending())graceHandler.postDelayed(graceExpired,Math.max(1L,grace.remaining(SystemClock.elapsedRealtime())));
    }
    synchronized void status(String s,boolean live){
        if(stopped)return;
        long elapsed=SystemClock.elapsedRealtime(),now=System.currentTimeMillis();
        if(live){
            // If Android delayed the timer, preserve a real long gap before recovery.
            commitLoss();
            connected=true;lastConfirmedAt=now;grace.confirm();
            graceHandler.removeCallbacks(graceExpired);
            TimelinePanel.coverage(this,true);publishStatus(s,true);
        }else{
            connected=false;pendingStatus=s;grace.lose(elapsed,now);
            if(grace.visible)refreshGrace();
            else {TimelinePanel.coverage(this,false);publishStatus(s,false);}
        }
    }
    @Override public int onStartCommand(Intent i,int flags,int id){NotificationChannel ch=new NotificationChannel(CHANNEL,"Фоновий моніторинг",NotificationManager.IMPORTANCE_LOW);ch.setSound(null,null);getSystemService(NotificationManager.class).createNotificationChannel(ch);startForeground(1901,worker==null?note(false,true):note(visibleConnected,false));if(!Store.prefs(this).getBoolean("monitor_enabled",false)||!TuyaClient.hasSession(this)||Store.prefs(this).getString("device_id","").isEmpty()){stopSelf();return START_NOT_STICKY;}if(worker==null){StationRecharge.requestHistory(this,false);Voltage.clearCurrent(this);TimelinePanel.begin(this);stopped=false;watchNetwork();secondary.start();scheduleExecutor.scheduleWithFixedDelay(()->ScheduleJob.refreshFromMonitor(this,false),0,5,TimeUnit.SECONDS);worker=new Thread(this::loop,"tuya-monitor");worker.start();watchdog.start();}return START_STICKY;}
    boolean active(String id){return !stopped&&Store.prefs(this).getBoolean("monitor_enabled",false)&&id.equals(Store.prefs(this).getString("device_id",""));}
    static String outageDuration(long ms){
        long minutes=Math.max(0L,ms)/60000L;
        if(minutes==0)return "менше 1 хв";
        long hours=minutes/60L;
        return hours==0?minutes+" хв":hours+" год "+(minutes%60L)+" хв";
    }
    void record(String id,boolean online,long t,boolean snapshot){
        if(!active(id))return;
        ArrayList<Store.Event> a=Store.events(this);
        Store.Event last=a.isEmpty()?null:a.get(a.size()-1);
        if(last!=null&&(last.online==online||t<last.time))return;
        if(!online){Power.invalidate(this,id,t,false);Voltage.unavailable(this);}
        Store.add(this,t,online,snapshot);
        StationRecharge.grid(this,id,online,t);
        if(last==null)return;
        String body=online?"Світла не було: "+((last.snapshot||snapshot)&&t-last.time>=60000L?"приблизно ":"")+outageDuration(t-last.time):"";
        PushService.notice(this,online?PushService.ON:PushService.OFF,online?"🟢 Світло з’явилося":"🔴 Світло зникло",body);
    }
    void loop(){int delay=3;while(!stopped){String id=Store.prefs(this).getString("device_id","");if(!active(id))break;MqttClient mc=null;Future<JSONObject> voltageFuture=null;long voltageStartedAt=0L;long epoch=networkEpoch.get();boolean restStage=true;try{Store.prefs(this).edit().remove(MQTT_RETRY).remove(REST_RETRY).apply();status("Підключення до Tuya…",false);TuyaClient api=new TuyaClient(this);JSONObject cfg=api.mqtt();checkNetwork(epoch);restSuccess();restStage=false;URI uri=URI.create(cfg.getString("url"));if(!"ssl".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getPort()<1)throw new IllegalStateException("Tuya не надала захищений MQTT");
        BlockingQueue<JSONObject> queue=new LinkedBlockingQueue<>(256);CountDownLatch lost=new CountDownLatch(1);
        mc=new MqttClient("ssl://"+uri.getHost()+":"+uri.getPort(),cfg.getString("clientId"),new MemoryPersistence());client=mc;mc.setTimeToWait(20000L);
        mc.setCallback(new MqttCallback(){public void connectionLost(Throwable t){lost.countDown();}public void deliveryComplete(IMqttDeliveryToken t){}public void messageArrived(String topic,MqttMessage message){try{JSONObject m=new JSONObject(new String(message.getPayload(),StandardCharsets.UTF_8));int protocol=m.optInt("protocol");if(protocol==4){JSONObject d=m.optJSONObject("data");if(d!=null){if(id.equals(d.optString("devId")))queue.offer(m);else if(secondary.active(d.optString("devId")))secondary.enqueue(m,d);}}
            else if(protocol==20||protocol==1001){JSONObject d=m.optJSONObject("data");JSONObject biz=d==null?null:d.optJSONObject("bizData");String target=biz==null?"":biz.optString("devId");if(secondary.active(target))secondary.enqueue(m,d);else if((target.isEmpty()||id.equals(target))&&!queue.offer(m))lost.countDown();}}catch(Exception ignored){}}});
        MqttConnectOptions opt=new MqttConnectOptions();opt.setCleanSession(true);opt.setAutomaticReconnect(false);opt.setConnectionTimeout(20);opt.setKeepAliveInterval(60);opt.setUserName(cfg.getString("username"));opt.setPassword(cfg.getString("password").toCharArray());opt.setHttpsHostnameVerificationEnabled(true);mc.connect(opt);checkNetwork(epoch);
        JSONObject topics=cfg.getJSONObject("topic");String owner=Store.prefs(this).getString("tuya_owner","");String ownerTopic=topics.getJSONObject("ownerId").getString("sub").replace("{ownerId}",owner);mc.subscribe(ownerTopic,0);
        // Device reports may use either suffix; owner topic carries online/offline business events.
        String deviceTopic=topics.getJSONObject("devId").getString("sub").replace("{devId}",id);
        voltage=new Voltage.Decoder();boolean local=false;try{JSONObject strategy=(JSONObject)api.get("/v1.0/m/life/devices/"+TuyaClient.enc(id)+"/status",null);voltage.configure(strategy);JSONArray rel=strategy.optJSONArray("dpStatusRelationDTOS");if(rel!=null){local=true;for(int j=0;j<rel.length();j++)if(!rel.getJSONObject(j).optBoolean("supportLocal")){local=false;break;}}}catch(Exception ignored){}
        try{mc.subscribe(deviceTopic+(local?"/pen":"/sta"),0);}catch(MqttException ignored){}
        try{mc.subscribe(deviceTopic+(local?"/sta":"/pen"),0);}catch(MqttException ignored){}

        // Subscribe before the initial REST snapshot so subsequent changes are not missed.
        checkNetwork(epoch);mqttSuccess();restStage=true;snapshot(api,id,owner,epoch);restStage=false;delay=3;
        long restRetryAt=0L;
        long lastCheck=SystemClock.elapsedRealtime();
        long lastTokenCheck=lastCheck;
        long lastVoltageCheck=lastCheck;
        boolean backupWasEnabled=Store.prefs(this).getBoolean("tuya_backup_check",false);
        long expires=SystemClock.elapsedRealtime()+Math.max(30,cfg.optLong("expireTime",7200)-60)*1000L;
        while(active(id)&&mc.isConnected()&&lost.getCount()>0&&networkEpoch.get()==epoch&&SystemClock.elapsedRealtime()<expires){
            secondary.requestSubscriptions(mc,topics,owner);
            JSONObject m=queue.poll(2,TimeUnit.SECONDS);
            checkNetwork(epoch);
            if(m!=null){
                JSONObject data=m.optJSONObject("data");
                if(data!=null){
                    if(m.optInt("protocol")==4&&id.equals(data.optString("devId"))){
                        ArrayList<Store.Event> readings=Store.events(this);
                        if(!readings.isEmpty()&&readings.get(readings.size()-1).online){long t=m.optLong("t",System.currentTimeMillis());voltage.reportPair(this,id,data.opt("status"),data.opt("dps"),t,true);}
                    }
                    JSONObject biz=data.optJSONObject("bizData");String code=data.optString("bizCode");
                    boolean isOn="online".equals(code)||"deviceOnline".equals(code),isOff="offline".equals(code)||"deviceOffline".equals(code);
                    if(biz!=null&&id.equals(biz.optString("devId"))&&(isOn||isOff)){
                        long t=biz.optLong("time",data.optLong("t",data.optLong("ts",m.optLong("t",0))));
                        if(t>0&&t<100000000000L)t*=1000L;
                        long now=System.currentTimeMillis();boolean approximate=t<=0||t>now+60000;
                        if(approximate)t=now;
                        ArrayList<Store.Event> events=Store.events(this);Store.Event last=events.isEmpty()?null:events.get(events.size()-1);
                        if(last!=null&&t<=last.time){
                            // A queued event can precede our initial snapshot. Verify rather than overwrite with stale data.
                            if(last.online!=isOn&&restRetryAt==0){try{snapshot(api,id,owner,epoch);}catch(Exception e){restFailure(e);restRetryAt=SystemClock.elapsedRealtime()+REST_RETRY_MS;}}
                        }else{
                            record(id,isOn,t,approximate);mqttSuccess();
                            status("MQTT · подія "+(isOn?"онлайн":"офлайн")+" · "+shortTime(now),true);
                        }
                        lastCheck=SystemClock.elapsedRealtime();
                    }
                }
            }
            long elapsed=SystemClock.elapsedRealtime();
            if(elapsed-lastTokenCheck>=60000L){
                if(restRetryAt==0)try{api.maintain();checkNetwork(epoch);}catch(Exception e){restFailure(e);restRetryAt=SystemClock.elapsedRealtime()+REST_RETRY_MS;}
                TimelinePanel.heartbeat(this);lastTokenCheck=SystemClock.elapsedRealtime();
            }
            // Read current preferences on each existing MQTT loop iteration.
            // No service restart, extra timer or background polling when disabled.
            boolean backupEnabled=Store.prefs(this).getBoolean("tuya_backup_check",false);
            if(backupEnabled&&!backupWasEnabled)lastCheck=elapsed;
            backupWasEnabled=backupEnabled;
            long interval=backupSeconds(this)*1000L;
            if((restRetryAt!=0&&elapsed>=restRetryAt)||(restRetryAt==0&&(checkRequested.getAndSet(false)||(backupEnabled&&elapsed-lastCheck>=interval)))){
                checkRequested.set(false);
                try{boolean read=snapshot(api,id,owner,epoch);restRetryAt=0;lastCheck=SystemClock.elapsedRealtime();if(read)lastVoltageCheck=lastCheck;}
                catch(Exception e){restFailure(e);restRetryAt=SystemClock.elapsedRealtime()+REST_RETRY_MS;}
            }
            // Separate executor: frequent voltage requests must not block MQTT event handling.
            if(voltageFuture!=null&&voltageFuture.isDone()){
                String result="";
                try{JSONObject data=voltageFuture.get();checkNetwork(epoch);result=acceptVoltageSnapshot(id,data,voltageStartedAt);if(restRetryAt==0)restSuccess();}catch(InterruptedException e){throw e;}catch(Exception e){result="Не вдалося отримати напругу";if(restRetryAt==0){restFailure(e);restRetryAt=SystemClock.elapsedRealtime()+REST_RETRY_MS;}}
                finally{voltageFuture=null;finishVoltage(result);}
            }
            int voltageInterval=Voltage.interval(this);
            long voltageElapsed=SystemClock.elapsedRealtime();
            ArrayList<Store.Event> voltageEvents=Store.events(this);
            boolean socketOnline=!voltageEvents.isEmpty()&&voltageEvents.get(voltageEvents.size()-1).online;
            if(restRetryAt==0&&voltageFuture==null&&beginVoltage(socketOnline&&voltageInterval>0&&voltageElapsed-lastVoltageCheck>=voltageInterval*1000L)){
                lastVoltageCheck=voltageElapsed; // cadence is measured from request start, not REST completion
                voltageStartedAt=System.currentTimeMillis();
                // This request only reads the home snapshot. No changes to outage or coverage history.
                voltageFuture=voltageExecutor.submit(()->api.deviceSnapshot(id,owner));
            }
        }
        }catch(InterruptedException e){break;}catch(Exception e){if(!stopped){if(restStage)restFailure(e);String reason=e instanceof java.io.IOException||e instanceof IllegalStateException?e.getMessage():e.getClass().getSimpleName();status("Немає зв’язку · "+(reason==null?"повтор":reason.replaceAll("https?://\\S+","[адреса]")),false);}}
        finally{if(voltageFuture!=null){voltageFuture.cancel(true);finishVoltage("Перервано зв’язок з Tuya");}if(!stopped&&connected)status("Повторне підключення до Tuya…",false);client=null;if(mc!=null){try{if(mc.isConnected())mc.disconnectForcibly(0,1000);}catch(Exception ignored){}try{mc.close(true);}catch(Exception ignored){}}}
        if(!stopped&&active(id)){
            if(connected)status("Повторне підключення до Tuya…",false);
            long wait=restStage?REST_RETRY_MS:delay*1000L;
            synchronized(retryLock){
                if(networkEpoch.get()==epoch&&!stopped){
                    Store.prefs(this).edit().putLong(MQTT_RETRY,System.currentTimeMillis()+wait).apply();
                    long until=SystemClock.elapsedRealtime()+wait;
                    try{while(!stopped&&networkEpoch.get()==epoch&&SystemClock.elapsedRealtime()<until)retryLock.wait(Math.max(1,until-SystemClock.elapsedRealtime()));}catch(InterruptedException e){break;}
                }
            }
            delay=networkEpoch.get()!=epoch?3:Math.min(30,delay*2);
        }}
        if(!stopped)stopSelf();}
    @Override public synchronized void onDestroy(){
        stopped=true;connected=false;visibleConnected=false;AutonomyForecast.monitorStopped(this);
        Power.reset(this);
        if(networkCallback!=null){try{getSystemService(ConnectivityManager.class).unregisterNetworkCallback(networkCallback);}catch(RuntimeException ignored){}networkCallback=null;}
        scheduleExecutor.shutdownNow();secondary.stop();synchronized(retryLock){retryLock.notifyAll();}
        Store.prefs(this).edit().remove(MQTT_RETRY).remove(REST_RETRY).apply();voltageRequested.set(false);voltageBusy=false;voltageResult="";
        graceHandler.removeCallbacks(graceExpired);watchdog.stop();voltageExecutor.shutdownNow();
        if(grace.pending())TimelinePanel.coverageAt(this,false,grace.lossWall);else TimelinePanel.coverage(this,false);
        if(Store.prefs(this).getBoolean("monitor_enabled",false))StationRecharge.coverage(this,false);else StationRecharge.interrupt(this);
        grace.reset();if(worker!=null)worker.interrupt();
        Store.prefs(this).edit().putString("monitor_status","Моніторинг зупинено").apply();super.onDestroy();
    }
}


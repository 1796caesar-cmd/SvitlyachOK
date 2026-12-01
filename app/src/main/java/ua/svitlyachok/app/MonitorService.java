package ua.svitlyachok.app;

import android.app.*;
import android.content.*;
import android.os.*;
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

public class MonitorService extends Service {
    private volatile boolean stopped;
    private volatile long lastConfirmedAt;
    private Thread worker;
    private final MonitorWatchdog watchdog=new MonitorWatchdog(this);
    private volatile MqttClient client;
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
    static synchronized void requestVoltage(){if(voltageBusy||voltageRequested.get())return;voltageRequestAt=SystemClock.elapsedRealtime();voltageResult="";voltageRequested.set(true);}
    static synchronized boolean voltagePending(){if(voltageRequested.get()&&SystemClock.elapsedRealtime()-voltageRequestAt>60000L){voltageRequested.set(false);voltageResult="Немає зв’язку з Tuya";voltageFinishedAt=SystemClock.elapsedRealtime();}return voltageRequested.get()||voltageBusy;}
    static synchronized boolean beginVoltage(boolean automatic){voltagePending();if(voltageBusy)return false;if(!voltageRequested.getAndSet(false)&&!automatic)return false;voltageBusy=true;return true;}
    static synchronized void finishVoltage(String result){voltageResult=result;voltageFinishedAt=SystemClock.elapsedRealtime();voltageBusy=false;}
    private boolean readVoltage(String id,JSONObject device,long now){return voltage.report(this,id,device.opt("status"),now,false)||voltage.report(this,id,device.opt("dps"),now,false);}
    private String acceptVoltageSnapshot(String id,JSONObject device,long requestedAt) throws Exception {
        if(!active(id))return "Моніторинг зупинено";
        if(!device.getBoolean("online"))return "Розетка офлайн";
        ArrayList<Store.Event> events=Store.events(this);
        if(events.isEmpty()||!events.get(events.size()-1).online)return "Розетка офлайн";
        if(Store.prefs(this).getLong(Voltage.RECEIVED,0)>requestedAt)return ""; // A newer MQTT or backup report arrived while REST was in flight.
        return readVoltage(id,device,System.currentTimeMillis())?"":"Tuya не повернула нових даних напруги";
    }
    String shortTime(long t){return new SimpleDateFormat("HH:mm:ss",new Locale("uk","UA")).format(new Date(t));}
    private Voltage.Decoder voltage=new Voltage.Decoder();
    void snapshot(TuyaClient api,String id,String owner) throws Exception {
        JSONObject device=api.deviceSnapshot(id,owner);boolean on=device.getBoolean("online");
        if(!active(id))return;
        long now=System.currentTimeMillis();record(id,on,now,true);
        if(on){readVoltage(id,device,now);}else Voltage.unavailable(this);
        status("MQTT підключено · перевірка Tuya: "+(on?"онлайн":"офлайн")+" · "+shortTime(now),true);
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
    Notification note(boolean live, boolean checking){
        PendingIntent pi=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        String title=checking?"Перевіряємо статус…":"Статус світла невідомий";
        String body=checking?"":"Очікуємо відновлення зв’язку";
        int icon=R.drawable.ic_sun_unknown;
        int accent=0xff9db3cc;
        if(live){
            ArrayList<Store.Event> events=Store.events(this);
            if(!events.isEmpty()){
                Store.Event last=events.get(events.size()-1);
                title=last.online?"☀ Світло є":"☀̸ Світла немає";
                icon=last.online?R.drawable.ic_sun_on:R.drawable.ic_sun_off;
                accent=last.online?0xffffd324:0xff9db3cc;
                body="Станом на "+new SimpleDateFormat("HH:mm",new Locale("uk","UA")).format(new Date(lastConfirmedAt>0?lastConfirmedAt:System.currentTimeMillis()));
            }
        }
        return new Notification.Builder(this,CHANNEL).setSmallIcon(icon).setLargeIcon(shadeSun(icon,accent)).setColor(accent)
                .setContentTitle(title).setContentText(body).setContentIntent(pi)
                .setShowWhen(false).setOngoing(true).setOnlyAlertOnce(true).build();
    }
    private void publishStatus(String s,boolean live){
        visibleConnected=live;
        Store.prefs(this).edit().putString("monitor_status",s).apply();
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
    @Override public int onStartCommand(Intent i,int flags,int id){NotificationChannel ch=new NotificationChannel(CHANNEL,"Фоновий моніторинг",NotificationManager.IMPORTANCE_LOW);ch.setSound(null,null);getSystemService(NotificationManager.class).createNotificationChannel(ch);startForeground(1901,worker==null?note(false,true):note(visibleConnected,false));if(!Store.prefs(this).getBoolean("monitor_enabled",false)||!TuyaClient.hasSession(this)||Store.prefs(this).getString("device_id","").isEmpty()){stopSelf();return START_NOT_STICKY;}if(worker==null){Store.prefs(this).edit().remove(Voltage.VALUE).remove(Voltage.TIME).remove(Voltage.RECEIVED).remove(Voltage.LAST_TIMED).apply();TimelinePanel.begin(this);stopped=false;worker=new Thread(this::loop,"tuya-monitor");worker.start();watchdog.start();}return START_STICKY;}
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
        if(!online)Voltage.unavailable(this);
        Store.add(this,t,online,snapshot);
        if(last==null)return;
        String body=online?"Світла не було: "+((last.snapshot||snapshot)&&t-last.time>=60000L?"приблизно ":"")+outageDuration(t-last.time):"";
        PushService.notice(this,online?PushService.ON:PushService.OFF,online?"🟢 Світло з’явилося":"🔴 Світло зникло",body);
    }
    void loop(){int delay=3;while(!stopped){String id=Store.prefs(this).getString("device_id","");if(!active(id))break;MqttClient mc=null;Future<JSONObject> voltageFuture=null;long voltageStartedAt=0L;try{status("Підключення до Tuya…",false);TuyaClient api=new TuyaClient(this);JSONObject cfg=api.mqtt();URI uri=URI.create(cfg.getString("url"));if(!"ssl".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getPort()<1)throw new IllegalStateException("Tuya не надала захищений MQTT");
        BlockingQueue<JSONObject> queue=new LinkedBlockingQueue<>(256);CountDownLatch lost=new CountDownLatch(1);
        mc=new MqttClient("ssl://"+uri.getHost()+":"+uri.getPort(),cfg.getString("clientId"),new MemoryPersistence());client=mc;
        mc.setCallback(new MqttCallback(){public void connectionLost(Throwable t){lost.countDown();}public void deliveryComplete(IMqttDeliveryToken t){}public void messageArrived(String topic,MqttMessage message){try{JSONObject m=new JSONObject(new String(message.getPayload(),StandardCharsets.UTF_8));int protocol=m.optInt("protocol");if(protocol==4){JSONObject d=m.optJSONObject("data");if(d!=null&&id.equals(d.optString("devId")))queue.offer(m);}
            else if((protocol==20||protocol==1001)&&!queue.offer(m))lost.countDown();}catch(Exception ignored){}}});
        MqttConnectOptions opt=new MqttConnectOptions();opt.setCleanSession(true);opt.setAutomaticReconnect(false);opt.setConnectionTimeout(20);opt.setKeepAliveInterval(60);opt.setUserName(cfg.getString("username"));opt.setPassword(cfg.getString("password").toCharArray());opt.setHttpsHostnameVerificationEnabled(true);mc.connect(opt);
        JSONObject topics=cfg.getJSONObject("topic");String owner=Store.prefs(this).getString("tuya_owner","");String ownerTopic=topics.getJSONObject("ownerId").getString("sub").replace("{ownerId}",owner);mc.subscribe(ownerTopic,0);
        // Device reports may use either suffix; owner topic carries online/offline business events.
        String deviceTopic=topics.getJSONObject("devId").getString("sub").replace("{devId}",id);
        voltage=new Voltage.Decoder();boolean local=false;try{JSONObject strategy=(JSONObject)api.get("/v1.0/m/life/devices/"+TuyaClient.enc(id)+"/status",null);voltage.configure(strategy);JSONArray rel=strategy.optJSONArray("dpStatusRelationDTOS");if(rel!=null){local=true;for(int j=0;j<rel.length();j++)if(!rel.getJSONObject(j).optBoolean("supportLocal")){local=false;break;}}}catch(Exception ignored){}
        try{mc.subscribe(deviceTopic+(local?"/pen":"/sta"),0);}catch(MqttException ignored){}
        try{mc.subscribe(deviceTopic+(local?"/sta":"/pen"),0);}catch(MqttException ignored){}
        // Subscribe before the initial REST snapshot so subsequent changes are not missed.
        snapshot(api,id,owner);delay=3;
        long lastCheck=SystemClock.elapsedRealtime();
        long lastTokenCheck=lastCheck;
        long lastVoltageCheck=lastCheck;
        boolean backupWasEnabled=Store.prefs(this).getBoolean("tuya_backup_check",false);
        long expires=SystemClock.elapsedRealtime()+Math.max(30,cfg.optLong("expireTime",7200)-60)*1000L;
        while(active(id)&&mc.isConnected()&&lost.getCount()>0&&SystemClock.elapsedRealtime()<expires){
            JSONObject m=queue.poll(2,TimeUnit.SECONDS);
            if(m!=null){
                JSONObject data=m.optJSONObject("data");
                if(data!=null){
                    if(m.optInt("protocol")==4&&id.equals(data.optString("devId"))){
                        ArrayList<Store.Event> readings=Store.events(this);
                        if(!readings.isEmpty()&&readings.get(readings.size()-1).online){long t=m.optLong("t",System.currentTimeMillis());if(!voltage.report(this,id,data.opt("status"),t,true))voltage.report(this,id,data.opt("dps"),t,true);}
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
                            if(last.online!=isOn)snapshot(api,id,owner);
                        }else{
                            record(id,isOn,t,approximate);
                            status("MQTT · подія "+(isOn?"онлайн":"офлайн")+" · "+shortTime(now),true);
                        }
                        lastCheck=SystemClock.elapsedRealtime();
                    }
                }
            }
            long elapsed=SystemClock.elapsedRealtime();
            if(elapsed-lastTokenCheck>=60000L){api.maintain();TimelinePanel.heartbeat(this);lastTokenCheck=SystemClock.elapsedRealtime();}
            // Read current preferences on each existing MQTT loop iteration.
            // No service restart, extra timer or background polling when disabled.
            boolean backupEnabled=Store.prefs(this).getBoolean("tuya_backup_check",false);
            if(backupEnabled&&!backupWasEnabled)lastCheck=elapsed;
            backupWasEnabled=backupEnabled;
            long interval=backupSeconds(this)*1000L;
            if(checkRequested.getAndSet(false)||(backupEnabled&&elapsed-lastCheck>=interval)){
                snapshot(api,id,owner);lastCheck=SystemClock.elapsedRealtime();lastVoltageCheck=lastCheck;
            }
            // Separate executor: frequent voltage requests must not block MQTT event handling.
            if(voltageFuture!=null&&voltageFuture.isDone()){
                String result="";
                try{result=acceptVoltageSnapshot(id,voltageFuture.get(),voltageStartedAt);}catch(InterruptedException e){throw e;}catch(Exception e){result="Не вдалося отримати напругу";}
                finally{voltageFuture=null;lastVoltageCheck=SystemClock.elapsedRealtime();finishVoltage(result);}
            }
            int voltageInterval=Voltage.interval(this);
            long voltageElapsed=SystemClock.elapsedRealtime();
            ArrayList<Store.Event> voltageEvents=Store.events(this);
            boolean socketOnline=!voltageEvents.isEmpty()&&voltageEvents.get(voltageEvents.size()-1).online;
            if(voltageFuture==null&&beginVoltage(socketOnline&&voltageInterval>0&&voltageElapsed-lastVoltageCheck>=voltageInterval*1000L)){
                voltageStartedAt=System.currentTimeMillis();
                // This request only reads the home snapshot. No changes to outage or coverage history.
                voltageFuture=voltageExecutor.submit(()->api.deviceSnapshot(id,owner));
            }
        }
        }catch(InterruptedException e){break;}catch(Exception e){if(!stopped){String reason=e instanceof java.io.IOException||e instanceof IllegalStateException?e.getMessage():e.getClass().getSimpleName();status("Немає зв’язку · "+(reason==null?"повтор":reason.replaceAll("https?://\\S+","[адреса]")),false);}}
        finally{if(voltageFuture!=null){voltageFuture.cancel(true);finishVoltage("Перервано зв’язок з Tuya");}if(!stopped&&connected)status("Повторне підключення до Tuya…",false);client=null;if(mc!=null){try{if(mc.isConnected())mc.disconnectForcibly(0,1000);}catch(Exception ignored){}try{mc.close(true);}catch(Exception ignored){}}}
        if(!stopped){if(Store.prefs(this).getString("monitor_status","").startsWith("MQTT"))status("Повторне підключення до Tuya…",false);try{Thread.sleep(delay*1000L);}catch(InterruptedException e){break;}delay=Math.min(60,delay*2);}}
        if(!stopped)stopSelf();}
    @Override public synchronized void onDestroy(){
        stopped=true;connected=false;visibleConnected=false;voltageRequested.set(false);voltageBusy=false;voltageResult="";
        graceHandler.removeCallbacks(graceExpired);watchdog.stop();voltageExecutor.shutdownNow();
        if(grace.pending())TimelinePanel.coverageAt(this,false,grace.lossWall);else TimelinePanel.coverage(this,false);
        grace.reset();if(worker!=null)worker.interrupt();
        Store.prefs(this).edit().putString("monitor_status","Моніторинг зупинено").apply();super.onDestroy();
    }
}

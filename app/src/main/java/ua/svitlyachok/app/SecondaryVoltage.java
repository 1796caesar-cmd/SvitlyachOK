package ua.svitlyachok.app;

import org.json.*;
import org.eclipse.paho.client.mqttv3.MqttClient;
import android.os.SystemClock;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/** Secondary telemetry never updates the primary outage/connection state. */
final class SecondaryVoltage {
    static final AtomicLong REQUEST=new AtomicLong();
    private static volatile long manualTarget,manualAt,completedRequest;
    static void manualRequest(){manualAt=SystemClock.elapsedRealtime();manualTarget=REQUEST.incrementAndGet();}
    static boolean manualPending(){return completedRequest<manualTarget&&SystemClock.elapsedRealtime()-manualAt<60000L;}

    final MonitorService service;
    final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor(r->new Thread(r,"secondary-voltage"));
    final ExecutorService reports=new ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(256),r->new Thread(r,"secondary-mqtt"),new ThreadPoolExecutor.DiscardOldestPolicy());
    final ConcurrentHashMap<String,Voltage.Decoder> decoders=new ConcurrentHashMap<>();
    final ConcurrentHashMap<String,Long> attempts=new ConcurrentHashMap<>();
    final Map<String,Long> onlineChange=new HashMap<>();
    final Set<String> offline=new HashSet<>();
    final Set<String> topics=new HashSet<>(); // accessed only by the MQTT loop
    volatile boolean stopped;
    private MqttClient subscriptionClient;
    private long lastSubscriptionRequest;
    private String subscriptionConfig="";
    private volatile boolean subscriptionPending;
    long lastRequest=-1,lastPoll=0;
    String lastConfig="";
    SecondaryVoltage(MonitorService service){this.service=service;}
    void start(){worker.scheduleWithFixedDelay(this::poll,0,2,TimeUnit.SECONDS);}
    void stop(){stopped=true;worker.shutdownNow();reports.shutdownNow();}
    List<Sockets.Device> extras(){ArrayList<Sockets.Device> result=Sockets.all(service);if(!result.isEmpty())result.remove(0);return result;}
    boolean active(String id){return !stopped&&Store.prefs(service).getBoolean("monitor_enabled",false)&&!Sockets.primary(service).equals(id)&&Sockets.get(service,id)!=null;}
    static long stamp(JSONObject data,long fallback){long t=data.optLong("time",data.optLong("t",fallback));if(t>0&&t<100000000000L)t*=1000;long now=System.currentTimeMillis();return t<=0||t>now+60000?now:t;}
    void enqueue(JSONObject m,JSONObject data){if(!stopped)try{reports.execute(()->message(m,data));}catch(RejectedExecutionException ignored){}}
    // Subscription acknowledgements can be slow; do not block primary MQTT processing.
    void requestSubscriptions(MqttClient client,JSONObject templates,String primaryOwner){
        if(stopped||subscriptionPending)return;
        StringBuilder cfg=new StringBuilder();for(Sockets.Device d:extras())cfg.append(d.id).append(':').append(d.owner).append(';');String config=cfg.toString();long now=SystemClock.elapsedRealtime();
        if(config.isEmpty()&&subscriptionConfig.isEmpty())return;
        if(client==subscriptionClient&&config.equals(subscriptionConfig)&&now-lastSubscriptionRequest<30000L)return;
        if(subscriptionClient!=client)REQUEST.incrementAndGet();subscriptionClient=client;subscriptionConfig=config;lastSubscriptionRequest=now;subscriptionPending=true;
        try{worker.execute(()->{try{if(!stopped&&client.isConnected())syncSubscriptions(client,templates,primaryOwner);}finally{subscriptionPending=false;}});}catch(RejectedExecutionException e){subscriptionPending=false;}
    }
    private MqttClient topicClient;
    void syncSubscriptions(MqttClient client,JSONObject templates,String primaryOwner){
        if(client!=topicClient){topics.clear();topicClient=client;}
        Set<String> wanted=new HashSet<>();
        for(Sockets.Device d:extras()){
            try{if(!d.owner.equals(primaryOwner))wanted.add(templates.getJSONObject("ownerId").getString("sub").replace("{ownerId}",d.owner));String base=templates.getJSONObject("devId").getString("sub").replace("{devId}",d.id);wanted.add(base+"/pen");wanted.add(base+"/sta");}catch(Exception ignored){}
        }
        for(String t:new HashSet<>(topics))if(!wanted.contains(t))try{client.unsubscribe(t);topics.remove(t);}catch(Exception ignored){}
        for(String t:wanted)if(!topics.contains(t))try{client.subscribe(t,0);topics.add(t);}catch(Exception ignored){}
    }
    synchronized void message(JSONObject m,JSONObject data){
        if(stopped)return;
        if(m.optInt("protocol")==4){String id=data.optString("devId");if(!active(id)||offline.contains(id))return;long t=stamp(data,m.optLong("t",System.currentTimeMillis()));if(t<onlineChange.getOrDefault(id,0L))return;Voltage.Decoder d=decoders.get(id);if(d==null)return;if(!d.report(service,id,data.opt("status"),t,true))d.report(service,id,data.opt("dps"),t,true);return;}
        JSONObject biz=data.optJSONObject("bizData");if(biz==null)return;String id=biz.optString("devId"),code=data.optString("bizCode");if(!active(id))return;
        boolean on="online".equals(code)||"deviceOnline".equals(code),off="offline".equals(code)||"deviceOffline".equals(code);if(!on&&!off)return;
        long t=stamp(biz,data.optLong("t",data.optLong("ts",m.optLong("t",0))));if(t<onlineChange.getOrDefault(id,0L))return;onlineChange.put(id,t);if(off){offline.add(id);Voltage.unavailable(service,id);}else{offline.remove(id);REQUEST.incrementAndGet();}
    }
    synchronized void accept(Sockets.Device d,JSONObject device,long started){
        if(!active(d.id)||onlineChange.getOrDefault(d.id,0L)>started||Voltage.received(service,d.id)>started)return;
        if(!(device.opt("online") instanceof Boolean))return;
        if(!device.optBoolean("online")){offline.add(d.id);Voltage.unavailable(service,d.id);return;}
        offline.remove(d.id);Voltage.Decoder decoder=decoders.get(d.id);if(decoder==null)return;
        if(!decoder.report(service,d.id,device.opt("status"),System.currentTimeMillis(),false))decoder.report(service,d.id,device.opt("dps"),System.currentTimeMillis(),false);
    }
    void poll(){try{
        if(stopped||!Store.prefs(service).getBoolean("monitor_enabled",false))return;
        List<Sockets.Device> extra=extras();if(extra.isEmpty()){lastConfig="";completedRequest=REQUEST.get();return;}
        long elapsed=SystemClock.elapsedRealtime(),req=REQUEST.get();StringBuilder cfg=new StringBuilder();for(Sockets.Device d:extra)cfg.append(d.id).append(':').append(d.owner).append(';');String config=cfg.toString();int interval=Voltage.interval(service);
        if(req==lastRequest&&config.equals(lastConfig)&&(interval==0||elapsed-lastPoll<interval*1000L))return;
        lastRequest=req;lastConfig=config;lastPoll=elapsed;
        TuyaClient api=new TuyaClient(service);Map<String,List<Sockets.Device>> homes=new LinkedHashMap<>();
        for(Sockets.Device d:extra){if(!active(d.id))continue;homes.computeIfAbsent(d.owner,k->new ArrayList<>()).add(d);
            if(!attempts.containsKey(d.id)||(!decoders.containsKey(d.id))|| (elapsed-attempts.getOrDefault(d.id,0L)>60000L&&decoders.get(d.id).dp<0)){attempts.put(d.id,elapsed);try{Voltage.Decoder decoder=new Voltage.Decoder();decoder.configure((JSONObject)api.get("/v1.0/m/life/devices/"+TuyaClient.enc(d.id)+"/status",null));decoders.put(d.id,decoder);attempts.put(d.id,elapsed);}catch(Exception e){decoders.putIfAbsent(d.id,new Voltage.Decoder());}}
        }
        for(Map.Entry<String,List<Sockets.Device>> h:homes.entrySet()){if(stopped)return;try{long started=System.currentTimeMillis();JSONArray arr=api.homeSnapshot(h.getKey());Map<String,JSONObject> found=new HashMap<>();for(int j=0;j<arr.length();j++){JSONObject d=arr.optJSONObject(j);if(d!=null)found.put(d.optString("id"),d);}for(Sockets.Device d:h.getValue()){JSONObject device=found.get(d.id);if(device!=null)accept(d,device,started);}}catch(Exception ignored){}}
        completedRequest=req;
    }catch(Exception ignored){}}
}

package ua.svitlyachok.app;

import android.content.*;
import android.security.keystore.*;
import android.util.Base64;
import android.os.SystemClock;
import org.json.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Wonderfree read-only telemetry, independent of Tuya. */
final class StationClient {
    static final String SESSION="session", DATA="data", ERROR="error", CREDENTIALS="credentials_enc";
    private static long nextLoginAttempt=0;
    static final class AuthException extends IOException {AuthException(String m){super(m);}}
    static final String FOREGROUND="foreground_seconds", BACKGROUND="background_enabled", INTERVAL="background_seconds";
    static final int[] FOREGROUND_CHOICES={0,5,10,15,30,60};
    static final int[] BACKGROUND_CHOICES={30,60,120,180,300,600,900,1800,3600};
    static final String BASE="https://iot-api.quecteleu.com";
    private static final String KEY="svitlyachok_oukitel_session_v1";
    private static final ExecutorService NETWORK=Executors.newSingleThreadExecutor();
    static final AtomicBoolean busy=new AtomicBoolean(false);
    private static volatile String wakeDevice="";
    private static volatile long lastWake=-300000;
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("oukitel_module",Context.MODE_PRIVATE);}
    static boolean configured(Context c){return prefs(c).contains(SESSION);}
    static boolean background(Context c){return configured(c)&&prefs(c).getBoolean(BACKGROUND,false);}
    static boolean allowedBackground(Context c){if(!background(c))return false;if(!prefs(c).getBoolean("smart_background",false))return true;if(!MonitorService.connected||!Store.prefs(c).getBoolean("monitor_enabled",false))return false;ArrayList<Store.Event> e=Store.events(c);return !e.isEmpty()&&!e.get(e.size()-1).online;}
    static int seconds(Context c,boolean bg){int def=bg?300:10;int v=prefs(c).getInt(bg?INTERVAL:FOREGROUND,def);for(int n:bg?BACKGROUND_CHOICES:FOREGROUND_CHOICES)if(v==n)return v;return def;}
    static String label(int n){return n==0?"Тільки вручну":n<60?n+" сек":n/60+" хв";}
    static String enc(String s)throws Exception{return URLEncoder.encode(s,"UTF-8");}
    static byte[] bytes(String s){return s.getBytes(StandardCharsets.UTF_8);}
    static String hex(byte[] x,boolean upper){StringBuilder b=new StringBuilder();for(byte a:x)b.append(String.format(Locale.ROOT,upper?"%02X":"%02x",a&255));return b.toString();}
    static class Device {final String token,pk,dk,name;Device(String t,String p,String d,String n){token=t;pk=p;dk=d;name=n;} }
    static List<Device> login(String email,String password)throws Exception{
        String alphabet="0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";SecureRandom rng=new SecureRandom();StringBuilder b=new StringBuilder();for(int i=0;i<16;i++)b.append(alphabet.charAt(rng.nextInt(alphabet.length())));String random=b.toString();
        String md5=hex(MessageDigest.getInstance("MD5").digest(bytes(random)),true);String key=md5.substring(8,24),iv=key.substring(8)+key.substring(0,8);
        Cipher cipher=Cipher.getInstance("AES/CBC/PKCS5Padding");cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(bytes(key),"AES"),new IvParameterSpec(bytes(iv)));
        String pwd=Base64.encodeToString(cipher.doFinal(bytes(password)),Base64.DEFAULT);
        String signature=hex(MessageDigest.getInstance("SHA-256").digest(bytes(email+pwd+random+"3aRNUwWahjyANa7WfBK2wCCkxCexB6nXxKJwXxfePvzf")),false);
        String form="pwd="+enc(pwd)+"&email="+enc(email)+"&random="+enc(random)+"&userDomain="+enc("E.SP.4294967410")+"&signature="+enc(signature);
        JSONObject login=request("/v2/enduser/enduserapi/emailPwdLogin","POST",form,null,false);
        JSONObject data=login.optJSONObject("data");JSONObject access=data==null?null:data.optJSONObject("accessToken");String token=access==null?"":access.optString("token");
        if(token.isEmpty())throw new IOException("Вхід не підтверджено. Перевірте логін і пароль Wonderfree (Європа).");
        JSONObject devices=request("/v2/binding/enduserapi/userDeviceList?pageNumber=1&pageSize=50","GET",null,token,false);
        JSONObject d=devices.optJSONObject("data");JSONArray list=d==null?null:d.optJSONArray("list");ArrayList<Device> out=new ArrayList<>();
        if(list!=null)for(int i=0;i<list.length();i++){JSONObject x=list.optJSONObject(i);if(x==null)continue;String pk=x.optString("productKey"),dk=x.optString("deviceKey"),name=x.optString("deviceName");if(name.trim().isEmpty())name=x.optString("productName","Oukitel");if(!pk.isEmpty()&&!dk.isEmpty())out.add(new Device(token,pk,dk,name));}
        if(out.isEmpty())throw new IOException("У цьому обліковому записі не знайдено пристроїв.");return out;
    }
    private static SecretKey key(boolean create)throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);java.security.Key k=store.getKey(KEY,null);if(k instanceof SecretKey)return (SecretKey)k;if(!create)throw new IOException("Сесію не вдалося відновити");
        KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");g.init(new KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());return g.generateKey();
    }
    private static String seal(JSONObject j)throws Exception{
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key(true));byte[] iv=cipher.getIV(),payload=cipher.doFinal(bytes(j.toString()));byte[] raw=new byte[iv.length+payload.length];System.arraycopy(iv,0,raw,0,iv.length);System.arraycopy(payload,0,raw,iv.length,payload.length);return Base64.encodeToString(raw,Base64.NO_WRAP);
    }
    private static JSONObject unseal(String encoded)throws Exception{byte[] raw=Base64.decode(encoded,Base64.NO_WRAP);if(raw.length<29)throw new IOException("Сесію пошкоджено");Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Arrays.copyOfRange(raw,0,12)));return new JSONObject(new String(cipher.doFinal(Arrays.copyOfRange(raw,12,raw.length)),StandardCharsets.UTF_8));}
    private static String encodeDevice(Device d)throws Exception{return seal(new JSONObject().put("token",d.token).put("pk",d.pk).put("dk",d.dk).put("name",d.name));}
    static JSONObject credentials(Context c){try{String v=prefs(c).getString(CREDENTIALS,null);return v==null?new JSONObject():unseal(v);}catch(Exception e){return new JSONObject();}}
    static synchronized void save(Context c,Device d,String email,String password)throws Exception{
        String encrypted=seal(new JSONObject().put("email",email).put("password",password));
        if(!prefs(c).edit().putString(SESSION,encodeDevice(d)).putString(CREDENTIALS,encrypted).putString("name",d.name).putBoolean(BACKGROUND,false).remove(DATA).remove(ERROR).commit())throw new IOException("Не вдалося зберегти сесію");
        lastWake=-300000;wakeDevice="";nextLoginAttempt=0;
    }
    static synchronized void clear(Context c){prefs(c).edit().remove(SESSION).remove(CREDENTIALS).remove("name").remove(DATA).remove(ERROR).putBoolean(BACKGROUND,false).apply();lastWake=-300000;wakeDevice="";nextLoginAttempt=0;}
    static Device load(String encoded)throws Exception{JSONObject j=unseal(encoded);return new Device(j.getString("token"),j.getString("pk"),j.getString("dk"),j.getString("name"));}
    static JSONObject request(String path,String method,String body,String token,boolean json)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL(BASE+path).openConnection();try{c.setInstanceFollowRedirects(false);c.setRequestMethod(method);c.setConnectTimeout(10000);c.setReadTimeout(20000);c.setRequestProperty("X-Q-Language","en");c.setRequestProperty("quec-random-url",UUID.randomUUID().toString());c.setRequestProperty("app-info","[Pixel][Google][raven][33]");if(token!=null)c.setRequestProperty("Authorization",token);if(body!=null){c.setDoOutput(true);c.setRequestProperty("Content-Type",json?"application/json":"application/x-www-form-urlencoded");try(OutputStream o=c.getOutputStream()){o.write(bytes(body));}}
            int status=c.getResponseCode();if(status==401||status==403)throw new AuthException("Авторизація Wonderfree недійсна");if(status<200||status>=300)throw new IOException("Помилка Wonderfree (HTTP "+status+")");try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){out.write(buf,0,n);if(out.size()>2000000)throw new IOException("Завелика відповідь сервера");}return new JSONObject(out.toString("UTF-8"));}
        }finally{c.disconnect();}
    }
    private static void wake(Device d)throws Exception{
        long now=SystemClock.elapsedRealtime();String identity=d.pk+":"+d.dk;if(identity.equals(wakeDevice)&&now-lastWake<300000)return;
        // Rate-limit attempts even when the cloud is unavailable.
        wakeDevice=identity;lastWake=now;
        JSONObject payload=new JSONObject().put("data","[{\"high_frequency_reporting\":3}]").put("deviceList",new JSONArray().put(new JSONObject().put("deviceKey",d.dk).put("productKey",d.pk))).put("cacheTime",60).put("isCache",1).put("isCover",1).put("dataFormat",0).put("type",2);
        request("/v2/binding/enduserapi/batchControlDevice","POST",payload.toString(),d.token,true);
    }
    static JSONObject telemetry(Device d)throws Exception{
        JSONObject response=request("/v2/binding/enduserapi/getDeviceBusinessAttributes?pk="+enc(d.pk)+"&dk="+enc(d.dk),"GET",null,d.token,false);
        int code=response.optInt("code",200);if(code==5032)throw new AuthException("Сесія Wonderfree недійсна (5032)");if(code!=0&&code!=200)throw new IOException("Wonderfree не повернув показники (код "+code+"). За потреби підключіть станцію повторно.");
        JSONObject data=response.optJSONObject("data");JSONArray items=data==null?null:data.optJSONArray("customizeTslInfo");if(items==null)throw new IOException("Показники станції недоступні");
        HashMap<Integer,Double> vals=new HashMap<>();for(int i=0;i<items.length();i++){JSONObject x=items.optJSONObject(i);if(x==null)continue;double v=x.optDouble("resourceValce",Double.NaN);if(Double.isFinite(v))vals.put(x.optInt("abId"),v);}
        if(!vals.containsKey(1)&&!vals.containsKey(4)&&!vals.containsKey(5))throw new IOException("Немає коректних показників станції");
        JSONObject out=new JSONObject().put("time",System.currentTimeMillis());if(vals.containsKey(1)){double v=vals.get(1);if(v>=0&&v<=100)out.put("battery",(int)v);}if(vals.containsKey(4))out.put("input",vals.get(4));if(vals.containsKey(5))out.put("output",vals.get(5));if(vals.containsKey(14))out.put("temperature",vals.get(14));if(vals.containsKey(2)&&vals.containsKey(4)&&vals.containsKey(5)&&vals.get(5)>vals.get(4)&&vals.get(5)>0&&vals.get(2)>=0)out.put("remaining",vals.get(2).longValue());return out;
    }
    static JSONObject cached(Context c){try{return new JSONObject(prefs(c).getString(DATA,"{}"));}catch(Exception e){return new JSONObject();}}
    static boolean refresh(Context context,BooleanSupplier permitted){Context c=context.getApplicationContext();String original=prefs(c).getString(SESSION,null);if(original==null||!permitted.getAsBoolean()||!busy.compareAndSet(false,true))return false;
        NETWORK.execute(()->{String session=original;try{
            if(!permitted.getAsBoolean()||!session.equals(prefs(c).getString(SESSION,null)))return;
            Device d=load(session);JSONObject t;
            try{try{wake(d);}catch(Exception ignored){}if(!permitted.getAsBoolean()||!session.equals(prefs(c).getString(SESSION,null)))return;t=telemetry(d);}
            catch(AuthException expired){
                if(!permitted.getAsBoolean()||!session.equals(prefs(c).getString(SESSION,null)))return;
                JSONObject saved=credentials(c);String email=saved.optString("email"),password=saved.optString("password");
                if(email.isEmpty()||password.isEmpty())throw new IOException("Відкрийте налаштування Oukitel та увійдіть один раз, щоб зберегти пароль.");
                long now=SystemClock.elapsedRealtime();if(now<nextLoginAttempt)throw new IOException("Очікуємо повторної авторизації Wonderfree");nextLoginAttempt=now+300000L;
                Device renewed=null;for(Device candidate:login(email,password))if(d.pk.equals(candidate.pk)&&d.dk.equals(candidate.dk)){renewed=candidate;break;}
                if(renewed==null)throw new IOException("Раніше вибрану станцію не знайдено в акаунті");
                synchronized(StationClient.class){if(!session.equals(prefs(c).getString(SESSION,null)))return;String fresh=encodeDevice(renewed);if(!prefs(c).edit().putString(SESSION,fresh).commit())throw new IOException("Не вдалося зберегти нову сесію");session=fresh;}
                if(!permitted.getAsBoolean())return;
                t=telemetry(renewed);nextLoginAttempt=0;
            }
            synchronized(StationClient.class){if(session.equals(prefs(c).getString(SESSION,null))){StationAlerts.check(c,cached(c),t);prefs(c).edit().putString(DATA,t.toString()).remove(ERROR).apply();}}
        }catch(Exception e){synchronized(StationClient.class){if(session.equals(prefs(c).getString(SESSION,null)))prefs(c).edit().putString(ERROR,e instanceof IOException&&!(e instanceof java.net.SocketTimeoutException)&&!(e instanceof java.net.UnknownHostException)?e.getMessage():"Не вдалося отримати дані. Перевірте зв’язок або авторизацію.").apply();}}finally{busy.set(false);}});return true;
    }
}

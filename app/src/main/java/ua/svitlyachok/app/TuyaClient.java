package ua.svitlyachok.app;

import android.content.Context;
import android.net.Uri;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Read-only adapter for Tuya's device-sharing protocol. See TUYA-INTEGRATION.md. */
final class TuyaClient {
    static final String CLIENT="HA_3y9q4ak7g4ephrvke", SCHEMA="haauthorize";
    private static final String LOGIN="https://apigw.iotbing.com/v1.0/m/life/home-assistant/qrcode/tokens";
    private static final String KEY="svitlyachok_tuya_session_v1";
    private static final SecureRandom RANDOM=new SecureRandom();
    final Context context;
    JSONObject session;
    TuyaClient(Context c) throws Exception {context=c.getApplicationContext();session=load(c);if(session==null)throw new IOException("Підключіть Smart Life");}
    static boolean hasSession(Context c){return Store.prefs(c).contains("tuya_session_enc");}
    static String enc(String s){return Uri.encode(s);}
    static byte[] bytes(String s){return s.getBytes(StandardCharsets.UTF_8);}
    static String b64(byte[] b){return Base64.encodeToString(b,Base64.NO_WRAP);}
    static byte[] un64(String s){return Base64.decode(s,Base64.DEFAULT);}
    static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte v:b)s.append(String.format(Locale.ROOT,"%02x",v&255));return s.toString();}
    static String hmac(String key,String text) throws Exception {Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(bytes(key),"HmacSHA256"));return hex(m.doFinal(bytes(text)));}
    static SecretKey key() throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(!ks.containsAlias(KEY)){KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");g.init(new KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());g.generateKey();}
        return (SecretKey)ks.getKey(KEY,null);
    }
    static synchronized void save(Context c,JSONObject s) throws Exception {Cipher ci=Cipher.getInstance("AES/GCM/NoPadding");ci.init(Cipher.ENCRYPT_MODE,key());String v=b64(ci.getIV())+":"+b64(ci.doFinal(bytes(s.toString())));if(!Store.prefs(c).edit().putString("tuya_session_enc",v).commit())throw new IOException("Не вдалося зберегти авторизацію");}
    static synchronized JSONObject load(Context c) throws Exception {String v=Store.prefs(c).getString("tuya_session_enc","");if(v.isEmpty())return null;String[] p=v.split(":",2);Cipher ci=Cipher.getInstance("AES/GCM/NoPadding");ci.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,un64(p[0])));return new JSONObject(new String(ci.doFinal(un64(p[1])),StandardCharsets.UTF_8));}
    static synchronized void clear(Context c){Store.prefs(c).edit().remove("tuya_session_enc").apply();}
    static JSONObject http(String method,String url,Map<String,String> headers,JSONObject body) throws Exception {
        URL target=new URL(url);if(!"https".equalsIgnoreCase(target.getProtocol()))throw new IOException("Потрібне HTTPS-з’єднання");
        HttpURLConnection cn=(HttpURLConnection)target.openConnection();cn.setInstanceFollowRedirects(false);cn.setConnectTimeout(15000);cn.setReadTimeout(20000);cn.setRequestMethod(method);cn.setRequestProperty("Accept","application/json");
        try {if(headers!=null)for(Map.Entry<String,String> e:headers.entrySet())cn.setRequestProperty(e.getKey(),e.getValue());if(body!=null){cn.setDoOutput(true);cn.setRequestProperty("Content-Type","application/json");try(OutputStream out=cn.getOutputStream()){out.write(bytes(body.toString()));}}
            int status=cn.getResponseCode();if(status<200||status>=300)throw new IOException("Tuya HTTP "+status);
            try(InputStream in=cn.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){out.write(b,0,n);if(out.size()>8*1024*1024)throw new IOException("Занадто велика відповідь Tuya");}return new JSONObject(out.toString("UTF-8"));}
        } finally {cn.disconnect();}
    }
    static final class ApiError extends IOException {final int code;ApiError(int c){super("Tuya: код "+c);code=c;}}
    static JSONObject checked(JSONObject r) throws Exception {if(!r.optBoolean("success"))throw new ApiError(r.optInt("code",-1));return r;}
    static String requestQr(String user) throws Exception {return checked(http("POST",LOGIN+"?clientid="+enc(CLIENT)+"&usercode="+enc(user)+"&schema="+enc(SCHEMA),null,null)).getJSONObject("result").getString("qrcode");}
    static JSONObject finishQr(String user,String qr) throws Exception {
        JSONObject r=checked(http("GET",LOGIN+"/"+enc(qr)+"?clientid="+enc(CLIENT)+"&usercode="+enc(user),null,null));
        JSONObject s=r.getJSONObject("result");s.put("t",r.getLong("t"));s.put("user_code",user);
        validateEndpoint(s.getString("endpoint"));s.getString("access_token");s.getString("refresh_token");s.getLong("expire_time");return s;
    }
    static void validateEndpoint(String endpoint) throws Exception {URL u=new URL(endpoint);String host=u.getHost().toLowerCase(Locale.ROOT);if(!"https".equals(u.getProtocol())||u.getUserInfo()!=null||!(host.equals("iotbing.com")||host.endsWith(".iotbing.com")||host.endsWith(".tuya.com")||host.endsWith(".tuyacn.com")||host.endsWith(".tuyaeu.com")||host.endsWith(".tuyaus.com")||host.endsWith(".tuyain.com")))throw new IOException("Невідомий HTTPS endpoint Tuya");}
    static String encrypt(String plain,String secret) throws Exception {byte[] nonce=new byte[12];RANDOM.nextBytes(nonce);Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(bytes(secret),"AES"),new GCMParameterSpec(128,nonce));return b64(nonce)+b64(c.doFinal(bytes(plain)));}
    static Object decrypt(String encrypted,String secret) throws Exception {byte[] raw=un64(encrypted);if(raw.length<28)throw new IOException("Некоректна відповідь Tuya");Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(bytes(secret),"AES"),new GCMParameterSpec(128,Arrays.copyOf(raw,12)));String v=new String(c.doFinal(Arrays.copyOfRange(raw,12,raw.length)),StandardCharsets.UTF_8);return new JSONTokener(v).nextValue();}
    private JSONObject raw(String method,String path,JSONObject params,JSONObject body,boolean skipToken) throws Exception {
        String endpoint=session.getString("endpoint");validateEndpoint(endpoint);if(endpoint.endsWith("/"))endpoint=endpoint.substring(0,endpoint.length()-1);
        String rid=UUID.randomUUID().toString(),hash=hex(MessageDigest.getInstance("MD5").digest(bytes(rid+session.getString("refresh_token"))));
        String secret=hmac(rid,hash).substring(0,16), q=params==null?"":encrypt(params.toString(),secret), b=body==null?"":encrypt(body.toString(),secret);
        LinkedHashMap<String,String> h=new LinkedHashMap<>();h.put("X-appKey",CLIENT);h.put("X-requestId",rid);h.put("X-sid","");h.put("X-time",Long.toString(System.currentTimeMillis()));if(!skipToken)h.put("X-token",session.getString("access_token"));
        StringJoiner sign=new StringJoiner("||");for(Map.Entry<String,String> e:h.entrySet())if(!e.getValue().isEmpty())sign.add(e.getKey()+"="+e.getValue());h.put("X-sign",hmac(hash,sign.toString()+q+b));
        JSONObject r=checked(http(method,endpoint+path+(q.isEmpty()?"":"?encdata="+enc(q)),h,b.isEmpty()?null:new JSONObject().put("encdata",b)));
        if(r.opt("result") instanceof String && !r.optString("result").isEmpty())r.put("result",decrypt(r.getString("result"),secret));return r;
    }
    private void reload()throws Exception{JSONObject latest=load(context);if(latest==null)throw new IOException("Підключіть Smart Life");session=latest;}
    private void refresh(boolean force) throws Exception {
        long lifetime=session.getLong("expire_time")*1000L;
        long margin=Math.min(1800000L,Math.max(60000L,lifetime/4));
        if(!force&&session.getLong("t")+lifetime-margin>System.currentTimeMillis())return;
        JSONObject r=raw("GET","/v1.0/m/token/"+enc(session.getString("refresh_token")),null,null,true), t=r.getJSONObject("result");
        JSONObject updated=new JSONObject(session.toString());updated.put("t",r.getLong("t")).put("expire_time",t.getLong("expireTime")).put("access_token",t.getString("accessToken")).put("refresh_token",t.getString("refreshToken"));if(t.has("uid"))updated.put("uid",t.getString("uid"));save(context,updated);session=updated;
    }
    void maintain()throws Exception{synchronized(TuyaClient.class){reload();refresh(false);}}
    Object request(String method,String path,JSONObject p,JSONObject b)throws Exception{synchronized(TuyaClient.class){reload();refresh(false);try{return raw(method,path,p,b,false).get("result");}catch(ApiError e){if(e.code!=1010)throw e;refresh(true);return raw(method,path,p,b,false).get("result");}}}
    Object get(String path,JSONObject p) throws Exception {return request("GET",path,p,null);}
    Object post(String path,JSONObject b) throws Exception {return request("POST",path,null,b);}
    JSONArray devices() throws Exception {JSONArray result=new JSONArray(),homes=(JSONArray)get("/v1.0/m/life/users/homes",null);Set<String> ids=new HashSet<>();for(int i=0;i<homes.length();i++){JSONObject home=homes.getJSONObject(i);String owner=home.getString("ownerId");JSONArray a=(JSONArray)get("/v1.0/m/life/ha/home/devices",new JSONObject().put("homeId",owner));for(int j=0;j<a.length();j++){JSONObject d=a.getJSONObject(j);String id=d.getString("id");if(ids.add(id))result.put(new JSONObject().put("id",id).put("name",d.optString("name",id)).put("owner",owner).put("online",d.opt("online")).put("category",d.optString("category")));}}return result;}
    JSONArray homeSnapshot(String owner) throws Exception {
        if(owner==null||owner.isEmpty())throw new IOException("Виберіть розетку повторно");
        return (JSONArray)get("/v1.0/m/life/ha/home/devices",new JSONObject().put("homeId",owner));
    }
    JSONObject deviceSnapshot(String id,String owner) throws Exception {
        // Use the same home-device endpoint as the device picker; the detail endpoint can disagree.
        if(owner==null||owner.isEmpty())throw new IOException("Виберіть розетку повторно");
        JSONArray a=homeSnapshot(owner);
        for(int i=0;i<a.length();i++){JSONObject d=a.getJSONObject(i);if(id.equals(d.optString("id"))){if(d.opt("online") instanceof Boolean)return d;throw new IOException("Tuya не повернула статус розетки");}}
        throw new IOException("Розетку не знайдено у вибраному домі");
    }
    Boolean online(String id,String owner) throws Exception {return deviceSnapshot(id,owner).getBoolean("online");}
    JSONObject mqtt() throws Exception {return (JSONObject)post("/v1.0/m/life/ha/access/config",new JSONObject().put("linkId","svitlyachok.android."+UUID.randomUUID()));}
}

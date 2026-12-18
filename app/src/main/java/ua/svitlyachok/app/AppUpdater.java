package ua.svitlyachok.app;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.text.InputType;
import android.util.Base64;
import android.widget.*;
import androidx.core.content.FileProvider;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

final class AppUpdater {
    private static final String KEY_ALIAS="svitlyachok_update_token_v1";
    private static final long MAX_APK=150L*1024*1024;
    private final MainActivity a;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final File dir, apk;
    private boolean busy=false, closed=false, resumed=false;
    private ProgressDialog progress;
    AppUpdater(MainActivity a){this.a=a;dir=new File(a.getCacheDir(),"updates");apk=new File(dir,"update.apk");}
    private void ui(Runnable r){a.runOnUiThread(()->{if(!closed&&!a.isFinishing()&&!a.isDestroyed())r.run();});}
    private void toast(String s){Toast.makeText(a,s,Toast.LENGTH_LONG).show();}
    private void alert(String title,String message){new AlertDialog.Builder(a).setTitle(title).setMessage(message).setPositiveButton("Добре",null).show();}
    private SharedPreferences prefs(){return Store.prefs(a);}
    private javax.crypto.SecretKey key(boolean create)throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(KEY_ALIAS))return (javax.crypto.SecretKey)ks.getKey(KEY_ALIAS,null);
        if(!create)throw new GeneralSecurityException("No local key");
        KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return g.generateKey();
    }
    private String token()throws Exception{
        String value=prefs().getString("update_token_enc","");if(value.isEmpty())return "";
        try{String[] p=value.split(":",2);Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Base64.decode(p[0],Base64.NO_WRAP)));return new String(c.doFinal(Base64.decode(p[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);}catch(Exception e){throw new IOException("Не вдалося прочитати токен GitHub. Введіть його знову.");}
    }
    private void saveToken(String t)throws Exception{
        if(t.isEmpty()){prefs().edit().remove("update_token_enc").apply();return;}
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key(true));
        String v=Base64.encodeToString(c.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(c.doFinal(t.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
        prefs().edit().putString("update_token_enc",v).apply();
    }
    void configureToken(){
        if(busy){toast("Зачекайте завершення поточної операції");return;}
        LinearLayout l=a.vertical();l.setPadding(a.dp(20),a.dp(6),a.dp(20),a.dp(8));
        TextView info=a.text("Репозиторій: "+BuildConfig.UPDATE_REPOSITORY+"\nДля публічного репозиторію токен не потрібен. Для приватного — fine-grained token: лише цей репозиторій, Contents: Read-only. Зберігається зашифрованим лише на телефоні.\n"+(prefs().contains("update_token_enc")?"Токен збережено.":"Токен не задано."),14,a.MUTED,false);l.addView(info);
        EditText input=new EditText(a);input.setSingleLine(true);input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);input.setHint("Новий GitHub token");l.addView(input);
        new AlertDialog.Builder(a).setTitle("Доступ до GitHub").setView(l)
          .setPositiveButton("Зберегти",(d,w)->{String t=input.getText().toString().trim();if(t.isEmpty()){toast("Щоб видалити токен, натисніть «Видалити»");return;}try{saveToken(t);toast("Токен збережено");}catch(Exception e){alert("Помилка","Не вдалося безпечно зберегти токен.");}})
          .setNeutralButton("Видалити",(d,w)->{prefs().edit().remove("update_token_enc").apply();toast("Токен видалено");})
          .setNegativeButton("Скасувати",null).show();
    }
    private static final class HttpFailure extends IOException {
        final int status;
        HttpFailure(int status,String message){super(message);this.status=status;}
    }
    private HttpURLConnection connect(URL url,String accept,String token)throws IOException{
        for(int i=0;i<6;i++){
            if(!"https".equalsIgnoreCase(url.getProtocol()))throw new IOException("Небезпечне перенаправлення");
            HttpURLConnection c=(HttpURLConnection)url.openConnection();c.setConnectTimeout(15000);c.setReadTimeout(25000);c.setInstanceFollowRedirects(false);c.setRequestProperty("User-Agent","SvitlyachOK-Android");c.setRequestProperty("Accept",accept);
            if("api.github.com".equalsIgnoreCase(url.getHost())){c.setRequestProperty("X-GitHub-Api-Version","2022-11-28");if(!token.isEmpty())c.setRequestProperty("Authorization","Bearer "+token);}
            int status=c.getResponseCode();if(status==301||status==302||status==303||status==307||status==308){String location=c.getHeaderField("Location");c.disconnect();if(location==null)throw new IOException("GitHub не надав адресу завантаження");url=new URL(url,location);continue;}
            if(status!=200){
                String remaining=c.getHeaderField("X-RateLimit-Remaining");c.disconnect();
                if(status==403||status==429)throw new HttpFailure(status,"GitHub: "+status+("0".equals(remaining)?". Вичерпано ліміт API.":". Доступ тимчасово обмежено."));
                if(status==404||status==401)throw new HttpFailure(status,"GitHub: "+status+". Перевірте наявність Release та доступ до репозиторію (токен для приватного).");
                throw new HttpFailure(status,"GitHub: HTTP "+status);
            }
            return c;
        }throw new IOException("Забагато перенаправлень");
    }
    private static String api(){return "https://api.github.com/repos/"+BuildConfig.UPDATE_REPOSITORY;}
    private static final class Release{String version,tag;long code,id,size;String digest;}
    private Release latest()throws Exception{
        try{return latestApi();}
        catch(HttpFailure blocked){
            if(!GitHubReleaseRoute.canUsePublicRoute(blocked.status))throw blocked;
            // The official public release page redirects to the actual tag.
            // No API token is sent to the website or CDN.
            try{return latestPublic();}
            catch(Exception direct){throw new IOException(blocked.getMessage()+" Не вдалося відкрити публічний реліз. Спробуйте пізніше або перевірте інтернет.",direct);}
        }
    }
    private Release latestPublic()throws Exception{
        HttpURLConnection c=connect(new URL(GitHubReleaseRoute.latestUrl(BuildConfig.UPDATE_REPOSITORY)),"text/html","");
        try{
            String tag=GitHubReleaseRoute.tagFromReleaseUrl(BuildConfig.UPDATE_REPOSITORY,c.getURL());
            Release r=new Release();r.tag=tag;r.version=tag.substring(1);r.code=GitHubReleaseRoute.versionCode(tag);r.size=-1;r.digest="";return r;
        }finally{c.disconnect();}
    }
    private Release latestApi()throws Exception{
        HttpURLConnection c=connect(new URL(api()+"/releases/latest"),"application/vnd.github+json",token());
        JSONObject obj;try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){out.write(b,0,n);if(out.size()>2*1024*1024)throw new IOException("Завелика відповідь GitHub");}obj=new JSONObject(out.toString("UTF-8"));}finally{c.disconnect();}
        Release r=new Release();r.tag=obj.optString("tag_name");r.code=GitHubReleaseRoute.versionCode(r.tag);r.version=r.tag.substring(1);
        if(r.code<=BuildConfig.VERSION_CODE)return r;
        JSONArray list=obj.getJSONArray("assets");for(int i=0;i<list.length();i++){JSONObject x=list.getJSONObject(i);if(x.optString("name").equals("SvitlyachOK-"+r.version+".apk")&&x.optString("state").equals("uploaded")){r.id=x.getLong("id");r.size=x.getLong("size");r.digest=x.optString("digest","");break;}}
        if(r.id<=0||r.size<=0||r.size>MAX_APK)throw new IOException("У Release немає готового APK або його розмір неприпустимий");return r;
    }
    private void showProgress(String title,boolean determinate){progress=new ProgressDialog(a);progress.setTitle(title);progress.setMessage(determinate?"Завантаження APK…":"Звернення до GitHub…");progress.setCancelable(false);if(determinate){progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);progress.setMax(100);}progress.show();}
    private void dismiss(){if(progress!=null){progress.dismiss();progress=null;}}
    void check(boolean manual){
        if(closed||busy){if(manual)toast("Перевірка або завантаження вже триває");return;}
        busy=true;if(manual)showProgress("Перевірка оновлень",false);
        io.execute(()->{try{
            Release r=latest();
            boolean ready=false;
            if(r.code>BuildConfig.VERSION_CODE && apk.isFile()){
                try{validate(apk,r.code);ready=true;}catch(Exception ignored){}
            }
            final boolean cached=ready;
            ui(()->{
                busy=false;dismiss();if(!resumed)return;
                if(r.code<=BuildConfig.VERSION_CODE){
                    if(manual)new AlertDialog.Builder(a).setTitle("Оновлень немає")
                      .setMessage("Встановлена версія: "+BuildConfig.VERSION_NAME+"\nУ вас остання доступна версія.")
                      .setPositiveButton("Добре",null).setNeutralButton("Доступ GitHub",(d,w)->configureToken()).show();
                    return;
                }
                new AlertDialog.Builder(a).setTitle("Доступне оновлення")
                  .setMessage("Встановлено: "+BuildConfig.VERSION_NAME+"\nНова версія: "+r.version+"\n"+(cached?"APK уже завантажено. Можна встановити.":"Оновлення завантажиться безпосередньо в додатку."))
                  .setPositiveButton(cached?"Встановити":"Завантажити й оновити",(d,w)->{if(cached)installCached();else download(r);})
                  .setNegativeButton("Пізніше",null).setNeutralButton("Доступ GitHub",(d,w)->configureToken()).show();
            });
        }catch(Exception e){ui(()->{busy=false;dismiss();if(manual&&resumed)new AlertDialog.Builder(a).setTitle("Не вдалося перевірити")
          .setMessage(message(e)).setPositiveButton("Повторити",(d,w)->check(true))
          .setNeutralButton("Доступ GitHub",(d,w)->configureToken()).setNegativeButton("Закрити",null).show();});}});
    }
    private String message(Exception e){return e instanceof IOException&&e.getMessage()!=null&&!e.getMessage().contains("https://")?e.getMessage():"Перевірте інтернет, доступ до GitHub і повторіть спробу.";}
    private HttpURLConnection openApk(Release r)throws Exception{
        if(r.id>0)try{return connect(new URL(api()+"/releases/assets/"+r.id),"application/octet-stream",token());}
        catch(HttpFailure blocked){if(!GitHubReleaseRoute.canUsePublicRoute(blocked.status))throw blocked;}
        // Pin to the selected tag, not a moving "latest" APK.
        return connect(new URL(GitHubReleaseRoute.downloadUrl(BuildConfig.UPDATE_REPOSITORY,r.tag)),"application/octet-stream","");
    }
    private void download(Release r){if(busy||closed)return;busy=true;showProgress("Оновлення "+r.version,true);
        io.execute(()->{File temp=new File(dir,"download-"+UUID.randomUUID()+".part.apk");try{if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Не вдалося створити папку завантаження");HttpURLConnection c=openApk(r);
            long count=0;int previous=-1;MessageDigest sha=MessageDigest.getInstance("SHA-256");long expected;
            try{expected=GitHubReleaseRoute.expectedSize(r.size,c.getContentLengthLong(),MAX_APK);}catch(IOException ex){c.disconnect();throw ex;}
            if(expected<=0)ui(()->{if(progress!=null)progress.setIndeterminate(true);});
            try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(temp)){byte[] buf=new byte[32768];int n;while((n=in.read(buf))!=-1){if(Thread.currentThread().isInterrupted())throw new IOException("Завантаження перервано");count+=n;if(count>MAX_APK||(expected>0&&count>expected))throw new IOException("Неправильний розмір APK");out.write(buf,0,n);sha.update(buf,0,n);if(expected>0){int pct=(int)(count*100/expected);if(pct!=previous){previous=pct;ui(()->{if(progress!=null)progress.setProgress(pct);});}}}}finally{c.disconnect();}
            if(count<=0||(expected>0&&count!=expected))throw new IOException("APK завантажено не повністю");StringBuilder hex=new StringBuilder();for(byte b:sha.digest())hex.append(String.format(Locale.ROOT,"%02x",b&255));if(r.digest!=null&&r.digest.startsWith("sha256:")&&!r.digest.equalsIgnoreCase("sha256:"+hex))throw new IOException("Контрольна сума APK не збігається");
            validate(temp,r.code);if(apk.exists()&&!apk.delete())throw new IOException("Не вдалося замінити старий APK");if(!temp.renameTo(apk))throw new IOException("Не вдалося зберегти APK");
            ui(()->{busy=false;dismiss();if(resumed)installCached();else toast("Оновлення завантажено. Натисніть «Перевірити оновлення» повторно.");});
        }catch(Exception e){ui(()->{busy=false;dismiss();alert("Не вдалося завантажити",message(e));});}finally{temp.delete();}});
    }
    @SuppressWarnings("deprecation") private void validate(File file,long expected)throws Exception{
        PackageManager pm=a.getPackageManager();int flag=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
        PackageInfo got=pm.getPackageArchiveInfo(file.getAbsolutePath(),flag),current=pm.getPackageInfo(a.getPackageName(),flag);
        if(got==null||!a.getPackageName().equals(got.packageName))throw new IOException("APK не належить СвітлячОК");
        long version=Build.VERSION.SDK_INT>=28?got.getLongVersionCode():got.versionCode;
        if(version<=BuildConfig.VERSION_CODE||(expected>0&&version!=expected))throw new IOException("Версія APK не відповідає оновленню або не новіша");
        android.content.pm.Signature[] s1=Build.VERSION.SDK_INT>=28?(got.signingInfo==null?null:got.signingInfo.getApkContentsSigners()):got.signatures;
        android.content.pm.Signature[] s2=Build.VERSION.SDK_INT>=28?(current.signingInfo==null?null:current.signingInfo.getApkContentsSigners()):current.signatures;
        if(s1==null||s2==null||s1.length==0||!new HashSet<>(Arrays.asList(s1)).equals(new HashSet<>(Arrays.asList(s2))))throw new IOException("Підпис APK не збігається з установленим додатком");
    }
    void installCached(){if(busy){toast("Операція вже триває");return;}if(!apk.isFile()){toast("Немає завантаженого оновлення");return;}busy=true;io.execute(()->{try{validate(apk,-1);ui(()->{busy=false;launchInstaller();});}catch(Exception e){ui(()->{busy=false;alert("Не вдалося встановити",message(e));});}});}
    private void launchInstaller(){if(!resumed)return;if(!a.getPackageManager().canRequestPackageInstalls()){
        new AlertDialog.Builder(a).setTitle("Дозвіл на встановлення").setMessage("Дозвольте СвітлячОК встановлювати невідомі додатки. Після повернення встановлення буде запропоновано автоматично.").setPositiveButton("Налаштувати",(d,w)->{prefs().edit().putBoolean("update_install_pending",true).apply();try{a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())));}catch(Exception e){prefs().edit().remove("update_install_pending").apply();toast("Дозвольте встановлення в системних налаштуваннях");}}).setNegativeButton("Пізніше",null).show();return;}
        prefs().edit().remove("update_install_pending").apply();try{Uri uri=FileProvider.getUriForFile(a,a.getPackageName()+".updates",apk);Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);i.setClipData(ClipData.newRawUri("APK",uri));a.startActivity(i);}catch(Exception e){alert("Встановлення","Не вдалося відкрити системний установник APK.");}
    }
    void resume(){resumed=true;if(prefs().getBoolean("update_install_pending",false)){prefs().edit().remove("update_install_pending").apply();if(a.getPackageManager().canRequestPackageInstalls()&&apk.isFile())installCached();}}
    void pause(){resumed=false;}
    void close(){closed=true;dismiss();io.shutdownNow();}
}


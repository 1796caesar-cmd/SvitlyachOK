package ua.svitlyachok.app;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.os.*;
import android.net.Uri;
import android.net.ConnectivityManager;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.FirebaseMessaging;
import java.text.SimpleDateFormat;
import java.util.*;

public class MainActivity extends Activity {
    private AppUpdater updater;
    final int BG=0xff06172d, BLUE=0xff0b416e, DARK=0xff092443, EDGE=0xff317db3, YELLOW=0xffffd324, WHITE=0xfff5f9ff, MUTED=0xffa9c9e8;
    LinearLayout root, body; TextView timer; int page=0, period=0; boolean splash=true, backgroundPage=false; Handler h=new Handler(Looper.getMainLooper());
    final String[] tabs={"Головна","Історія","Статистика","Налаштування"}; final String[] icons={"⌂","▤","▥","⚙"};
    final android.content.SharedPreferences.OnSharedPreferenceChangeListener change=(p,k)->{if(!splash&&("events".equals(k)||"demo_events".equals(k)))h.post(this::render);};
    final Runnable tick=new Runnable(){public void run(){if(timer!=null){Store.Event e=latest();timer.setText(e==null?"—:—:—":clock(System.currentTimeMillis()-e.time));}h.postDelayed(this,1000);}};
    @Override public void onCreate(Bundle b){super.onCreate(b);updater=new AppUpdater(this);getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);PushService.channels(this);Store.prefs(this).registerOnSharedPreferenceChangeListener(change);showSplash();h.postDelayed(()->{if(isFinishing()||isDestroyed())return;splash=false;render();firebase();if(Store.prefs(this).getBoolean("auto_update_check",true))updater.check(false);},1150);}
    @Override protected void onStart(){super.onStart();h.removeCallbacks(tick);h.post(tick);if(!splash)render();}
    @Override protected void onResume(){super.onResume();if(updater!=null)updater.resume();if(!splash&&page==3&&backgroundPage)render();}
    @Override public void onRequestPermissionsResult(int requestCode,String[] permissions,int[] results){super.onRequestPermissionsResult(requestCode,permissions,results);if(!splash&&page==3&&backgroundPage)render();}
    @Override public void onBackPressed(){if(backgroundPage){backgroundPage=false;render();}else super.onBackPressed();}
    @Override protected void onPause(){if(updater!=null)updater.pause();super.onPause();}
    @Override protected void onStop(){h.removeCallbacks(tick);super.onStop();}
    @Override protected void onDestroy(){h.removeCallbacksAndMessages(null);Store.prefs(this).unregisterOnSharedPreferenceChangeListener(change);if(updater!=null)updater.close();super.onDestroy();}
    int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    boolean demo(){return Store.prefs(this).getBoolean("demo",false);}
    ArrayList<Store.Event> events(){return Store.events(this,demo());}
    Store.Event latest(){ArrayList<Store.Event>a=events();return a.isEmpty()?null:a.get(a.size()-1);}
    static String duration(long ms){long m=Math.max(0,ms)/60000;return (m/60)+" год "+(m%60)+" хв";}
    static String clock(long ms){long s=Math.max(0,ms)/1000;return String.format(Locale.ROOT,"%02d:%02d:%02d",s/3600,(s/60)%60,s%60);}
    String date(long t){return new SimpleDateFormat("dd.MM.yyyy · HH:mm",new Locale("uk","UA")).format(new Date(t));}
    LinearLayout vertical(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);l.setClipChildren(false);l.setClipToPadding(false);return l;}
    LinearLayout horizontal(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setClipChildren(false);l.setClipToPadding(false);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    TextView text(String s,int size,int color,boolean bold){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(color);if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return v;}
    void center(TextView t){t.setGravity(Gravity.CENTER);}
    GradientDrawable gradient(boolean gold,boolean active){int[] colors=gold?new int[]{0xfffff38b,0xffffd324,0xffd98c02}:new int[]{0xff236695,0xff0c365b,0xff071c35};GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,colors);g.setCornerRadius(dp(17));g.setStroke(dp(active?2:1),gold?0xffffed85:active?YELLOW:EDGE);return g;}
    void raised(View v,boolean gold,boolean active){v.setBackground(gradient(gold,active));v.setElevation(dp(8));if(Build.VERSION.SDK_INT>=28){v.setOutlineAmbientShadowColor(0xff000000);v.setOutlineSpotShadowColor(0xff000000);} }
    void press(View v,Runnable r){v.setClickable(true);v.setFocusable(true);v.setForeground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff),null,null));v.setOnClickListener(x->r.run());}
    void add(LinearLayout p,View v,int top){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(top);p.addView(v,lp);}
    LinearLayout tile(LinearLayout p,boolean active){LinearLayout v=vertical();v.setPadding(dp(16),dp(14),dp(16),dp(14));raised(v,false,active);add(p,v,14);return v;}
    TextView button(String name,boolean gold,Runnable r){TextView b=text(name,16,gold?BG:WHITE,true);center(b);b.setMinHeight(dp(51));b.setPadding(dp(10),dp(10),dp(10),dp(10));raised(b,gold,false);press(b,r);return b;}
    void showSplash(){LinearLayout s=vertical();s.setBackgroundColor(BG);s.setGravity(Gravity.CENTER);ImageView img=new ImageView(this);img.setImageResource(R.drawable.splash_art);img.setScaleType(ImageView.ScaleType.FIT_CENTER);s.addView(img,new LinearLayout.LayoutParams(-1,0,1));ProgressBar pb=new ProgressBar(this);pb.setIndeterminateTintList(ColorStateList.valueOf(YELLOW));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(40),dp(40));lp.bottomMargin=dp(40);s.addView(pb,lp);setContentView(s);}
    void render(){if(splash||isFinishing())return;timer=null;root=vertical();root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xff06172d,0xff09284a,0xff041327}));root.setPadding(dp(12),dp(7),dp(12),dp(8));setContentView(root);
        LinearLayout head=horizontal();ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.firefly);head.addView(logo,new LinearLayout.LayoutParams(dp(48),dp(48)));TextView name=text(page==0?"СвітлячОК":backgroundPage&&page==3?"Фонова робота":tabs[page],23,WHITE,true);name.setPadding(dp(9),0,0,0);head.addView(name,new LinearLayout.LayoutParams(0,-2,1));if(page==0){TextView gear=button("⚙",false,()->{page=3;render();});head.addView(gear,new LinearLayout.LayoutParams(dp(49),dp(48)));}add(root,head,0);
        if(demo()){TextView label=text("ДЕМОНСТРАЦІЯ · не реальні дані",13,YELLOW,true);center(label);add(root,label,6);}
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(false);scroll.setClipToPadding(false);scroll.setClipChildren(false);body=vertical();body.setPadding(dp(4),dp(1),dp(4),dp(20));scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        if(page==0)home();else if(page==1)history();else if(page==2)statistics();else if(backgroundPage)backgroundSettings();else settings();
        LinearLayout nav=horizontal();nav.setPadding(0,dp(5),0,dp(3));for(int i=0;i<4;i++){final int j=i;LinearLayout item=vertical();item.setGravity(Gravity.CENTER);item.setPadding(dp(2),dp(7),dp(2),dp(7));raised(item,i==page,false);TextView ic=text(icons[i],24,i==page?BG:MUTED,true);center(ic);item.addView(ic);TextView t=text(tabs[i],10,i==page?BG:WHITE,true);center(t);item.addView(t);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(2),0,dp(2),0);nav.addView(item,lp);press(item,()->{page=j;backgroundPage=false;render();});}root.addView(nav);}
    void home(){String device=Store.prefs(this).getString("name","Дім");add(body,button("🔌  Розетка · "+device+"   ›",false,()->{page=3;render();}),12);Store.Event e=latest();LinearLayout card=tile(body,e!=null&&e.online);card.setGravity(Gravity.CENTER);TextView lamp=text(e==null?"◌":e.online?"☀":"☾",55,e!=null&&e.online?YELLOW:MUTED,true);center(lamp);if(e!=null&&e.online)lamp.setShadowLayer(dp(12),0,0,YELLOW);card.addView(lamp);TextView state=text(e==null?"Очікуємо підключення":e.online?"Світло є":"Світла немає",26,e!=null&&e.online?YELLOW:WHITE,true);center(state);card.addView(state);TextView subtitle=text(e==null?"Немає отриманих подій":(e.online?"Розетка онлайн з ":"Розетка офлайн з ")+date(e.time),13,MUTED,false);center(subtitle);add(card,subtitle,8);timer=text(e==null?"—:—:—":clock(System.currentTimeMillis()-e.time),38,YELLOW,true);center(timer);add(card,timer,14);TextView descr=text(e==null?"Статус невідомий":e.online?"Тривалість зв’язку":"Тривалість відсутності зв’язку",13,WHITE,false);center(descr);add(card,descr,3);TextView hint=text("Статус розетки — непряма ознака наявності світла.",12,MUTED,false);center(hint);add(card,hint,12);
        long now=System.currentTimeMillis(),start=start(0);long[] s=Store.stats(events(),start,now);LinearLayout row=horizontal();statTile(row,"Сьогодні без світла",s[2]==0?"—":duration(s[0]));statTile(row,"Відключень сьогодні",s[2]==0?"—":String.valueOf(s[1]));add(body,row,16);add(body,button("◷  Останні події   ›",false,()->{page=1;render();}),16);ArrayList<Store.Event>a=events();for(int i=a.size()-1;i>=Math.max(0,a.size()-3);i--)eventTile(a,i);}
    void statTile(LinearLayout row,String label,String value){LinearLayout l=vertical();l.setPadding(dp(10),dp(13),dp(10),dp(13));raised(l,false,false);TextView t=text(label,13,MUTED,true);center(t);l.addView(t);TextView v=text(value,20,YELLOW,true);center(v);add(l,v,9);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(3),0,dp(3),0);row.addView(l,lp);}
    void eventTile(ArrayList<Store.Event>a,int i){Store.Event e=a.get(i);LinearLayout l=tile(body,false);l.addView(text(e.online?"🟢  Світло з’явилося":"🔴  Світло зникло",17,WHITE,true));add(l,text(date(e.time),14,MUTED,false),4);if(e.online&&i>0&&!a.get(i-1).online)add(l,text("Без зв’язку: "+duration(e.time-a.get(i-1).time),15,YELLOW,true),6);}
    void history(){ArrayList<Store.Event>a=events();if(a.isEmpty()){LinearLayout l=tile(body,false);l.addView(text("Історія ще порожня",19,WHITE,true));add(l,text("Тут з’являться отримані події Online / Offline.",14,MUTED,false),8);}for(int i=a.size()-1;i>=0;i--)eventTile(a,i);}
    long start(int p){Calendar c=Calendar.getInstance();c.set(Calendar.HOUR_OF_DAY,0);c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);if(p==1){int d=(c.get(Calendar.DAY_OF_WEEK)+5)%7;c.add(Calendar.DATE,-d);}if(p==2)c.set(Calendar.DAY_OF_MONTH,1);return c.getTimeInMillis();}
    void statistics(){LinearLayout row=horizontal();String[] labels={"День","Тиждень","Місяць"};for(int i=0;i<3;i++){final int k=i;TextView b=button(labels[i],i==period,()->{period=k;render();});LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(3),0,dp(3),0);row.addView(b,lp);}add(body,row,15);long now=System.currentTimeMillis(),from=start(period);long[] s=Store.stats(events(),from,now);LinearLayout l=tile(body,false);l.addView(text("Без світла (за статусом розетки)",16,MUTED,true));add(l,text(s[2]==0?"Немає даних":duration(s[0]),30,YELLOW,true),9);add(l,text("Кількість відключень: "+(s[2]==0?"—":s[1]),18,WHITE,true),15);add(l,text("Період з відомим статусом: "+duration(s[2]),13,MUTED,false),8);
        LinearLayout bar=horizontal();long span=Math.max(1,now-from);float unknown=Math.max(0,span-s[2])/(float)span;float off=s[0]/(float)span;float on=Math.max(0,s[2]-s[0])/(float)span;for(int i=0;i<3;i++){float weight=new float[]{unknown,on,off}[i];if(weight<=0)continue;View v=new View(this);v.setBackgroundColor(new int[]{0xff52677d,0xff1878ba,YELLOW}[i]);bar.addView(v,new LinearLayout.LayoutParams(0,dp(20),weight));}add(l,bar,15);add(l,text("Сірий — невідомо · синій — онлайн · жовтий — офлайн",12,MUTED,false),8);}
    void toggle(String title,String key,boolean def){LinearLayout l=tile(body,false);Switch sw=new Switch(this);sw.setText(title);sw.setTextSize(17);sw.setTextColor(WHITE);sw.setChecked(Store.prefs(this).getBoolean(key,def));sw.setOnCheckedChangeListener((b,v)->Store.prefs(this).edit().putBoolean(key,v).apply());l.addView(sw);}
    void settings(){add(body,button("⚙  Фонова робота  ›",true,()->{backgroundPage=true;render();}),12);toggle("Сповіщення","notify",true);toggle("Звук сповіщень","sound",true);add(body,button("Дозволити сповіщення Android",false,this::permission),14);add(body,button("Тестове сповіщення",true,()->{if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){permission();return;}if(!Store.prefs(this).getBoolean("notify",true)){Toast.makeText(this,"Увімкніть сповіщення",Toast.LENGTH_SHORT).show();return;}PushService.notice(this,"СвітлячОК · Тест","Сповіщення працюють. Це тест, не відключення світла.");}),14);
        LinearLayout d=tile(body,false);d.addView(text("Моя розетка",20,WHITE,true));add(d,text("Назва: "+Store.prefs(this).getString("name","Дім"),15,MUTED,false),8);add(d,text("Device ID: "+(Store.prefs(this).getString("device_id","").isEmpty()?"не задано":Store.prefs(this).getString("device_id","")),13,MUTED,false),5);add(d,button("Налаштувати пристрій",true,this::device),12);
        LinearLayout f=tile(body,false);f.addView(text("Push через Firebase",19,WHITE,true));add(f,text(FirebaseApp.getApps(this).isEmpty()?"Не налаштовано: потрібен google-services.json":"Firebase налаштовано. Для подій потрібен сервер Tuya.",14,MUTED,false),8);add(f,button("Скопіювати FCM token",false,()->{String token=Store.prefs(this).getString("token","");if(token.isEmpty()){firebase();Toast.makeText(this,"Токен ще недоступний",Toast.LENGTH_SHORT).show();}else{((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("FCM token",token));Toast.makeText(this,"Токен скопійовано. Не публікуйте його.",Toast.LENGTH_SHORT).show();}}),12);
        LinearLayout updates=tile(body,false);updates.addView(text("Оновлення додатка",20,WHITE,true));
        add(updates,text("Версія: "+BuildConfig.VERSION_NAME+" · збірка "+BuildConfig.VERSION_CODE,14,MUTED,false),6);
        add(updates,button("Перевірити оновлення",true,()->updater.check(true)),10);
        add(updates,button("Встановити завантажене оновлення",false,()->updater.installCached()),9);
        add(updates,button("Доступ до приватного GitHub",false,()->updater.configureToken()),9);
        toggle("Перевіряти оновлення при запуску","auto_update_check",true);
        add(body,button(demo()?"Вимкнути демонстрацію":"Увімкнути демонстрацію",false,()->{boolean b=!demo();Store.prefs(this).edit().putBoolean("demo",b).apply();if(b&&Store.events(this,true).isEmpty()){long n=System.currentTimeMillis();Store.add(this,true,n-4*3600000L,true);Store.add(this,true,n-3*3600000L,false);Store.add(this,true,n-3600000L,true);}render();}),14);
        if(demo())add(body,button("Імітувати зміну стану",true,()->{Store.Event e=latest();Store.add(this,true,System.currentTimeMillis(),e==null||!e.online);render();}),14);LinearLayout about=tile(body,false);about.addView(text("СвітлячОК · "+BuildConfig.VERSION_NAME,17,YELLOW,true));add(about,text("Подієвий режим · без постійного опитування.\nДані можуть бути неповними, якщо сервер або інтернет недоступні.",13,MUTED,false),8);}
    Uri appUri(){return Uri.parse("package:"+getPackageName());}
    boolean launchSetting(Intent i){try{startActivity(i);return true;}catch(RuntimeException e){return false;}}
    void appDetails(){if(!launchSetting(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,appUri())))launchSetting(new Intent(Settings.ACTION_SETTINGS));}
    void notificationSettings(){Intent i=new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName());if(!launchSetting(i))appDetails();}
    void channelSettings(String channel){Intent i=new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()).putExtra(Settings.EXTRA_CHANNEL_ID,channel);if(!launchSetting(i))notificationSettings();}
    boolean xiaomi(){String m=Build.MANUFACTURER.toLowerCase(Locale.ROOT), b=Build.BRAND.toLowerCase(Locale.ROOT);return m.contains("xiaomi")||b.contains("redmi")||b.contains("poco")||b.contains("xiaomi");}
    void autostart(){if(xiaomi()){
        Intent i=new Intent().setClassName("com.miui.securitycenter","com.miui.permcenter.autostart.AutoStartManagementActivity");
        if(launchSetting(i))return;
        if(launchSetting(new Intent("miui.intent.action.OP_AUTO_START").setPackage("com.miui.securitycenter")))return;
        Toast.makeText(this,"Налаштування → Програми → Фоновий автозапуск",Toast.LENGTH_LONG).show();
    }appDetails();}
    void backgroundItem(String title,String status,int color,String description,String action,Runnable run){LinearLayout l=tile(body,false);l.addView(text(title,18,WHITE,true));add(l,text(status,14,color,true),5);add(l,text(description,14,MUTED,false),7);add(l,button(action,true,run),11);}
    void backgroundSettings(){
        add(body,button("‹  Назад до налаштувань",false,()->{backgroundPage=false;render();}),10);
        LinearLayout intro=tile(body,false);intro.addView(text("Дозволи телефона",21,YELLOW,true));add(intro,text("Перевірте параметри для майбутнього прямого підключення Tuya. Стани, які Android дозволяє читати, оновляться автоматично після повернення.",14,MUTED,false),7);
        NotificationManager nm=getSystemService(NotificationManager.class);
        boolean enabled=nm.areNotificationsEnabled();
        backgroundItem("Сповіщення Android",enabled?"✓ Дозволено":"! Не дозволено",enabled?0xff9ee8a5:YELLOW,"Дозвольте системні сповіщення для СвітлячОК.","Налаштувати",()->{if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED&&!Store.prefs(this).getBoolean("bg_notification_asked",false)){Store.prefs(this).edit().putBoolean("bg_notification_asked",true).apply();permission();}else notificationSettings();});
        String channel=Store.prefs(this).getBoolean("sound",true)?"power_sound":"power_silent";
        NotificationChannel ch=nm.getNotificationChannel(channel);boolean channelOn=ch!=null&&ch.getImportance()!=NotificationManager.IMPORTANCE_NONE;
        backgroundItem("Канал сповіщень",channelOn?"✓ Канал увімкнено":"! Канал вимкнено",channelOn?0xff9ee8a5:YELLOW,"Перевірте звук, вібрацію та показ на екрані блокування.","Відкрити канал",()->channelSettings(channel));
        PowerManager pm=getSystemService(PowerManager.class);boolean unrestricted=pm.isIgnoringBatteryOptimizations(getPackageName());
        backgroundItem("Оптимізація батареї",unrestricted?"✓ Виняток із оптимізації":"! Оптимізація діє",unrestricted?0xff9ee8a5:YELLOW,"У списку всіх програм виберіть СвітлячОК та не оптимізуйте його. Це може збільшити витрати батареї.","Налаштувати батарею",()->{if(!launchSetting(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)))appDetails();});
        ActivityManager am=getSystemService(ActivityManager.class);boolean restricted=Build.VERSION.SDK_INT>=28&&am.isBackgroundRestricted();
        backgroundItem("Робота у фоні",Build.VERSION.SDK_INT<28?"Перевірте вручну":restricted?"! Android обмежує фон":"✓ Android не обмежує фон",restricted?YELLOW:MUTED,"В інформації про програму відкрийте батарею та виберіть «Без обмежень», якщо такий пункт доступний. Обмеження виробника перевіряються окремо.","Відкрити параметри програми",this::appDetails);
        ConnectivityManager cm=getSystemService(ConnectivityManager.class);int data=cm.getRestrictBackgroundStatus();boolean blocked=data==ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED;
        backgroundItem("Фоновий інтернет",blocked?"! Економія трафіку обмежує фон":"✓ Немає обмеження Data Saver",blocked?YELLOW:0xff9ee8a5,"Дозвольте фонові мобільні дані та необмежене використання даних. Обмеження Wi-Fi виробника перевірте вручну.","Налаштувати трафік",()->{if(!launchSetting(new Intent(Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS,appUri())))appDetails();});
        backgroundItem("Автозапуск", "Перевірте вручну",YELLOW,xiaomi()?"MIUI / HyperOS: Налаштування → Програми → Фоновий автозапуск. Увімкніть СвітлячОК.":"Якщо виробник має окреме налаштування автозапуску, дозвольте його.","Відкрити автозапуск",this::autostart);
        backgroundItem("Пауза невикористаних програм","Перевірте вручну",YELLOW,"Вимкніть «Призупиняти дії програми, якщо не використовується» або «Видаляти дозволи», якщо такий пункт є.","Відкрити параметри програми",this::appDetails);
        if(xiaomi())backgroundItem("Закріплення в останніх програмах","Необов’язково · вручну",MUTED,"Якщо MIUI / HyperOS підтримує замок у списку останніх програм, закріпіть СвітлячОК. Це не гарантує постійну роботу.","Показати інструкцію",()->new AlertDialog.Builder(this).setTitle("Закріплення програми").setMessage("Відкрийте останні програми системною кнопкою або жестом, утримайте картку СвітлячОК та натисніть замок, якщо він доступний.").setPositiveButton("Зрозуміло",null).show());
        add(body,button("Оновити перевірку",false,this::render),14);
        add(body,button("Тестове сповіщення",true,()->{if(!Store.prefs(this).getBoolean("notify",true)||!nm.areNotificationsEnabled()||!channelOn){Toast.makeText(this,"Спочатку дозвольте сповіщення у програмі та Android",Toast.LENGTH_LONG).show();return;}PushService.notice(this,"СвітлячОК · Тест","Це локальна перевірка сповіщень, не подія Tuya.");}),14);
        LinearLayout info=tile(body,false);info.addView(text("Важливо",17,YELLOW,true));add(info,text("Цей екран лише налаштовує дозволи. Прямий фоновий зв’язок із Tuya та автоматичне відновлення після перезавантаження ще не реалізовані. Android може зупинити програму навіть із дозволами.",14,MUTED,false),6);
    }
    void device(){LinearLayout v=vertical();v.setPadding(dp(20),dp(8),dp(20),dp(8));EditText name=new EditText(this);name.setSingleLine();name.setHint("Назва розетки");name.setText(Store.prefs(this).getString("name","Дім"));v.addView(name);EditText id=new EditText(this);id.setSingleLine();id.setHint("Tuya Device ID");id.setText(Store.prefs(this).getString("device_id",""));v.addView(id);new AlertDialog.Builder(this).setTitle("Підключення Smart Life / Tuya").setView(v).setMessage("ID пристрою з Tuya IoT. Зміна ID очищає історію попереднього пристрою. Потрібен налаштований сервер.").setPositiveButton("Зберегти",(a,b)->{String value=id.getText().toString().trim();android.content.SharedPreferences p=Store.prefs(this);android.content.SharedPreferences.Editor ed=p.edit().putString("name",name.getText().toString().trim()).putString("device_id",value);if(!value.equals(p.getString("device_id","")))ed.remove("events");ed.apply();render();}).setNegativeButton("Скасувати",null).show();}
    void permission(){if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},10);else Toast.makeText(this,"Перевірте системні налаштування сповіщень",Toast.LENGTH_SHORT).show();}
    void firebase(){if(FirebaseApp.getApps(this).isEmpty())return;FirebaseMessaging.getInstance().getToken().addOnSuccessListener(t->Store.prefs(this).edit().putString("token",t).apply());}
}

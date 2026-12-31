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
import java.text.SimpleDateFormat;
import java.util.*;

public class MainActivity extends Activity {
    private AppUpdater updater; private TuyaSetup tuya; private OutageSchedule outages;
    int BG=0xff06172d, BLUE=0xff0b416e, DARK=0xff092443, EDGE=0xff317db3, YELLOW=0xffffd324, WHITE=0xfff5f9ff, MUTED=0xffa9c9e8;
    private boolean glassTheme;
    String appearance=AppTheme.CLASSIC;
    boolean isLight(){return AppTheme.LIGHT.equals(appearance);}
    boolean isGraphite(){return AppTheme.GRAPHITE.equals(appearance);}
    int green(){return isLight()?0xff087744:glassTheme?0xff51df8a:0xff9ee8a5;}
    int red(){return isLight()?0xffc32738:glassTheme?0xffff555f:0xffff7777;}
    int orange(){return isLight()?0xffa95704:0xffff9b39;}
    int chargeColor(int tier){return tier==ChargeLevels.UNKNOWN?MUTED:tier==ChargeLevels.CRITICAL?(isLight()?red():0xffff525b):tier==ChargeLevels.VERY_LOW?orange():tier==ChargeLevels.LOW?YELLOW:(isLight()?green():0xff51df8a);}
    int seriesColor(int index,int fallback){
        if(!isLight())return fallback;
        int[] palette={0xff956800,0xff1768a8,0xff087744,0xffc32765,0xffa95704,0xff6d45ae,0xff007b79,0xffa22995,0xff172c42,0xff4759ad,0xff647b16,0xffa13c60};
        return index<palette.length?palette[index]:Color.HSVToColor(new float[]{(index*137.508f)%360,.78f,.58f});
    }
    int tone(int color){
        if(color==0xff9ee8a5)return green();
        if(color==0xffff7777||color==0xffff9a9a)return glassTheme?red():color;
        if(isLight()&&(color==0xffffd324||color==0xffffdb82))return YELLOW;
        if(isLight()&&color==VoltageOutages.COLOR)return orange();
        if(isLight()&&color==ManualOutages.COLOR)return 0xff7946b4;
        return color;
    }
    TextView autonomyForecastRemaining,autonomyForecastUntil; View autonomyForecastUntilDivider; AppTheme.Meter autonomyForecastMeter;
    boolean isGlass(){return glassTheme;}
    int selectedText(){return glassTheme?YELLOW:BG;}
    private void applyTheme(){
        appearance=AppTheme.current(this);glassTheme=!AppTheme.CLASSIC.equals(appearance);
        BG=glassTheme?AppTheme.GLASS_BG:0xff06172d;BLUE=glassTheme?AppTheme.GLASS_BLUE:0xff0b416e;
        DARK=glassTheme?AppTheme.GLASS_DARK:0xff092443;EDGE=glassTheme?AppTheme.GLASS_EDGE:0xff317db3;
        YELLOW=glassTheme?AppTheme.GLASS_YELLOW:0xffffd324;WHITE=glassTheme?AppTheme.GLASS_WHITE:0xfff5f9ff;MUTED=glassTheme?AppTheme.GLASS_MUTED:0xffa9c9e8;
        if(isGraphite()){BG=0xff14181e;BLUE=0xff252c34;DARK=0xff1b2128;EDGE=0xff485562;YELLOW=0xffffce34;WHITE=0xfff3f6fa;MUTED=0xffb0becd;}
        if(isLight()){BG=0xfff0f4f9;BLUE=0xffffffff;DARK=0xffe7eef6;EDGE=0xffbacbde;YELLOW=0xff956800;WHITE=0xff172c42;MUTED=0xff536b83;}
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        int flags=getWindow().getDecorView().getSystemUiVisibility();
        int light=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        getWindow().getDecorView().setSystemUiVisibility(isLight()?flags|light:flags&~light);
        if(shell!=null)shell.setBackground(pageBackground());
    }
    private Drawable pageBackground(){if(isLight()||isGraphite())return new ColorDrawable(BG);return glassTheme?new AppTheme.Backdrop():new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xff06172d,0xff09284a,0xff041327});}
    void selectTheme(String theme){if(theme.equals(appearance))return;AppTheme.set(this,theme);applyTheme();render();}
    void styleSwitch(Switch sw){AppTheme.tintSwitch(this,sw);}

    final Map<String,TextView> socketValues=new LinkedHashMap<>(),socketTimes=new LinkedHashMap<>(),socketWatts=new LinkedHashMap<>();
    TextView powerValue,autonomyForecastValue,autonomyForecastDetail,outageNowLabel; long outageNowAt; boolean outageNowSnapshot; long lastForecastMinute=-1; String powerSocket=""; String autonomySession=""; boolean autonomyLoadsExpanded=false,autonomyReadingsExpanded=false,autonomyComparisonExpanded=false,autonomyRechargeExpanded=false,autonomyMonitorExpanded=false,autonomyResultsExpanded=false,autonomyHistoryExpanded=false,autonomySeriesLoadExpanded=false,autonomyRechargeHistoryExpanded=false;
    final Set<String> autonomyChargeExpanded=new HashSet<>();
    LinearLayout root, body, shell, navigation; FrameLayout pageHost; TextView voltageValue,voltageLabel,voltageRefresh; android.animation.ObjectAnimator voltageAnimation; ScrollView contentScroll; int renderedPage=-1; boolean renderedBackground; final boolean[] sections=new boolean[8]; int page=0, period=0; int statOffset=0, historyMask=0; final boolean[] statsExpanded=new boolean[3]; boolean diagnosticsPage=false,openAutonomyMonitor=false; boolean splash=true, backgroundPage=false; Handler h=new Handler(Looper.getMainLooper());
    final String[] tabs={"Головна","Історія","Статистика","Налаштування","Автономність"}; final String[] icons={"⌂","▤","▥","⚙","🔋"};
    final android.content.SharedPreferences.OnSharedPreferenceChangeListener change=(p,k)->{if(!splash&&("events".equals(k)||"monitor_status".equals(k)|| (((k!=null&&k.endsWith(":"+Voltage.HISTORY))||ManualOutages.KEY.equals(k)||VoltageOutages.IGNORED.equals(k)||VoltageOutages.USER.equals(k))&&(page==0||page==1||page==2))||((Store.CONNECTION_HISTORY.equals(k)||Store.SCHEDULE_HISTORY.equals(k))&&page==1)||("outage_cache_fetched".equals(k)&&(page==0||page==2||page==4||diagnosticsPage))||((AutonomyReminder.DUE.equals(k)||AutonomyReminder.ERROR.equals(k))&&page==4)||(StationRecharge.SUMMARY.equals(k)&&(page==0||page==4))||((diagnosticsPage||page==3&&sections[6])&&(MonitorService.MQTT_OK.equals(k)||MonitorService.REST_OK.equals(k)||MonitorService.REST_ERROR.equals(k)||MonitorService.MQTT_RETRY.equals(k)||MonitorService.REST_RETRY.equals(k)||ScheduleJob.RETRY_AT.equals(k)||ScheduleJob.ERROR.equals(k)))))h.post(this::render);};
    final HistoryPeriod.Selection historyPeriod=new HistoryPeriod.Selection();
    long lastHistoryDay=-1,lastHistoryMinute=-1;
    String voltageSocket="";
    private boolean reopenHome=false;
    private int pendingStatJump=0;
    long lastStatMinute=-1,lastRechargeMinute=-1;
    final TimelinePanel.Zoom timelineZoom=new TimelinePanel.Zoom(),voltageZoom=new TimelinePanel.Zoom();
    void resetZoom(){timelineZoom.reset();voltageZoom.reset();}
    boolean timelineGesture=false,timelineRenderPending=false;
    void finishTimelineGesture(){timelineGesture=false;if(timelineRenderPending){timelineRenderPending=false;h.post(this::render);}}
    final Runnable tick=new Runnable(){public void run(){if(swipeOrigin!=null){h.postDelayed(this,1000);return;}if(voltageLabel!=null)updateVoltage();if(!splash&&page==0&&outageNowLabel!=null)updateOutageNow();if(outages!=null&&page==0&&!splash)outages.tick();long minute=System.currentTimeMillis()/60000;if(!splash&&page==0&&autonomyForecastValue!=null&&minute!=lastForecastMinute){lastForecastMinute=minute;AutonomyForecast.updateHome(MainActivity.this);}if(!splash&&page==4&&autonomyRechargeExpanded&&minute!=lastRechargeMinute){lastRechargeMinute=minute;render();}if(!splash&&page==2&&minute!=lastStatMinute){lastStatMinute=minute;render();}if(!splash&&page==1&&minute!=lastHistoryMinute){lastHistoryMinute=minute;if(TimelinePanel.dayStart(System.currentTimeMillis())!=lastHistoryDay)render();}h.postDelayed(this,1000);}};
    @Override public void onCreate(Bundle b){super.onCreate(b);applyTheme();Store.beginConnectionHistory(this);Voltage.migrate(this);updater=new AppUpdater(this);tuya=new TuyaSetup(this);outages=new OutageSchedule(this);PushService.clearRetiredIntegration(this);Store.prefs(this).edit().remove("demo").remove("demo_events").remove("auto_update_check").remove("token").apply();getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);PushService.channels(this);Store.prefs(this).registerOnSharedPreferenceChangeListener(change);handleAutonomyIntent(getIntent());showSplash();h.postDelayed(()->{if(isFinishing()||isDestroyed())return;splash=false;render();if(Store.prefs(this).getBoolean("monitor_enabled",false)&&TuyaClient.hasSession(this)){try{MonitorService.start(this);}catch(RuntimeException ignored){}}},1150);}
    @Override protected void onStart(){super.onStart();if(reopenHome){reopenHome=false;prepareTab(0);}StationRecharge.requestHistory(this,false);h.removeCallbacks(tick);h.post(tick);if(!splash)render();ScheduleJob.sync(this);}
    @Override protected void onResume(){super.onResume();if(updater!=null)updater.resume();AutonomyReminder.sync(this);AutonomyForecast.sync(this);if(!splash&&(page==4||page==3))render();}
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);setIntent(intent);cancelSwipeImmediately();reopenHome=false;
        if(intent!=null&&(intent.getBooleanExtra(UnknownChargeNotice.OPEN,false)||intent.getBooleanExtra(AutonomyReminder.OPEN,false)))handleAutonomyIntent(intent);
        else {prepareTab(0);render();}
    }
    private void handleAutonomyIntent(Intent intent){
        if(intent==null)return;
        if(intent.getBooleanExtra(UnknownChargeNotice.OPEN,false)){
            intent.removeExtra(UnknownChargeNotice.OPEN);page=0;backgroundPage=false;diagnosticsPage=false;
            if(!splash)render();return;
        }
        if(!intent.getBooleanExtra(AutonomyReminder.OPEN,false))return;
        intent.removeExtra(AutonomyReminder.OPEN);
        String active=Autonomy.activeId(this);
        if(Autonomy.enabled(this)&&!active.isEmpty()){
            page=4;openAutonomyMonitor=true;if(!active.equals(autonomySession)){autonomyReadingsExpanded=false;autonomyComparisonExpanded=false;}autonomySession=active;backgroundPage=false;diagnosticsPage=false;render();
        }
    }
    @Override public void onRequestPermissionsResult(int requestCode,String[] permissions,int[] results){super.onRequestPermissionsResult(requestCode,permissions,results);if(!splash&&page==3)render();}
    @Override public void onBackPressed(){if(swipeOrigin!=null){cancelSwipeImmediately();return;}if(backgroundPage||diagnosticsPage){backgroundPage=false;diagnosticsPage=false;render();}else super.onBackPressed();}
    @Override protected void onPause(){if(updater!=null)updater.pause();super.onPause();}
    @Override protected void onStop(){reopenHome=true;cancelSwipeImmediately();h.removeCallbacks(tick);stopVoltageAnimation();super.onStop();}
    @Override protected void onDestroy(){releaseSwipeResources();h.removeCallbacksAndMessages(null);stopVoltageAnimation();Store.prefs(this).unregisterOnSharedPreferenceChangeListener(change);if(updater!=null)updater.close();if(tuya!=null)tuya.close();if(outages!=null)outages.close();super.onDestroy();}
    int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    ArrayList<Store.Event> events(){return Store.events(this);}
    Store.Event latest(){ArrayList<Store.Event>a=events();return a.isEmpty()?null:a.get(a.size()-1);}
    static String duration(long ms){long m=Math.max(0,ms)/60000;return (m/60)+" год "+(m%60)+" хв";}
    static String shortDuration(long ms){long m=Math.max(0,ms)/60000;return m==0?"менше 1 хв":m<60?m+" хв":(m/60)+" год"+(m%60==0?"":" "+(m%60)+" хв");}
    static String clock(long ms){long s=Math.max(0,ms)/1000;return String.format(Locale.ROOT,"%02d:%02d:%02d",s/3600,(s/60)%60,s%60);}
    String diagnosticDate(long t){return new SimpleDateFormat("dd.MM.yyyy · HH:mm:ss",new Locale("uk","UA")).format(new Date(t));}
    String date(long t){return new SimpleDateFormat("dd.MM.yyyy · HH:mm",new Locale("uk","UA")).format(new Date(t));}
    LinearLayout vertical(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);l.setClipChildren(false);l.setClipToPadding(false);return l;}
    LinearLayout horizontal(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setClipChildren(false);l.setClipToPadding(false);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    TextView text(String s,int size,int color,boolean bold){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(tone(color));if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return v;}
    void center(TextView t){t.setGravity(Gravity.CENTER);}
    GradientDrawable gradient(boolean gold,boolean active){if(glassTheme)return AppTheme.card(this,gold,active);int[] colors=gold?new int[]{0xfffff38b,0xffffd324,0xffd98c02}:new int[]{0xff236695,0xff0c365b,0xff071c35};GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,colors);g.setCornerRadius(dp(17));g.setStroke(dp(active?2:1),gold?0xffffed85:active?YELLOW:EDGE);return g;}
    void raised(View v,boolean gold,boolean active){v.setBackground(gradient(gold,active));v.setElevation(dp(glassTheme?2:8));if(Build.VERSION.SDK_INT>=28){v.setOutlineAmbientShadowColor(0xff000000);v.setOutlineSpotShadowColor(0xff000000);} }
    void press(View v,Runnable r){v.setClickable(true);v.setFocusable(true);v.setForeground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff),null,null));v.setOnClickListener(x->r.run());}
    void add(LinearLayout p,View v,int top){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(top);p.addView(v,lp);}
    LinearLayout tile(LinearLayout p,boolean active){LinearLayout v=vertical();v.setPadding(dp(16),dp(14),dp(16),dp(14));raised(v,false,active);add(p,v,14);return v;}
    // Compact top-level accordion tiles, shared across all visual themes.
    LinearLayout accordionTile(LinearLayout p){LinearLayout v=vertical();v.setPadding(dp(12),dp(5),dp(12),dp(5));raised(v,false,false);add(p,v,6);return v;}
    void accordionHeading(LinearLayout header){header.setMinimumHeight(dp(44));}
    TextView button(String name,boolean gold,Runnable r){TextView b=text(name,16,gold?selectedText():WHITE,true);center(b);b.setMinHeight(dp(51));b.setPadding(dp(10),dp(10),dp(10),dp(10));raised(b,gold,false);press(b,r);return b;}
    void showSplash(){LinearLayout s=vertical();s.setBackgroundColor(BG);s.setGravity(Gravity.CENTER);ImageView img=new ImageView(this);img.setImageResource(R.drawable.splash_art);img.setScaleType(ImageView.ScaleType.FIT_CENTER);s.addView(img,new LinearLayout.LayoutParams(-1,0,1));ProgressBar pb=new ProgressBar(this);pb.setIndeterminateTintList(ColorStateList.valueOf(YELLOW));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(40),dp(40));lp.bottomMargin=dp(40);s.addView(pb,lp);setContentView(s);}
    boolean outageEnabled(){return Store.prefs(this).getBoolean("show_outage_schedule",true);}
    /** The bottom menu is stationary; the two real page views move inside
     * a clipped viewport. Rendering is deferred during a pointer gesture. */
    private void ensureShell(){
        if(shell!=null)return;
        shell=vertical();shell.setClipChildren(true);shell.setClipToPadding(true);
        shell.setBackground(pageBackground());
        shell.setPadding(dp(12),dp(7),dp(12),dp(8));
        pageHost=new FrameLayout(this);pageHost.setClipChildren(true);pageHost.setClipToPadding(true);pageHost.setClickable(true);pageHost.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        shell.addView(pageHost,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(shell);
    }
    void render(){
        if(splash||isFinishing()||isDestroyed())return;
        if(swipeOrigin!=null||swipeTracking){swipeRenderPending=true;return;}
        swipeRenderPending=false;
        if(page==4&&!Autonomy.enabled(this))page=0;
        if(page==2&&timelineGesture){timelineRenderPending=true;return;}
        int oldY=renderedPage==page&&renderedBackground==backgroundPage&&contentScroll!=null?contentScroll.getScrollY():0;
        ensureShell();buildPage(oldY);
        pageHost.removeAllViews();pageHost.addView(root,new FrameLayout.LayoutParams(-1,-1));buildNavigation();
    }
    private void buildPage(int oldY){
        if(page!=renderedPage){autonomyLoadsExpanded=false;autonomyReadingsExpanded=false;autonomyComparisonExpanded=false;autonomyRechargeExpanded=false;autonomyMonitorExpanded=false;autonomyResultsExpanded=false;autonomyHistoryExpanded=false;autonomySeriesLoadExpanded=false;autonomyRechargeHistoryExpanded=false;autonomyChargeExpanded.clear();}
        if(page==4&&openAutonomyMonitor){autonomyMonitorExpanded=true;openAutonomyMonitor=false;}
        renderedPage=page;renderedBackground=backgroundPage;contentScroll=null;outages.detach();stopVoltageAnimation();
        voltageValue=null;voltageLabel=null;voltageRefresh=null;socketValues.clear();socketTimes.clear();socketWatts.clear();powerValue=null;autonomyForecastValue=null;autonomyForecastDetail=null;autonomyForecastRemaining=null;autonomyForecastUntil=null;autonomyForecastUntilDivider=null;autonomyForecastMeter=null;outageNowLabel=null;
        root=vertical();root.setClipChildren(true);root.setClipToPadding(true);
        LinearLayout head=horizontal();ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.firefly);if(glassTheme){GradientDrawable clip=new GradientDrawable();clip.setColor(DARK);clip.setCornerRadius(dp(12));logo.setBackground(clip);logo.setClipToOutline(true);}head.addView(logo,new LinearLayout.LayoutParams(dp(48),dp(48)));TextView name=text(page==0?"СвітлячОК":backgroundPage&&page==3?"Фонова робота":diagnosticsPage&&page==3?"Діагностика":tabs[page],23,WHITE,true);name.setPadding(dp(9),0,0,0);head.addView(name,new LinearLayout.LayoutParams(0,-2,1));if(page==1||page==2){View filter=new FilterIcon(this,page==1?historyMask!=0||historyPeriod.period!=0||historyPeriod.offset!=0:period!=0||statOffset!=0);filter.setContentDescription("Фільтр");press(filter,()->showFilter(page==1));head.addView(filter,new LinearLayout.LayoutParams(dp(44),dp(44)));}add(root,head,0);
        body=vertical();
        if(page==0){body.setPadding(dp(4),dp(2),dp(4),dp(5));HomeFit fit=new HomeFit();fit.addView(body,new android.view.ViewGroup.LayoutParams(-1,-2));root.addView(fit,new LinearLayout.LayoutParams(-1,0,1));}
        else {ScrollView scroll=new ScrollView(this);contentScroll=scroll;scroll.setFillViewport(false);scroll.setClipToPadding(true);scroll.setClipChildren(true);scroll.setVerticalScrollBarEnabled(false);body.setPadding(dp(4),dp(3),dp(4),dp(12));scroll.addView(body,new ScrollView.LayoutParams(-1,-2));FrameLayout viewport=new FrameLayout(this);viewport.setClipChildren(true);viewport.setClipToPadding(true);viewport.addView(scroll,new FrameLayout.LayoutParams(-1,-1));root.addView(viewport,new LinearLayout.LayoutParams(-1,0,1));if(oldY>0)scroll.addOnLayoutChangeListener(new View.OnLayoutChangeListener(){
                @Override public void onLayoutChange(View v,int l,int t,int r,int b,int oldL,int oldT,int oldR,int oldB){scroll.removeOnLayoutChangeListener(this);scroll.scrollTo(0,oldY);}
            });}
        if(page==0)home();else if(page==1)history();else if(page==2)statistics();else if(page==4)Autonomy.show(this);else if(backgroundPage)backgroundSettings();else if(diagnosticsPage)diagnostics();else settings();
    }
    private void buildNavigation(){
        if(navigation!=null)shell.removeView(navigation);
        LinearLayout nav=horizontal();nav.setPadding(glassTheme?dp(4):0,dp(5),glassTheme?dp(4):0,dp(3));if(glassTheme){nav.setBackground(AppTheme.card(this,false,false));}boolean autonomy=Autonomy.enabled(this);
        for(int i:PageSwipe.order(autonomy)){
            final int j=i;LinearLayout item=vertical();item.setGravity(Gravity.CENTER);item.setPadding(dp(2),dp(7),dp(2),dp(7));
            if(glassTheme){if(i==page)item.setBackground(AppTheme.card(this,true,false));
                item.addView(new AppTheme.NavIcon(this,i,i==page?YELLOW:MUTED),new LinearLayout.LayoutParams(dp(24),dp(24)));}
            else{raised(item,i==page,false);TextView ic=text(icons[i],24,i==page?BG:MUTED,true);center(ic);item.addView(ic);}
            TextView t=text(tabs[i],10,i==page?selectedText():glassTheme?MUTED:WHITE,true);center(t);
            if(autonomy){t.setMaxLines(2);t.setAutoSizeTextTypeUniformWithConfiguration(8,10,1,android.util.TypedValue.COMPLEX_UNIT_SP);item.addView(t,new LinearLayout.LayoutParams(-1,dp(25)));}else item.addView(t);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(2),0,dp(2),0);nav.addView(item,lp);press(item,()->selectTab(j));
        }
        navigation=nav;shell.addView(navigation,new LinearLayout.LayoutParams(-1,-2));
    }
    private void prepareTab(int j){
        if(j==3&&page!=3)Arrays.fill(sections,false);
        if(page!=j){resetZoom();timelineGesture=false;timelineRenderPending=false;
            if(j==1){historyMask=0;historyPeriod.select(HistoryPeriod.DAY);}
            if(j==2){period=0;statOffset=0;voltageSocket="";pendingStatJump=0;Arrays.fill(statsExpanded,false);}
        }
        page=j;backgroundPage=false;diagnosticsPage=false;
    }
    private void openVoltageGraph(String id){
        prepareTab(2);period=0;statOffset=0;voltageSocket=id;Arrays.fill(statsExpanded,false);statsExpanded[1]=true;pendingStatJump=1;render();
    }
    private void openOutageList(){
        prepareTab(2);period=0;statOffset=0;voltageSocket="";Arrays.fill(statsExpanded,false);statsExpanded[0]=true;pendingStatJump=2;render();
    }
    void jumpToStats(View target,int type){
        if(page!=2||pendingStatJump!=type||contentScroll==null)return;
        pendingStatJump=0;
        final ScrollView scroll=contentScroll;
        scroll.addOnLayoutChangeListener(new View.OnLayoutChangeListener(){
            @Override public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob){
                scroll.removeOnLayoutChangeListener(this);
                if(contentScroll!=scroll||page!=2||!target.isAttachedToWindow())return;
                android.graphics.Rect rect=new android.graphics.Rect();target.getDrawingRect(rect);scroll.offsetDescendantRectToMyCoords(target,rect);scroll.scrollTo(0,Math.max(0,rect.top));
            }
        });
    }
    private void selectTab(int j){
        if(swipeOrigin!=null)return;
        prepareTab(j);render();
    }
    private float swipeX,swipeY,swipeWidth,swipeDistance;
    private int swipeDirection;
    private boolean swipeTracking,swipeRenderPending,ignoreTouchUntilUp;
    private VelocityTracker swipeVelocity;
    private android.animation.ValueAnimator swipeAnimator;
    private SwipeOrigin swipeOrigin;
    /** Preserve UI state when the user pulls a neighbour and then cancels. */
    private final class SwipeOrigin {
        final LinearLayout view=root;
        final int originalPage=page,scrollY=contentScroll==null?0:contentScroll.getScrollY();
        final boolean background=backgroundPage,diagnostics=diagnosticsPage,loads=autonomyLoadsExpanded,readings=autonomyReadingsExpanded,comparison=autonomyComparisonExpanded,recharge=autonomyRechargeExpanded,monitor=autonomyMonitorExpanded,results=autonomyResultsExpanded,history=autonomyHistoryExpanded,seriesLoad=autonomySeriesLoadExpanded,rechargeHistory=autonomyRechargeHistoryExpanded;
        final Set<String> chargeExpanded=new HashSet<>(autonomyChargeExpanded);
        final boolean[] expanded=sections.clone(),statExpanded=statsExpanded.clone();
        final int savedHistoryMask=historyMask,savedHistoryPeriod=historyPeriod.period,savedHistoryOffset=historyPeriod.offset,savedPeriod=period,savedStatOffset=statOffset;
        final String session=autonomySession,savedVoltageSocket=voltageSocket;
        final double zoom=timelineZoom.scale,offset=timelineZoom.offset,vZoom=voltageZoom.scale,vOffset=voltageZoom.offset;
        void restore(){
            page=originalPage;renderedPage=originalPage;backgroundPage=background;renderedBackground=background;diagnosticsPage=diagnostics;
            autonomyLoadsExpanded=loads;autonomyReadingsExpanded=readings;autonomyComparisonExpanded=comparison;autonomyRechargeExpanded=recharge;autonomyMonitorExpanded=monitor;autonomyResultsExpanded=results;autonomyHistoryExpanded=history;autonomySeriesLoadExpanded=seriesLoad;autonomyRechargeHistoryExpanded=rechargeHistory;autonomyChargeExpanded.clear();autonomyChargeExpanded.addAll(chargeExpanded);autonomySession=session;voltageSocket=savedVoltageSocket;
            System.arraycopy(expanded,0,sections,0,sections.length);timelineZoom.scale=zoom;timelineZoom.offset=offset;voltageZoom.scale=vZoom;voltageZoom.offset=vOffset;historyMask=savedHistoryMask;historyPeriod.period=savedHistoryPeriod;historyPeriod.offset=savedHistoryOffset;period=savedPeriod;statOffset=savedStatOffset;System.arraycopy(statExpanded,0,statsExpanded,0,statsExpanded.length);
            timelineGesture=false;timelineRenderPending=false;
        }
    }
    private boolean inside(View v,float x,float y){
        if(v==null||v.getVisibility()!=View.VISIBLE)return false;
        android.graphics.Rect rect=new android.graphics.Rect();android.graphics.Point offset=new android.graphics.Point();
        if(!v.getGlobalVisibleRect(rect,offset))return false;
        int[] screen=new int[2];v.getLocationOnScreen(screen);rect.offset(screen[0]-offset.x,screen[1]-offset.y);
        return rect.contains((int)x,(int)y);
    }
    private boolean swipeBlocked(View v,float x,float y){
        if(!inside(v,x,y))return false;
        // Keep vertical scrolling, switches, number wheels and zoomable plots independent.
        if(v instanceof HorizontalScrollView||v instanceof SeekBar||v instanceof CompoundButton||
           v instanceof EditText||v instanceof NumberPicker||v instanceof TimelinePanel.Bar||
           v.getClass().getName().contains("VoltageGraph$"))return true;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=g.getChildCount()-1;i>=0;i--)if(swipeBlocked(g.getChildAt(i),x,y))return true;}
        return false;
    }
    private void recycleSwipeVelocity(){if(swipeVelocity!=null){swipeVelocity.recycle();swipeVelocity=null;}}
    private void beginSwipe(int destination,int direction,float dx){
        swipeOrigin=new SwipeOrigin();swipeDirection=direction;swipeWidth=pageHost.getWidth();
        prepareTab(destination);buildPage(0);
        root.setTranslationX(direction*swipeWidth);
        pageHost.addView(root,new FrameLayout.LayoutParams(-1,-1));
        // Neither page receives taps/accessibility actions while in transit.
        swipeOrigin.view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        moveSwipe(dx);
    }
    private void dragSwipe(float dx){
        // Permit reversing across the start point to expose the other neighbour.
        if(swipeOrigin!=null&&swipeDirection*dx>dp(12)){
            int direction=-swipeDirection;
            int destination=PageSwipe.adjacent(swipeOrigin.originalPage,Autonomy.enabled(this),direction==1);
            if(destination!=swipeOrigin.originalPage){
                pageHost.removeView(root);swipeOrigin.restore();swipeDirection=direction;
                prepareTab(destination);buildPage(0);root.setTranslationX(direction*swipeWidth);
                root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                pageHost.addView(root,new FrameLayout.LayoutParams(-1,-1));
            }
        }
        moveSwipe(dx);
    }
    private void moveSwipe(float dx){
        if(swipeOrigin==null)return;
        swipeDistance=PageSwipe.dragDistance(dx,swipeDirection,swipeWidth);
        swipeOrigin.view.setTranslationX(-swipeDirection*swipeDistance);
        root.setTranslationX(swipeDirection*(swipeWidth-swipeDistance));
    }
    private void settleSwipe(boolean commit,float velocity){
        if(swipeOrigin==null||swipeAnimator!=null)return;
        swipeTracking=false;recycleSwipeVelocity();
        float target=commit?swipeWidth:0;
        float remaining=Math.abs(target-swipeDistance);
        if(remaining<1f){finishSwipe(commit);return;}
        swipeAnimator=android.animation.ValueAnimator.ofFloat(swipeDistance,target);
        swipeAnimator.setDuration(PageSwipe.settleDuration(remaining,swipeWidth,velocity));
        swipeAnimator.setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f));
        swipeAnimator.addUpdateListener(animation->moveSwipe(-swipeDirection*(Float)animation.getAnimatedValue()));
        swipeAnimator.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator animator){swipeAnimator=null;finishSwipe(commit);}
        });
        swipeAnimator.start();
    }
    private void finishSwipe(boolean commit){
        SwipeOrigin origin=swipeOrigin;if(origin==null)return;
        swipeOrigin=null;swipeTracking=false;recycleSwipeVelocity();
        boolean refresh=swipeRenderPending;swipeRenderPending=false;
        if(commit){
            pageHost.removeView(origin.view);root.setTranslationX(0);root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            buildNavigation();if(refresh)render();
        }else{
            // Rebind all live dashboard references after cancelling. Preserve
            // original scroll position, settings sections, and collapsed cards.
            origin.restore();buildPage(origin.scrollY);
            pageHost.removeAllViews();pageHost.addView(root,new FrameLayout.LayoutParams(-1,-1));
            buildNavigation();
        }
    }
    private void cancelSwipeImmediately(){
        if(swipeAnimator!=null){swipeAnimator.removeAllListeners();swipeAnimator.cancel();swipeAnimator=null;}
        swipeTracking=false;ignoreTouchUntilUp=false;recycleSwipeVelocity();
        if(swipeOrigin!=null)finishSwipe(false);
        else if(swipeRenderPending){swipeRenderPending=false;render();}
    }
    private void releaseSwipeResources(){
        if(swipeAnimator!=null){swipeAnimator.removeAllListeners();swipeAnimator.cancel();swipeAnimator=null;}
        swipeOrigin=null;swipeTracking=false;swipeRenderPending=false;recycleSwipeVelocity();
    }
    private void flushSwipeRender(){
        if(swipeRenderPending&&swipeOrigin==null&&!swipeTracking){swipeRenderPending=false;render();}
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        int action=event.getActionMasked();
        if(swipeAnimator!=null||ignoreTouchUntilUp){
            // Do not turn a tap during the settling animation into a click.
            if(action==MotionEvent.ACTION_DOWN)ignoreTouchUntilUp=true;
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){ignoreTouchUntilUp=false;flushSwipeRender();}
            return true;
        }
        if(action==MotionEvent.ACTION_DOWN){
            swipeX=event.getRawX();swipeY=event.getRawY();recycleSwipeVelocity();
            swipeTracking=!splash&&root!=null&&pageHost!=null&&pageHost.getWidth()>0&&!timelineGesture&&inside(root,swipeX,swipeY)&&!swipeBlocked(root,swipeX,swipeY);
            if(swipeTracking)swipeVelocity=VelocityTracker.obtain();
        }
        if(swipeVelocity!=null)swipeVelocity.addMovement(event);
        float dx=event.getRawX()-swipeX,dy=event.getRawY()-swipeY;
        if(swipeOrigin!=null){
            if(action==MotionEvent.ACTION_POINTER_DOWN||event.getPointerCount()>1||action==MotionEvent.ACTION_CANCEL){
                if(action!=MotionEvent.ACTION_CANCEL)ignoreTouchUntilUp=true;settleSwipe(false,0);return true;
            }
            if(action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_UP)dragSwipe(dx);
            if(action==MotionEvent.ACTION_UP){
                float velocity=0;if(swipeVelocity!=null){swipeVelocity.computeCurrentVelocity(1000);velocity=-swipeDirection*swipeVelocity.getXVelocity();}
                boolean commit=PageSwipe.shouldCommit(swipeDistance,swipeWidth,velocity,dp(650),dp(24));
                settleSwipe(commit,velocity);return true;
            }
            return true;
        }
        if(action==MotionEvent.ACTION_POINTER_DOWN||event.getPointerCount()>1){swipeTracking=false;recycleSwipeVelocity();}
        if(swipeTracking&&(action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_UP)){
            float slop=Math.max(ViewConfiguration.get(this).getScaledTouchSlop(),dp(10));
            if(PageSwipe.vertical(dx,dy,slop*1.5f)||timelineGesture){swipeTracking=false;recycleSwipeVelocity();}
            else if(PageSwipe.horizontal(dx,dy,slop)){
                int direction=dx<0?1:-1;int destination=PageSwipe.adjacent(page,Autonomy.enabled(this),direction==1);
                if(destination!=page){
                    MotionEvent cancel=MotionEvent.obtain(event);cancel.setAction(MotionEvent.ACTION_CANCEL);super.dispatchTouchEvent(cancel);cancel.recycle();
                    beginSwipe(destination,direction,dx);
                    if(action==MotionEvent.ACTION_UP){
                        float velocity=0;if(swipeVelocity!=null){swipeVelocity.computeCurrentVelocity(1000);velocity=-direction*swipeVelocity.getXVelocity();}
                        settleSwipe(PageSwipe.shouldCommit(swipeDistance,swipeWidth,velocity,dp(650),dp(24)),velocity);
                    }
                    return true;
                }
                // No wrapping at either edge. Cancel the would-be click.
                MotionEvent cancel=MotionEvent.obtain(event);cancel.setAction(MotionEvent.ACTION_CANCEL);super.dispatchTouchEvent(cancel);cancel.recycle();
                swipeTracking=false;recycleSwipeVelocity();ignoreTouchUntilUp=action!=MotionEvent.ACTION_UP;
                if(!ignoreTouchUntilUp)flushSwipeRender();
                return true;
            }
        }
        boolean end=action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL;
        if(end){swipeTracking=false;recycleSwipeVelocity();}
        boolean handled=super.dispatchTouchEvent(event);
        if(end)flushSwipeRender();
        return handled;
    }
    /** Use the full viewport when the dashboard fits; scale down only when
     * its natural minimum exceeds the available height. Never center a short
     * dashboard as a block: weighted tiles share the available space. */
    final class HomeFit extends android.view.ViewGroup {
        int naturalW,naturalH; float factor=1f;
        HomeFit(){super(MainActivity.this);setClipChildren(true);setClipToPadding(true);}
        @Override protected void onMeasure(int ws,int hs){
            int w=MeasureSpec.getSize(ws),height=MeasureSpec.getSize(hs);
            setMeasuredDimension(w,height);if(getChildCount()==0)return;
            View child=getChildAt(0);
            child.measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
            int minimum=child.getMeasuredHeight();
            factor=minimum>height&&minimum>0?height/(float)minimum:1f;
            // When there is spare space, measure at the exact viewport height.
            // LinearLayout distributes it to the status, statistics and schedule.
            if(factor==1f)child.measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY));
            else if(factor>0f){
                // For unusually long schedules or small screens, preserve full
                // width by measuring in a larger logical viewport before scaling.
                int logicalWidth=(int)Math.ceil(w/(double)factor);
                int logicalHeight=(int)Math.floor(height/(double)factor);
                child.measure(MeasureSpec.makeMeasureSpec(logicalWidth,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
                int required=child.getMeasuredHeight();
                if(required<=logicalHeight)child.measure(MeasureSpec.makeMeasureSpec(logicalWidth,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(logicalHeight,MeasureSpec.EXACTLY));
                else factor=Math.min(factor,height/(float)required);
            }
            naturalW=child.getMeasuredWidth();naturalH=child.getMeasuredHeight();
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            if(getChildCount()==0)return;View child=getChildAt(0);
            child.layout(0,0,naturalW,naturalH);child.setPivotX(0);child.setPivotY(0);
            child.setScaleX(factor);child.setScaleY(factor);
            child.setTranslationX(Math.max(0,(getWidth()-naturalW*factor)/2f));child.setTranslationY(0);
        }
    }
    void addWeighted(LinearLayout parent,View child,int top,float weight){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2,weight);lp.topMargin=dp(top);parent.addView(child,lp);}
    LinearLayout compactTile(LinearLayout parent,boolean active,int top,int pad,float weight){LinearLayout l=vertical();l.setPadding(dp(12),dp(pad),dp(12),dp(pad));raised(l,false,active);addWeighted(parent,l,top,weight);return l;}
    void home(){Store.Event e=MonitorService.visibleConnected?latest():null;
        LinearLayout card=compactTile(body,e!=null&&e.online,5,12,1.1f);card.setGravity(Gravity.CENTER);
        ImageView lamp=new ImageView(this);lamp.setImageResource(e==null?R.drawable.ic_sun_unknown:e.online?R.drawable.ic_sun_on:R.drawable.ic_sun_off);
        lamp.setColorFilter(e!=null&&e.online?YELLOW:glassTheme&&e!=null?0xfffac8a9:MUTED);
        voltageRefresh=text("⟳",27,glassTheme?MUTED:YELLOW,true);center(voltageRefresh);voltageRefresh.setContentDescription("Оновити напругу та потужність усіх розеток");press(voltageRefresh,this::refreshVoltage);
        TextView state=text(e==null?"Статус невідомий":e.online?"Світло є":"Світла немає",glassTheme?26:30,e!=null&&e.online?YELLOW:WHITE,true);
        String since=e==null?"Перевірте підключення в налаштуваннях":(e.snapshot?"Перевірено: ":"З ")+date(e.time);
        if(glassTheme&&e!=null&&e.time>=TimelinePanel.dayStart(System.currentTimeMillis()))since=(e.snapshot?"Виявлено о ":"З ")+new SimpleDateFormat("HH:mm",new Locale("uk","UA")).format(new Date(e.time))+" · сьогодні";
        TextView subtitle=text(since,glassTheme?12:14,MUTED,false);
        boolean knownStatus=e!=null;
        if(knownStatus){
            String title=e.online?"Світло є":"Світла немає",prefix=e.snapshot?" з ≈ ":" з ";
            String when=TimelinePanel.fmt(e.time,"HH:mm");
            android.text.SpannableString styled=new android.text.SpannableString(title+prefix+when);
            styled.setSpan(new android.text.style.ForegroundColorSpan(MUTED),title.length(),title.length()+prefix.length(),0);
            styled.setSpan(new android.text.style.ForegroundColorSpan(e.online?green():red()),title.length()+prefix.length(),styled.length(),0);
            state.setText(styled);
            state.setSingleLine(true);state.setHorizontallyScrolling(false);
            state.setAutoSizeTextTypeUniformWithConfiguration(10,glassTheme?26:30,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            boolean older=TimelinePanel.dayStart(e.time)!=TimelinePanel.dayStart(System.currentTimeMillis());
            if(older||e.snapshot)subtitle.setText((older?TimelinePanel.fmt(e.time,"dd.MM.yyyy"):"")+(older&&e.snapshot?" · ":"")+(e.snapshot?"час виявлення":""));
            else subtitle.setVisibility(View.GONE);
        }
        if(glassTheme){
            LinearLayout top=horizontal();top.setGravity(Gravity.CENTER_VERTICAL);
            top.addView(lamp,new LinearLayout.LayoutParams(dp(40),dp(40)));
            LinearLayout words=vertical();words.setPadding(dp(10),0,dp(2),0);if(knownStatus)words.addView(state,new LinearLayout.LayoutParams(-1,dp(36)));else{state.setMaxLines(2);words.addView(state);}add(words,subtitle,3);
            top.addView(words,new LinearLayout.LayoutParams(0,-2,1));top.addView(voltageRefresh,new LinearLayout.LayoutParams(dp(36),dp(42)));card.addView(top,new LinearLayout.LayoutParams(-1,-2));
        }else{
            LinearLayout top=horizontal();top.setGravity(Gravity.TOP);top.addView(new View(this),new LinearLayout.LayoutParams(dp(44),dp(44)));
            FrameLayout lampCenter=new FrameLayout(this);lampCenter.addView(lamp,new FrameLayout.LayoutParams(dp(52),dp(52),Gravity.CENTER));top.addView(lampCenter,new LinearLayout.LayoutParams(0,dp(52),1));top.addView(voltageRefresh,new LinearLayout.LayoutParams(dp(44),dp(44)));card.addView(top,new LinearLayout.LayoutParams(-1,-2));
            center(state);if(knownStatus)card.addView(state,new LinearLayout.LayoutParams(-1,dp(40)));else card.addView(state);center(subtitle);add(card,subtitle,3);
        }
        if(e!=null&&!e.online){
            // Both themes keep the approved clearly separated elapsed-time row.
            LinearLayout elapsed=horizontal();elapsed.setBackground(AppTheme.inset(this));elapsed.setPadding(dp(10),dp(7),dp(10),dp(7));
            TextView caption=text("Тривалість відключення",glassTheme?11:13,MUTED,false);elapsed.addView(caption,new LinearLayout.LayoutParams(0,-2,1));
            outageNowLabel=text("",21,YELLOW,true);outageNowLabel.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);outageNowLabel.setMaxLines(2);outageNowLabel.setPadding(dp(5),0,0,0);elapsed.addView(outageNowLabel,new LinearLayout.LayoutParams(-2,-2));
            outageNowAt=e.time;outageNowSnapshot=e.snapshot;updateOutageNow();add(card,elapsed,7);
        }
        List<Sockets.Device> devices=Sockets.all(this);
        if(devices.size()<=1){
            if(!devices.isEmpty()){TextView n=text(devices.get(0).name,15,WHITE,true);center(n);press(n,()->openVoltageGraph(devices.get(0).id));add(card,n,5);}
            LinearLayout voltageRow=horizontal();voltageRow.setGravity(Gravity.CENTER);
            voltageValue=text("— В",44,YELLOW,true);center(voltageValue);voltageRow.addView(voltageValue,new LinearLayout.LayoutParams(-2,-2));
            if(!devices.isEmpty())press(voltageRow,()->openVoltageGraph(devices.get(0).id));
            add(card,voltageRow,5);
            if(!devices.isEmpty()&&Power.showHome(this)){powerValue=text("— Вт",28,YELLOW,true);center(powerValue);press(powerValue,()->openVoltageGraph(devices.get(0).id));card.addView(powerValue);}
        }else{
            for(int i=0;i<devices.size();i+=2){LinearLayout row=horizontal();row.setGravity(Gravity.CENTER);for(int j=i;j<Math.min(i+2,devices.size());j++){Sockets.Device d=devices.get(j);LinearLayout item=vertical();item.setGravity(Gravity.CENTER);item.setPadding(dp(glassTheme?8:6),dp(5),dp(glassTheme?8:6),dp(5));item.setBackground(AppTheme.inset(this));TextView n=text(d.name,14,WHITE,true);n.setMaxLines(2);center(n);item.addView(n);TextView val=text("— В",glassTheme?24:28,YELLOW,true);val.setSingleLine(true);val.setAutoSizeTextTypeUniformWithConfiguration(16,glassTheme?24:28,1,android.util.TypedValue.COMPLEX_UNIT_SP);center(val);item.addView(val,new LinearLayout.LayoutParams(-1,dp(34)));if(Power.showHome(this)){TextView watts=text("— Вт",glassTheme?17:22,YELLOW,true);watts.setSingleLine(true);watts.setAutoSizeTextTypeUniformWithConfiguration(13,glassTheme?17:22,1,android.util.TypedValue.COMPLEX_UNIT_SP);center(watts);item.addView(watts,new LinearLayout.LayoutParams(-1,dp(28)));socketWatts.put(d.id,watts);}TextView time=text("Немає даних",11,MUTED,false);center(time);item.addView(time);socketValues.put(d.id,val);socketTimes.put(d.id,time);press(item,()->openVoltageGraph(d.id));item.setContentDescription("Графік напруги · "+d.name);LinearLayout.LayoutParams itemLp=new LinearLayout.LayoutParams(0,-2,1);itemLp.setMargins(dp(3),0,dp(3),0);row.addView(item,itemLp);}add(card,row,4);}
        }
        voltageLabel=text("Напруга в мережі",15,WHITE,false);center(voltageLabel);add(card,voltageLabel,0);updateVoltage();
        long now=System.currentTimeMillis(),start=TimelinePanel.dayStart(now);
        long[] st=TimelinePanel.outageStats(this,events(),TimelinePanel.marks(this),start,now,now);
        long voltageMinutes=Math.round(st[3]/60000.0);
        String voltageDuration=st[2]==0?"—":st[3]>0&&voltageMinutes==0?"менше 1 хв":voltageMinutes+" хв";
        LinearLayout row=horizontal();row.setBaselineAligned(false);
        statTile(row,"Сьогодні без світла",st[2]==0?"—":TimelinePanel.outageDuration(st[0]),voltageDuration);
        statTile(row,"Відключень сьогодні",st[2]==0?"—":String.valueOf(st[1]),st[2]==0&&st[4]==0?"—":String.valueOf(st[4]));
        press(row.getChildAt(row.getChildCount()-1),this::openOutageList);
        addWeighted(body,row,9,0.45f);if(Autonomy.enabled(this))Autonomy.home(this);outages.showHome(body);}
    private void updateOutageNow(){
        if(outageNowLabel==null)return;
        long now=System.currentTimeMillis();
        String value=(outageNowSnapshot?"≈ ":"")+TimelinePanel.outageDuration(Math.max(0,now-outageNowAt));
        if(!value.contentEquals(outageNowLabel.getText()))outageNowLabel.setText(value);
    }
    void refreshVoltage(){
        if(!Store.prefs(this).getBoolean("monitor_enabled",false)||!TuyaClient.hasSession(this)){Toast.makeText(this,"Спочатку увімкніть моніторинг розетки",Toast.LENGTH_SHORT).show();return;}
        try{MonitorService.start(this);MonitorService.requestVoltage();updateVoltage();}catch(RuntimeException e){Toast.makeText(this,"Не вдалося запустити оновлення",Toast.LENGTH_SHORT).show();}
    }
    void stopVoltageAnimation(){if(voltageAnimation!=null){voltageAnimation.cancel();voltageAnimation=null;}if(voltageRefresh!=null)voltageRefresh.setRotation(0);}
    void updateVoltage(){
        if(voltageLabel==null)return;
        Store.Event e=MonitorService.visibleConnected?latest():null;
        double v=e!=null&&e.online?Voltage.value(this):Double.NaN;
        boolean known=Double.isFinite(v);
        int z=known?Voltage.zone(v,Voltage.low(this),Voltage.high(this)):0;
        if(voltageValue!=null){voltageValue.setText(known?Voltage.format(v):"— В");voltageValue.setTextColor(!known?MUTED:z==0?green():red());}
        for(Map.Entry<String,TextView> entry:socketValues.entrySet()){String id=entry.getKey();double value=id.equals(Sockets.primary(this))?v:Voltage.value(this,id);long received=Voltage.received(this,id);boolean enabled=Store.prefs(this).getBoolean("monitor_enabled",false);boolean live=enabled&&(id.equals(Sockets.primary(this))?known:Double.isFinite(value));int interval=Voltage.interval(this);boolean stale=live&&!id.equals(Sockets.primary(this))&&((interval>0&&System.currentTimeMillis()-received>Math.max(120000L,interval*3000L))||(!MonitorService.visibleConnected&&System.currentTimeMillis()-received>120000L));int zone=live?Voltage.zone(value,Voltage.low(this,id),Voltage.high(this,id)):0;entry.getValue().setText(live?Voltage.format(value):"— В");entry.getValue().setTextColor(!live||stale?MUTED:zone==0?green():red());socketTimes.get(id).setText(live&&received>0?(stale?"Останні: ":"")+new SimpleDateFormat("HH:mm:ss",new Locale("uk","UA")).format(new Date(received)):"Немає даних");}

        boolean monitoring=Store.prefs(this).getBoolean("monitor_enabled",false);
        if(powerValue!=null){double w=monitoring&&e!=null&&e.online?Power.value(this,Sockets.primary(this)):Double.NaN;powerValue.setText(Power.format(w));powerValue.setTextColor(Double.isFinite(w)?YELLOW:MUTED);}
        for(Map.Entry<String,TextView> entry:socketWatts.entrySet()){String id=entry.getKey();double w=monitoring&&(!id.equals(Sockets.primary(this))||(e!=null&&e.online))?Power.value(this,id):Double.NaN;entry.getValue().setText(Power.format(w));entry.getValue().setTextColor(Double.isFinite(w)?YELLOW:MUTED);}
        long t=Voltage.received(this,Sockets.primary(this));
        String time=new SimpleDateFormat("HH:mm:ss",new Locale("uk","UA")).format(new Date(t));
        boolean pending=MonitorService.voltagePending()||(!socketValues.isEmpty()&&SecondaryVoltage.manualPending());
        if(voltageRefresh!=null){voltageRefresh.setEnabled(!pending);if(pending&&voltageAnimation==null){voltageAnimation=android.animation.ObjectAnimator.ofFloat(voltageRefresh,View.ROTATION,0f,360f);voltageAnimation.setDuration(900);voltageAnimation.setInterpolator(new android.view.animation.LinearInterpolator());voltageAnimation.setRepeatCount(android.animation.ValueAnimator.INFINITE);voltageAnimation.start();}else if(!pending)stopVoltageAnimation();}
        String error=MonitorService.voltageResult;
        boolean recentError=!error.isEmpty()&&SystemClock.elapsedRealtime()-MonitorService.voltageFinishedAt<8000L;
        voltageLabel.setText(!socketValues.isEmpty()?(pending?"Оновлюємо показники…":(Power.showHome(this)?"Напруга та потужність · час напруги":"Напруга · час отримання")):pending?"Оновлюємо показники…":recentError?error:known?(t>0?"Дані отримано о "+time:"Напруга · час отримання невідомий"):(powerValue!=null&&Double.isFinite(Power.value(this,Sockets.primary(this)))&&monitoring&&e!=null&&e.online?"Потужність · "+new SimpleDateFormat("HH:mm:ss",new Locale("uk","UA")).format(new Date(Power.received(this,Sockets.primary(this)))):"Напруга в мережі · немає даних"));
    }
    void statTile(LinearLayout row,String label,String value,String voltageValue){
        LinearLayout l=vertical();l.setGravity(Gravity.CENTER);l.setPadding(dp(glassTheme?9:7),dp(8),dp(glassTheme?9:7),dp(8));raised(l,false,false);
        TextView t=text(label,glassTheme?12:14,MUTED,!glassTheme);center(t);add(l,t,0);
        TextView v=text(value,glassTheme?22:25,YELLOW,true);center(v);add(l,v,2);
        TimelinePanel.summaryLine(this,l,5);
        TextView caption=text("Через напругу",glassTheme?12:14,VoltageOutages.COLOR,false);center(caption);add(l,caption,0);
        TextView volts=text(voltageValue,glassTheme?20:23,VoltageOutages.COLOR,true);center(volts);add(l,volts,2);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);lp.setMargins(dp(3),0,dp(3),0);row.addView(l,lp);
    }
    void eventTile(ArrayList<Store.Event>a,int i,Set<String> manualPairs,Map<String,VoltageOutagePolicy.Evidence> voltagePairs){
        Store.Event e=a.get(i);int pair=e.online?i-1:i;
        boolean manual=ManualOutages.isMarked(manualPairs,a,pair);VoltageOutagePolicy.Evidence voltage=manual?null:VoltageOutages.evidence(voltagePairs,a,pair);
        LinearLayout l=tile(body,false);
        String title=manual?(e.online?"Розетку під’єднано":"Розетку від’єднано"):voltage!=null?(e.online?"🟢  Живлення відновлено":"🔴  Відключення через напругу"):e.snapshot?(e.online?"🟢  Виявлено онлайн":"🔴  Виявлено офлайн"):e.online?"🟢  Світло з’явилося":"🔴  Світло зникло";
        l.addView(text(title,17,manual?ManualOutages.COLOR:voltage!=null?VoltageOutages.COLOR:WHITE,true));
        if(manual)add(l,text("Ручне відключення · виключено зі статистики",13,ManualOutages.COLOR,true),4);
        if(voltage!=null)add(l,text(VoltageOutages.description(voltage),13,VoltageOutages.COLOR,true),4);
        LinearLayout line=horizontal();TextView when=text(date(e.time),13,MUTED,false);when.setMaxLines(1);when.setHorizontallyScrolling(false);when.setAutoSizeTextTypeUniformWithConfiguration(9,13,1,android.util.TypedValue.COMPLEX_UNIT_SP);line.addView(when,new LinearLayout.LayoutParams(0,dp(23),1));
        if(!manual&&e.online&&i>0&&!a.get(i-1).online&&(voltage!=null||(!e.snapshot&&!a.get(i-1).snapshot))){
            long[] st=TimelinePanel.outageStats(a,TimelinePanel.marks(this),a.get(i-1).time,e.time,System.currentTimeMillis(),manualPairs,voltagePairs);
            String duration=voltage!=null?(e.snapshot||a.get(i-1).snapshot?"Офлайн ≈ ":"Офлайн: ")+TimelinePanel.outageDuration(e.time-a.get(i-1).time):"Без світла: "+(st[2]==0?"—":TimelinePanel.outageDuration(st[0]));
            TextView dur=text(duration,13,voltage!=null?VoltageOutages.COLOR:YELLOW,true);dur.setMaxLines(1);dur.setHorizontallyScrolling(false);dur.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);dur.setAutoSizeTextTypeUniformWithConfiguration(9,13,1,android.util.TypedValue.COMPLEX_UNIT_SP);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(23),1);lp.leftMargin=dp(4);line.addView(dur,lp);}
        add(l,line,5);if(e.snapshot)add(l,text("Час перевірки, не точний час зміни",12,MUTED,false),4);
    }
    void voltageEventTile(Voltage.Event e){LinearLayout l=tile(body,false);l.addView(text(Sockets.name(this,e.id)+" · "+Voltage.title(e.zone)+" · "+Voltage.format(e.volts),17,e.zone==0?green():red(),true));add(l,text(date(e.time)+(e.zone==0?"":" · поріг "+e.limit+" В"),13,MUTED,false),5);}
    void categoryButtons(String[] labels,int selected,java.util.function.IntConsumer choose){
        LinearLayout row=horizontal();for(int i=0;i<labels.length;i++){final int j=i;TextView b=button(labels[i],selected==i,()->{if(contentScroll!=null)contentScroll.scrollTo(0,0);choose.accept(j);render();});b.setTextSize(14);b.setMinHeight(dp(42));b.setPadding(dp(3),dp(7),dp(3),dp(7));b.setSingleLine(true);b.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(2),0,dp(2),0);row.addView(b,lp);}add(body,row,5);
    }
    void emptyHistory(String message){LinearLayout l=tile(body,false);l.addView(text("Історія ще порожня",19,WHITE,true));add(l,text(message,14,MUTED,false),8);}
    private static final String[] HISTORY_LABELS={"Світло","Напруга","Зв’язок","Графіки"};
    private final class FilterIcon extends View {
        final boolean active;final android.graphics.Paint paint=new android.graphics.Paint(3);
        FilterIcon(Context c,boolean active){super(c);this.active=active;}
        @Override protected void onDraw(android.graphics.Canvas c){
            float x=getWidth()/2f,y=getHeight()/2f;paint.setColor(active?YELLOW:WHITE);paint.setStrokeWidth(dp(2));paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            for(int i=0;i<3;i++){float at=y+dp((i-1)*7),knob=x+dp(i==1?5:-4);c.drawLine(x-dp(11),at,x+dp(11),at,paint);paint.setStrokeWidth(dp(5));c.drawPoint(knob,at,paint);paint.setStrokeWidth(dp(2));}
            if(active){paint.setColor(YELLOW);c.drawCircle(x+dp(12),y-dp(12),dp(3),paint);}
        }
    }
    private void showFilter(boolean history){
        Autonomy.Modal modal=new Autonomy.Modal(this,"Фільтр");
        Switch[] types=new Switch[HISTORY_LABELS.length];
        if(history){
            modal.add(text("Категорії · якщо не обрано жодної, показано всі",13,MUTED,false),8);
            for(int i=0;i<types.length;i++){types[i]=AutonomyLoadUi.toggle(this,HISTORY_LABELS[i],(historyMask&(1<<i))!=0);modal.add(types[i],2);}
        }
        modal.add(text("Період",16,WHITE,true),12);
        RadioGroup group=new RadioGroup(this);int selected=history?historyPeriod.period:period;
        String[] labels={"День","Тиждень","Місяць","Усі"};
        for(int i=0;i<(history?4:3);i++){RadioButton option=new RadioButton(this);option.setId(100+i);option.setText(labels[i]);option.setTextColor(WHITE);option.setButtonTintList(ColorStateList.valueOf(YELLOW));group.addView(option);if(i==selected)group.check(100+i);}
        modal.add(group,3);
        modal.add(button("Скинути фільтри",false,()->{group.check(100);for(Switch sw:types)if(sw!=null)sw.setChecked(false);}),7);
        modal.actions("Застосувати",()->{
            int value=group.getCheckedRadioButtonId()-100;
            if(history){int mask=0;for(int i=0;i<types.length;i++)if(types[i].isChecked())mask|=1<<i;historyMask=mask;historyPeriod.select(value);}
            else{period=value;statOffset=0;resetZoom();}
            modal.dialog.dismiss();if(contentScroll!=null)contentScroll.scrollTo(0,0);render();
        });modal.show();
    }
    void periodNav(HistoryPeriod.Range range,int selected,int offset,Runnable previous,Runnable next){
        if(selected==HistoryPeriod.ALL){TextView all=text("За весь час",14,MUTED,true);center(all);add(body,all,7);return;}
        LinearLayout nav=horizontal();
        nav.addView(button("‹",false,previous),new LinearLayout.LayoutParams(dp(44),-2));
        String label=selected==HistoryPeriod.DAY?TimelinePanel.fmt(range.from,"dd MMMM yyyy"):TimelinePanel.fmt(range.from,"dd.MM")+" – "+TimelinePanel.fmt(range.to-1,"dd.MM.yyyy");
        TextView title=text(label,15,WHITE,true);center(title);nav.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        TextView go=button("›",false,next);go.setEnabled(offset<0);go.setAlpha(offset<0?1f:.4f);nav.addView(go,new LinearLayout.LayoutParams(dp(44),-2));add(body,nav,7);
    }
    private boolean includesHistory(int category){return historyMask==0||(historyMask&(1<<category))!=0;}
    private static final class HistoryRow{
        final long at;final Runnable draw;HistoryRow(long time,Runnable draw){at=time;this.draw=draw;}
    }
    void history(){
        long now=System.currentTimeMillis();lastHistoryDay=TimelinePanel.dayStart(now);lastHistoryMinute=now/60000;
        HistoryPeriod.Range range=historyPeriod.range(now);
        periodNav(range,historyPeriod.period,historyPeriod.offset,()->{historyPeriod.previous();if(contentScroll!=null)contentScroll.scrollTo(0,0);render();},()->{historyPeriod.next();if(contentScroll!=null)contentScroll.scrollTo(0,0);render();});
        if(historyMask!=0){ArrayList<String> names=new ArrayList<>();for(int i=0;i<HISTORY_LABELS.length;i++)if(includesHistory(i))names.add(HISTORY_LABELS[i]);add(body,text(android.text.TextUtils.join(" · ",names),12,MUTED,false),5);}
        ArrayList<HistoryRow> rows=new ArrayList<>();
        if(includesHistory(0)){
            ArrayList<Store.Event> all=events();Set<String> manual=ManualOutages.marked(this);Map<String,VoltageOutagePolicy.Evidence> voltage=VoltageOutages.classify(this,all,manual);
            for(int i=all.size()-1;i>=0;i--){final int index=i;long at=all.get(i).time;if(range.contains(at))rows.add(new HistoryRow(at,()->eventTile(all,index,manual,voltage)));}
        }
        if(includesHistory(1))for(Voltage.Event e:Voltage.events(this))if(range.contains(e.time))rows.add(new HistoryRow(e.time,()->voltageEventTile(e)));
        if(includesHistory(2)){
            for(Store.ConnectionEvent e:Store.connections(this))if(range.contains(e.time))rows.add(new HistoryRow(e.time,()->historyMessage(e.title,e.body,e.time,e.restored?green():YELLOW)));
            long cutoff=Store.prefs(this).getLong(Store.CONNECTION_START,0);ArrayList<TimelinePanel.Mark> marks=TimelinePanel.marks(this);
            for(int i=marks.size()-1;i>=1;i--){TimelinePanel.Mark m=marks.get(i);if(m.t<cutoff&&range.contains(m.t))rows.add(new HistoryRow(m.t,()->historyMessage(m.live?"Моніторинг відновлено":"Моніторинг недоступний","Попередній запис доступності (не сповіщення)",m.t,m.live?green():YELLOW)));}
        }
        if(includesHistory(3))for(Store.ScheduleEvent e:Store.schedules(this))if(range.contains(e.time))rows.add(new HistoryRow(e.time,()->historyMessage("⚡  "+e.title,e.body,e.time,YELLOW)));
        rows.sort(Comparator.comparingLong((HistoryRow row)->row.at).reversed());
        for(HistoryRow row:rows)row.draw.run();
        if(rows.isEmpty())emptyHistory("За вибраний період немає подій.");
    }
    private void historyMessage(String title,String message,long at,int color){
        LinearLayout l=tile(body,false);l.addView(text(title,17,color,true));add(l,text(date(at),13,MUTED,false),5);if(!message.isEmpty())add(l,text(message,13,WHITE,false),5);
    }
    void voltageSettings(LinearLayout parent){
        Switch powerMonitor=new Switch(this);styleSwitch(powerMonitor);powerMonitor.setText("Моніторинг споживання");powerMonitor.setTextColor(WHITE);powerMonitor.setTextSize(16);powerMonitor.setChecked(Power.enabled(this));add(parent,powerMonitor,8);
        Switch showPower=new Switch(this);styleSwitch(showPower);showPower.setText("Відображати споживання на головній");showPower.setTextColor(WHITE);showPower.setTextSize(16);showPower.setChecked(Store.prefs(this).getBoolean(Power.SHOW_HOME,true));showPower.setEnabled(powerMonitor.isChecked());add(parent,showPower,8);
        powerMonitor.setOnCheckedChangeListener((b,on)->{Power.setEnabled(this,on);showPower.setEnabled(on);});
        showPower.setOnCheckedChangeListener((b,on)->Store.prefs(this).edit().putBoolean(Power.SHOW_HOME,on).apply());
        add(parent,text("Вимкнення моніторингу зупиняє запис нових вимірювань; приховування на головній не впливає на статистику.",12,MUTED,false),5);

        add(parent,text("Інтервал оновлення напруги та потужності",15,WHITE,true),8);
        TextView intervalChoice=button(Voltage.intervalLabel(Voltage.interval(this))+"  ▾",false,()->{});
        press(intervalChoice,()->{int[] values=Voltage.INTERVALS;String[] names=new String[values.length];int checked=0;for(int i=0;i<values.length;i++){names[i]=Voltage.intervalLabel(values[i]);if(values[i]==Voltage.interval(this))checked=i;}
            new AlertDialog.Builder(this).setTitle("Інтервал оновлення напруги та потужності").setSingleChoiceItems(names,checked,(dialog,which)->{Store.prefs(this).edit().putInt(Voltage.INTERVAL,values[which]).apply();intervalChoice.setText(names[which]+"  ▾");dialog.dismiss();}).setNegativeButton("Скасувати",null).show();});
        add(parent,intervalChoice,5);
        add(parent,text("MQTT оновлює показник незалежно від інтервалу. Часті запити можуть збільшити витрати батареї та навантаження на Tuya.",12,MUTED,false),5);
        for(Sockets.Device d:Sockets.all(this)){
            add(parent,text(d.name,16,WHITE,true),12);
            Switch sw=new Switch(this);styleSwitch(sw);sw.setText("Сповіщення про напругу");sw.setTextSize(16);sw.setTextColor(WHITE);sw.setChecked(Voltage.enabled(this,d.id));sw.setOnCheckedChangeListener((b,v)->{Store.prefs(this).edit().putBoolean(Voltage.key(this,d.id,Voltage.ENABLED),v).remove(Voltage.key(this,d.id,Voltage.ZONE)).apply();});add(parent,sw,5);
            add(parent,button("Пороги: "+Voltage.low(this,d.id)+"–"+Voltage.high(this,d.id)+" В  ›",false,()->voltageThresholds(d.id)),8);
        }
        add(parent,text("Повідомлення при виході за поріг і поверненні в норму. Події записуються в історію.",12,MUTED,false),5);
    }
    void voltageThresholds(String id){
        LinearLayout l=vertical();l.setPadding(dp(22),dp(6),dp(22),0);
        EditText lo=new EditText(this),hi=new EditText(this);
        lo.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);hi.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        lo.setText(String.valueOf(Voltage.low(this,id)));hi.setText(String.valueOf(Voltage.high(this,id)));
        TextView lowLabel=new TextView(this);lowLabel.setText("Нижній поріг, В");l.addView(lowLabel);l.addView(lo);
        TextView highLabel=new TextView(this);highLabel.setText("Верхній поріг, В");l.addView(highLabel);l.addView(hi);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Пороги · "+Sockets.name(this,id)).setView(l).setNegativeButton("Скасувати",null).setPositiveButton("Зберегти",null).create();d.setOnShowListener(x->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w->{try{int a=Integer.parseInt(lo.getText().toString().trim()),b=Integer.parseInt(hi.getText().toString().trim());if(a<1||b>500||a>=b)throw new IllegalArgumentException();Store.prefs(this).edit().putInt(Voltage.key(this,id,Voltage.LOW),a).putInt(Voltage.key(this,id,Voltage.HIGH),b).remove(Voltage.key(this,id,Voltage.ZONE)).apply();d.dismiss();render();}catch(IllegalArgumentException ex){hi.setError("Вкажіть пороги від 1 до 500 В; нижній менший за верхній");}}));d.show();
    }
    long start(int p){Calendar c=Calendar.getInstance();c.set(Calendar.HOUR_OF_DAY,0);c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);if(p==1){int d=(c.get(Calendar.DAY_OF_WEEK)+5)%7;c.add(Calendar.DATE,-d);}if(p==2)c.set(Calendar.DAY_OF_MONTH,1);return c.getTimeInMillis();}
    void statistics(){TimelinePanel.show(this);}
    void diagnostics(){
        add(body,button("‹  Назад до налаштувань",false,()->{diagnosticsPage=false;render();}),10);
        diagnosticsContent(body);
    }
    void diagnosticsContent(LinearLayout l){
        SharedPreferences p=Store.prefs(this);
        diag(l,"MQTT",MonitorService.connected?"Активне":p.getBoolean("monitor_enabled",false)?"Немає підтвердженого зв’язку":"Вимкнено",MonitorService.connected);
        long mqttOk=p.getLong(MonitorService.MQTT_OK,0),mqttRetry=p.getLong(MonitorService.MQTT_RETRY,0);
        if(mqttOk>0)add(l,text("Останнє підключення / подія MQTT: "+diagnosticDate(mqttOk),12,MUTED,false),4);
        if(mqttRetry>0)add(l,text("Повтор MQTT: "+diagnosticDate(mqttRetry),12,MUTED,false),3);
        String restError=p.getString(MonitorService.REST_ERROR,"");long restOk=p.getLong(MonitorService.REST_OK,0),restRetry=p.getLong(MonitorService.REST_RETRY,0);
        boolean session=TuyaClient.hasSession(this),monitor=p.getBoolean("monitor_enabled",false);
        diag(l,"Smart Life",!session?"Не підключено":!monitor?"Сесія збережена · моніторинг вимкнено":!restError.isEmpty()?"Помилка запиту":restOk>0?"Останній запит успішний":"Очікуємо перевірку",session&&restError.isEmpty()&&restOk>0);
        if(restOk>0)add(l,text("Останній успішний запит: "+diagnosticDate(restOk),12,MUTED,false),4);
        if(monitor&&!restError.isEmpty())add(l,text(restError,12,MUTED,false),3);
        if(restRetry>0)add(l,text("Повтор Smart Life: "+diagnosticDate(restRetry),12,MUTED,false),3);
        add(l,text(p.getString("monitor_status","Моніторинг не запущено"),12,MUTED,false),4);
        diag(l,"Графік",p.getBoolean(ScheduleJob.ENABLED,false)?"Фонове оновлення увімкнено":"Фонове оновлення вимкнено",p.getBoolean(ScheduleJob.ENABLED,false));
        long f=p.getLong("outage_cache_fetched",0);if(f>0){add(l,text("Графік отримано: "+date(f),12,MUTED,false),4);add(l,text("Джерело графіка: "+OutageSchedule.source(p.getString("outage_cache_json","")),12,MUTED,false),3);}add(l,text(p.getString(ScheduleJob.ERROR,""),12,MUTED,false),3);long scheduleRetry=p.getLong(ScheduleJob.RETRY_AT,0);if(scheduleRetry>0)add(l,text("Повтор графіка: "+diagnosticDate(scheduleRetry),12,MUTED,false),3);
        boolean notifications=getSystemService(NotificationManager.class).areNotificationsEnabled();diag(l,"Сповіщення Android",notifications?"Дозволено":"Заборонено",notifications);
        boolean battery=getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());diag(l,"Оптимізація батареї",battery?"Виняток дозволено":"Оптимізація діє",battery);
        add(l,button("Оновити діагностику",true,this::render),12);
    }
    void diag(LinearLayout l,String title,String value,boolean ok){add(l,text(title,15,WHITE,true),12);add(l,text(value,14,ok?0xff9ee8a5:YELLOW,false),3);}
    void toggle(LinearLayout parent,String title,String key,boolean def){Switch sw=new Switch(this);styleSwitch(sw);sw.setText(title);sw.setTextSize(16);sw.setTextColor(WHITE);sw.setChecked(Store.prefs(this).getBoolean(key,def));sw.setOnCheckedChangeListener((b,v)->Store.prefs(this).edit().putBoolean(key,v).apply());add(parent,sw,10);}
    String backupLabel(int seconds){return seconds<60?seconds+" сек":(seconds/60)+" хв";}
    void backupSettings(LinearLayout parent){
        SharedPreferences prefs=Store.prefs(this);
        Switch sw=new Switch(this);styleSwitch(sw);sw.setText("Резервна перевірка");sw.setTextSize(16);sw.setTextColor(WHITE);
        sw.setChecked(prefs.getBoolean("tuya_backup_check",false));add(parent,sw,10);
        LinearLayout options=vertical();add(parent,options,5);
        add(options,text("Інтервал перевірки",14,MUTED,true),2);
        final TextView choice=button("Кожні "+backupLabel(MonitorService.backupSeconds(this))+"  ▾",false,()->{});
        choice.setOnClickListener(v->{
            int[] seconds=MonitorService.BACKUP_SECONDS;
            String[] labels=new String[seconds.length];int selected=0;
            int current=MonitorService.backupSeconds(this);
            for(int i=0;i<seconds.length;i++){labels[i]=backupLabel(seconds[i]);if(seconds[i]==current)selected=i;}
            new AlertDialog.Builder(this).setTitle("Інтервал резервної перевірки")
                .setSingleChoiceItems(labels,selected,(dialog,which)->{
                    prefs.edit().putInt(MonitorService.BACKUP_INTERVAL_KEY,seconds[which]).apply();
                    choice.setText("Кожні "+backupLabel(seconds[which])+"  ▾");dialog.dismiss();
                }).setNegativeButton("Скасувати",null).show();
        });
        add(options,choice,5);
        add(options,text("Коротші інтервали можуть збільшувати витрати батареї та кількість запитів до Tuya.",12,MUTED,false),6);
        options.setVisibility(sw.isChecked()?View.VISIBLE:View.GONE);
        sw.setOnCheckedChangeListener((b,on)->{prefs.edit().putBoolean("tuya_backup_check",on).apply();options.setVisibility(on?View.VISIBLE:View.GONE);});
        add(parent,text("Необов’язкова перевірка, якщо MQTT пропустить подію. За замовчуванням вимкнена.",12,MUTED,false),6);
    }
    LinearLayout section(String title,int index){return sectionIn(body,title,index);}
    LinearLayout sectionIn(LinearLayout parent,String title,int index){LinearLayout l=parent==body?accordionTile(body):vertical();if(parent!=body){l.setPadding(dp(3),dp(8),dp(3),dp(4));add(parent,l,8);}LinearLayout header=horizontal();accordionHeading(header);header.addView(text(title,18,WHITE,true),new LinearLayout.LayoutParams(0,-2,1));TextView arrow=text(sections[index]?"⌃":"⌄",23,YELLOW,true);header.addView(arrow);l.addView(header);LinearLayout content=vertical();content.setVisibility(sections[index]?View.VISIBLE:View.GONE);add(l,content,3);press(header,()->{sections[index]=!sections[index];content.setVisibility(sections[index]?View.VISIBLE:View.GONE);arrow.setText(sections[index]?"⌃":"⌄");});return content;}
    void settings(){
        ThemeUi.show(this);
        LinearLayout notices=section("🔔  Сповіщення",0);toggle(notices,"Сповіщення","notify",true);toggle(notices,"Звук сповіщень","sound",true);toggle(notices,"Втрату та відновлення моніторингу","monitor_health_alerts",true);NightModeUi.show(this,notices);
        add(notices,button("Тестове сповіщення",true,()->{if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){permission();return;}if(!Store.prefs(this).getBoolean("notify",true)){Toast.makeText(this,"Увімкніть сповіщення",Toast.LENGTH_SHORT).show();return;}PushService.notice(this,"СвітлячОК · Тест","Сповіщення працюють. Це тест, не відключення світла.");}),10);
        LinearLayout permissions=section("⚙  Фонова робота та дозволи",7);backgroundContent(permissions);
        LinearLayout d=section("🔌  Пристрої",1);
        add(d,text(TuyaClient.hasSession(this)?"Smart Life: авторизовано":"Smart Life: не підключено",15,YELLOW,true),8);
        for(Sockets.Device socket:Sockets.all(this)){boolean main=socket.id.equals(Sockets.primary(this));add(d,text(socket.name+(main?" · основна":" · додаткова"),17,WHITE,true),12);add(d,button("Перейменувати  ✎",false,()->tuya.rename(socket)),5);if(!main){add(d,button("Зробити основною",false,()->tuya.promote(socket)),5);add(d,button("Прибрати розетку",false,()->tuya.remove(socket)),5);}}
        if(!TuyaClient.hasSession(this))add(d,button("Підключити Smart Life",true,tuya::login),12);
        else {add(d,button("Додати розетку",true,tuya::devices),12);add(d,button(Store.prefs(this).getBoolean("monitor_enabled",false)?"Зупинити моніторинг":"Почати моніторинг",true,tuya::toggle),10);if(Store.prefs(this).getBoolean("monitor_enabled",false))add(d,button("Перевірити статус",false,()->{MonitorService.requestCheck();Toast.makeText(this,"Запит на перевірку",Toast.LENGTH_SHORT).show();}),10);add(d,button("Від’єднати Smart Life",false,tuya::disconnect),10);}
add(d,text("Статус розетки — непряма ознака наявності світла. За відсутності зв’язку статистика може бути неповною.",12,MUTED,false),8);
        LinearLayout voltageSection=section("⚡  Моніторинг",3);voltageSettings(voltageSection);if(TuyaClient.hasSession(this))backupSettings(voltageSection);
        LinearLayout schedule=section("⚡  Графік відключень",2);outages.showSettings(schedule);
        Autonomy.settings(this);
        LinearLayout dg=section("◎  Діагностика",6);diagnosticsContent(dg);
        LinearLayout updates=accordionTile(body),updateHeader=horizontal();accordionHeading(updateHeader);updateHeader.addView(text("↓  Оновлення",18,WHITE,true),new LinearLayout.LayoutParams(0,-2,1));updateHeader.addView(text("Версія: "+BuildConfig.VERSION_NAME,12,MUTED,false));updates.addView(updateHeader);
        TextView check=button("Перевірити оновлення",true,()->updater.check(true));check.setMinHeight(dp(44));check.setPadding(dp(8),dp(5),dp(8),dp(5));add(updates,check,2);}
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
    void backgroundItem(LinearLayout parent,String title,String status,int color,String description,String action,Runnable run){LinearLayout l=vertical();add(parent,l,12);l.addView(text(title,16,WHITE,true));add(l,text(status,14,color,true),5);add(l,text(description,14,MUTED,false),7);add(l,button(action,true,run),11);}
    void backgroundSettings(){
        add(body,button("‹  Назад до налаштувань",false,()->{backgroundPage=false;render();}),10);
        backgroundContent(body);
    }
    void backgroundContent(LinearLayout parent){
        add(parent,text("Дозволи телефона",16,YELLOW,true),10);
        NotificationManager nm=getSystemService(NotificationManager.class);
        boolean enabled=nm.areNotificationsEnabled();
        backgroundItem(parent,"Сповіщення Android",enabled?"✓ Дозволено":"! Не дозволено",enabled?0xff9ee8a5:YELLOW,"Дозвольте системні сповіщення для СвітлячОК.","Налаштувати",()->{if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED&&!Store.prefs(this).getBoolean("bg_notification_asked",false)){Store.prefs(this).edit().putBoolean("bg_notification_asked",true).apply();permission();}else notificationSettings();});
        String channel=PushService.channel(this,PushService.ON);
        NotificationChannel ch=nm.getNotificationChannel(channel);boolean channelOn=ch!=null&&ch.getImportance()!=NotificationManager.IMPORTANCE_NONE;
        backgroundItem(parent,"Канал появи світла",channelOn?"✓ Канал увімкнено":"! Канал вимкнено",channelOn?0xff9ee8a5:YELLOW,"Перевірте звук, вібрацію та показ на екрані блокування.","Відкрити канал",()->channelSettings(channel));
        PowerManager pm=getSystemService(PowerManager.class);boolean unrestricted=pm.isIgnoringBatteryOptimizations(getPackageName());
        backgroundItem(parent,"Оптимізація батареї",unrestricted?"✓ Виняток із оптимізації":"! Оптимізація діє",unrestricted?0xff9ee8a5:YELLOW,"У списку всіх програм виберіть СвітлячОК та не оптимізуйте його. Це може збільшити витрати батареї.","Налаштувати батарею",()->{if(!launchSetting(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)))appDetails();});
        ActivityManager am=getSystemService(ActivityManager.class);boolean restricted=Build.VERSION.SDK_INT>=28&&am.isBackgroundRestricted();
        backgroundItem(parent,"Робота у фоні",Build.VERSION.SDK_INT<28?"Перевірте вручну":restricted?"! Android обмежує фон":"✓ Android не обмежує фон",restricted?YELLOW:MUTED,"В інформації про програму відкрийте батарею та виберіть «Без обмежень», якщо такий пункт доступний. Обмеження виробника перевіряються окремо.","Відкрити параметри програми",this::appDetails);
        ConnectivityManager cm=getSystemService(ConnectivityManager.class);int data=cm.getRestrictBackgroundStatus();boolean blocked=data==ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED;
        backgroundItem(parent,"Фоновий інтернет",blocked?"! Економія трафіку обмежує фон":"✓ Немає обмеження Data Saver",blocked?YELLOW:0xff9ee8a5,"Дозвольте фонові мобільні дані та необмежене використання даних. Обмеження Wi-Fi виробника перевірте вручну.","Налаштувати трафік",()->{if(!launchSetting(new Intent(Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS,appUri())))appDetails();});
        backgroundItem(parent,"Автозапуск", "Перевірте вручну",YELLOW,xiaomi()?"MIUI / HyperOS: Налаштування → Програми → Фоновий автозапуск. Увімкніть СвітлячОК.":"Якщо виробник має окреме налаштування автозапуску, дозвольте його.","Відкрити автозапуск",this::autostart);
        backgroundItem(parent,"Пауза невикористаних програм","Перевірте вручну",YELLOW,"Вимкніть «Призупиняти дії програми, якщо не використовується» або «Видаляти дозволи», якщо такий пункт є.","Відкрити параметри програми",this::appDetails);
        if(xiaomi())backgroundItem(parent,"Закріплення в останніх програмах","Необов’язково · вручну",MUTED,"Якщо MIUI / HyperOS підтримує замок у списку останніх програм, закріпіть СвітлячОК. Це не гарантує постійну роботу.","Показати інструкцію",()->new AlertDialog.Builder(this).setTitle("Закріплення програми").setMessage("Відкрийте останні програми системною кнопкою або жестом, утримайте картку СвітлячОК та натисніть замок, якщо він доступний.").setPositiveButton("Зрозуміло",null).show());
        add(parent,button("Оновити перевірку",false,this::render),14);
        LinearLayout info=vertical();add(parent,info,12);info.addView(text("Важливо",17,YELLOW,true));add(info,text("Моніторинг працює через фонову службу з постійним сповіщенням. Автозапуск після перезавантаження залежить від дозволів телефона. Android може зупинити програму навіть із дозволами.",14,MUTED,false),6);
    }
    void permission(){if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},10);else Toast.makeText(this,"Перевірте системні налаштування сповіщень",Toast.LENGTH_SHORT).show();}
}


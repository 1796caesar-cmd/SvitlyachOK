package ua.svitlyachok.app;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;
import java.util.*;
import java.text.SimpleDateFormat;

/** Optional station screen and settings; all network work happens off the UI thread. */
final class StationPanel {
    static volatile boolean visible=false;
    private final MainActivity a;
    private final Handler h=new Handler(Looper.getMainLooper());
    private volatile boolean resumed=false, closed=false;
    private boolean showing=false, loggingIn=false;
    private TextView battery,input,output,temp,remaining,updated,refresh;
    private Ring ring;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener=(p,k)->h.post(()->{
        if(closed)return;
        if(StationClient.DATA.equals(k)||StationClient.ERROR.equals(k))paint();
        if(StationClient.FOREGROUND.equals(k))schedule(false);
    });
    StationPanel(MainActivity activity){a=activity;StationClient.prefs(a).registerOnSharedPreferenceChangeListener(listener);}
    private final Runnable poll=new Runnable(){public void run(){if(!visible||closed)return;int seconds=StationClient.seconds(a,false);if(seconds==0)return;StationClient.refresh(a,()->visible&&!closed);h.postDelayed(this,seconds*1000L);}};
    void schedule(boolean immediate){h.removeCallbacks(poll);if(!visible||closed)return;int seconds=StationClient.seconds(a,false);if(seconds>0)h.postDelayed(poll,immediate?0:seconds*1000L);}
    void attach(boolean yes){boolean was=visible;showing=yes;visible=resumed&&showing&&StationClient.configured(a)&&!closed;if(was!=visible)schedule(visible);if(!yes){battery=input=output=temp=remaining=updated=refresh=null;ring=null;}}
    void resume(){resumed=true;boolean was=visible;visible=showing&&StationClient.configured(a)&&!closed;if(!was&&visible)schedule(true);}
    void pause(){resumed=false;visible=false;h.removeCallbacks(poll);}
    void close(){closed=true;pause();h.removeCallbacksAndMessages(null);StationClient.prefs(a).unregisterOnSharedPreferenceChangeListener(listener);}
    private void toast(String t){Toast.makeText(a,t,Toast.LENGTH_SHORT).show();}
    private void interval(LinearLayout p,String title,boolean bg){a.add(p,a.text(title,15,a.WHITE,true),9);int[] values=bg?StationClient.BACKGROUND_CHOICES:StationClient.FOREGROUND_CHOICES;String[] names=new String[values.length];for(int i=0;i<values.length;i++)names[i]=StationClient.label(values[i]);TextView b=a.button(StationClient.label(StationClient.seconds(a,bg))+"  ▾",false,()->new AlertDialog.Builder(a).setTitle(title).setItems(names,(d,i)->{StationClient.prefs(a).edit().putInt(bg?StationClient.INTERVAL:StationClient.FOREGROUND,values[i]).apply();a.render();}).setNegativeButton("Скасувати",null).show());a.add(p,b,5);}
    void settings(LinearLayout p){SharedPreferences prefs=StationClient.prefs(a);a.add(p,a.text("Обліковий запис Wonderfree · Європа",14,a.MUTED,false),7);
        if(!StationClient.configured(a)){a.add(p,a.button("Підключити станцію",true,this::loginDialog),10);return;}
        a.add(p,a.text(prefs.getString("name","Oukitel"),18,a.YELLOW,true),6);a.add(p,a.button("Змінити обліковий запис",false,this::loginDialog),8);
        interval(p,"Оновлення на активній вкладці",false);
        Switch sw=new Switch(a);sw.setText("Фонове оновлення");sw.setTextColor(a.WHITE);sw.setTextSize(16);sw.setChecked(StationClient.background(a));a.add(p,sw,10);
        LinearLayout options=a.vertical();a.add(p,options,0);interval(options,"Інтервал фонового оновлення",true);
        Switch smart=new Switch(a);smart.setText("Лише коли немає світла");smart.setTextColor(a.WHITE);smart.setChecked(prefs.getBoolean("smart_background",false));a.add(options,smart,8);smart.setOnCheckedChangeListener((v,on)->{prefs.edit().putBoolean("smart_background",on).apply();StationService.sync(a);});a.add(options,a.text("Потрібна налаштована розетка та підтверджений статус. При невідомому статусі фонові запити призупинено.",12,a.MUTED,false),5);options.setVisibility(sw.isChecked()?View.VISIBLE:View.GONE);
        sw.setOnCheckedChangeListener((v,on)->{prefs.edit().putBoolean(StationClient.BACKGROUND,on).apply();options.setVisibility(on?View.VISIBLE:View.GONE);StationService.sync(a);});
        StationAlerts.settings(a,p);
        a.add(p,a.text("Активні запити можуть будити дисплей. Час оновлення означає час отримання даних із хмари, а не гарантовано свіжий вимір.",12,a.MUTED,false),8);
        a.add(p,a.button("Від’єднати Oukitel",false,()->new AlertDialog.Builder(a).setTitle("Від’єднати станцію?").setMessage("Збережені логін, пароль, сесію та останні показники буде видалено. Моніторинг розетки не зміниться.").setPositiveButton("Від’єднати",(d,i)->{StationClient.clear(a);StationService.sync(a);a.render();}).setNegativeButton("Скасувати",null).show()),10);
    }
    private EditText field(String hint,boolean secret){EditText e=new EditText(a);e.setSingleLine(true);e.setHint(hint);e.setInputType(InputType.TYPE_CLASS_TEXT|(secret?InputType.TYPE_TEXT_VARIATION_PASSWORD:InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS));return e;}
    private void loginDialog(){if(loggingIn)return;LinearLayout form=a.vertical();form.setPadding(a.dp(20),a.dp(6),a.dp(20),a.dp(8));EditText email=field("Електронна пошта",false),password=field("Пароль Wonderfree",true);JSONObject saved=StationClient.credentials(a);email.setText(saved.optString("email"));password.setText(saved.optString("password"));form.addView(email);form.addView(password);form.addView(a.text("Логін і пароль зберігаються зашифрованими на телефоні для автоматичного повторного входу.",13,a.MUTED,false));AlertDialog d=new AlertDialog.Builder(a).setTitle("Підключити Oukitel").setView(form).setPositiveButton("Увійти",null).setNegativeButton("Скасувати",null).create();d.setOnShowListener(x->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String user=email.getText().toString().trim(),pass=password.getText().toString();if(user.isEmpty()||pass.isEmpty()){toast("Введіть пошту та пароль");return;}password.setText("");d.dismiss();loggingIn=true;ProgressDialog progress=new ProgressDialog(a);progress.setMessage("Підключення до Wonderfree…");progress.setCancelable(false);progress.show();new Thread(()->{try{List<StationClient.Device> devices=StationClient.login(user,pass);h.post(()->{loggingIn=false;if(closed||a.isFinishing())return;progress.dismiss();if(devices.size()==1)choose(devices.get(0),user,pass);else{String[] labels=new String[devices.size()];for(int i=0;i<labels.length;i++)labels[i]=devices.get(i).name;new AlertDialog.Builder(a).setTitle("Виберіть станцію").setItems(labels,(di,i)->choose(devices.get(i),user,pass)).setNegativeButton("Скасувати",null).show();}});}catch(Exception e){h.post(()->{loggingIn=false;if(closed||a.isFinishing())return;progress.dismiss();new AlertDialog.Builder(a).setTitle("Не вдалося підключити Oukitel").setMessage(e instanceof java.io.IOException?e.getMessage():"Перевірте обліковий запис та інтернет.").setPositiveButton("Добре",null).show();});}},"oukitel-login").start();}));d.show();}
    private void choose(StationClient.Device device,String user,String pass){try{StationClient.save(a,device,user,pass);StationService.sync(a);a.page=a.stationOnly()?0:4;a.backgroundPage=false;a.render();if(StationClient.seconds(a,false)==0)manual();}catch(Exception e){toast("Не вдалося зберегти сесію");}}
    private void manual(){if(!StationClient.refresh(a,()->visible&&!closed)){toast("Оновлення вже триває або станцію не підключено");return;}if(updated!=null)updated.setText("Отримання показників…");}
    void show(LinearLayout parent){boolean compact=a.page==0&&a.outageEnabled();LinearLayout main=a.compactTile(parent,false,5,compact?4:10,1.2f);main.setGravity(Gravity.CENTER);ring=new Ring(compact);main.addView(ring,new LinearLayout.LayoutParams(-1,-2,1f));
        LinearLayout row=a.horizontal();input=metric(row,"Вхідна потужність",compact);output=metric(row,"Вихідна потужність",compact);a.addWeighted(parent,row,7,.5f);
        LinearLayout row2=a.horizontal();temp=metric(row2,"Температура",compact);remaining=metric(row2,"Залишок часу",compact);a.addWeighted(parent,row2,7,.5f);
        updated=a.text("Показники ще не отримано",12,a.MUTED,false);a.center(updated);a.add(parent,updated,5);refresh=a.button("⟳  Оновити показники",true,this::manual);if(compact){refresh.setMinHeight(a.dp(36));refresh.setPadding(a.dp(4),a.dp(5),a.dp(4),a.dp(5));}a.add(parent,refresh,5);paint();}
    private TextView metric(LinearLayout row,String label,boolean compact){LinearLayout l=a.vertical();l.setGravity(Gravity.CENTER);l.setPadding(a.dp(4),a.dp(compact?5:10),a.dp(4),a.dp(compact?5:10));a.raised(l,false,false);TextView name=a.text(label,compact?11:13,a.MUTED,true);a.center(name);l.addView(name);TextView v=a.text("—",compact?19:24,a.YELLOW,true);a.center(v);a.add(l,v,3);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);lp.setMargins(a.dp(3),0,a.dp(3),0);row.addView(l,lp);return v;}
    private String value(JSONObject j,String k,String unit){return j.has(k)?String.format(Locale.ROOT,"%.0f %s",j.optDouble(k),unit):"—";}
    private void paint(){if(ring==null||updated==null)return;JSONObject j=StationClient.cached(a);ring.level=j.optInt("battery",-1);ring.invalidate();input.setText(value(j,"input","Вт"));output.setText(value(j,"output","Вт"));temp.setText(value(j,"temperature","°C"));remaining.setText(j.has("remaining")?MainActivity.shortDuration(j.optLong("remaining")*60000):"—");String error=StationClient.prefs(a).getString(StationClient.ERROR,"");String time=j.has("time")?new SimpleDateFormat("dd.MM HH:mm",Locale.ROOT).format(new Date(j.optLong("time"))):"—";updated.setText(error.isEmpty()?"Отримано з хмари: "+time:"Не оновлено · останні дані: "+time+"\n"+error);}
    /** Raised gauge: the canvas fills the tile and the circle uses the available square. */
    private final class Ring extends View {
        int level=-1;
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final boolean compact;
        Ring(boolean compact){super(a);this.compact=compact;setLayerType(View.LAYER_TYPE_SOFTWARE,null);setContentDescription("Заряд батареї станції");}
        @Override protected void onMeasure(int ws,int hs){
            int width=MeasureSpec.getSize(ws);
            int desired=Math.min(width,a.dp(compact?140:220));
            setMeasuredDimension(resolveSize(width,ws),resolveSize(desired,hs));
        }
        private int mix(int first,int second,float t){return Color.rgb(Math.round(Color.red(first)*(1-t)+Color.red(second)*t),Math.round(Color.green(first)*(1-t)+Color.green(second)*t),Math.round(Color.blue(first)*(1-t)+Color.blue(second)*t));}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            float x=getWidth()/2f,y=getHeight()/2f,half=Math.min(x,y);
            if(half<a.dp(12))return;
            // Leave room for the shadow, even on a compact station-only dashboard.
            float stroke=half*.23f,margin=Math.max(a.dp(5),half*.065f),r=half-stroke/2f-margin;
            if(r<=0)return;
            float inner=r-stroke/2f,outer=r+stroke/2f;
            RectF arc=new RectF(x-r,y-r,x+r,y+r);
            p.reset();p.setAntiAlias(true);p.setStyle(Paint.Style.FILL);
            p.setShader(new RadialGradient(x,y,Math.max(1f,inner),new int[]{0xff17466a,0xff102e4c,0xff071e37},new float[]{0f,.7f,1f},Shader.TileMode.CLAMP));
            c.drawCircle(x,y,inner,p);p.setShader(null);
            p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeWidth(stroke);
            p.setColor(0xff07192c);p.setShadowLayer(margin*.65f,0,margin*.4f,0xcc000000);c.drawCircle(x,y,r,p);p.clearShadowLayer();
            // Bevel across the thickness of the dark track, not along the angle.
            p.setShader(new RadialGradient(x,y,outer,new int[]{0xff07182b,0xff07182b,0xff345976,0xff102e48,0xff06182c},new float[]{0f,inner/outer,(inner+stroke*.23f)/outer,(inner+stroke*.72f)/outer,1f},Shader.TileMode.CLAMP));
            c.drawCircle(x,y,r,p);p.setShader(null);
            if(level>0){
                int color=level<=15?0xffee5249:level<=30?0xffffb44c:0xff32d875;
                int dark=mix(color,0xff000000,.55f),light=mix(color,0xffffffff,.52f);
                float sweep=Math.min(100,level)*3.6f;
                p.setColor(color);p.setShadowLayer(margin*.48f,0,0,(color&0x00ffffff)|0x80000000);
                if(level>=100)c.drawCircle(x,y,r,p);else c.drawArc(arc,-90,sweep,false,p);
                p.clearShadowLayer();
                p.setShader(new RadialGradient(x,y,outer,new int[]{dark,dark,light,color,dark},new float[]{0f,inner/outer,(inner+stroke*.23f)/outer,(inner+stroke*.62f)/outer,1f},Shader.TileMode.CLAMP));
                if(level>=100)c.drawCircle(x,y,r,p);else c.drawArc(arc,-90,sweep,false,p);
                p.setShader(null);
            }
            p.setStyle(Paint.Style.FILL);p.setTextAlign(Paint.Align.CENTER);p.setTypeface(Typeface.DEFAULT_BOLD);p.setTextSize(inner*.82f);p.setColor(a.WHITE);
            p.setShadowLayer(a.dp(2),0,a.dp(1),0x99000000);c.drawText(level<0?"—%":level+"%",x,y+inner*.15f,p);p.clearShadowLayer();
            p.setTypeface(Typeface.DEFAULT);p.setTextSize(inner*.28f);p.setColor(a.MUTED);c.drawText("Заряд батареї",x,y+inner*.52f,p);
        }
    }
}

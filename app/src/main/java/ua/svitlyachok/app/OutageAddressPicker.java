package ua.svitlyachok.app;

import android.app.AlertDialog;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.webkit.*;
import android.widget.*;
import org.json.*;
import java.util.*;

/** Native address selectors, using only the operator's official published webpage. */
final class OutageAddressPicker {
    interface Selected {void accept(String address,String group);}
    private static final String URL="https://www.ztoe.com.ua/unhooking-search.php";
    private final MainActivity a;private final Selected callback;
    private final Handler h=new Handler(Looper.getMainLooper());private final WebView web;
    private final TextView[] buttons=new TextView[4];private TextView status;private AlertDialog dialog;
    private final String[] labels={"РЕМ","Населений пункт","Вулиця","Будинок"};private final String[] names={"","",""};
    private final ArrayList<Home> homes=new ArrayList<>();private boolean closed,loaded;private int generation;
    private static class Home{String house,group,note;Home(String h,String g,String n){house=h;group=g;note=n;}}
    private interface JsonCallback{void accept(JSONObject o)throws Exception;}
    OutageAddressPicker(MainActivity a,Selected callback){this.a=a;this.callback=callback;web=new WebView(a);}
    static boolean allowed(String url){if(url==null)return false;Uri u=Uri.parse(url);return "https".equals(u.getScheme())&&("ztoe.com.ua".equalsIgnoreCase(u.getHost())||"www.ztoe.com.ua".equalsIgnoreCase(u.getHost()));}
    void close(){if(closed)return;closed=true;generation++;h.removeCallbacksAndMessages(null);if(dialog!=null&&dialog.isShowing())dialog.dismiss();try{web.stopLoading();web.destroy();}catch(RuntimeException ignored){}}
    private void enable(int i,boolean enabled){buttons[i].setEnabled(enabled);buttons[i].setAlpha(enabled?1f:0.60f);}
    private void message(String s){if(!closed)status.setText(s);}
    void show(){
        LinearLayout form=a.vertical();form.setBackgroundColor(a.BG);form.setPadding(a.dp(16),a.dp(10),a.dp(16),a.dp(16));
        a.add(form,a.text("Довідник адрес Житомиробленерго",14,a.MUTED,false),3);
        for(int i=0;i<4;i++){final int step=i;buttons[i]=a.button((i+1)+". "+labels[i]+": "+(i==0?"завантаження…":"спочатку попередній пункт"),false,()->{if(step<3)showOptions(step);else showHouses();});enable(i,false);a.add(form,buttons[i],10);}
        status=a.text("Підключення до Житомиробленерго…",13,a.MUTED,false);a.add(form,status,12);
        web.setAlpha(0f);web.setFocusable(false);web.getSettings().setJavaScriptEnabled(true);web.getSettings().setDomStorageEnabled(true);web.getSettings().setAllowFileAccess(false);web.getSettings().setAllowContentAccess(false);form.addView(web,new LinearLayout.LayoutParams(a.dp(1),a.dp(1)));
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return !allowed(r.getUrl().toString());}
            @Override public void onPageFinished(WebView v,String url){if(closed||!allowed(url))return;loaded=true;int step=0;while(step<3&&!names[step].isEmpty())step++;check(step,0);}
            @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError e){if(r.isForMainFrame())message("Не вдалося завантажити довідник. Перевірте інтернет або оберіть підчергу вручну.");}
        });
        ScrollView scroll=new ScrollView(a);scroll.addView(form);dialog=new AlertDialog.Builder(a).setTitle("Вибір адреси").setView(scroll).setNegativeButton("Назад",null).create();dialog.setOnDismissListener(d->close());dialog.show();web.loadUrl(URL);
    }
    private void eval(String js,JsonCallback callback){if(closed||!loaded||!allowed(web.getUrl()))return;int token=generation;web.evaluateJavascript(js,raw->{if(closed||token!=generation)return;try{Object decoded=new JSONTokener(raw).nextValue();callback.accept(new JSONObject(String.valueOf(decoded)));}catch(Exception e){message("Не вдалося прочитати довідник. Спробуйте вибір за чергою.");}});}
    private String options(int step){return "(function(){try{var el=document.querySelectorAll('select')["+step+"];if(!el)return JSON.stringify({items:[]});var a=[];for(var i=0;i<el.options.length;i++){var o=el.options[i],n=(o.textContent||'').replace(/\\s+/g,' ').trim();if(o.disabled||!o.value||!n||/^-+$/.test(n)||/^(-?\\s*(оберіть|виберіть|select|вкажіть))/i.test(n))continue;a.push({index:i,label:n});}return JSON.stringify({items:a});}catch(e){return JSON.stringify({items:[]});}})()";}
    private static final String HOUSES="(function(){try{var rows=[],tr=document.querySelectorAll('tr');for(var i=0;i<tr.length;i++){var td=tr[i].querySelectorAll('td');if(td.length<7)continue;var c=[];for(var j=0;j<td.length;j++)c.push((td[j].innerText||td[j].textContent||'').replace(/\\s+/g,' ').trim());if(!/^[1-6]$/.test(c[4])||!/^[12]$/.test(c[5])||!c[3])continue;rows.push({rem:c[0],town:c[1],street:c[2],houses:c[3],group:c[4]+'.'+c[5],note:c[6]||''});}return JSON.stringify({rows:rows.slice(0,500),total:rows.length});}catch(e){return JSON.stringify({rows:[]});}})()";
    private void check(int step,int attempt){if(closed)return;int token=generation;h.postDelayed(()->{if(closed||token!=generation)return;eval(step<3?options(step):HOUSES,o->{boolean found;if(step<3){JSONArray items=o.optJSONArray("items");found=items!=null&&items.length()>0;}else{readHomes(o);found=!homes.isEmpty();}if(found){buttons[step].setText((step+1)+". "+labels[step]+": обрати  ▾");enable(step,true);message(step==3?"Оберіть будинок. Підчергу визначимо автоматично.":"Оберіть: "+labels[step]);}else if(attempt<7)check(step,attempt+1);else message("Список недоступний. Спробуйте пізніше або оберіть підчергу вручну.");});},attempt==0?(step==3?700:300):850);}
    private void showOptions(int step){eval(options(step),o->{JSONArray arr=o.optJSONArray("items");if(arr==null||arr.length()==0){message("Список поки недоступний");return;}String[] items=new String[arr.length()];int[] ids=new int[arr.length()];for(int i=0;i<arr.length();i++){JSONObject item=arr.getJSONObject(i);items[i]=item.getString("label");ids[i]=item.getInt("index");}new AlertDialog.Builder(a).setTitle("Оберіть: "+labels[step]).setItems(items,(d,i)->{if(closed)return;names[step]=items[i];buttons[step].setText((step+1)+". "+labels[step]+": "+names[step]+"  ▾");for(int j=step+1;j<4;j++){if(j<3)names[j]="";buttons[j].setText((j+1)+". "+labels[j]+": "+(j==step+1?"завантаження…":"спочатку попередній пункт"));enable(j,false);}homes.clear();generation++;eval("(function(){var el=document.querySelectorAll('select')["+step+"];if(!el)return JSON.stringify({ok:false});el.selectedIndex="+ids[i]+";el.dispatchEvent(new Event('change',{bubbles:true}));return JSON.stringify({ok:true});})()",answer->{if(answer.optBoolean("ok"))check(step+1,0);else message("Сайт не прийняв вибір");});}).setNegativeButton("Скасувати",null).show();});}
    private static String norm(String value){String x=value.toLowerCase(Locale.ROOT).replaceAll("\\s+"," ").trim();if(x.endsWith(" рем"))x=x.substring(0,x.length()-4).trim();for(String p:new String[]{"місто ","м. ","село ","с. ","селище ","смт. ","смт "})if(x.startsWith(p)){x=x.substring(p.length());break;}return x.replace("вул. ","вулиця ").replace("пров. ","провулок ").trim();}
    private void readHomes(JSONObject o){homes.clear();JSONArray arr=o.optJSONArray("rows");if(arr==null||o.optInt("total")>500)return;Set<String> seen=new HashSet<>();for(int i=0;i<arr.length();i++){JSONObject row=arr.optJSONObject(i);if(row==null||!norm(row.optString("rem")).equals(norm(names[0]))||!norm(row.optString("town")).equals(norm(names[1]))||!norm(row.optString("street")).equals(norm(names[2])))continue;String group=row.optString("group"),note=row.optString("note");if(!OutageSchedule.valid(group))continue;for(String value:row.optString("houses").split("[,;]")){String house=value.trim();if(house.length()>30||!house.matches(".*[0-9].*")||!seen.add(house+"|"+group+"|"+note))continue;homes.add(new Home(house,group,note));}}homes.sort(Comparator.comparingInt((Home home)->leading(home.house)).thenComparing(home->home.house));}
    private static int leading(String v){try{return Integer.parseInt(v.replaceFirst("^(\\d+).*","$1"));}catch(Exception e){return Integer.MAX_VALUE;}}
    private void showHouses(){if(homes.isEmpty())return;String[] list=new String[homes.size()];for(int i=0;i<list.length;i++){Home home=homes.get(i);list[i]=home.house+" · "+home.group+(home.note.isEmpty()?"":" · "+home.note);}new AlertDialog.Builder(a).setTitle("Оберіть номер будинку").setItems(list,(d,i)->{if(closed)return;Home home=homes.get(i);callback.accept(names[1]+", "+names[2]+", "+home.house,home.group);close();}).setNegativeButton("Скасувати",null).show();}
}

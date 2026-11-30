package ua.svitlyachok.app;
import android.content.*;
import android.app.AlertDialog;
import android.widget.*;
import org.json.JSONObject;
final class StationAlerts {
    static void check(Context c,JSONObject previous,JSONObject now){
        if(!previous.has("battery")||!now.has("battery"))return;
        int before=previous.optInt("battery",-1),after=now.optInt("battery",-1);if(before<0||after<0)return;
        SharedPreferences p=StationClient.prefs(c);int low=p.getInt("alert_low_level",20),high=p.getInt("alert_high_level",100);
        String detail="Поточний заряд: "+after+"%"+(now.has("remaining")?" · залишок "+MainActivity.shortDuration(now.optLong("remaining")*60000L):"");
        if(p.getBoolean("alert_low",false)&&before>low&&after<=low)PushService.notice(c,PushService.LOW,"🔋 Заряд станції не вище "+low+"%",detail);
        if(p.getBoolean("alert_high",false)&&before<high&&after>=high)PushService.notice(c,PushService.HIGH,"🔋 Заряд станції досяг "+high+"%",detail);
    }
    static void settings(MainActivity a,LinearLayout parent){SharedPreferences p=StationClient.prefs(a);a.add(parent,a.text("Сповіщення про заряд",17,a.YELLOW,true),12);rule(a,parent,p,false);rule(a,parent,p,true);a.add(parent,a.text("Сповіщення надходять після отримання показників. Якщо опитування вимкнено, фонових перевірок заряду немає.",12,a.MUTED,false),5);}
    static void rule(MainActivity a,LinearLayout parent,SharedPreferences p,boolean high){String key=high?"alert_high":"alert_low",level=key+"_level";int def=high?100:20;Switch sw=new Switch(a);sw.setText(high?"При досягненні заряду":"При низькому заряді");sw.setTextColor(a.WHITE);sw.setChecked(p.getBoolean(key,false));a.add(parent,sw,6);TextView b=a.button(p.getInt(level,def)+"%  ▾",false,()->{});a.add(parent,b,3);b.setVisibility(sw.isChecked()?android.view.View.VISIBLE:android.view.View.GONE);sw.setOnCheckedChangeListener((v,on)->{p.edit().putBoolean(key,on).apply();b.setVisibility(on?android.view.View.VISIBLE:android.view.View.GONE);});b.setOnClickListener(v->{NumberPicker picker=new NumberPicker(a);picker.setMinValue(1);picker.setMaxValue(100);picker.setValue(p.getInt(level,def));new AlertDialog.Builder(a).setTitle("Поріг заряду, %").setView(picker).setPositiveButton("Зберегти",(d,i)->{p.edit().putInt(level,picker.getValue()).apply();b.setText(picker.getValue()+"%  ▾");}).setNegativeButton("Скасувати",null).show();});}
}

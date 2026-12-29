package ua.svitlyachok.app;

import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.*;
import android.widget.*;
import java.util.Locale;

final class NightModeUi {
    private NightModeUi(){}
    static void show(MainActivity a,LinearLayout card){
        View divider=new View(a);divider.setBackgroundColor(a.isGlass()?0x45c5d8f2:a.EDGE);
        LinearLayout.LayoutParams line=new LinearLayout.LayoutParams(-1,a.dp(1));line.topMargin=a.dp(12);card.addView(divider,line);
        Switch toggle=new Switch(a);a.styleSwitch(toggle);toggle.setText("Нічний режим");toggle.setTextColor(a.WHITE);
        toggle.setTextSize(16);toggle.setChecked(NightMode.enabled(a));a.add(card,toggle,8);
        LinearLayout options=a.vertical();a.add(card,options,5);
        options.setVisibility(NightMode.enabled(a)?View.VISIBLE:View.GONE);
        TextView interval=a.button(range(a),false,()->edit(a));if(a.isGlass())interval.setTextColor(a.YELLOW);a.add(options,interval,5);
        a.add(options,a.text("Без звуку та вібрації",12,a.MUTED,false),6);
        toggle.setOnCheckedChangeListener((view,on)->{NightMode.set(a,on);options.setVisibility(on?View.VISIBLE:View.GONE);});
    }
    private static String range(MainActivity a){return "З  "+NightMode.label(NightMode.start(a))+"   —   до  "+NightMode.label(NightMode.end(a))+"  ▾";}
    private static void edit(MainActivity a){
        Autonomy.Modal modal=new Autonomy.Modal(a,"Нічний режим");
        modal.add(a.text("Без звуку з",15,a.WHITE,true),10);
        NumberPicker[] from=pair(a,modal,NightMode.start(a),"Початок");
        modal.add(a.text("До",15,a.WHITE,true),12);
        NumberPicker[] to=pair(a,modal,NightMode.end(a),"Завершення");
        modal.actions("Зберегти",()->{
            int start=from[0].getValue()*60+from[1].getValue(),end=to[0].getValue()*60+to[1].getValue();
            if(start==end){modal.error("Час початку та завершення має відрізнятися.");return;}
            NightMode.setTimes(a,start,end);modal.dialog.dismiss();a.render();
        });modal.show();
    }
    private static NumberPicker[] pair(MainActivity a,Autonomy.Modal modal,int minute,String label){
        LinearLayout row=a.horizontal();
        NumberPicker h=wheel(a,23,minute/60,label+": години"),m=wheel(a,59,minute%60,label+": хвилини");
        row.addView(h,new LinearLayout.LayoutParams(0,a.dp(110),1));
        TextView sep=a.text(":",26,a.YELLOW,true);sep.setGravity(Gravity.CENTER);row.addView(sep,new LinearLayout.LayoutParams(a.dp(24),a.dp(110)));
        row.addView(m,new LinearLayout.LayoutParams(0,a.dp(110),1));
        modal.add(row,5);return new NumberPicker[]{h,m};
    }
    private static NumberPicker wheel(MainActivity a,int max,int selected,String description){
        NumberPicker p=new NumberPicker(a);p.setId(View.generateViewId());p.setMinValue(0);p.setMaxValue(max);
        p.setFormatter(n->String.format(Locale.ROOT,"%02d",n));p.setWrapSelectorWheel(true);p.setValue(selected);
        p.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);p.setContentDescription(description);
        GradientDrawable field=new GradientDrawable();field.setColor(a.DARK);field.setCornerRadius(a.dp(12));field.setStroke(a.dp(1),a.EDGE);
        GradientDrawable band=new GradientDrawable();band.setColor(a.isLight()?0xffdbe5f0:a.isGraphite()?0xff394551:a.isGlass()?0xff42536e:0xff124c78);band.setCornerRadius(a.dp(8));band.setStroke(a.dp(1),a.EDGE);
        LayerDrawable background=new LayerDrawable(new Drawable[]{field,band});background.setLayerInset(1,a.dp(4),0,a.dp(4),0);
        background.setLayerHeight(1,a.dp(38));background.setLayerGravity(1,Gravity.FILL_HORIZONTAL|Gravity.CENTER_VERTICAL);p.setBackground(background);
        if(Build.VERSION.SDK_INT>=29){p.setTextColor(a.YELLOW);p.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,24,a.getResources().getDisplayMetrics()));p.setSelectionDividerHeight(0);}
        else for(int i=0;i<p.getChildCount();i++)if(p.getChildAt(i) instanceof EditText){EditText e=(EditText)p.getChildAt(i);e.setTextColor(a.YELLOW);e.setTextSize(24);}
        return p;
    }
}


package ua.svitlyachok.app;

import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Reusable device selection and measured, load-matched autonomy comparisons. */
final class AutonomyLoadUi {
    static Switch toggle(MainActivity a,String name,boolean checked){
        Switch sw=new Switch(a);sw.setText(name);sw.setTextColor(a.WHITE);sw.setTextSize(15);sw.setChecked(checked);
        int[][] states={new int[]{android.R.attr.state_checked},new int[]{}};
        sw.setThumbTintList(new ColorStateList(states,new int[]{a.YELLOW,a.MUTED}));
        sw.setTrackTintList(new ColorStateList(states,new int[]{0xff9c7612,0xff28506e}));a.styleSwitch(sw);sw.setMinHeight(a.dp(44));return sw;
    }
    static String names(AutonomyComparison.Load load){
        if(!load.known)return "Навантаження не зазначене";
        return load.devices.isEmpty()?"Пристрої не увімкнені":android.text.TextUtils.join(" · ",load.devices.values());
    }
    static void quickDevices(MainActivity a){
        ArrayList<AutonomyLoadStore.Device> profile=AutonomyLoadStore.profile(a);
        Autonomy.Modal modal=new Autonomy.Modal(a,"Пристрої станції");
        modal.add(a.text("Оберіть пристрої, що живляться від станції.",13,a.MUTED,false),6);
        ArrayList<Switch> switches=new ArrayList<>();
        for(AutonomyLoadStore.Device d:profile){
            Switch sw=toggle(a,d.name,d.on);switches.add(sw);modal.add(sw,3);
        }
        if(profile.isEmpty()){
            modal.add(a.text("Пристрої ще не додано.",13,a.MUTED,false),8);
            modal.add(Autonomy.smallButton(a,"+ Додати пристрій",()->{modal.dialog.dismiss();editDevice(a,null);}),8);
            modal.show();return;
        }
        TimelinePanel.summaryLine(a,modal.panel,6);
        modal.add(a.text("Як застосувати зміни?",14,a.WHITE,true),3);
        RadioGroup group=new RadioGroup(a);group.setOrientation(RadioGroup.VERTICAL);
        RadioButton now=new RadioButton(a),begin=new RadioButton(a);
        now.setId(View.generateViewId());begin.setId(View.generateViewId());
        now.setText("З цього моменту");begin.setText("Перерахувати з початку");
        int[][] states={new int[]{android.R.attr.state_checked},new int[]{}};
        ColorStateList colors=new ColorStateList(states,new int[]{a.YELLOW,a.MUTED});
        for(RadioButton b:new RadioButton[]{now,begin}){b.setTextColor(a.WHITE);b.setTextSize(14);b.setButtonTintList(colors);b.setMinHeight(a.dp(42));group.addView(b);}
        group.check(now.getId());modal.add(group,4);
        modal.add(a.text("З початку — для поточного відключення та активної серії; з цього моменту — попередній набір зберігається. Заміри заряду не змінюються.",12,a.MUTED,false),3);
        modal.actions("Зберегти",()->{
            ArrayList<AutonomyLoadStore.Device> selected=new ArrayList<>();
            for(int i=0;i<profile.size();i++){AutonomyLoadStore.Device d=profile.get(i);selected.add(new AutonomyLoadStore.Device(d.id,d.name,switches.get(i).isChecked()));}
            AutonomyForecast.changeDevices(a,selected,group.getCheckedRadioButtonId()==begin.getId());
            modal.dialog.dismiss();a.render();
        });
        modal.show();
    }
    static void profile(MainActivity a,String active){
        List<AutonomyLoadStore.Device> devices=AutonomyLoadStore.profile(a);
        int enabled=0;for(AutonomyLoadStore.Device d:devices)if(d.on)enabled++;
        LinearLayout card=a.accordionTile(a.body),header=a.horizontal();a.accordionHeading(header);
        header.addView(a.text("Підключені пристрої · "+enabled,18,a.WHITE,true),new LinearLayout.LayoutParams(0,-2,1));
        header.addView(a.text(a.autonomyLoadsExpanded?"⌃":"⌄",24,a.YELLOW,true));card.addView(header);
        a.press(header,()->{a.autonomyLoadsExpanded=!a.autonomyLoadsExpanded;a.render();});
        if(!a.autonomyLoadsExpanded)return;
        for(AutonomyLoadStore.Device d:devices){
            LinearLayout row=a.horizontal();Switch sw=toggle(a,d.name,d.on);
            row.addView(sw,new LinearLayout.LayoutParams(0,-2,1));
            TextView edit=Autonomy.smallButton(a,"✎",()->editDevice(a,d));
            edit.setContentDescription("Редагувати "+d.name);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.dp(44),-2);lp.leftMargin=a.dp(7);row.addView(edit,lp);a.add(card,row,6);
            sw.setOnCheckedChangeListener((v,on)->{
                ArrayList<AutonomyLoadStore.Device> fresh=AutonomyLoadStore.profile(a);
                for(int i=0;i<fresh.size();i++){AutonomyLoadStore.Device item=fresh.get(i);if(item.id.equals(d.id))fresh.set(i,new AutonomyLoadStore.Device(item.id,item.name,on));}
                save(a,fresh);
            });
        }
        if(devices.isEmpty())a.add(card,a.text("Додайте прилади, які живляться від станції.",13,a.MUTED,false),6);
        a.add(card,Autonomy.smallButton(a,"+ Додати пристрій",()->editDevice(a,null)),9);
        List<AutonomyComparison.Change> history=AutonomyLoadStore.history(a).get(active);
        if(!active.isEmpty()&&!devices.isEmpty()&&(history==null||history.isEmpty()||!history.get(history.size()-1).load.known))
            a.add(card,Autonomy.smallButton(a,"Зафіксувати поточний набір",()->save(a,AutonomyLoadStore.profile(a))),6);
    }
    private static void save(MainActivity a,List<AutonomyLoadStore.Device> profile){
        AutonomyLoadStore.saveProfile(a,profile,Autonomy.activeId(a),System.currentTimeMillis());AutonomyForecast.sync(a);a.render();
    }
    private static void editDevice(MainActivity a,AutonomyLoadStore.Device old){
        Autonomy.Modal modal=new Autonomy.Modal(a,old==null?"Додати пристрій":"Редагувати пристрій");
        EditText name=new EditText(a);name.setSingleLine(true);name.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(60)});name.setTextColor(a.WHITE);name.setHintTextColor(a.MUTED);
        name.setHint("Назва пристрою");if(old!=null)name.setText(old.name);
        GradientDrawable bg=new GradientDrawable();bg.setColor(a.DARK);bg.setCornerRadius(a.dp(12));bg.setStroke(a.dp(1),a.EDGE);
        name.setBackground(bg);name.setPadding(a.dp(12),a.dp(10),a.dp(12),a.dp(10));modal.add(name,12);
        modal.actions("Зберегти",()->{
            String title=name.getText().toString().trim();if(title.isEmpty()){modal.error("Вкажіть назву пристрою");return;}
            ArrayList<AutonomyLoadStore.Device> list=AutonomyLoadStore.profile(a);
            for(AutonomyLoadStore.Device d:list)if(d.name.equalsIgnoreCase(title)&&(old==null||!old.id.equals(d.id))){modal.error("Пристрій із такою назвою вже є");return;}
            if(old==null)list.add(new AutonomyLoadStore.Device(UUID.randomUUID().toString(),title,false));
            else for(int i=0;i<list.size();i++){AutonomyLoadStore.Device d=list.get(i);if(d.id.equals(old.id))list.set(i,new AutonomyLoadStore.Device(d.id,title,d.on));}
            modal.dialog.dismiss();save(a,list);
        });
        if(old!=null)modal.add(Autonomy.smallButton(a,"Прибрати пристрій зі списку",()->{
            Autonomy.Modal confirm=new Autonomy.Modal(a,"Прибрати "+old.name+"?");
            confirm.add(a.text("Пристрій зникне з поточного списку. Дані попередніх серій залишаться.",14,a.MUTED,false),10);
            confirm.actions("Прибрати",()->{
                ArrayList<AutonomyLoadStore.Device> list=AutonomyLoadStore.profile(a);list.removeIf(d->d.id.equals(old.id));
                confirm.dialog.dismiss();modal.dialog.dismiss();save(a,list);
            });confirm.show();
        }),10);
        modal.show();
    }
    static void seriesLoad(MainActivity a,LinearLayout parent,Map<String,ArrayList<Autonomy.Reading>> readings,
                                  Map<String,AutonomySession> runs,String selected){
        Map<String,List<AutonomyComparison.Change>> all=AutonomyLoadStore.history(a);
        List<AutonomyComparison.Change> changes=all.getOrDefault(selected,Collections.emptyList());
        AutonomySession run=runs.get(selected);
        long end=run!=null&&!run.active()?run.to:Long.MAX_VALUE;
        ArrayList<AutonomyComparison.Change> visible=new ArrayList<>();for(AutonomyComparison.Change c:changes)if(c.at<=end)visible.add(c);
        LinearLayout card=Autonomy.panel(a,parent,"Навантаження вибраної серії",visible.isEmpty()?"Не зазначено":names(visible.get(visible.size()-1).load),a.autonomySeriesLoadExpanded,()->{a.autonomySeriesLoadExpanded=!a.autonomySeriesLoadExpanded;a.render();});
        if(card!=null){
        boolean historical=run==null||!run.active();
        boolean multi=visible.size()>1;
        for(int i=0;i<visible.size();i++){
            AutonomyComparison.Change ch=visible.get(i);
            if(historical&&multi){
                LinearLayout row=a.horizontal();row.addView(a.text(a.date(ch.at),12,a.MUTED,false),new LinearLayout.LayoutParams(0,-2,1));
                TextView edit=Autonomy.smallButton(a,"✎",()->editHistorical(a,selected,ch.at,ch.load,false));
                edit.setContentDescription("Редагувати пристрої проміжку "+a.date(ch.at));
                row.addView(edit,new LinearLayout.LayoutParams(a.dp(44),-2));a.add(card,row,5);
            }else a.add(card,a.text(a.date(ch.at),12,a.MUTED,false),8);
            if(i>0&&visible.get(i-1).load.known&&ch.load.known){
                AutonomyComparison.Load previous=visible.get(i-1).load;
                for(Map.Entry<String,String> d:ch.load.devices.entrySet())if(!previous.devices.containsKey(d.getKey()))a.add(card,a.text("+ "+d.getValue(),14,0xff9ee8a5,true),2);
                for(Map.Entry<String,String> d:previous.devices.entrySet())if(!ch.load.devices.containsKey(d.getKey()))a.add(card,a.text("− "+d.getValue(),14,0xffff9a9a,true),2);
            }
            a.add(card,a.text(names(ch.load),13,a.WHITE,false),3);
        }
        if(visible.isEmpty())a.add(card,a.text("Для цієї серії набір пристроїв не записаний.",13,a.MUTED,false),7);
        ArrayList<Autonomy.Reading> selectedReadings=readings.get(selected);
        if(historical&&selectedReadings!=null&&!selectedReadings.isEmpty()){
            if(AutonomyLoadEdit.canAssign(changes)){
                long from=run==null?selectedReadings.get(0).time:Math.min(run.from,selectedReadings.get(0).time);
                a.add(card,Autonomy.smallButton(a,"Задати пристрої старої серії",()->editHistorical(a,selected,from,null,true)),7);
            }else if(!multi&&visible.size()==1){
                AutonomyComparison.Change saved=visible.get(0);
                a.add(card,Autonomy.smallButton(a,"Редагувати пристрої серії  ✎",()->editHistorical(a,selected,saved.at,saved.load,false)),7);
            }
        }
        }
    }
    static void compare(MainActivity a,Map<String,ArrayList<Autonomy.Reading>> readings,String selected){
        Map<String,List<AutonomyComparison.Change>> all=AutonomyLoadStore.history(a);
        LinearLayout comparison=a.accordionTile(a.body),heading=a.horizontal();a.accordionHeading(heading);
        heading.addView(a.text("Порівняння автономності",18,a.WHITE,true),new LinearLayout.LayoutParams(0,-2,1));
        heading.addView(a.text(a.autonomyComparisonExpanded?"⌃":"⌄",24,a.YELLOW,true));comparison.addView(heading);
        a.press(heading,()->{a.autonomyComparisonExpanded=!a.autonomyComparisonExpanded;a.render();});
        if(!a.autonomyComparisonExpanded)return;
        ArrayList<AutonomySeriesComparison.Series> options=new ArrayList<>();
        for(Map.Entry<String,ArrayList<Autonomy.Reading>> e:readings.entrySet()){
            ArrayList<AutonomyComparison.Sample> points=new ArrayList<>();
            for(Autonomy.Reading r:e.getValue())points.add(new AutonomyComparison.Sample(r.time,r.percent));
            AutonomySeriesComparison.Series series=new AutonomySeriesComparison.Series(e.getKey(),points,all.getOrDefault(e.getKey(),Collections.emptyList()));
            if(series.valid())options.add(series);
        }
        options.sort(Comparator.comparingLong((AutonomySeriesComparison.Series series)->series.last().time).reversed());
        LinearLayout content=a.vertical();a.add(comparison,content,4);
        new Compare(a,content,options,selected).render();
    }
    private static void editHistorical(MainActivity a,String id,long from,AutonomyComparison.Load saved,boolean assign){
        ArrayList<AutonomyLoadStore.Device> devices=AutonomyLoadStore.profile(a);
        LinkedHashMap<String,String> catalog=new LinkedHashMap<>();
        for(AutonomyLoadStore.Device d:devices)catalog.put(d.id,d.name);
        List<AutonomyLoadEdit.Choice> choices=AutonomyLoadEdit.choices(catalog,AutonomyLoadStore.load(devices),saved);
        if(choices.isEmpty()){Toast.makeText(a,"Спочатку додайте пристрої до поточного списку.",Toast.LENGTH_LONG).show();return;}
        Autonomy.Modal modal=new Autonomy.Modal(a,assign?"Пристрої старої серії":"Редагувати пристрої");
        modal.add(a.text(assign?"Виберіть пристрої, увімкнені протягом усієї серії.":"Виправте пристрої, увімкнені з "+a.date(from)+". Інші проміжки та заміри не зміняться.",13,a.MUTED,false),9);
        modal.add(a.text("Поточні перемикачі не зміняться.",12,a.MUTED,false),3);
        ArrayList<Switch> switches=new ArrayList<>();
        for(AutonomyLoadEdit.Choice d:choices){Switch sw=toggle(a,d.name+(d.retired?" (зі старої серії)":""),d.checked);switches.add(sw);modal.add(sw,3);}
        modal.actions("Зберегти",()->{
            LinkedHashMap<String,String> selected=new LinkedHashMap<>();
            for(int i=0;i<choices.size();i++)if(switches.get(i).isChecked()){AutonomyLoadEdit.Choice d=choices.get(i);selected.put(d.id,d.name);}
            // All switches off is a valid, explicitly known load.
            AutonomyComparison.Load load=new AutonomyComparison.Load(true,selected);
            boolean ok=assign?AutonomyLoadStore.assignLegacy(a,id,from,load):AutonomyLoadStore.editHistorical(a,id,from,saved,load);
            if(!ok){modal.error("Набір цієї серії змінився. Закрийте вікно й відкрийте редагування повторно.");return;}
            modal.dialog.dismiss();AutonomyForecast.sync(a);a.render();
        });modal.show();
    }
    private static String caption(MainActivity a,AutonomySeriesComparison.Series s){return a.date(s.first().time)+" – "+TimelinePanel.fmt(s.last().time,"dd.MM HH:mm");}
    private static String number(double value){return String.format(new Locale("uk","UA"),"%.1f",value);}
    private static String seriesLoad(AutonomySeriesComparison.Series s){return s.loadChanged?"Навантаження змінювалося":names(s.load);}
    private static String seriesRate(AutonomySeriesComparison.Series s){double rate=s.rate();return Double.isFinite(rate)?number(rate)+" %/год":"Розряд не зафіксовано";}
    private static final String COMPARISON_KEY="autonomy_comparison_selected_series_v2";
    static void removeSeries(MainActivity a,android.content.SharedPreferences.Editor editor,String id){
        Set<String> saved=new HashSet<>(Store.prefs(a).getStringSet(COMPARISON_KEY,Collections.emptySet()));
        if(saved.remove(id))editor.putStringSet(COMPARISON_KEY,saved);
    }
    private static final class Compare {
        private static final String KEY=COMPARISON_KEY;
        final MainActivity a;final LinearLayout panel;final List<AutonomySeriesComparison.Series> all;final String current;
        final LinkedHashSet<String> selected=new LinkedHashSet<>();
        Compare(MainActivity a,LinearLayout panel,List<AutonomySeriesComparison.Series> all,String current){
            this.a=a;this.panel=panel;this.all=all;this.current=current;
            Set<String> saved=Store.prefs(a).getStringSet(KEY,Collections.emptySet());
            for(AutonomySeriesComparison.Series s:all)if(saved.contains(s.id))selected.add(s.id);
            if(!Store.prefs(a).contains(KEY))for(AutonomySeriesComparison.Series s:all)if(s.id.equals(current)){selected.add(s.id);break;}
        }
        void render(){
            panel.removeAllViews();
            TextView choose=Autonomy.smallButton(a,"Вибрати заміри"+(selected.isEmpty()?"":" · "+selected.size())+"  ▾",this::choose);
            choose.setEnabled(all.size()>=2);a.add(panel,choose,4);
            if(all.size()<2){a.add(panel,a.text("Для порівняння потрібні щонайменше дві серії з двома замірами.",13,a.MUTED,false),7);return;}
            AutonomySeriesComparison.Series reference=reference();
            Set<String> similar=AutonomySeriesComparison.matchingIds(all,reference);
            if(similar.size()>1)a.add(panel,a.text("З таким самим набором пристроїв: "+similar.size()+" серій",12,a.MUTED,false),4);
            List<AutonomySeriesComparison.Series> series=AutonomySeriesComparison.selected(all,selected);
            if(series.size()<2){a.add(panel,a.text("Виберіть дві або більше серій для порівняння.",13,a.MUTED,false),7);return;}
            boolean same=true;for(AutonomySeriesComparison.Series item:series)if(!item.matches(series.get(0)))same=false;
            a.add(panel,a.text(same?"Однаковий набір пристроїв":"Різні або невідомі набори пристроїв",13,same?0xff9ee8a5:a.MUTED,true),7);
            a.add(panel,a.text("Заряд, % · час від першого заміру",12,a.MUTED,false),7);
            a.add(panel,new ComparisonGraph(a,series),5);
            for(int i=0;i<series.size();i++){
                AutonomySeriesComparison.Series item=series.get(i);int color=ComparisonGraph.color(a,i);
                LinearLayout metric=a.vertical();metric.setPadding(a.dp(8),a.dp(8),a.dp(8),a.dp(8));
                GradientDrawable bg=new GradientDrawable();bg.setColor(a.DARK);bg.setCornerRadius(a.dp(10));bg.setStroke(a.dp(1),a.EDGE);metric.setBackground(bg);
                metric.addView(a.text("●  "+caption(a,item),13,color,true));
                double rate=item.rate();
                a.add(metric,a.text(seriesRate(item)+(Double.isFinite(rate)?" · від 100% ≈ "+MainActivity.duration(AutonomyMath.remaining(100,rate)):""),15,a.WHITE,true),4);
                a.add(metric,a.text(item.first().percent+"% → "+item.last().percent+"% · "+MainActivity.shortDuration(item.duration())+" · "+seriesLoad(item),12,a.MUTED,false),3);
                a.add(panel,metric,5);
            }
        }
        private AutonomySeriesComparison.Series reference(){
            for(AutonomySeriesComparison.Series s:all)if(s.id.equals(current))return s;
            for(AutonomySeriesComparison.Series s:all)if(selected.contains(s.id))return s;
            return null;
        }
        void choose(){
            Autonomy.Modal modal=new Autonomy.Modal(a,"Вибрати заміри",false);
            LinkedHashSet<String> draft=new LinkedHashSet<>(selected);
            TextView count=a.text("Вибрано: "+draft.size(),14,a.YELLOW,true);modal.add(count,8);
            LinearLayout controls=a.horizontal();
            ArrayList<Switch> switches=new ArrayList<>();
            TextView selectAll=Autonomy.smallButton(a,"Усі",()->{for(Switch sw:switches)sw.setChecked(true);});
            TextView clear=Autonomy.smallButton(a,"Очистити",()->{for(Switch sw:switches)sw.setChecked(false);});
            LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,-2,1);left.rightMargin=a.dp(4);controls.addView(selectAll,left);
            controls.addView(clear,new LinearLayout.LayoutParams(0,-2,1));modal.add(controls,6);
            Set<String> same=AutonomySeriesComparison.matchingIds(all,reference());
            if(same.size()>1)modal.add(Autonomy.smallButton(a,"Обрати з однаковими пристроями · "+same.size(),()->{
                for(int i=0;i<all.size();i++)switches.get(i).setChecked(same.contains(all.get(i).id));
            }),5);
            LinearLayout list=a.vertical();
            for(AutonomySeriesComparison.Series item:all){
                Switch sw=toggle(a,caption(a,item)+"\n"+AutonomySeriesEdit.count(item.samples.size())+" · "+seriesLoad(item)+" · "+seriesRate(item),draft.contains(item.id));
                sw.setTextSize(13);sw.setPadding(a.dp(4),a.dp(7),a.dp(4),a.dp(7));
                switches.add(sw);a.add(list,sw,3);
                sw.setOnCheckedChangeListener((v,on)->{if(on)draft.add(item.id);else draft.remove(item.id);count.setText("Вибрано: "+draft.size());});
            }
            Autonomy.scrollList(a,modal,list,Math.max(110,all.size()*88),same.size()>1?310:250);
            modal.actions("Порівняти",()->{
                if(draft.size()<2){modal.error("Виберіть щонайменше дві серії.");return;}
                selected.clear();selected.addAll(draft);
                Store.prefs(a).edit().putStringSet(KEY,new HashSet<>(selected)).apply();
                modal.dialog.dismiss();render();
            });modal.show();
        }
    }
    private static final class ComparisonGraph extends View {
        private static final int[] PALETTE={0xffffd324,0xff75d3ff,0xff8ee99c,0xffff8ba7,0xffffaa62,0xffc5a5ff,0xff43e2ca,0xffff79e6,0xfff5f9ff,0xffaabcff,0xffdaef68,0xfff4a2ca};
        final MainActivity a;final List<AutonomySeriesComparison.Series> series;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        ComparisonGraph(MainActivity a,List<AutonomySeriesComparison.Series> series){super(a);this.a=a;this.series=new ArrayList<>(series);setContentDescription("Порівняння графіків заряду "+series.size()+" серій");}
        static int color(MainActivity a,int i){return a.seriesColor(i,i<PALETTE.length?PALETTE[i]:Color.HSVToColor(new float[]{(i*137.508f)%360,.53f,1f}));}
        @Override protected void onMeasure(int w,int h){setMeasuredDimension(MeasureSpec.getSize(w),a.dp(210));}
        @Override protected void onDraw(Canvas c){
            float left=a.dp(36),right=getWidth()-a.dp(13),top=a.dp(10),bottom=getHeight()-a.dp(30);
            if(right<=left)return;long span=AutonomySeriesComparison.span(series);
            p.setTextSize(a.dp(10));p.setStrokeWidth(a.dp(1));
            for(int value:new int[]{0,25,50,75,100}){float y=AutonomyMath.chargeY(value,top,bottom);p.setColor(a.EDGE);c.drawLine(left,y,right,y,p);p.setColor(a.MUTED);c.drawText(value+"%",a.dp(2),y+a.dp(3),p);}
            c.save();c.clipRect(left-a.dp(3),top-a.dp(3),right+a.dp(3),bottom+a.dp(3));
            for(int i=0;i<series.size();i++)drawSeries(c,series.get(i),color(a,i),left,right,top,bottom,span);
            c.restore();
            p.setColor(a.MUTED);p.setTextSize(a.dp(10));c.drawText("0 хв",left,getHeight()-a.dp(8),p);
            String middle=MainActivity.shortDuration(span/2),end=MainActivity.shortDuration(span);
            c.drawText(middle,(left+right-p.measureText(middle))/2,getHeight()-a.dp(8),p);c.drawText(end,right-p.measureText(end),getHeight()-a.dp(8),p);
        }
        private void drawSeries(Canvas c,AutonomySeriesComparison.Series s,int color,float left,float right,float top,float bottom,long span){
            float px=0,py=0;p.setColor(color);p.setStrokeWidth(a.dp(2));
            for(int i=0;i<s.samples.size();i++){
                AutonomyComparison.Sample r=s.samples.get(i);float x=left+(right-left)*(r.time-s.first().time)/(float)Math.max(1,span),y=AutonomyMath.chargeY(r.percent,top,bottom);
                if(i>0)c.drawLine(px,py,x,y,p);c.drawCircle(x,y,a.dp(2),p);px=x;py=y;
            }
        }
    }
}


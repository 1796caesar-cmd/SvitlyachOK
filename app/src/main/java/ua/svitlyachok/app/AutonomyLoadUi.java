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
        sw.setTrackTintList(new ColorStateList(states,new int[]{0xff9c7612,0xff28506e}));sw.setMinHeight(a.dp(44));return sw;
    }
    static String names(AutonomyComparison.Load load){
        if(!load.known)return "Навантаження не зазначене";
        return load.devices.isEmpty()?"Пристрої не увімкнені":android.text.TextUtils.join(" · ",load.devices.values());
    }
    static void profile(MainActivity a,String active){
        List<AutonomyLoadStore.Device> devices=AutonomyLoadStore.profile(a);
        int enabled=0;for(AutonomyLoadStore.Device d:devices)if(d.on)enabled++;
        LinearLayout card=a.tile(a.body,false),header=a.horizontal();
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
    static void historyAndCompare(MainActivity a,Map<String,ArrayList<Autonomy.Reading>> readings,
                                  Map<String,AutonomySession> runs,String selected){
        Map<String,List<AutonomyComparison.Change>> all=AutonomyLoadStore.history(a);
        List<AutonomyComparison.Change> changes=all.getOrDefault(selected,Collections.emptyList());
        AutonomySession run=runs.get(selected);
        long end=run!=null&&!run.active()?run.to:Long.MAX_VALUE;
        ArrayList<AutonomyComparison.Change> visible=new ArrayList<>();for(AutonomyComparison.Change c:changes)if(c.at<=end)visible.add(c);
        LinearLayout card=a.tile(a.body,false);card.addView(a.text("Навантаження серії",18,a.WHITE,true));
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
        LinearLayout comparison=a.tile(a.body,false),heading=a.horizontal();
        heading.addView(a.text("Порівняння автономності",18,a.WHITE,true),new LinearLayout.LayoutParams(0,-2,1));
        heading.addView(a.text(a.autonomyComparisonExpanded?"⌃":"⌄",24,a.YELLOW,true));comparison.addView(heading);
        a.press(heading,()->{a.autonomyComparisonExpanded=!a.autonomyComparisonExpanded;a.render();});
        if(!a.autonomyComparisonExpanded)return;
        ArrayList<AutonomyComparison.Segment> segments=new ArrayList<>();
        for(Map.Entry<String,ArrayList<Autonomy.Reading>> e:readings.entrySet()){
            ArrayList<AutonomyComparison.Sample> points=new ArrayList<>();
            for(Autonomy.Reading r:e.getValue())points.add(new AutonomyComparison.Sample(r.time,r.percent));
            List<AutonomyComparison.Change> h=all.getOrDefault(e.getKey(),Collections.emptyList());
            segments.addAll(AutonomyComparison.segments(e.getKey(),points,h));
        }
        segments.sort(Comparator.comparingLong((AutonomyComparison.Segment s)->s.last().time).reversed());
        ArrayList<AutonomyComparison.Segment> refs=new ArrayList<>();boolean anySegment=false;
        for(AutonomyComparison.Segment s:segments)if(s.session.equals(selected)){
            anySegment=true;if(!AutonomyComparison.matches(s,segments).isEmpty())refs.add(s);
        }
        if(refs.isEmpty()){
            a.add(comparison,a.text(!anySegment?"Потрібні два заміри в межах одного відомого набору пристроїв.":"Поки немає іншої серії з таким самим набором увімкнених пристроїв.",13,a.MUTED,false),7);
            return;
        }
        LinearLayout content=a.vertical();a.add(comparison,content,4);
        new Compare(a,content,refs,segments).render();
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
    private static String caption(MainActivity a,AutonomyComparison.Segment s){return a.date(s.first().time)+" – "+TimelinePanel.fmt(s.last().time,"dd.MM HH:mm");}
    private static String number(double value){return String.format(new Locale("uk","UA"),"%.1f",value);}
    private static final class Compare {
        final MainActivity a;final LinearLayout panel;final List<AutonomyComparison.Segment> refs,all;
        AutonomyComparison.Segment reference,other;
        Compare(MainActivity a,LinearLayout panel,List<AutonomyComparison.Segment> refs,List<AutonomyComparison.Segment> all){
            this.a=a;this.panel=panel;this.refs=refs;this.all=all;reference=refs.get(0);other=AutonomyComparison.matches(reference,all).get(0);
        }
        void render(){
            panel.removeAllViews();
            a.add(panel,a.text("Однаковий набір пристроїв",14,0xff9ee8a5,true),4);
            a.add(panel,a.text(names(reference.load),13,a.MUTED,false),4);
            TextView ref=a.text("Поточна серія: "+caption(a,reference),13,a.YELLOW,true);
            if(refs.size()>1){ref=Autonomy.smallButton(a,"Поточний проміжок: "+caption(a,reference)+" ▾",()->choose(true));ref.setTextSize(13);}
            a.add(panel,ref,7);
            List<AutonomyComparison.Segment> matches=AutonomyComparison.matches(reference,all);
            TextView candidate=Autonomy.smallButton(a,"Порівняти з: "+caption(a,other)+" ▾",()->choose(false));candidate.setTextSize(13);a.add(panel,candidate,5);
            a.add(panel,a.text("Знайдено відповідних проміжків: "+matches.size(),12,a.MUTED,false),5);
            a.add(panel,a.text("Заряд батареї, % · час від першого заміру",12,a.MUTED,false),9);
            a.add(panel,new ComparisonGraph(a,reference,other),5);
            LinearLayout row=a.horizontal();metrics(row,reference,a.YELLOW,"Вибрана серія");metrics(row,other,0xff75d3ff,"Для порівняння");a.add(panel,row,8);
            double x=reference.rate(),y=other.rate();
            if(x>0&&y>0){double delta=(y/x-1)*100;
                a.add(panel,a.text(Math.abs(delta)<.05?"Однакова розрахункова автономність":(delta>0?"Автономність краща на ":"Автономність менша на ")+number(Math.abs(delta))+"%",14,delta>=0?0xff9ee8a5:0xffff9a9a,true),9);
            }
            a.add(panel,a.text("Порівнюються лише фактичні заміри в межах однакового навантаження. Автономність від 100% — розрахункова.",12,a.MUTED,false),8);
        }
        void metrics(LinearLayout row,AutonomyComparison.Segment s,int color,String label){
            LinearLayout col=a.vertical();col.setPadding(a.dp(5),0,a.dp(5),0);
            col.addView(a.text(label,12,color,true));a.add(col,a.text(number(s.rate())+" %/год",18,color,true),4);
            a.add(col,a.text(s.rate()>0?"Від 100%: "+MainActivity.duration(AutonomyMath.remaining(100,s.rate())):"Розряд не зафіксовано",13,a.WHITE,false),4);
            a.add(col,a.text(s.first().percent+"% → "+s.last().percent+"% · "+MainActivity.shortDuration(s.duration()),12,a.MUTED,false),4);
            row.addView(col,new LinearLayout.LayoutParams(0,-2,1));
        }
        void choose(boolean first){
            Autonomy.Modal modal=new Autonomy.Modal(a,first?"Проміжок вибраної серії":"Серії з однаковим навантаженням");
            List<AutonomyComparison.Segment> options=first?refs:AutonomyComparison.matches(reference,all);
            for(AutonomyComparison.Segment s:options){
                TextView choice=a.button(caption(a,s)+"\n"+names(s.load)+" · "+number(s.rate())+" %/год",s==(first?reference:other),()->{
                    if(first){reference=s;other=AutonomyComparison.matches(reference,all).get(0);}else other=s;
                    modal.dialog.dismiss();render();
                });choice.setTextSize(13);modal.add(choice,6);
            }
            modal.add(a.button("Скасувати",false,modal.dialog::dismiss),10);modal.show();
        }
    }
    private static final class ComparisonGraph extends View {
        final MainActivity a;final AutonomyComparison.Segment first,second;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        ComparisonGraph(MainActivity a,AutonomyComparison.Segment first,AutonomyComparison.Segment second){super(a);this.a=a;this.first=first;this.second=second;setContentDescription("Графік залишку заряду двох проміжків з однаковим навантаженням");}
        @Override protected void onMeasure(int w,int h){setMeasuredDimension(MeasureSpec.getSize(w),a.dp(175));}
        @Override protected void onDraw(Canvas c){
            float left=a.dp(36),right=getWidth()-a.dp(13),top=a.dp(10),bottom=getHeight()-a.dp(30);
            if(right<=left)return;long span=Math.max(first.duration(),second.duration());
            p.setTextSize(a.dp(10));p.setStrokeWidth(a.dp(1));
            for(int value:new int[]{0,25,50,75,100}){float y=AutonomyMath.chargeY(value,top,bottom);p.setColor(a.EDGE);c.drawLine(left,y,right,y,p);p.setColor(a.MUTED);c.drawText(value+"%",a.dp(2),y+a.dp(3),p);}
            drawSeries(c,first,a.YELLOW,left,right,top,bottom,span);drawSeries(c,second,0xff75d3ff,left,right,top,bottom,span);
            p.setColor(a.MUTED);p.setTextSize(a.dp(10));c.drawText("0 хв",left,getHeight()-a.dp(8),p);
            String middle=MainActivity.shortDuration(span/2),end=MainActivity.shortDuration(span);
            c.drawText(middle,(left+right-p.measureText(middle))/2,getHeight()-a.dp(8),p);c.drawText(end,right-p.measureText(end),getHeight()-a.dp(8),p);
        }
        private void drawSeries(Canvas c,AutonomyComparison.Segment s,int color,float left,float right,float top,float bottom,long span){
            float px=0,py=0;
            for(int i=0;i<s.samples.size();i++){
                AutonomyComparison.Sample r=s.samples.get(i);float x=left+(right-left)*(r.time-s.first().time)/(float)Math.max(1,span),y=AutonomyMath.chargeY(r.percent,top,bottom);
                p.setColor(color);p.setStrokeWidth(a.dp(2));if(i>0)c.drawLine(px,py,x,y,p);c.drawCircle(x,y,a.dp(3),p);px=x;py=y;
            }
        }
    }
}

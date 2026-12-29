package ua.svitlyachok.app;

import android.widget.*;
import java.util.*;

/** Separate power statistics for each meter; classify using primary's recorded coverage only. */
final class PowerStats {
    private static final class Outage {
        final long from,to;final boolean ongoing;final PowerMath.Total total=new PowerMath.Total();
        Outage(long f,long t,boolean ongoing){from=f;to=t;this.ongoing=ongoing;}
    }
    private static String energy(double wh){return wh>=1000?String.format(new Locale("uk","UA"),"%.3f кВт·год",wh/1000):String.format(new Locale("uk","UA"),"%.1f Вт·год",wh);}
    private static String duration(long ms){return ms==0?"0 хв":TimelinePanel.dur(ms);}
    private static String coverage(PowerMath.Total t,long duration){return "Дані: "+duration(t.covered)+" із "+duration(duration)+(duration>0?" ("+Math.round(100.0*t.covered/duration)+"%)":"");}
    private static void values(MainActivity a,LinearLayout card,PowerMath.Total total,long span){
        a.add(card,a.text(total.covered==0?"— Вт·год":energy(total.wh),23,a.YELLOW,true),5);
        a.add(card,a.text(total.covered==0?"Середня: — · Максимальна: —":"Середня: "+Power.format(total.average())+" · Макс.: "+Power.format(total.max),14,a.WHITE,false),4);
        a.add(card,a.text(coverage(total,span),12,a.MUTED,false),4);
    }
    private static void section(MainActivity a,String name,PowerMath.Total total,long span){LinearLayout card=a.tile(a.body,false);card.addView(a.text(name,18,a.WHITE,true));values(a,card,total,span);}
    static void summary(MainActivity a,LinearLayout card,long first,long last,long now){
        ArrayList<Sockets.Device> devices=Sockets.all(a);long end=Math.min(last,now);
        if(devices.isEmpty()){a.add(card,a.text("Підключіть розетку",13,a.MUTED,false),5);return;}
        boolean firstDevice=true;
        for(Sockets.Device d:devices){
            if(!firstDevice)TimelinePanel.summaryLine(a,card,7);
            firstDevice=false;
            PowerMath.Total total=new PowerMath.Total();
            if(end>first)total=PowerMath.integrate(PowerSamples.read(a,d.id,first,end,now),Collections.singletonList(new PowerMath.Range(first,end))).get(0);
            a.add(card,TimelinePanel.summaryText(a,d.name,15,a.WHITE,true),4);
            a.add(card,TimelinePanel.summaryText(a,total.covered==0?"—":energy(total.wh),17,a.YELLOW,true),3);
            if(total.covered>0)a.add(card,TimelinePanel.summaryText(a,coverage(total,end-first),12,a.MUTED,false),3);
        }
        if(!Power.enabled(a))a.add(card,TimelinePanel.summaryText(a,"Моніторинг вимкнено · збережені дані",12,a.MUTED,false),5);
    }
    static void show(MainActivity a,long first,long last,long now){
        ArrayList<Sockets.Device> devices=Sockets.all(a);
        if(devices.isEmpty()){LinearLayout card=a.tile(a.body,false);card.addView(a.text("Оберіть розетку в налаштуваннях",16,a.WHITE,true));return;}
        int selected=0;for(int i=0;i<devices.size();i++)if(devices.get(i).id.equals(a.powerSocket))selected=i;
        a.powerSocket=devices.get(selected).id;
        // At most two names per row so additional supported sockets remain readable.
        for(int i=0;i<devices.size();i+=2){LinearLayout row=a.horizontal();for(int j=i;j<Math.min(i+2,devices.size());j++){Sockets.Device d=devices.get(j);TextView button=a.button(d.name,d.id.equals(a.powerSocket),()->{a.powerSocket=d.id;a.render();});button.setSingleLine(true);button.setTextSize(14);button.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(a.dp(2),0,a.dp(2),0);row.addView(button,lp);}a.add(a.body,row,5);}
        long end=Math.min(last,now);if(end<=first)return;
        ArrayList<Store.Event> events=Store.events(a);
        Set<String> manual=ManualOutages.marked(a);Map<String,VoltageOutagePolicy.Evidence> voltage=VoltageOutages.classify(a,events,manual);
        if(!Power.enabled(a))a.add(a.body,a.text("Моніторинг споживання вимкнено. Показано збережені дані.",13,a.MUTED,false),5);
        ArrayList<TimelinePanel.Segment> segments=ManualOutages.overlay(TimelinePanel.segments(events,TimelinePanel.marks(a),first,end,now),ManualOutages.intervals(events,manual,voltage,now));
        ArrayList<PowerMath.Range> ranges=new ArrayList<>();for(TimelinePanel.Segment s:segments)ranges.add(new PowerMath.Range(s.from,s.to));
        ArrayList<PowerMath.Total> results=PowerMath.integrate(PowerSamples.read(a,a.powerSocket,first,end,now),ranges);
        PowerMath.Total on=new PowerMath.Total(),off=new PowerMath.Total(),unknown=new PowerMath.Total(),voltageTotal=new PowerMath.Total(),all=new PowerMath.Total();long onMs=0,offMs=0,unknownMs=0,voltageMs=0;
        for(int i=0;i<segments.size();i++){TimelinePanel.Segment s=segments.get(i);PowerMath.Total r=results.get(i);all.merge(r);if(s.color==TimelinePanel.ON||s.color==ManualOutages.COLOR){on.merge(r);onMs+=s.to-s.from;}else if(s.color==TimelinePanel.OFF){off.merge(r);offMs+=s.to-s.from;}else if(s.color==VoltageOutages.COLOR){voltageTotal.merge(r);voltageMs+=s.to-s.from;}else{unknown.merge(r);unknownMs+=s.to-s.from;}}
        section(a,"Загальне споживання · "+Sockets.name(a,a.powerSocket),all,end-first);
        section(a,"☀ Період зі світлом",on,onMs);
        section(a,"☾ Період без світла",off,offMs);
        if(voltageMs>0)section(a,"⚠ Через напругу",voltageTotal,voltageMs);
        if(unknown.covered>0)section(a,"Невідомий стан світла",unknown,unknownMs);
        LinearLayout heading=a.tile(a.body,false);heading.addView(a.text("Окремі відключення",18,a.WHITE,true));
        // Group coverage fragments belonging to the same OFF event. Never classify unknown fragments as outages.
        ArrayList<Outage> outages=new ArrayList<>();
        for(int i=0;i<events.size();i++){Store.Event e=events.get(i);if(e.online||ManualOutages.isMarked(manual,events,i)||VoltageOutages.evidence(voltage,events,i)!=null)continue;long stop=i+1<events.size()?events.get(i+1).time:now;long f=Math.max(first,e.time),t=Math.min(end,stop);if(t>f)outages.add(new Outage(f,t,i+1==events.size()&&end==now));}
        int oi=0;for(int i=0;i<segments.size();i++){TimelinePanel.Segment s=segments.get(i);if(s.color!=TimelinePanel.OFF)continue;while(oi<outages.size()&&outages.get(oi).to<=s.from)oi++;if(oi<outages.size()){Outage o=outages.get(oi);if(o.from<=s.from&&o.to>=s.to)o.total.merge(results.get(i));}}
        if(outages.isEmpty())a.add(heading,a.text("Немає зафіксованих відключень",14,a.MUTED,false),6);
        for(int i=outages.size()-1;i>=0;i--){Outage o=outages.get(i);LinearLayout card=a.tile(a.body,false);String left=TimelinePanel.fmt(o.from,a.period==0?"HH:mm":"dd.MM HH:mm");String right=o.ongoing?"триває":TimelinePanel.fmt(o.to,a.period==0?"HH:mm":"dd.MM HH:mm");if(a.period==0&&o.to==last)right="24:00";card.addView(a.text(left+" – "+right+" · "+duration(o.to-o.from),16,a.WHITE,true));values(a,card,o.total,o.to-o.from);}
        a.add(a.body,a.text("Енергія розрахункова: потужність між сусідніми вимірюваннями × час. Тривалі прогалини, період після останнього виміру та невиміряні відключення не вважаються нулем. Розетки не сумуються. Історія споживання починається після встановлення цієї версії; зберігається до 366 діб.",12,a.MUTED,false),10);
    }
}


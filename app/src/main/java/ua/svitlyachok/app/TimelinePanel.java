package ua.svitlyachok.app;
import android.content.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.text.SimpleDateFormat;
final class TimelinePanel {
    static final String KEY="timeline_coverage";
    static final int ON=0xffffd324,OFF=0xff071a31,UNKNOWN=0xff64748b,FUTURE=0xffd1d5db,TENTATIVE=0xffe39b45;
    static final class Mark {long t;boolean live;Mark(long t,boolean live){this.t=t;this.live=live;}}
    static ArrayList<Mark> marks(Context c){ArrayList<Mark> r=new ArrayList<>();try{JSONArray a=new JSONArray(Store.prefs(c).getString(KEY,"[]"));for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);r.add(new Mark(o.getLong("t"),o.getBoolean("live")));}}catch(Exception ignored){}return r;}
    static synchronized void begin(Context c){ArrayList<Mark> a=marks(c);long last=Store.prefs(c).getLong("timeline_heartbeat",0);if(!a.isEmpty()&&a.get(a.size()-1).live&&last>0){writeMark(c,a,false,Math.max(a.get(a.size()-1).t,Math.min(last,System.currentTimeMillis())));}coverage(c,false);}
    static void heartbeat(Context c){Store.prefs(c).edit().putLong("timeline_heartbeat",System.currentTimeMillis()).apply();}
    static synchronized void coverage(Context c,boolean live){coverageAt(c,live,System.currentTimeMillis());}
    static synchronized void coverageAt(Context c,boolean live,long at){if(live)heartbeat(c);ArrayList<Mark> a=marks(c);if(!a.isEmpty()&&a.get(a.size()-1).live==live)return;long t=Math.min(at,System.currentTimeMillis());if(!a.isEmpty())t=Math.max(t,a.get(a.size()-1).t);writeMark(c,a,live,t);}
    static void writeMark(Context c,ArrayList<Mark> a,boolean live,long now){a.add(new Mark(now,live));JSONArray arr=new JSONArray();for(Mark m:a)try{arr.put(new JSONObject().put("t",m.t).put("live",m.live));}catch(Exception ignored){}Store.prefs(c).edit().putString(KEY,arr.toString()).apply();}
    static final class Segment {long from,to;int color;Segment(long f,long t,int c){from=f;to=t;color=c;}}
    static ArrayList<Segment> segments(List<Store.Event> e,List<Mark> m,long start,long end,long now){TreeSet<Long> points=new TreeSet<>();points.add(start);points.add(end);if(now>start&&now<end)points.add(now);for(Store.Event v:e)if(v.time>start&&v.time<end)points.add(v.time);for(Mark v:m)if(v.t>start&&v.t<end)points.add(v.t);ArrayList<Segment> r=new ArrayList<>();Long from=null;int ei=0,mi=0;Boolean online=null,live=null;for(long to:points){if(from!=null){while(ei<e.size()&&e.get(ei).time<=from)online=e.get(ei++).online;while(mi<m.size()&&m.get(mi).t<=from)live=m.get(mi++).live;int color=from>=now?FUTURE:online==null||Boolean.FALSE.equals(live)?UNKNOWN:online?ON:OFF;Segment prev=r.isEmpty()?null:r.get(r.size()-1);if(prev!=null&&prev.color==color)prev.to=to;else r.add(new Segment(from,to,color));}from=to;}return r;}
    // Shared inferred timeline for outage statistics; raw coverage remains unchanged for energy measurements.
    static final long SHORT_GAP=5*60*1000L;
    static ArrayList<Segment> statisticsSegments(List<Store.Event> events,List<Mark> marks,long start,long end,long now){
        ArrayList<Segment> raw=segments(events,marks,start-SHORT_GAP,end+SHORT_GAP,now);
        ArrayList<Segment> result=new ArrayList<>();
        for(int i=0;i<raw.size();i++){
            Segment v=raw.get(i);long f=Math.max(start,v.from),t=Math.min(end,v.to);if(t<=f)continue;
            int color=v.color;
            // Infer only a short gap bracketed by identical observed states; never invent a change.
            if(color==UNKNOWN&&v.to-v.from<=SHORT_GAP&&i>0&&i+1<raw.size()){
                int before=raw.get(i-1).color,after=raw.get(i+1).color;
                if((before==ON||before==OFF)&&before==after)color=before;
            }
            Segment prev=result.isEmpty()?null:result.get(result.size()-1);
            if(prev!=null&&prev.color==color&&prev.to==f)prev.to=t;else result.add(new Segment(f,t,color));
        }
        return result;
    }
    // Count recorded OFF transitions (not monitoring interruptions). Durations use the same timeline as the graph.
    static long[] outageStats(Context c,List<Store.Event> events,List<Mark> marks,long start,long end,long now){
        if(end<=start)return new long[]{0,0,0,0,0};
        Set<String> manual=ManualOutages.marked(c);
        return outageStats(events,marks,start,end,now,manual,VoltageOutages.classify(c,events,manual));
    }
    static long[] outageStats(List<Store.Event> events,List<Mark> marks,long start,long end,long now,Set<String> manual,Map<String,VoltageOutagePolicy.Evidence> voltage){
        if(end<=start)return new long[]{0,0,0,0,0};
        return ManualOutages.totals(statisticsSegments(events,marks,start,end,now),events,manual,voltage,start,end,now);
    }
    static final class Zoom {
        double scale=1,offset=0;
        void reset(){scale=1;offset=0;}
        void clamp(){scale=Math.max(1,Math.min(24,scale));offset=Math.max(0,Math.min(1-1/scale,offset));}
        void zoom(double factor,double focus){double anchor=offset+focus/scale;scale=Math.max(1,Math.min(24,scale*factor));offset=anchor-focus/scale;clamp();}
        void pan(double fraction){offset-=fraction/scale;clamp();}
    }
    static Calendar cal(long t){Calendar c=Calendar.getInstance(TimeZone.getTimeZone("Europe/Kyiv"));c.setTimeInMillis(t);return c;}
    static long dayStart(long t){Calendar c=cal(t);c.set(Calendar.HOUR_OF_DAY,0);c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);return c.getTimeInMillis();}
    static long plus(long t,int days){Calendar c=cal(t);c.add(Calendar.DATE,days);return c.getTimeInMillis();}
    static String fmt(long t,String pattern){SimpleDateFormat f=new SimpleDateFormat(pattern,new Locale("uk","UA"));f.setTimeZone(TimeZone.getTimeZone("Europe/Kyiv"));return f.format(new Date(t));}
    static String dur(long t){return t==0?"0 хв":MainActivity.shortDuration(t);}
    // Round once after summing exact milliseconds; do not change energy-statistics formatting.
    static String outageDuration(long t){
        if(t<=0)return "0 хв";
        long m=Math.round(t/60000.0);
        if(m==0)return "менше 1 хв";
        return m<60?m+" хв":(m/60)+" год"+(m%60==0?"":" "+(m%60)+" хв");
    }
    static void show(MainActivity a){
        long now=System.currentTimeMillis(),today=dayStart(now);
        HistoryPeriod.Range range=HistoryPeriod.range(now,a.period,a.statOffset);
        long first=range.from,last=range.to;
        int count=a.period==0?1:a.period==1?7:cal(first).getActualMaximum(Calendar.DAY_OF_MONTH);
        a.periodNav(range,a.period,a.statOffset,()->{a.statOffset--;a.resetZoom();a.render();},()->{if(a.statOffset<0){a.statOffset++;a.resetZoom();a.render();}});
        LinearLayout light=summary(a,"☀  Світло",0);
        lightSummary(a,light,first,last,now);
        if(a.statsExpanded[0])showLight(a,first,count,now,today);
        LinearLayout voltage=summary(a,"⚡  Напруга",1);
        VoltageGraph.summary(a,voltage,first,last,now);
        if(a.statsExpanded[1])VoltageGraph.show(a,first,last,now);
        LinearLayout power=summary(a,"🔌  Споживання",2);
        PowerStats.summary(a,power,first,last,now);
        if(a.statsExpanded[2])PowerStats.show(a,first,last,now);
    }
    private static LinearLayout summary(MainActivity a,String title,int index){
        LinearLayout tile=a.accordionTile(a.body),header=a.horizontal();a.accordionHeading(header);
        header.addView(a.text(title,18,a.WHITE,true),new LinearLayout.LayoutParams(0,-2,1));
        header.addView(a.text(a.statsExpanded[index]?"⌃":"⌄",24,a.YELLOW,true));tile.addView(header);
        a.press(tile,()->{a.statsExpanded[index]=!a.statsExpanded[index];a.render();});return tile;
    }
    /** Shared summary styling: centered metrics, with thin rules instead of nested cards. */
    static TextView summaryText(MainActivity a,String text,int size,int color,boolean bold){
        TextView view=a.text(text,size,color,bold);a.center(view);return view;
    }
    static void summaryLine(MainActivity a,LinearLayout parent,int space){
        View line=new View(a);line.setBackgroundColor(a.EDGE);
        line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,Math.max(1,a.dp(1)));
        lp.setMargins(a.dp(3),a.dp(space),a.dp(3),a.dp(space));parent.addView(line,lp);
    }
    static void summaryColumn(MainActivity a,LinearLayout row,String label,String value,int color,int valueSize){
        if(row.getChildCount()>0){
            View line=new View(a);line.setBackgroundColor(a.EDGE);
            line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(Math.max(1,a.dp(1)),-1);
            lp.topMargin=a.dp(3);lp.bottomMargin=a.dp(3);row.addView(line,lp);
        }
        LinearLayout cell=a.vertical();cell.setGravity(Gravity.CENTER);
        cell.setPadding(a.dp(3),0,a.dp(3),0);
        if(!label.isEmpty()){
            TextView title=summaryText(a,label,12,a.MUTED,false);
            title.setMinHeight(a.dp(20));a.add(cell,title,0);
        }
        a.add(cell,summaryText(a,value,valueSize,color,true),label.isEmpty()?0:2);
        row.addView(cell,new LinearLayout.LayoutParams(0,-2,1));
    }
    private static void lightSummary(MainActivity a,LinearLayout card,long first,long last,long now){
        ArrayList<Store.Event> events=Store.events(a);Set<String> manual=ManualOutages.marked(a);
        Map<String,VoltageOutagePolicy.Evidence> voltage=VoltageOutages.classify(a,events,manual);
        ArrayList<Segment> ss=ManualOutages.overlay(statisticsSegments(events,marks(a),first,last,now),ManualOutages.intervals(events,manual,voltage,now));
        long on=0,off=0,unknown=0,voltageMs=0,manualMs=0;
        for(Segment seg:ss){long len=seg.to-seg.from;if(seg.color==ON)on+=len;else if(seg.color==ManualOutages.COLOR){on+=len;manualMs+=len;}else if(seg.color==VoltageOutages.COLOR)voltageMs+=len;else if(seg.color==OFF)off+=len;else if(seg.color==UNKNOWN)unknown+=len;}
        boolean known=on+off+voltageMs>0;
        LinearLayout values=a.horizontal();values.setBaselineAligned(false);values.setGravity(Gravity.TOP);
        summaryColumn(a,values,"Світло було",known?outageDuration(on):"—",a.YELLOW,16);
        summaryColumn(a,values,"Світла не було",known?outageDuration(off):"—",a.WHITE,16);
        summaryColumn(a,values,"Відключень",known?String.valueOf(ManualOutages.count(events,manual,voltage,first,Math.min(last,now))):"—",a.YELLOW,16);
        a.add(card,values,5);
        if(manualMs>0||voltageMs>0||unknown>0)summaryLine(a,card,6);
        if(manualMs>0||voltageMs>0)a.add(card,summaryText(a,"Окремо · ручні: "+outageDuration(manualMs)+" · через напругу: "+outageDuration(voltageMs),12,a.MUTED,false),0);
        if(unknown>0)a.add(card,summaryText(a,"Без підтверджених даних: "+outageDuration(unknown),12,a.MUTED,false),4);
    }
    private static void showLight(MainActivity a,long first,int count,long now,long today){
        ArrayList<Store.Event> events=Store.events(a);ArrayList<Mark> marks=marks(a);Set<String> manual=ManualOutages.marked(a);Map<String,VoltageOutagePolicy.Evidence> voltage=VoltageOutages.classify(a,events,manual);Set<String> dismissed=VoltageOutages.ignored(a);ArrayList<ManualOutages.Interval> intervals=ManualOutages.intervals(events,manual,voltage,now);LinearLayout card=a.tile(a.body,false);a.add(card,a.text("Фактичне електропостачання",18,a.WHITE,true),0);a.add(card,a.text("Жовтий — є світло · темний — немає світла\nСвітло-сірий — майб. час\nФіолетовий — ручне відключення\nПомаранчевий — відключення через напругу",12,a.MUTED,false),5);
        a.add(card,a.text("Два пальці — масштаб · подвійний дотик — скинути",12,a.MUTED,false),4);
        ArrayList<Bar> bars=new ArrayList<>();
        long on=0,off=0,unknown=0,longest=0,manualMs=0,voltageMs=0;int outages=0;ArrayList<Segment> daily=null;
        for(int i=count-1;i>=0;i--){long day=plus(first,i);if(day>today)continue;long end=plus(day,1);ArrayList<Segment> ss=ManualOutages.overlay(statisticsSegments(events,marks,day,end,now),intervals);long lost=0;for(Segment seg:ss){long len=seg.to-seg.from;if(seg.color==ON)on+=len;else if(seg.color==ManualOutages.COLOR){on+=len;manualMs+=len;}else if(seg.color==VoltageOutages.COLOR){voltageMs+=len;}else if(seg.color==OFF){off+=len;lost+=len;longest=Math.max(longest,len);}else if(seg.color==UNKNOWN)unknown+=len;}outages+=ManualOutages.count(events,manual,voltage,day,Math.min(end,now));TextView label=a.text(fmt(day,"dd MMMM")+"   ·   без світла: "+outageDuration(lost),14,a.WHITE,true);a.add(card,label,10);String group=Store.prefs(a).getString("outage_group","");List<OutageSchedule.Window> plan=PlanArchive.read(a,group,day);a.add(card,a.text("За графіком"+(OutageSchedule.valid(group)?" · "+group:"")+(plan==null?" · немає даних":""),12,a.MUTED,false),3);Bar planBar=new Bar(a,PlanArchive.segments(plan,day,end),day,end,-1,a.period==0,bars);bars.add(planBar);a.add(card,planBar,2);a.add(card,a.text("Фактично",12,a.MUTED,false),3);Bar bar=new Bar(a,ss,day,end,now,a.period==0,bars);bars.add(bar);a.add(card,bar,3);if(a.period!=0){final long target=day;a.press(bar,()->{Calendar x=cal(today),y=cal(target);int diff=0;while(x.getTimeInMillis()>y.getTimeInMillis()){x.add(Calendar.DATE,-1);diff--;}a.period=0;a.statOffset=diff;a.resetZoom();a.render();});}else daily=ss;}
        LinearLayout totals=a.tile(a.body,false);totals.addView(a.text("Світло було: "+outageDuration(on),19,a.YELLOW,true));a.add(totals,a.text("Світла не було: "+outageDuration(off),19,a.WHITE,true),7);a.add(totals,a.text("Відключень за подіями: "+outages,13,a.MUTED,false),6);
        if(manualMs>0)a.add(totals,a.text("Ручні відключення: "+outageDuration(manualMs)+" (не враховано як відключення світла)",12,ManualOutages.COLOR,false),4);
        if(voltageMs>0)a.add(totals,a.text("Через напругу: "+outageDuration(voltageMs)+" (окремо від відключень світла)",12,VoltageOutages.COLOR,false),4);
        if(unknown>0)a.add(totals,a.text("Без підтверджених даних: "+outageDuration(unknown)+" (не входить у підсумки)",12,a.MUTED,false),4);
        if(daily!=null){
            LinearLayout list=a.tile(a.body,false);a.jumpToStats(list,2);list.addView(a.text("Фактичні відключення",18,a.WHITE,true));boolean any=false;long end=Math.min(plus(first,1),now);
            for(int i=intervals.size()-1;i>=0;i--){ManualOutages.Interval v=intervals.get(i);long f=Math.max(first,v.from),t=Math.min(end,v.to);if(t<=f)continue;
                long observed=0;for(Segment seg:daily)if(seg.color==v.color())observed+=Math.max(0,Math.min(t,seg.to)-Math.max(f,seg.from));
                if(observed==0&&!v.complete)continue;any=true;int color=v.manual?ManualOutages.COLOR:v.voltage!=null?VoltageOutages.COLOR:a.YELLOW;
                LinearLayout row=a.horizontal();row.setGravity(Gravity.CENTER_VERTICAL);TextView hours=a.text(fmt(f,"HH:mm")+" – "+(t==plus(first,1)?"24:00":fmt(t,"HH:mm")),14,color,true);a.center(hours);row.addView(hours,new LinearLayout.LayoutParams(0,-2,1.05f));
                if(v.complete){
                    LinearLayout choices=a.horizontal();
                    TextView manualButton=a.button(v.manual?"Зняти\nручне":"Ручне",false,()->{
                        if(v.manual){ManualOutages.set(a,v.from,v.to,false);a.render();}
                        else new android.app.AlertDialog.Builder(a).setTitle("Ручне відключення").setMessage("Підтверджуєте, що світло було, а розетку від’єднали вручну? Період не буде враховано як відключення світла.").setNegativeButton("Скасувати",null).setPositiveButton("Позначити",(d,w)->{ManualOutages.set(a,v.from,v.to,true);a.render();}).show();
                    });
                    causeButton(a,manualButton,v.manual?ManualOutages.COLOR:a.WHITE);manualButton.setContentDescription(v.manual?"Зняти позначку ручного відключення":"Позначити як ручне відключення");
                    choices.addView(manualButton,new LinearLayout.LayoutParams(0,-2,1f));
                    TextView voltageButton=a.button(v.voltage!=null?"Зняти\nнапругу":"Через\nнапругу",false,()->{
                        if(v.voltage!=null)new android.app.AlertDialog.Builder(a).setTitle("Зняти позначку напруги?").setMessage("Цей інтервал знову враховуватиметься як звичайне відключення світла.").setNegativeButton("Скасувати",null).setPositiveButton("Зняти",(d,w)->{VoltageOutages.dismiss(a,v.from,v.to,true);a.render();}).show();
                        else new android.app.AlertDialog.Builder(a).setTitle("Відключення через напругу").setMessage("Позначити цей інтервал як відключення через напругу? Він не буде враховуватися як звичайне відключення електропостачання.").setNegativeButton("Скасувати",null).setPositiveButton("Позначити",(d,w)->{VoltageOutages.setManual(a,v.from,v.to);a.render();}).show();
                    });
                    causeButton(a,voltageButton,v.voltage!=null?VoltageOutages.COLOR:a.WHITE);voltageButton.setContentDescription(v.voltage!=null?"Зняти позначку напруги":"Позначити як відключення через напругу");
                    LinearLayout.LayoutParams voltageLp=new LinearLayout.LayoutParams(0,-2,1f);voltageLp.leftMargin=a.dp(3);choices.addView(voltageButton,voltageLp);
                    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,2.2f);lp.setMargins(a.dp(3),0,a.dp(3),0);row.addView(choices,lp);
                }else{TextView ongoing=a.text("Триває",12,a.MUTED,false);a.center(ongoing);row.addView(ongoing,new LinearLayout.LayoutParams(0,-2,2.2f));}
                TextView duration=a.text(observed==0&&!v.manual?"—":outageDuration(observed),14,color,true);duration.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);row.addView(duration,new LinearLayout.LayoutParams(0,-2,.9f));a.add(list,row,9);
                if(v.voltage!=null)a.add(list,a.text(VoltageOutages.description(v.voltage),12,VoltageOutages.COLOR,false),3);
                else if(v.complete&&!v.manual&&dismissed.contains(ManualOutages.key(v.from,v.to)))a.add(list,a.button("Дозволити автоматичну позначку напруги",false,()->{VoltageOutages.dismiss(a,v.from,v.to,false);a.render();}),4);
            }
            if(!any)a.add(list,a.text("Немає зафіксованих відключень",14,a.MUTED,false),6);a.add(list,a.text("Найдовший відомий інтервал: "+outageDuration(longest),14,a.WHITE,false),7);
        }
        a.add(a.body,a.text("План — останній збережений графік; темний колір включає можливі відключення за графіком. Порожня ділянка — немає даних. Прогалини зв’язку до 5 хв між однаковими статусами об’єднано на графіку, у підсумках і списку відключень. Ручні та напругові позначки не змінюють первинну історію. Автоматична позначка напруги — ймовірний збіг: зареєстрований інтервал офлайн до 30 хв і вихід за поріг будь-якої підключеної розетки за 5 хв до, протягом інтервалу або до 1 хв після відновлення. Якщо немає відповідного попередження, перевіряється останній збережений хвилинний замір за поточними порогами, після попереднього відновлення. Для виявленого офлайн тривалість орієнтовна. Ручна позначка не залежить від цих умов. Підтверджене повернення світла не об’єднується. Час за статусом розетки може відрізнятись від фактичного.",12,a.MUTED,false),10);
    }
    private static void causeButton(MainActivity a,TextView button,int color){button.setTextSize(11);button.setTextColor(color);button.setPadding(a.dp(3),a.dp(5),a.dp(3),a.dp(5));button.setMinHeight(a.dp(48));}
    static class Bar extends View {
        final MainActivity a;final List<Segment> ss;final List<Bar> peers;final long first,last,now;final boolean detail;
        final Paint p=new Paint(3);final Zoom zoom;final ScaleGestureDetector pinch;final GestureDetector gestures;
        float downX,downY,lastX,lastFocus;boolean multi,dragging;final int slop;
        Bar(MainActivity a,List<Segment>s,long f,long l,long n,boolean d,List<Bar> peers){
            super(a);this.a=a;ss=s;first=f;last=l;now=n;detail=d;this.peers=peers;zoom=a.timelineZoom;
            slop=ViewConfiguration.get(a).getScaledTouchSlop();
            setContentDescription("Хронологічна шкала електропостачання. Два пальці для масштабу, подвійний дотик для скидання");
            pinch=new ScaleGestureDetector(a,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
                @Override public boolean onScaleBegin(ScaleGestureDetector d){lastFocus=d.getFocusX();return true;}
                @Override public boolean onScale(ScaleGestureDetector d){float w=plotWidth();zoom.pan((d.getFocusX()-lastFocus)/w);zoom.zoom(d.getScaleFactor(),Math.max(0,Math.min(1,(d.getFocusX()-left())/w)));lastFocus=d.getFocusX();redraw();return true;}
            });pinch.setQuickScaleEnabled(false);
            gestures=new GestureDetector(a,new GestureDetector.SimpleOnGestureListener(){
                @Override public boolean onDown(MotionEvent e){return true;}
                @Override public boolean onSingleTapConfirmed(MotionEvent e){if(isAttachedToWindow()&&!multi&&!dragging&&zoom.scale<=1.0001)return performClick();return false;}
                @Override public boolean onDoubleTap(MotionEvent e){zoom.reset();redraw();return true;}
            });gestures.setIsLongpressEnabled(false);
        }
        float left(){return a.dp(4);}float plotWidth(){return Math.max(1,getWidth()-2*left());}
        void redraw(){for(Bar b:peers)b.invalidate();}
        float x(long t){return left()+(float)(((t-first)/(double)(last-first)-zoom.offset)*zoom.scale*plotWidth());}
        @Override protected void onMeasure(int w,int h){setMeasuredDimension(MeasureSpec.getSize(w),a.dp(detail?75:48));}
        @Override protected void onDraw(Canvas c){
            float left=left(),width=plotWidth(),right=left+width,top=a.dp(5),bottom=a.dp(detail?43:25);
            c.save();c.clipRect(left,top,right,bottom);
            for(Segment s:ss){if(s.color==UNKNOWN)continue;float from=x(s.from),to=x(s.to);if(to<=left||from>=right)continue;p.setColor(s.color==TENTATIVE?OFF:s.color);c.drawRect(from,top,to,bottom,p);}
            c.restore();
            p.setTextSize(a.dp(10));p.setStrokeWidth(1);p.setColor(a.MUTED);
            double visibleMinutes=(last-first)/60000.0/zoom.scale;
            int step=detail?180:360;
            if(zoom.scale>1.0001){double desired=visibleMinutes/Math.max(2,width/a.dp(51));int[] choices={5,10,15,30,60,120,180,360,720};step=720;for(int choice:choices)if(choice>=desired){step=choice;break;}}
            float lastLabelRight=-1;
            for(long t=first;t<=last;t+=step*60000L){
                float pos=x(t);if(pos<left-.5f||pos>right+.5f)continue;pos=Math.max(left,Math.min(right,pos));
                String label=t==last?"24:00":fmt(t,"HH:mm");
                c.drawLine(pos,top,pos,bottom+a.dp(3),p);
                float tw=p.measureText(label),lx=Math.max(left,Math.min(right-tw,pos-tw/2));
                if(lx>=lastLabelRight+a.dp(3)){p.setTextAlign(Paint.Align.LEFT);c.drawText(label,lx,bottom+a.dp(14),p);lastLabelRight=lx+tw;}
            }
            // A 23/25-hour day need not end on the regular tick grid.
            if((last-first)%(step*60000L)!=0&&x(last)>=left&&x(last)<=right+.5f){float pos=Math.min(right,x(last));c.drawLine(pos,top,pos,bottom+a.dp(3),p);float tw=p.measureText("24:00");if(pos-tw>=lastLabelRight+a.dp(3)){p.setTextAlign(Paint.Align.LEFT);c.drawText("24:00",pos-tw,bottom+a.dp(14),p);}}
            if(now>=first&&now<last&&x(now)>=left&&x(now)<=right){p.setColor(Color.WHITE);p.setStrokeWidth(a.dp(2));c.drawLine(x(now),0,x(now),bottom,p);p.setStrokeWidth(1);}
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){downX=lastX=e.getX();downY=e.getY();multi=dragging=false;a.timelineGesture=true;}
            if(action==MotionEvent.ACTION_POINTER_DOWN){multi=true;getParent().requestDisallowInterceptTouchEvent(true);}
            pinch.onTouchEvent(e);
            if(!multi)gestures.onTouchEvent(e);else if(action==MotionEvent.ACTION_POINTER_DOWN){MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);gestures.onTouchEvent(cancel);cancel.recycle();}
            if(action==MotionEvent.ACTION_MOVE&&!multi&&zoom.scale>1.0001){float dx=e.getX()-downX,dy=e.getY()-downY;if(!dragging&&Math.abs(dx)>slop&&Math.abs(dx)>Math.abs(dy)){dragging=true;getParent().requestDisallowInterceptTouchEvent(true);lastX=downX;}if(dragging){zoom.pan((e.getX()-lastX)/plotWidth());lastX=e.getX();redraw();}}
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){getParent().requestDisallowInterceptTouchEvent(false);a.finishTimelineGesture();}
            return true;
        }
        @Override public boolean performClick(){return super.performClick();}
    }
}


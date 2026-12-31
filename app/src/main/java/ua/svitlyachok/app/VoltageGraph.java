package ua.svitlyachok.app;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Voltage chart for the same Kyiv day/week/month selection as the power timeline. */
final class VoltageGraph {
    static final int LOW_COLOR=0xffff9771,HIGH_COLOR=0xffff7777,LINE=0xffffd324;
    static final long MAX_GAP=5*60000L;
    // Check actual recorded power events, not a temporary MQTT coverage flag.
    // Short communication gaps between real observations may be bridged, but known outages may not.
    static boolean joinable(VoltageSamples.Point prev,VoltageSamples.Point next,List<TimelinePanel.Segment> power){
        if(prev==null||next.first-prev.last>MAX_GAP)return false;
        int lo=0,hi=power.size();
        while(lo<hi){int mid=(lo+hi)>>>1;if(power.get(mid).to<=prev.last)lo=mid+1;else hi=mid;}
        for(int j=lo;j<power.size()&&power.get(j).from<=next.first;j++){
            if(power.get(j).color==TimelinePanel.OFF)return false;
        }
        return true;
    }
    static ArrayList<VoltageSamples.Point> aggregate(ArrayList<VoltageSamples.Point> minute,int bucket,List<TimelinePanel.Segment> power){
        if(bucket<=1)return minute;
        ArrayList<VoltageSamples.Point> result=new ArrayList<>();
        VoltageSamples.Point current=null,prev=null;
        for(VoltageSamples.Point p:minute){
            if(current!=null&&current.first/60000L/bucket==p.first/60000L/bucket&&joinable(prev,p,power)){
                current=new VoltageSamples.Point(current.first,p.last,Math.min(current.lo,p.lo),Math.max(current.hi,p.hi),current.total+p.total,current.count+p.count);
            }else{if(current!=null)result.add(current);current=p;}
            prev=p;
        }
        if(current!=null)result.add(current);
        return result;
    }
    static final class Series {
        final Sockets.Device device;final ArrayList<VoltageSamples.Point> points;final List<TimelinePanel.Segment> power;final int low,high,color;
        Series(Sockets.Device d,ArrayList<VoltageSamples.Point> p,List<TimelinePanel.Segment> coverage,int lo,int hi,int c){device=d;points=p;power=coverage;low=lo;high=hi;color=c;}
    }
    static void summary(MainActivity a,LinearLayout card,long first,long last,long now){
        List<Sockets.Device> devices=Sockets.all(a);
        if(devices.isEmpty()){a.add(card,a.text("Підключіть розетку",13,a.MUTED,false),5);return;}
        ArrayList<Voltage.Event> events=Voltage.events(a);
        boolean firstDevice=true;
        for(Sockets.Device d:devices){
            if(!firstDevice)TimelinePanel.summaryLine(a,card,7);
            firstDevice=false;
            ArrayList<VoltageSamples.Point> points=VoltageSamples.read(a,d.id,first,Math.min(last,now),1);
            a.add(card,TimelinePanel.summaryText(a,d.name,15,a.WHITE,true),4);
            double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY,sum=0;long count=0;
            for(VoltageSamples.Point point:points){min=Math.min(min,point.lo);max=Math.max(max,point.hi);sum+=point.total;count+=point.count;}
            if(count==0)a.add(card,TimelinePanel.summaryText(a,"Немає вимірювань",13,a.MUTED,false),3);
            else{
                LinearLayout values=a.horizontal();values.setBaselineAligned(false);values.setGravity(Gravity.TOP);
                String[] labels={"Мін.","Середня","Макс."};double[] volts={min,sum/count,max};
                for(int i=0;i<3;i++){
                    double v=volts[i];
                    TimelinePanel.summaryColumn(a,values,labels[i],Voltage.format(v),v<Voltage.low(a,d.id)||v>Voltage.high(a,d.id)?a.red():a.green(),16);
                }
                a.add(card,values,4);
            }
            int warnings=0;for(Voltage.Event e:events)if(e.id.equals(d.id)&&e.zone!=0&&e.time>=first&&e.time<Math.min(last,now))warnings++;
            a.add(card,TimelinePanel.summaryText(a,"Виходів за пороги: "+warnings,12,warnings>0?a.red():a.MUTED,false),4);
        }
    }
    static void show(MainActivity a,long first,long last,long now){
        int bucket=a.period==0?1:a.period==1?10:30;
        ArrayList<TimelinePanel.Segment> power=TimelinePanel.segments(Store.events(a),Collections.emptyList(),first,last,now);
        ArrayList<Series> series=new ArrayList<>();int index=0;
        LinearLayout card=a.tile(a.body,false);a.jumpToStats(card,1);card.addView(a.text("Графік напруги",19,a.WHITE,true));
        List<Sockets.Device> devices=Sockets.all(a);
        if(!a.voltageSocket.isEmpty()&&Sockets.get(a,a.voltageSocket)==null)a.voltageSocket="";
        if(devices.size()>1){
            ArrayList<String> names=new ArrayList<>(),ids=new ArrayList<>();names.add("Усі розетки");ids.add("");
            for(Sockets.Device d:devices){names.add(d.name);ids.add(d.id);}
            String selected=a.voltageSocket.isEmpty()?"Усі розетки":Sockets.name(a,a.voltageSocket);
            a.add(card,a.button(selected+"  ▾",false,()->new android.app.AlertDialog.Builder(a).setTitle("Графік напруги").setItems(names.toArray(new String[0]),(dialog,which)->{a.voltageSocket=ids.get(which);a.voltageZoom.reset();a.render();}).show()),4);
        }
        a.add(card,a.text("Середнє за "+bucket+" хв · вертикальні риски — мінімум/максимум",12,a.MUTED,false),6);
        for(Sockets.Device d:devices){
            int color=a.seriesColor(index,Sockets.color(index));index++;
            if(!a.voltageSocket.isEmpty()&&!d.id.equals(a.voltageSocket))continue;
            List<TimelinePanel.Segment> coverage=d.id.equals(Sockets.primary(a))?power:Collections.emptyList();
            ArrayList<VoltageSamples.Point> points=aggregate(VoltageSamples.read(a,d.id,first,Math.min(last,now),1),bucket,coverage);
            Series item=new Series(d,points,coverage,Voltage.low(a,d.id),Voltage.high(a,d.id),color);series.add(item);
            a.add(card,a.text("— "+d.name+" · пороги "+item.low+"–"+item.high+" В",14,item.color,true),5);
        }
        if(series.isEmpty()){a.add(card,a.text("Додайте розетку в налаштуваннях.",14,a.MUTED,false),9);return;}
        a.add(card,new Plot(a,first,last,series),8);
        a.add(card,a.text("Два пальці — масштаб · подвійний дотик — скинути",12,a.MUTED,false),4);
        for(Series item:series){LinearLayout stats=a.tile(a.body,false);stats.addView(a.text("Показники · "+item.device.name,18,item.color,true));
            if(item.points.isEmpty()){a.add(stats,a.text("За цей період немає вимірювань.",14,a.MUTED,false),8);continue;}
            double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY,sum=0;long count=0;
            for(VoltageSamples.Point p:item.points){min=Math.min(min,p.lo);max=Math.max(max,p.hi);sum+=p.total;count+=p.count;}
            a.add(stats,a.text("Мінімальна: "+Voltage.format(min),16,a.WHITE,true),8);
            a.add(stats,a.text("Максимальна: "+Voltage.format(max),16,a.WHITE,true),6);
            a.add(stats,a.text("Середня: "+Voltage.format(sum/count),16,item.color,true),6);
            a.add(stats,a.text("Значень отримано: "+count,12,a.MUTED,false),6);
        }
        a.add(a.body,a.text("Дані від Tuya. Проміжки до 5 хв між вимірами можуть бути з’єднані; це не додаткові вимірювання. Розриви не означають 0 В. Пунктир — пороги відповідної розетки. Дані зберігаються 366 днів.",12,a.MUTED,false),8);
    }
    static final class Plot extends View {
        final MainActivity a;final long first,last;final ArrayList<Series> series;final TimelinePanel.Zoom zoom;final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);final ScaleGestureDetector pinch;final GestureDetector gestures;
        final double minY,maxY,step;float lastFocus,lastX,downX,downY;boolean multi,dragging;final int slop;
        Plot(MainActivity a,long first,long last,ArrayList<Series> series){
            super(a);this.a=a;this.first=first;this.last=last;this.series=series;zoom=a.voltageZoom;
            double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;for(Series item:series){min=Math.min(min,item.low);max=Math.max(max,item.high);for(VoltageSamples.Point p:item.points){min=Math.min(min,p.lo);max=Math.max(max,p.hi);}}
            double span=Math.max(20,max-min);step=span<=60?10:span<=120?20:span<=300?50:100;minY=Math.max(0,Math.floor((min-step/2)/step)*step);maxY=Math.ceil((max+step/2)/step)*step;
            slop=ViewConfiguration.get(a).getScaledTouchSlop();setContentDescription("Графік напруги в вольтах, нижній і верхній пороги. Масштаб двома пальцями.");
            pinch=new ScaleGestureDetector(a,new ScaleGestureDetector.SimpleOnScaleGestureListener(){@Override public boolean onScaleBegin(ScaleGestureDetector d){lastFocus=d.getFocusX();return true;}@Override public boolean onScale(ScaleGestureDetector d){zoom.pan((d.getFocusX()-lastFocus)/width());zoom.zoom(d.getScaleFactor(),Math.max(0,Math.min(1,(d.getFocusX()-left())/width())));lastFocus=d.getFocusX();invalidate();return true;}});pinch.setQuickScaleEnabled(false);
            gestures=new GestureDetector(a,new GestureDetector.SimpleOnGestureListener(){@Override public boolean onDown(MotionEvent e){return true;}@Override public boolean onDoubleTap(MotionEvent e){zoom.reset();invalidate();return true;}});gestures.setIsLongpressEnabled(false);
        }
        float left(){return a.dp(38);}float right(){return getWidth()-a.dp(8);}float width(){return Math.max(1,right()-left());}float top(){return a.dp(12);}float bottom(){return getHeight()-a.dp(31);}
        float x(long t){return left()+(float)(((t-first)/(double)(last-first)-zoom.offset)*zoom.scale*width());}
        float y(double v){return bottom()-(float)((v-minY)/(maxY-minY)*(bottom()-top()));}
        @Override protected void onMeasure(int w,int h){setMeasuredDimension(MeasureSpec.getSize(w),a.dp(250));}
        void horizontal(Canvas c,double v,int color,boolean dashed){paint.setColor(color);paint.setStrokeWidth(a.dp(dashed?2:1));paint.setPathEffect(dashed?new DashPathEffect(new float[]{a.dp(6),a.dp(4)},0):null);c.drawLine(left(),y(v),right(),y(v),paint);paint.setPathEffect(null);}
        @Override protected void onDraw(Canvas c){
            float l=left(),r=right(),t=top(),b=bottom();if(r<=l||b<=t)return;paint.setTextSize(a.dp(10));paint.setTextAlign(Paint.Align.RIGHT);
            for(double v=minY;v<=maxY+.001;v+=step){horizontal(c,v,a.isGlass()?a.EDGE:0xff294662,false);paint.setColor(a.MUTED);c.drawText(Integer.toString((int)v),l-a.dp(5),y(v)+a.dp(3),paint);}
            c.save();c.clipRect(l,t,r,b);for(Series item:series){horizontal(c,item.low,item.color,true);horizontal(c,item.high,item.color,true);}
            // No smoothing: retain actual mean and min/max at every observed bucket.
            for(Series item:series){ArrayList<VoltageSamples.Point> points=item.points;List<TimelinePanel.Segment> coverage=item.power;
            paint.setColor(item.color);paint.setStrokeCap(Paint.Cap.ROUND);
            for(int i=0;i<points.size();i++){
                VoltageSamples.Point p=points.get(i);float px=x(p.time());
                boolean before=i>0&&joinable(points.get(i-1),p,coverage);
                boolean after=i+1<points.size()&&joinable(p,points.get(i+1),coverage);
                paint.setStrokeWidth(a.dp(1));if(p.lo!=p.hi)c.drawLine(px,y(p.lo),px,y(p.hi),paint);
                paint.setStrokeWidth(a.dp(2));
                if(before){VoltageSamples.Point prev=points.get(i-1);c.drawLine(x(prev.time()),y(prev.mean()),px,y(p.mean()),paint);}
                // An isolated real observation is still visible, without round point markers.
                if(!before&&!after)c.drawLine(px-a.dp(2),y(p.mean()),px+a.dp(2),y(p.mean()),paint);
            }
            }
            paint.setStrokeCap(Paint.Cap.BUTT);
            c.restore();paint.setColor(a.MUTED);paint.setStrokeWidth(a.dp(1));c.drawLine(l,b,r,b,paint);paint.setTextAlign(Paint.Align.CENTER);
            int labels=Math.max(2,Math.min(5,(int)(width()/a.dp(65))));double visible=(last-first)/zoom.scale;long start=first+(long)(zoom.offset*(last-first));boolean showTime=visible<=2*86400000L;
            for(int i=0;i<=labels;i++){long at=start+(long)(visible*i/labels);float px=l+width()*i/labels;String label=TimelinePanel.fmt(at,showTime?"HH:mm":"dd.MM");if(at==last&&showTime)label="24:00";paint.setColor(a.MUTED);c.drawLine(px,b,px,b+a.dp(4),paint);float half=paint.measureText(label)/2;c.drawText(label,Math.max(l+half,Math.min(r-half,px)),b+a.dp(17),paint);}
        }
        @Override public boolean onTouchEvent(MotionEvent e){int action=e.getActionMasked();if(action==MotionEvent.ACTION_DOWN){downX=lastX=e.getX();downY=e.getY();multi=dragging=false;a.timelineGesture=true;}if(action==MotionEvent.ACTION_POINTER_DOWN){multi=true;getParent().requestDisallowInterceptTouchEvent(true);MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);gestures.onTouchEvent(cancel);cancel.recycle();}pinch.onTouchEvent(e);if(!multi)gestures.onTouchEvent(e);if(action==MotionEvent.ACTION_MOVE&&!multi&&zoom.scale>1.0001){float dx=e.getX()-downX,dy=e.getY()-downY;if(!dragging&&Math.abs(dx)>slop&&Math.abs(dx)>Math.abs(dy)){dragging=true;getParent().requestDisallowInterceptTouchEvent(true);lastX=downX;}if(dragging){zoom.pan((e.getX()-lastX)/width());lastX=e.getX();invalidate();}}if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){getParent().requestDisallowInterceptTouchEvent(false);a.finishTimelineGesture();}return true;}
    }
}


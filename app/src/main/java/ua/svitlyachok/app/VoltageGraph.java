package ua.svitlyachok.app;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Voltage chart for the same Kyiv day/week/month selection as the power timeline. */
final class VoltageGraph {
    static final int LOW_COLOR=0xffff9771,HIGH_COLOR=0xffff7777,LINE=0xffffd324;
    static void show(MainActivity a,long first,long last,long now){
        int low=Voltage.low(a),high=Voltage.high(a),bucket=a.period==0?1:a.period==1?10:30;
        ArrayList<VoltageSamples.Point> points=VoltageSamples.read(a,first,Math.min(last,now),bucket);
        LinearLayout card=a.tile(a.body,false);card.addView(a.text("Графік напруги",19,a.WHITE,true));
        a.add(card,a.text("— Напруга, В (середнє за "+bucket+" хв) · вертикальні риски — мінімум/максимум",12,a.YELLOW,false),6);
        a.add(card,a.text("– – Нижній поріг: "+low+" В",14,LOW_COLOR,true),5);
        a.add(card,a.text("– – Верхній поріг: "+high+" В",14,HIGH_COLOR,true),3);
        a.add(card,new Plot(a,first,last,now,low,high,points),8);
        a.add(card,a.text("Два пальці — масштаб · подвійний дотик — скинути",12,a.MUTED,false),4);
        if(points.isEmpty()){a.add(card,a.text("За цей період немає вимірювань. Графік накопичуватиметься після оновлення.",14,a.MUTED,false),9);return;}
        double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY,sum=0;long count=0;
        for(VoltageSamples.Point p:points){min=Math.min(min,p.lo);max=Math.max(max,p.hi);sum+=p.total;count+=p.count;}
        LinearLayout stats=a.tile(a.body,false);stats.addView(a.text("Показники за період",18,a.WHITE,true));
        a.add(stats,a.text("Мінімальна: "+Voltage.format(min),16,a.WHITE,true),8);
        a.add(stats,a.text("Максимальна: "+Voltage.format(max),16,a.WHITE,true),6);
        a.add(stats,a.text("Середня: "+Voltage.format(sum/count),16,a.YELLOW,true),6);
        a.add(stats,a.text("Значень отримано: "+count,12,a.MUTED,false),6);
        a.add(a.body,a.text("Дані від Tuya. Пропуски не означають 0 В. Пунктир — поточні пороги з налаштувань. Зберігаються вимірювання за останні 366 днів.",12,a.MUTED,false),8);
    }
    static final class Plot extends View {
        final MainActivity a;final long first,last;final int low,high;final ArrayList<VoltageSamples.Point> points;final ArrayList<TimelinePanel.Segment> coverage;final TimelinePanel.Zoom zoom;final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);final ScaleGestureDetector pinch;final GestureDetector gestures;final long allowedGap;
        final double minY,maxY,step;float lastFocus,lastX,downX,downY;boolean multi,dragging;final int slop;
        Plot(MainActivity a,long first,long last,long now,int low,int high,ArrayList<VoltageSamples.Point> points){
            super(a);this.a=a;this.first=first;this.last=last;this.low=low;this.high=high;this.points=points;zoom=a.timelineZoom;
            coverage=TimelinePanel.segments(Store.events(a),TimelinePanel.marks(a),first,last,now);
            allowedGap=Math.max(120000L,Voltage.interval(a)*2000L+60000L);
            double min=low,max=high;for(VoltageSamples.Point p:points){min=Math.min(min,p.lo);max=Math.max(max,p.hi);}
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
            for(double v=minY;v<=maxY+.001;v+=step){horizontal(c,v,0xff294662,false);paint.setColor(a.MUTED);c.drawText(Integer.toString((int)v),l-a.dp(5),y(v)+a.dp(3),paint);}
            c.save();c.clipRect(l,t,r,b);horizontal(c,low,LOW_COLOR,true);horizontal(c,high,HIGH_COLOR,true);
            // Only join observations across a short gap with no known outage or loss of coverage.
            int ci=0;VoltageSamples.Point prev=null;
            for(VoltageSamples.Point p:points){float px=x(p.time());while(ci<coverage.size()&&prev!=null&&coverage.get(ci).to<=prev.last)ci++;
                boolean connected=prev!=null&&p.first-prev.last<=allowedGap;
                if(connected){for(int j=ci;j<coverage.size()&&coverage.get(j).from<p.first;j++){TimelinePanel.Segment s=coverage.get(j);if(s.to>prev.last&&s.color!=TimelinePanel.ON){connected=false;break;}}}
                paint.setColor(LINE);paint.setStrokeWidth(a.dp(1));if(p.lo!=p.hi)c.drawLine(px,y(p.lo),px,y(p.hi),paint);
                paint.setStrokeWidth(a.dp(2));if(connected)c.drawLine(x(prev.time()),y(prev.mean()),px,y(p.mean()),paint);c.drawCircle(px,y(p.mean()),a.dp(1.8f),paint);prev=p;
            }
            c.restore();paint.setColor(a.MUTED);paint.setStrokeWidth(a.dp(1));c.drawLine(l,b,r,b,paint);paint.setTextAlign(Paint.Align.CENTER);
            int labels=Math.max(2,Math.min(5,(int)(width()/a.dp(65))));double visible=(last-first)/zoom.scale;long start=first+(long)(zoom.offset*(last-first));boolean showTime=visible<=2*86400000L;
            for(int i=0;i<=labels;i++){long at=start+(long)(visible*i/labels);float px=l+width()*i/labels;String label=TimelinePanel.fmt(at,showTime?"HH:mm":"dd.MM");if(at==last&&showTime)label="24:00";paint.setColor(a.MUTED);c.drawLine(px,b,px,b+a.dp(4),paint);float half=paint.measureText(label)/2;c.drawText(label,Math.max(l+half,Math.min(r-half,px)),b+a.dp(17),paint);}
        }
        @Override public boolean onTouchEvent(MotionEvent e){int action=e.getActionMasked();if(action==MotionEvent.ACTION_DOWN){downX=lastX=e.getX();downY=e.getY();multi=dragging=false;a.timelineGesture=true;}if(action==MotionEvent.ACTION_POINTER_DOWN){multi=true;getParent().requestDisallowInterceptTouchEvent(true);MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);gestures.onTouchEvent(cancel);cancel.recycle();}pinch.onTouchEvent(e);if(!multi)gestures.onTouchEvent(e);if(action==MotionEvent.ACTION_MOVE&&!multi&&zoom.scale>1.0001){float dx=e.getX()-downX,dy=e.getY()-downY;if(!dragging&&Math.abs(dx)>slop&&Math.abs(dx)>Math.abs(dy)){dragging=true;getParent().requestDisallowInterceptTouchEvent(true);lastX=downX;}if(dragging){zoom.pan((e.getX()-lastX)/width());lastX=e.getX();invalidate();}}if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){getParent().requestDisallowInterceptTouchEvent(false);a.finishTimelineGesture();}return true;}
    }
}

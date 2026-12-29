package ua.svitlyachok.app;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.Switch;
import android.content.res.ColorStateList;

/** Four local presentation palettes. No operational preferences change. */
final class AppTheme {
    static final String KEY="appearance_theme_v1", CLASSIC="classic", GLASS="glass", GRAPHITE="graphite", LIGHT="light";
    static final int GLASS_BG=0xff111a2d, GLASS_BLUE=0xff303e5d, GLASS_DARK=0xff19283c,
        GLASS_EDGE=0xff60728d, GLASS_YELLOW=0xffffcf3c, GLASS_WHITE=0xfff4f6ff, GLASS_MUTED=0xffbccbe2;
    private AppTheme(){}
    static String current(Context c){String value=Store.prefs(c).getString(KEY,CLASSIC);return GLASS.equals(value)||GRAPHITE.equals(value)||LIGHT.equals(value)?value:CLASSIC;}
    static void set(Context c,String theme){Store.prefs(c).edit().putString(KEY,theme).apply();}
    static GradientDrawable card(MainActivity a,boolean gold,boolean active){
        if(a.isLight()||a.isGraphite()){
            GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,a.isLight()?(gold?new int[]{0xfffff3c5,0xffffe7a0}:new int[]{0xffffffff,0xfff9fbfe}):(gold?new int[]{0xff54462a,0xff342d21}:new int[]{0xff2b333d,0xff20262e}));
            g.setCornerRadius(a.dp(15));g.setStroke(a.dp(active?2:1),gold||active?a.YELLOW:a.EDGE);return g;
        }
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                gold?new int[]{0x32ffda86,0x17ffda86}:new int[]{0x31dceaff,0x13b6c9eb});
        d.setCornerRadius(a.dp(17));d.setStroke(Math.max(1,a.dp(active?1.5f:1)),gold?0x78ffda86:active?0x99ffcf3c:0x50c4d5f2);return d;
    }
    static GradientDrawable inset(MainActivity a){
        GradientDrawable d=new GradientDrawable();d.setColor(a.isGlass()&&!a.isLight()&&!a.isGraphite()?0x4508162a:a.DARK);
        d.setCornerRadius(a.dp(12));d.setStroke(Math.max(1,a.dp(1)),a.isGlass()&&!a.isLight()&&!a.isGraphite()?0x46c5d8f2:a.EDGE);return d;
    }
    static GradientDrawable dialog(MainActivity a){
        if(a.isLight()||a.isGraphite())return card(a,false,false);
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff35445f,0xff243145,0xff1c293e});
        d.setCornerRadius(a.dp(19));d.setStroke(a.dp(1),0xff66778f);return d;
    }
    static void tintSwitch(MainActivity a,Switch s){
        if(!a.isGlass())return;
        int[][] states={{android.R.attr.state_checked},{}};
        s.setThumbTintList(new ColorStateList(states,new int[]{a.YELLOW,a.MUTED}));
        s.setTrackTintList(new ColorStateList(states,new int[]{a.isLight()?0xffe8c36b:0xff887754,a.isLight()?0xffc0cfdf:0xff41536c}));
    }
    /** Draw the backdrop once per size; three soft, elliptical radial glows. */
    static final class Backdrop extends Drawable {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private Shader base,top,left,bottom;
        private Shader glow(float x,float y,float rx,float ry,int color){
            RadialGradient g=new RadialGradient(0,0,1,new int[]{color,0x00000000},new float[]{0,1},Shader.TileMode.CLAMP);
            Matrix m=new Matrix();m.setScale(Math.max(1,rx),Math.max(1,ry));m.postTranslate(x,y);g.setLocalMatrix(m);return g;
        }
        @Override protected void onBoundsChange(Rect r){
            super.onBoundsChange(r);
            float w=Math.max(1,r.width()),h=Math.max(1,r.height()),x=r.left,y=r.top;
            base=new LinearGradient(x,y,x+w*.2f,y+h,0xff101a32,0xff0c1426,Shader.TileMode.CLAMP);
            top=glow(x+w*.92f,y+h*.07f,w*.80f,h*.37f,0xb34d4a97);
            left=glow(x-w*.05f,y+h*.45f,w*.78f,h*.43f,0xa315727b);
            bottom=glow(x+w*1.02f,y+h*.75f,w*.67f,h*.43f,0xa044498e);
        }
        @Override public void draw(Canvas c){
            if(base==null)return;
            Rect r=getBounds();
            paint.setShader(base);c.drawRect(r,paint);
            paint.setShader(top);c.drawRect(r,paint);
            paint.setShader(left);c.drawRect(r,paint);
            paint.setShader(bottom);c.drawRect(r,paint);paint.setShader(null);
        }
        @Override public void setAlpha(int alpha){paint.setAlpha(alpha);invalidateSelf();}
        @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
        @Override public int getOpacity(){return PixelFormat.OPAQUE;}
    }
    /** A thin line-icon navigation bar for the glass palette, no new resources. */
    static final class NavIcon extends View {
        final int page,color;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final Path path=new Path();
        NavIcon(MainActivity a,int page,int color){super(a);this.page=page;this.color=color;setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
        private void lines(Canvas c,float... xy){path.reset();path.moveTo(xy[0],xy[1]);for(int i=2;i<xy.length;i+=2)path.lineTo(xy[i],xy[i+1]);c.drawPath(path,p);}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);float s=Math.min(getWidth(),getHeight())/24f;if(s<=0)return;
            c.save();c.translate((getWidth()-24*s)/2,(getHeight()-24*s)/2);c.scale(s,s);
            p.setColor(color);p.setStrokeWidth(1.65f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);p.setStyle(Paint.Style.STROKE);
            switch(page){
                case 0: lines(c,3,11,12,3,21,11,20,11,20,21,15,21,15,14,9,14,9,21,4,21,4,11,3,11);break;
                case 1:c.drawRoundRect(5,3,20,21,1.4f,1.4f,p);for(int y=8;y<=16;y+=4)c.drawLine(9,y,16,y,p);c.drawLine(2,7,2,18,p);break;
                case 2:c.drawLine(3,21,21,21,p);c.drawLine(6,17,6,9,p);c.drawLine(12,17,12,3,p);c.drawLine(18,17,18,11,p);break;
                case 4:c.drawRoundRect(7,5,17,22,2,2,p);c.drawLine(10,2.5f,14,2.5f,p);c.drawLine(12,9,12,17,p);c.drawLine(9,13,15,13,p);break;
                default:c.drawCircle(12,12,6.8f,p);c.drawCircle(12,12,2.7f,p);for(int i=0;i<8;i++){double angle=i*Math.PI/4;float dx=(float)Math.cos(angle),dy=(float)Math.sin(angle);c.drawLine(12+dx*6.8f,12+dy*6.8f,12+dx*10,12+dy*10,p);}break;
            }c.restore();
        }
    }
    static final class Meter extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);double percent=Double.NaN;int color;final MainActivity a;
        Meter(MainActivity a){super(a);this.a=a;setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
        void setPercent(double percent,int color){this.percent=percent;this.color=color;invalidate();setContentDescription(Double.isFinite(percent)?"Приблизний заряд "+Math.round(percent)+"%":"Заряд невідомий");}
        @Override protected void onDraw(Canvas c){
            float h=getHeight(),w=getWidth(),rad=h/2;
            p.setColor(a.isLight()?0xffd7e2ee:a.isGraphite()?0xff11161c:0x99101d2e);c.drawRoundRect(0,0,w,h,rad,rad,p);
            if(Double.isFinite(percent)&&percent==0){p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(a.dp(1));p.setColor(color);c.drawRoundRect(.5f,.5f,w-.5f,h-.5f,rad,rad,p);p.setStyle(Paint.Style.FILL);}
            if(Double.isFinite(percent)&&percent>0){p.setColor(color);c.drawRoundRect(0,0,(float)(w*Math.min(100,percent)/100),h,rad,rad,p);}
        }
    }
}

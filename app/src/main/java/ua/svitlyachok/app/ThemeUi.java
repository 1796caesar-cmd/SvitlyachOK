package ua.svitlyachok.app;

import android.graphics.*;
import android.view.*;
import android.widget.*;

/** Lightweight theme thumbnails, showing both choices on one settings tile. */
final class ThemeUi {
    private ThemeUi(){}
    static void show(MainActivity a){
        LinearLayout card=a.section("🎨  Оформлення",5);
        String[] ids={AppTheme.CLASSIC,AppTheme.GLASS,AppTheme.GRAPHITE,AppTheme.LIGHT};
        String[] names={"Класична","Скляна","Графітова","Світла"};
        for(int start=0;start<ids.length;start+=2){
            LinearLayout row=a.horizontal();
            for(int i=start;i<start+2;i++){
                final String theme=ids[i];boolean selected=theme.equals(a.appearance);
                LinearLayout choice=a.vertical();choice.setGravity(Gravity.CENTER);choice.setPadding(a.dp(5),a.dp(5),a.dp(5),a.dp(6));choice.setBackground(a.gradient(false,selected));
                choice.addView(new Preview(a,i,selected),new LinearLayout.LayoutParams(-1,a.dp(57)));
                TextView name=a.text(names[i],13,selected?a.YELLOW:a.WHITE,true);a.center(name);a.add(choice,name,3);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(a.dp(3),0,a.dp(3),0);row.addView(choice,lp);
                choice.setContentDescription(names[i]+" тема"+(selected?", вибрано":""));a.press(choice,()->a.selectTheme(theme));
            }
            a.add(card,row,8);
        }
    }
    private static final class Preview extends View {
        final int theme;final boolean glass,selected;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Preview(MainActivity a,int theme,boolean selected){super(a);this.theme=theme;this.glass=theme==1;this.selected=selected;setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
        private void rounded(Canvas c,float l,float t,float r,float b,float radius,int color,int stroke){
            p.setStyle(Paint.Style.FILL);p.setColor(color);c.drawRoundRect(l,t,r,b,radius,radius,p);
            if(stroke!=0){p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(.85f);p.setColor(stroke);c.drawRoundRect(l,t,r,b,radius,radius,p);p.setStyle(Paint.Style.FILL);}
        }
        @Override protected void onDraw(Canvas c){
            float w=getWidth(),h=getHeight();if(w<=0||h<=0)return;
            c.save();c.scale(w/150f,h/57f);
            if(glass){
                p.setShader(new LinearGradient(0,0,150,57,new int[]{0xff245766,0xff3c426c,0xff151e32},null,Shader.TileMode.CLAMP));
                c.drawRoundRect(0,0,150,57,7,7,p);p.setShader(null);
            }else rounded(c,0,0,150,57,7,theme==2?0xff14181e:theme==3?0xffe7eef6:0xff0b2647,0);
            rounded(c,8,6,47,10,2,theme==3?0xff536b83:0xffdbe5f8,0);
            rounded(c,8,15,142,33,5,glass?0x35dbeaff:theme==2?0xff303843:theme==3?0xffffffff:0xff20547b,glass?0x70cbdaf2:theme==2?0xff485562:theme==3?0xffbacbde:0xff468cb8);
            rounded(c,8,38,73,51,4,glass?0x38ffda86:theme==2?0xff51472a:theme==3?0xffffe7a0:0xffe6b80d,glass?0x80ffda86:0xfff5d65b);
            rounded(c,77,38,142,51,4,glass?0x30dbeaff:theme==2?0xff303843:theme==3?0xffffffff:0xff20547b,glass?0x70cbdaf2:theme==2?0xff485562:theme==3?0xffbacbde:0xff468cb8);
            if(selected){p.setColor(0xffffcf3c);c.drawCircle(137,9,7,p);p.setColor(0xff182339);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.6f);Path q=new Path();q.moveTo(133,9);q.lineTo(136,12);q.lineTo(141,6);c.drawPath(q,p);p.setStyle(Paint.Style.FILL);}
            c.restore();
        }
    }
}

package ua.svitlyachok.app;

/** Shared tab order and horizontal gesture policy, independent of Android. */
final class PageSwipe {
    static int[] order(boolean autonomy){return autonomy?new int[]{0,1,2,4,3}:new int[]{0,1,2,3};}
    static int adjacent(int page,boolean autonomy,boolean left){
        int[] order=order(autonomy);
        for(int i=0;i<order.length;i++)if(order[i]==page){int n=i+(left?1:-1);return n>=0&&n<order.length?order[n]:page;}
        return page;
    }
    static boolean horizontal(float dx,float dy,float minimum){return Math.abs(dx)>=minimum&&Math.abs(dx)>Math.abs(dy)*1.6f;}
    static boolean vertical(float dx,float dy,float threshold){return Math.abs(dy)>=threshold&&Math.abs(dy)>Math.abs(dx)*1.1f;}
    /** Absolute distance pulled toward the chosen adjacent page, no overscroll. */
    static float dragDistance(float dx,int direction,float width){return Math.max(0,Math.min(Math.max(0,width),-direction*dx));}
    /** A deliberate fast flick or a pull past 35% commits. A reversal does not. */
    static boolean shouldCommit(float distance,float width,float velocityToward,float flingMin,float minFlingDistance){
        if(width<=0||distance<=0)return false;
        if(velocityToward<=-flingMin)return false;
        return distance>=width*.35f||(distance>=minFlingDistance&&velocityToward>=flingMin);
    }
    static long settleDuration(float remaining,float width,float velocity){
        if(remaining<=0||width<=0)return 0;
        float duration=240f*remaining/width+80f;
        if(Math.abs(velocity)>1f)duration=Math.min(duration,1000f*remaining/Math.abs(velocity)+65f);
        return Math.round(Math.max(100,Math.min(320,duration)));
    }
}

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
}

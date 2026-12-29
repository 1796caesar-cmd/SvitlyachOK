package ua.svitlyachok.app;
/** Levels are ordered from normal to critical; identical thresholds in all palettes. */
final class ChargeLevels {
    static final int UNKNOWN=-1,NORMAL=0,LOW=1,VERY_LOW=2,CRITICAL=3;
    static int defaultThreshold(int level){return level==1?20:level==2?10:5;}
    static String name(int level){return level==3?"Критичний заряд":level==2?"Дуже низький заряд":"Низький заряд";}
    static int level(double percent){return level(percent,new int[]{20,10,5});}
    static int level(double percent,int[] thresholds){return !Double.isFinite(percent)?UNKNOWN:alertLevel(percent,thresholds);}
    static int alertLevel(double percent,int[] thresholds){if(!Double.isFinite(percent))return 0;long value=Math.round(percent);for(int i=3;i>=1;i--)if(thresholds[i-1]>0&&value<=thresholds[i-1])return i;return 0;}
    static boolean ordered(int[] thresholds){int previous=101;for(int value:thresholds){if(value<0||value>100)return false;if(value==0)continue;if(value>=previous)return false;previous=value;}return true;}
    static int sentMask(int tier){return (1<<tier)-1;}
}

package ua.svitlyachok.app;

import java.util.*;
import java.util.function.Function;

/** Series list formatting and deletion without touching other sessions. */
final class AutonomySeriesEdit {
    private AutonomySeriesEdit(){}
    static String count(int n){
        int last=n%10,lastTwo=n%100;
        return n+" "+(last==1&&lastTwo!=11?"замір":last>=2&&last<=4&&(lastTwo<12||lastTwo>14)?"заміри":"замірів");
    }
    static <T,R> boolean delete(String id,List<T> rows,Function<T,String> series,Map<String,R> runs){
        if(id==null||id.isEmpty())return false;
        boolean removed=rows.removeIf(r->id.equals(series.apply(r)));
        return runs.remove(id)!=null||removed;
    }
    static String selection(String selected,String active,Set<String> newestFirst){
        if(newestFirst.contains(selected))return selected;
        if(newestFirst.contains(active))return active;
        return newestFirst.isEmpty()?"":newestFirst.iterator().next();
    }
}

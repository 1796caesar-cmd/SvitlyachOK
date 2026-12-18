package ua.svitlyachok.app;

import java.util.*;

/** Pure edit policy for saved historical device configurations. */
final class AutonomyLoadEdit {
    static final class Choice {
        final String id,name;final boolean checked,retired;
        Choice(String id,String name,boolean checked,boolean retired){
            this.id=id;this.name=name;this.checked=checked;this.retired=retired;
        }
    }
    /** Existing selections win over current switches, even a known empty
     * selection. Keep deleted historical devices available by their old IDs. */
    static List<Choice> choices(Map<String,String> available,AutonomyComparison.Load current,AutonomyComparison.Load saved){
        LinkedHashMap<String,String> catalog=new LinkedHashMap<>(available);
        if(saved!=null)for(Map.Entry<String,String> item:saved.devices.entrySet())catalog.putIfAbsent(item.getKey(),item.getValue());
        AutonomyComparison.Load selected=saved!=null&&saved.known?saved:current;
        ArrayList<Choice> result=new ArrayList<>();
        for(Map.Entry<String,String> item:catalog.entrySet()){
            String id=item.getKey();result.add(new Choice(id,item.getValue(),selected!=null&&selected.devices.containsKey(id),!available.containsKey(id)));
        }
        return result;
    }
    static boolean canAssign(List<AutonomyComparison.Change> old){
        if(old!=null)for(AutonomyComparison.Change row:old)if(row.load.known)return false;
        return true;
    }
    /** Historical attribution for series which had no known device state. */
    static List<AutonomyComparison.Change> assign(List<AutonomyComparison.Change> old,long from,AutonomyComparison.Load selected){
        if(from<=0||selected==null||!selected.known||!canAssign(old))return null;
        return new ArrayList<>(Collections.singletonList(new AutonomyComparison.Change(from,selected)));
    }
    /** Replace exactly one snapshot. Its time and every other snapshot remain
     * unchanged; reject a stale dialog or an ambiguous duplicate timestamp. */
    static List<AutonomyComparison.Change> edit(List<AutonomyComparison.Change> old,long at,AutonomyComparison.Load expected,AutonomyComparison.Load selected){
        if(old==null||selected==null||!selected.known||expected==null)return null;
        int index=-1;
        for(int i=0;i<old.size();i++)if(old.get(i).at==at){
            if(index>=0)return null;
            index=i;
        }
        if(index<0)return null;
        AutonomyComparison.Load actual=old.get(index).load;
        if(!actual.same(expected)||!actual.devices.equals(expected.devices))return null;
        ArrayList<AutonomyComparison.Change> result=new ArrayList<>(old);
        result.set(index,new AutonomyComparison.Change(at,selected));return result;
    }
}

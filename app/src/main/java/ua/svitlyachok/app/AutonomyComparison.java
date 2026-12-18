package ua.svitlyachok.app;

import java.util.*;

/** Pure comparison model. A segment never crosses a load change or a rise in charge. */
final class AutonomyComparison {
    static final class Load {
        final boolean known;
        final Map<String,String> devices;
        Load(boolean known,Map<String,String> devices){
            this.known=known;this.devices=Collections.unmodifiableMap(new LinkedHashMap<>(devices));
        }
        boolean same(Load other){return other!=null&&known==other.known&&devices.keySet().equals(other.devices.keySet());}
        boolean matches(Load other){return known&&other!=null&&other.known&&same(other);}
    }
    static final class Change {
        final long at;final Load load;
        Change(long at,Load load){this.at=at;this.load=load;}
    }
    static final class Sample {
        final long time;final int percent;
        Sample(long time,int percent){this.time=time;this.percent=percent;}
    }
    static final class Segment {
        final String session;final Load load;final List<Sample> samples;
        Segment(String session,Load load,List<Sample> samples){
            this.session=session;this.load=load;this.samples=Collections.unmodifiableList(new ArrayList<>(samples));
        }
        Sample first(){return samples.get(0);}
        Sample last(){return samples.get(samples.size()-1);}
        long duration(){return last().time-first().time;}
        int spent(){return first().percent-last().percent;}
        double rate(){return duration()>0?spent()*AutonomyMath.HOUR/duration():Double.NaN;}
    }
    /** Samples at an exact boundary may serve as the end and the start of
      * adjacent segments. No interpolation across a change is invented. */
    static List<Segment> segments(String session,List<Sample> input,List<Change> history){
        ArrayList<Sample> readings=new ArrayList<>(input);readings.sort(Comparator.comparingLong(s->s.time));
        ArrayList<Change> changes=new ArrayList<>(history);changes.sort(Comparator.comparingLong(c->c.at));
        ArrayList<Segment> result=new ArrayList<>();
        for(int i=0;i<changes.size();i++){
            Change c=changes.get(i);if(!c.load.known)continue;
            long stop=i+1<changes.size()?changes.get(i+1).at:Long.MAX_VALUE;
            if(stop<=c.at)continue;
            ArrayList<Sample> block=new ArrayList<>();
            for(Sample r:readings){
                if(r.time<c.at)continue;if(r.time>stop)break;
                if(!block.isEmpty()&&r.percent>block.get(block.size()-1).percent){
                    append(result,session,c.load,block);block=new ArrayList<>();
                }
                block.add(r);
            }
            append(result,session,c.load,block);
        }
        result.sort(Comparator.comparingLong((Segment s)->s.last().time).reversed());
        return result;
    }
    private static void append(List<Segment> out,String session,Load load,List<Sample> samples){
        if(samples.size()>1&&samples.get(samples.size()-1).time>samples.get(0).time)out.add(new Segment(session,load,samples));
    }
    static List<Segment> matches(Segment reference,List<Segment> candidates){
        ArrayList<Segment> result=new ArrayList<>();
        for(Segment s:candidates)if(!s.session.equals(reference.session)&&reference.load.matches(s.load))result.add(s);
        result.sort(Comparator.comparingLong((Segment s)->s.last().time).reversed());
        return result;
    }
}

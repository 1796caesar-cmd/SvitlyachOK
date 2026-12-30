package ua.svitlyachok.app;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/** Local minute summaries: retain the real extremes, mean and count of accepted voltage observations. */
final class VoltageSamples extends SQLiteOpenHelper {
    private static final long RETENTION_MINUTES=366L*24*60;
    private static VoltageSamples instance;
    private long lastPruneDay=Long.MIN_VALUE;
    private VoltageSamples(Context c){super(c.getApplicationContext(),"voltage_samples.db",null,1);setWriteAheadLoggingEnabled(true);}
    private static synchronized VoltageSamples get(Context c){if(instance==null)instance=new VoltageSamples(c);return instance;}
    @Override public void onCreate(SQLiteDatabase db){db.execSQL("CREATE TABLE samples (device TEXT NOT NULL, minute INTEGER NOT NULL, first_t INTEGER NOT NULL, last_t INTEGER NOT NULL, lo REAL NOT NULL, hi REAL NOT NULL, total REAL NOT NULL, n INTEGER NOT NULL, PRIMARY KEY(device,minute))");db.execSQL("CREATE INDEX samples_minute ON samples(minute)");}
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion){}
    static void record(Context c,String device,long t,double v){
        if(device==null||device.isEmpty()||t<=0||!Double.isFinite(v))return;
        try{get(c).append(device,t,v);}catch(RuntimeException e){Log.w("SvitlyachOK","Cannot save voltage sample",e);}
    }
    /** One successful, recent cloud observation per otherwise empty minute. */
    static void recordIfMissing(Context c,String device,long t,double v){
        if(device==null||device.isEmpty()||t<=0||!Double.isFinite(v))return;
        try{get(c).insertMissing(device,t,v);}catch(RuntimeException e){Log.w("SvitlyachOK","Cannot save voltage snapshot",e);}
    }
    private synchronized void insertMissing(String device,long t,double v){
        SQLiteDatabase db=getWritableDatabase();
        db.execSQL("INSERT OR IGNORE INTO samples(device,minute,first_t,last_t,lo,hi,total,n) VALUES(?,?,?,?,?,?,?,1)",new Object[]{device,t/60000L,t,t,v,v,v});
    }
    private synchronized void append(String device,long t,double v){
        long minute=t/60000L;SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            db.execSQL("INSERT OR IGNORE INTO samples(device,minute,first_t,last_t,lo,hi,total,n) VALUES(?,?,?,?,?,?,0,0)",new Object[]{device,minute,t,t,v,v});
            db.execSQL("UPDATE samples SET first_t=MIN(first_t,?),last_t=MAX(last_t,?),lo=MIN(lo,?),hi=MAX(hi,?),total=total+?,n=n+1 WHERE device=? AND minute=?",new Object[]{t,t,v,v,v,device,minute});
            long day=System.currentTimeMillis()/86400000L;if(day!=lastPruneDay){db.delete("samples","minute < ?",new String[]{Long.toString(System.currentTimeMillis()/60000L-RETENTION_MINUTES)});}
            db.setTransactionSuccessful();lastPruneDay=day;
        }finally{db.endTransaction();}
    }
    static void clear(Context c){try{get(c).getWritableDatabase().delete("samples",null,null);}catch(RuntimeException e){Log.w("SvitlyachOK","Cannot clear voltage samples",e);}}
    static final class Point {
        final long first,last,count;final double lo,hi,total;
        Point(long f,long l,double min,double max,double sum,long n){first=f;last=l;lo=min;hi=max;total=sum;count=n;}
        long time(){return first+(last-first)/2;}
        double mean(){return total/count;}
    }
    /** Read only the five-minute windows preceding unmatched losses, in bounded SQL batches.
     * The same database bucket is returned only once even if windows overlap. */
    static ArrayList<Point> readBeforeOutages(Context c,String device,List<Long> starts){
        TreeMap<Long,Point> points=new TreeMap<>();
        if(device.isEmpty()||starts.isEmpty())return new ArrayList<>();
        try{
            SQLiteDatabase db=get(c).getReadableDatabase();
            for(int offset=0;offset<starts.size();offset+=64){
                int end=Math.min(starts.size(),offset+64);
                StringBuilder sql=new StringBuilder("SELECT minute,first_t,last_t,lo,hi,total,n FROM samples WHERE device=? AND (");
                ArrayList<String> args=new ArrayList<>();args.add(device);
                for(int i=offset;i<end;i++){
                    if(i>offset)sql.append(" OR ");
                    sql.append("minute BETWEEN ? AND ?");
                    long at=starts.get(i);
                    args.add(Long.toString(Math.max(0,at-VoltageOutagePolicy.LOOKBACK)/60000L));
                    args.add(Long.toString(at/60000L));
                }
                sql.append(")");
                try(Cursor r=db.rawQuery(sql.toString(),args.toArray(new String[0]))){
                    while(r.moveToNext()){
                        long n=r.getLong(6);
                        if(n>0)points.put(r.getLong(0),new Point(r.getLong(1),r.getLong(2),r.getDouble(3),r.getDouble(4),r.getDouble(5),n));
                    }
                }
            }
        }catch(RuntimeException e){Log.w("SvitlyachOK","Cannot read outage voltage samples",e);}
        return new ArrayList<>(points.values());
    }
    /** Use integer minute buckets; preserve extrema even on the weekly/monthly graph. */
    static ArrayList<Point> read(Context c,String device,long from,long to,int bucketMinutes){
        ArrayList<Point> list=new ArrayList<>();if(device.isEmpty()||to<=from)return list;
        String step=Integer.toString(Math.max(1,bucketMinutes));
        try(Cursor r=get(c).getReadableDatabase().rawQuery("SELECT MIN(first_t),MAX(last_t),MIN(lo),MAX(hi),SUM(total),SUM(n) FROM samples WHERE device=? AND minute>=? AND minute<? GROUP BY minute/CAST(? AS INTEGER) ORDER BY MIN(first_t)",new String[]{device,Long.toString(from/60000L),Long.toString((to+59999L)/60000L),step})){
            while(r.moveToNext()){long n=r.getLong(5);if(n>0)list.add(new Point(r.getLong(0),r.getLong(1),r.getDouble(2),r.getDouble(3),r.getDouble(4),n));}
        }catch(RuntimeException e){Log.w("SvitlyachOK","Cannot read voltage samples",e);}
        return list;
    }
}

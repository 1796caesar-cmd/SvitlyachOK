package ua.svitlyachok.app;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;
import java.util.*;

/** Independent, timestamped observations for each socket; NULL watts is a coverage break. */
final class PowerSamples extends SQLiteOpenHelper {
    private static final long RETENTION=366L*86400000L;
    private static PowerSamples instance;
    private long lastPruneDay=Long.MIN_VALUE;
    private PowerSamples(Context c){super(c.getApplicationContext(),"power_samples.db",null,1);setWriteAheadLoggingEnabled(true);}
    private static synchronized PowerSamples get(Context c){if(instance==null)instance=new PowerSamples(c);return instance;}
    @Override public void onCreate(SQLiteDatabase db){db.execSQL("CREATE TABLE readings(device TEXT NOT NULL,t INTEGER NOT NULL,watts REAL,gap INTEGER NOT NULL,PRIMARY KEY(device,t)) WITHOUT ROWID");db.execSQL("CREATE INDEX readings_t ON readings(t)");}
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion){}
    static void record(Context c,String id,long t,double watts,long gap){try{get(c).write(id,t,watts,gap);}catch(RuntimeException e){Log.w("SvitlyachOK","Cannot save power reading",e);}}
    private synchronized void write(String id,long t,double watts,long gap){
        SQLiteDatabase db=getWritableDatabase();
        // A break wins over a reading at the exact same millisecond.
        db.execSQL(Double.isFinite(watts)?"INSERT OR IGNORE INTO readings(device,t,watts,gap) VALUES(?,?,?,?)":"INSERT OR REPLACE INTO readings(device,t,watts,gap) VALUES(?,?,?,?)",new Object[]{id,t,Double.isFinite(watts)?watts:null,gap});
        long now=System.currentTimeMillis(),day=now/86400000L;if(day!=lastPruneDay){db.delete("readings","t < ?",new String[]{Long.toString(now-RETENTION)});lastPruneDay=day;}
    }
    static ArrayList<PowerMath.Sample> read(Context c,String id,long from,long to,long now){
        ArrayList<PowerMath.Sample> out=new ArrayList<>();if(to<=from)return out;
        try(Cursor cursor=get(c).getReadableDatabase().rawQuery("SELECT t,watts,gap FROM readings WHERE device=? AND t>=? AND t<=? ORDER BY t",new String[]{id,Long.toString(from-PowerMath.MAX_GAP),Long.toString(Math.min(now,to+PowerMath.MAX_GAP))})){
            while(cursor.moveToNext())out.add(new PowerMath.Sample(cursor.getLong(0),cursor.isNull(1)?Double.NaN:cursor.getDouble(1),cursor.getLong(2)));
        }catch(RuntimeException e){Log.w("SvitlyachOK","Cannot read power readings",e);}
        return out;
    }
}

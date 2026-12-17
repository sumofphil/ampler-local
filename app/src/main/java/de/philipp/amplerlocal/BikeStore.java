package de.philipp.amplerlocal;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;

final class BikeStore extends SQLiteOpenHelper {
    BikeStore(Context context) { super(context, "fahrtenbuch.db", null, 4); setWriteAheadLoggingEnabled(true); }
    @Override public void onConfigure(SQLiteDatabase db) { db.setForeignKeyConstraintsEnabled(true); }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE presets(id INTEGER PRIMARY KEY,bike TEXT NOT NULL,module INTEGER NOT NULL,name TEXT NOT NULL,backup INTEGER NOT NULL,raw BLOB NOT NULL,UNIQUE(bike,module,backup,name))");
        db.execSQL("CREATE TABLE rides(id INTEGER PRIMARY KEY,bike TEXT NOT NULL,started INTEGER NOT NULL,ended INTEGER NOT NULL,status TEXT NOT NULL,gps INTEGER NOT NULL,meters REAL DEFAULT 0,moving INTEGER DEFAULT 0,maximum REAL DEFAULT 0,wh REAL DEFAULT 0,energy_ms INTEGER DEFAULT 0,observed INTEGER DEFAULT 0,energy_meters REAL DEFAULT 0,first_soc REAL,last_soc REAL,gaps INTEGER DEFAULT 0,soc_change INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE INDEX ride_bike ON rides(bike,id)");
        db.execSQL("CREATE TABLE samples(ride INTEGER NOT NULL REFERENCES rides(id),time INTEGER NOT NULL,segment INTEGER NOT NULL,meters REAL NOT NULL,speed REAL,watts REAL,volts REAL,amps REAL,assist INTEGER,soc REAL)");
        db.execSQL("CREATE INDEX sample_ride ON samples(ride,time)");
        db.execSQL("CREATE TABLE track(ride INTEGER NOT NULL REFERENCES rides(id),time INTEGER NOT NULL,segment INTEGER NOT NULL,lat REAL NOT NULL,lon REAL NOT NULL,elevation REAL)");
        db.execSQL("CREATE INDEX track_ride ON track(ride,time)");
        db.execSQL("CREATE TABLE service(id INTEGER PRIMARY KEY,bike TEXT NOT NULL,time INTEGER NOT NULL,title TEXT NOT NULL,note TEXT NOT NULL,odo REAL,interval_km INTEGER DEFAULT 0,retired INTEGER DEFAULT 0,notified INTEGER DEFAULT 0)");
        db.execSQL("CREATE INDEX service_bike ON service(bike,id)");
        createDiagnostics(db);
        createRideMarkerIndex(db);
    }
    private void createDiagnostics(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE diagnostics(id INTEGER PRIMARY KEY,session INTEGER NOT NULL,ride INTEGER REFERENCES rides(id),wall INTEGER NOT NULL,elapsed INTEGER NOT NULL,signal TEXT NOT NULL,value REAL,note TEXT NOT NULL)");
        db.execSQL("CREATE INDEX diag_session ON diagnostics(session,id)");
        db.execSQL("CREATE INDEX diag_ride ON diagnostics(ride,id)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int from,int to) {
        if(from<1 || to!=4) throw new IllegalStateException("Unbekannte Datenbankversion");
        if(from<2) {
            db.execSQL("ALTER TABLE rides ADD COLUMN energy_meters REAL DEFAULT 0");
            db.execSQL("UPDATE rides SET energy_meters=meters WHERE energy_ms=observed AND observed>0");
        }
        if(from<3) createDiagnostics(db);
        db.execSQL("ALTER TABLE rides ADD COLUMN soc_change INTEGER NOT NULL DEFAULT 0");
        db.execSQL("UPDATE rides SET soc_change=?, charging=0 WHERE charging<>0",new Object[]{RideMath.SOC_RISE});
        classifyHistoricalRises(db);
        createRideMarkerIndex(db);
    }
    private void createRideMarkerIndex(SQLiteDatabase db) {
        db.execSQL("CREATE INDEX ride_markers ON diagnostics(ride,id) WHERE signal='RIDE'");
    }
    private void classifyHistoricalRises(SQLiteDatabase db) {
        List<Long> afterGap=new ArrayList<>();
        String sql="SELECT s.ride,s.segment,s.time,s.soc FROM samples s JOIN rides r ON r.id=s.ride "+
            "WHERE r.soc_change=? AND r.gaps<>0 AND s.soc BETWEEN 0 AND 100 ORDER BY s.ride,s.rowid";
        try(Cursor c=db.rawQuery(sql,new String[]{String.valueOf(RideMath.SOC_RISE)})) {
            long ride=-1; int segment=-1; RideMath math=new RideMath();
            while(c.moveToNext()) {
                if(c.getLong(0)!=ride) { ride=c.getLong(0); segment=c.getInt(1); math=new RideMath(); }
                if(math.socChange==RideMath.SOC_AFTER_GAP) continue;
                if(segment!=c.getInt(1)) { segment=c.getInt(1); math.beginSocSection(); }
                math.observeSoc(c.getDouble(3),c.getLong(2));
                if(math.socChange==RideMath.SOC_AFTER_GAP) afterGap.add(ride);
            }
        }
        for(long id:afterGap) db.execSQL("UPDATE rides SET soc_change=? WHERE id=?",new Object[]{RideMath.SOC_AFTER_GAP,id});
    }
    private static void number(ContentValues v,String key,double d) {
        if (Double.isFinite(d)) v.put(key,d); else v.putNull(key);
    }
    static double decimal(Cursor c,int index) { return c.isNull(index) ? Double.NaN : c.getDouble(index); }
    static final class Preset {
        final String name; final byte[] raw; final boolean backup;
        Preset(Cursor c) { name=c.getString(0); raw=c.getBlob(1); backup=c.getInt(2)!=0; }
        @Override public String toString() { return name; }
    }
    void preset(String bike,int module,String name,byte[] raw,boolean backup) {
        ContentValues v=new ContentValues(); v.put("bike",bike); v.put("module",module); v.put("name",name);
        v.put("backup",backup?1:0); v.put("raw",raw);
        if (getWritableDatabase().insertWithOnConflict("presets",null,v,SQLiteDatabase.CONFLICT_REPLACE)<0)
            throw new IllegalStateException("Profil konnte nicht gesichert werden");
    }
    List<Preset> presets(String bike,int module) {
        List<Preset> result=new ArrayList<>();
        try (Cursor c=getReadableDatabase().rawQuery("SELECT name,raw,backup FROM presets WHERE bike=? AND module=? ORDER BY backup DESC,name COLLATE NOCASE",new String[]{bike,String.valueOf(module)})) {
            while (c.moveToNext()) result.add(new Preset(c));
        }
        return result;
    }
    void recoverRides() { getWritableDatabase().execSQL("UPDATE rides SET status='unterbrochen',gaps=1 WHERE status='aktiv'"); }
    long startRide(String bike,boolean gps) {
        ContentValues v=new ContentValues(); long now=System.currentTimeMillis();
        v.put("bike",bike); v.put("started",now); v.put("ended",now); v.put("gps",gps?1:0); v.put("status","aktiv");
        return getWritableDatabase().insertOrThrow("rides",null,v);
    }
    void checkpoint(long id,long wall,RideMath math,RideMath.Sample s) {
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues v=new ContentValues();
            v.put("ended",wall); v.put("meters",math.meters); v.put("moving",math.movingMs); v.put("maximum",math.maxSpeed);
            v.put("energy_meters",math.energyMeters); v.put("wh",math.wh); v.put("energy_ms",math.energyMs); v.put("observed",math.observedMs);
            number(v,"first_soc",math.firstSoc); number(v,"last_soc",math.lastSoc);
            v.put("gaps",math.incomplete?1:0); v.put("soc_change",math.socChange);
            db.update("rides",v,"id=?",new String[]{String.valueOf(id)});
            if (s!=null && RideMath.valid(s.speed)) {
                v.clear(); v.put("ride",id); v.put("time",wall); v.put("segment",math.segment); v.put("meters",math.meters);
                number(v,"speed",s.speed); number(v,"watts",s.watts); number(v,"volts",s.volts); number(v,"amps",s.amps);
                if(s.assist>=0 && s.assist<=2) v.put("assist",s.assist);
                number(v,"soc",s.soc); db.insertOrThrow("samples",null,v);
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }
    void endRide(long id,String status) {
        ContentValues v=new ContentValues(); v.put("status",status); v.put("ended",System.currentTimeMillis());
        getWritableDatabase().update("rides",v,"id=? AND status='aktiv'",new String[]{String.valueOf(id)});
    }
    void addFix(long id,int segment,long time,double lat,double lon,double elevation) {
        ContentValues v=new ContentValues(); v.put("ride",id); v.put("segment",segment); v.put("time",time);
        v.put("lat",lat); v.put("lon",lon); number(v,"elevation",elevation); getWritableDatabase().insertOrThrow("track",null,v);
    }
    Cursor track(long ride) { return getReadableDatabase().rawQuery("SELECT time,segment,lat,lon,elevation FROM track WHERE ride=? ORDER BY rowid",new String[]{String.valueOf(ride)}); }
    Cursor samples(long ride) {
        return getReadableDatabase().rawQuery(
            "SELECT time,segment,meters,speed,watts,volts,amps,assist,soc FROM samples WHERE ride=? ORDER BY time,rowid",
            new String[]{String.valueOf(ride)});
    }
    int fixes(long ride) {
        try (Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM track WHERE ride=?",new String[]{String.valueOf(ride)})) { c.moveToFirst(); return c.getInt(0); }
    }
    static final class Ride {
        final long id,start,end,moving,energyMs,observed;
        final int socChange;
        final String status; final double meters,max,wh,firstSoc,lastSoc,energyMeters; final boolean gaps,gps;
        Ride(Cursor c) {
            id=c.getLong(0); start=c.getLong(1); end=c.getLong(2); status=c.getString(3); meters=c.getDouble(4); moving=c.getLong(5);
            max=c.getDouble(6); wh=c.getDouble(7); energyMs=c.getLong(8); observed=c.getLong(9);
            firstSoc=decimal(c,10); lastSoc=decimal(c,11); gaps=c.getInt(12)!=0; gps=c.getInt(13)!=0; energyMeters=c.getDouble(14);
            socChange=c.getInt(15);
        }
    }
    private static final String RIDE_SELECT="SELECT id,started,ended,status,meters,moving,maximum,wh,energy_ms,observed,first_soc,last_soc,gaps,gps,energy_meters,soc_change FROM rides";
    Ride ride(long id) {
        try(Cursor c=getReadableDatabase().rawQuery(RIDE_SELECT+" WHERE id=?",new String[]{Long.toString(id)})) {
            return c.moveToFirst()?new Ride(c):null;
        }
    }
    RideCoverage coverage(Ride r,long through) {
        RideCoverage result=new RideCoverage(r.end-r.start,r.observed,r.energyMs,r.gaps);
        try(Cursor c=getReadableDatabase().rawQuery("SELECT note,elapsed,value FROM diagnostics WHERE ride=? AND signal='RIDE' AND id<=? ORDER BY id",
                new String[]{Long.toString(r.id),Long.toString(through)})) {
            while(c.moveToNext()) result.event(c.getString(0),c.getLong(1),decimal(c,2));
        }
        return result;
    }
    List<Ride> rides(String bike) {
        List<Ride> result=new ArrayList<>();
        try (Cursor c=getReadableDatabase().rawQuery(RIDE_SELECT+" WHERE bike=? ORDER BY id DESC",new String[]{bike})) {
            while(c.moveToNext()) result.add(new Ride(c));
        }
        return result;
    }
    List<String> bikes() {
        List<String> result=new ArrayList<>();
        try (Cursor c=getReadableDatabase().rawQuery(
            "SELECT bike FROM (SELECT bike FROM rides UNION SELECT bike FROM service UNION SELECT bike FROM presets) ORDER BY bike",
            null)) {
            while(c.moveToNext()) result.add(c.getString(0));
        }
        return result;
    }
    double kmPerPercent(String bike) {
        try (Cursor c=getReadableDatabase().rawQuery("SELECT SUM(meters),SUM(first_soc-last_soc) FROM rides WHERE bike=? AND status='beendet' AND meters>=1000 AND first_soc-last_soc>=3 AND gaps=0 AND soc_change=0",new String[]{bike})) {
            c.moveToFirst(); return RideMath.rangeKm(1,decimal(c,0),decimal(c,1));
        }
    }
    /* Each row is one distance bin and sensor averages for a continuous section. */
    List<double[]> distanceBins(Ride ride) {
        List<double[]> result=new ArrayList<>(); double width=Math.max(1,ride.meters/120);
        String sql="SELECT segment,AVG(meters)/1000,AVG(speed),AVG(watts),AVG(volts) FROM samples WHERE ride=? GROUP BY segment,CAST(meters / ? AS INTEGER) ORDER BY MIN(rowid)";
        try (Cursor c=getReadableDatabase().rawQuery(sql,new String[]{String.valueOf(ride.id),String.valueOf(width)})) {
            while(c.moveToNext()) result.add(new double[]{c.getInt(0),c.getDouble(1),decimal(c,2),decimal(c,3),decimal(c,4)});
        }
        return result;
    }
    List<double[]> speedBins(long first,long second,int mode) {
        List<double[]> result=new ArrayList<>();
        String sql="SELECT CAST(speed AS INTEGER),AVG(watts),AVG(volts) FROM samples WHERE ride IN (?,?) AND assist=? AND speed>=0 GROUP BY CAST(speed AS INTEGER) ORDER BY 1";
        try(Cursor c=getReadableDatabase().rawQuery(sql,new String[]{String.valueOf(first),String.valueOf(second),String.valueOf(mode)})) {
            int previous=-2,segment=0;
            while(c.moveToNext()) {
                int bin=c.getInt(0); if(bin!=previous+1) segment++;
                result.add(new double[]{segment,bin,decimal(c,1),decimal(c,2)}); previous=bin;
            }
        }
        return result;
    }
    static final class Entry {
        final long id,time; final String title,note; final double odo; final int interval; final boolean retired,notified;
        Entry(Cursor c) {
            id=c.getLong(0); time=c.getLong(1); title=c.getString(2); note=c.getString(3); odo=decimal(c,4);
            interval=c.getInt(5); retired=c.getInt(6)!=0; notified=c.getInt(7)!=0;
        }
        boolean due(double km) { return !retired && interval>0 && Double.isFinite(km) && km>=odo+interval; }
    }
    long addEntry(String bike,String title,String note,double km,int interval) {
        ContentValues v=new ContentValues(); v.put("bike",bike); v.put("time",System.currentTimeMillis());
        v.put("title",title); v.put("note",note); number(v,"odo",km); v.put("interval_km",interval);
        return getWritableDatabase().insertOrThrow("service",null,v);
    }
    List<Entry> entries(String bike) { return selectEntries("bike=? ORDER BY id DESC",new String[]{bike}); }
    List<Entry> pendingReminders(String bike,double km) {
        if (!Double.isFinite(km)) return java.util.Collections.emptyList();
        return selectEntries("bike=? AND retired=0 AND notified=0 AND interval_km>0 AND odo+interval_km<=CAST(? AS REAL)",
            new String[]{bike,String.valueOf(km)});
    }
    private List<Entry> selectEntries(String where,String[] args) {
        List<Entry> result=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,time,title,note,odo,interval_km,retired,notified FROM service WHERE "+where,args)) {
            while(c.moveToNext()) result.add(new Entry(c));
        }
        return result;
    }
    void complete(String bike,Entry entry,double km) {
        if (!entry.due(km)) return;
        SQLiteDatabase db=getWritableDatabase(); db.beginTransaction();
        try {
            ContentValues v=new ContentValues(); v.put("retired",1);
            if(db.update("service",v,"id=? AND bike=? AND retired=0",new String[]{String.valueOf(entry.id),bike})==1)
                addEntry(bike,entry.title,"Wartung erledigt",km,entry.interval);
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }
    void notified(long id) { getWritableDatabase().execSQL("UPDATE service SET notified=1 WHERE id=?",new Object[]{id}); }
}

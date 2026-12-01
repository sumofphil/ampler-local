package de.philipp.amplerlocal;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Build;
import android.os.Bundle;

/** Run on the old installed APK, install the new APK with -r, then run again. */
public final class UpgradeChecks extends Instrumentation {
    private boolean seed;
    @Override public void onCreate(Bundle input) {
        super.onCreate(input); seed="seed".equals(input.getString("mode")); start();
    }
    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            if(!Build.HARDWARE.contains("ranchu") && !Build.HARDWARE.contains("goldfish")) throw new IllegalStateException("Nur im Test-Emulator");
            Context target=getTargetContext();
            Activity screen=startActivitySync(new Intent(target,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            SQLiteDatabase db=((BikeApp)screen.getApplication()).store.getWritableDatabase();
            try {
                if(seed ? db.getVersion()!=2 && db.getVersion()!=3 : db.getVersion()!=4)
                    throw new IllegalStateException("Unerwartete Datenbankversion "+db.getVersion());
                if(seed) {
                    db.execSQL("INSERT INTO rides(id,bike,started,ended,status,gps,meters) VALUES(321,'Upgrade-Test',1000,8000,'beendet',0,1250)");
                    db.execSQL("INSERT INTO samples(ride,time,segment,meters,volts,amps) VALUES(321,5000,0,1250,38.2,2.5)");
                    if(db.getVersion()==3) seedRideWithGaps(db);
                    target.getSharedPreferences("local_bike",0).edit().putString("address","Upgrade-Test").commit();
                } else {
                    try(Cursor c=db.rawQuery("SELECT r.meters,s.volts,s.amps FROM rides r JOIN samples s ON r.id=s.ride WHERE r.id=321",null)) {
                        if(!c.moveToFirst() || c.getDouble(0)!=1250 || c.getDouble(1)!=38.2 || c.getDouble(2)!=2.5
                            || !"Upgrade-Test".equals(target.getSharedPreferences("local_bike",0).getString("address",""))) throw new AssertionError("Altdaten fehlen");
                    }
                    try(Cursor c=db.rawQuery("SELECT COUNT(*) FROM diagnostics WHERE ride=321",null)) {
                        if(!c.moveToFirst() || c.getInt(0)!=0) throw new AssertionError("Unerwartete historische Diagnosewerte");
                    }
                    BikeApp app=(BikeApp)screen.getApplication();
                    BikeStore.Ride saved=app.store.ride(322);
                    if(saved!=null) {
                        if(saved.socChange!=RideMath.SOC_AFTER_GAP || saved.wh!=23.1 ||
                            app.store.coverage(saved,Long.MAX_VALUE).gapMs()!=529651)
                            throw new AssertionError("Historische Fahrt falsch ausgewertet");
                        String summary=app.journal.summary(322,0,Long.MAX_VALUE);
                        if(!summary.contains("Kein bekanntes Fehlerbit gesetzt · 24 unbekannte Bits"))
                            throw new AssertionError("Historische Rohmaske falsch ausgewertet");
                    }
                }
            } finally { runOnMainSync(screen::finish); }
            result.putString("result",seed?"PASS old APK fixture":"PASS archive, original samples and bike preserved across in-place update");
            finish(Activity.RESULT_OK,result);
        } catch(Throwable t) { result.putString("error",android.util.Log.getStackTraceString(t)); finish(Activity.RESULT_CANCELED,result); }
    }
    private void seedRideWithGaps(SQLiteDatabase db) {
        db.execSQL("INSERT INTO rides(id,bike,started,ended,status,gps,meters,energy_ms,observed,wh,gaps,charging) VALUES(322,'Upgrade-Test',0,1357129,'beendet',0,3320,800000,800000,23.1,1,1)");
        db.execSQL("INSERT INTO samples(ride,time,segment,meters,soc) VALUES(322,510000,0,2540,62),(322,867500,1,2540,62),(322,872000,1,2540,72)");
        String[] notes={"Aufzeichnung begonnen","Messlücke beginnt · Verbindung unterbrochen","Messung nach Unterbrechung fortgesetzt",
            "Messlücke beginnt · Verbindung unterbrochen","Aufzeichnung beendet"};
        long[] times={0,525999,867493,1168972,1357129};
        for(int i=0;i<times.length;i++)
            db.execSQL("INSERT INTO diagnostics(session,ride,wall,elapsed,signal,note) VALUES(1,322,?,?,'RIDE',?)",new Object[]{times[i],times[i],notes[i]});
        db.execSQL("INSERT INTO diagnostics(session,ride,wall,elapsed,signal,value,note) VALUES(1,322,4000,4000,'FAULT',24,'Maske 00000000DDDDDDDD · 32 · Unbekanntes Diagnosebit')");
    }
}

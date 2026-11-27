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
                if(db.getVersion()!=(seed?2:3)) throw new IllegalStateException("Unerwartete Datenbankversion "+db.getVersion());
                if(seed) {
                    db.execSQL("INSERT INTO rides(id,bike,started,ended,status,gps,meters) VALUES(321,'Upgrade-Test',1000,8000,'beendet',0,1250)");
                    db.execSQL("INSERT INTO samples(ride,time,segment,meters,volts,amps) VALUES(321,5000,0,1250,38.2,2.5)");
                    target.getSharedPreferences("local_bike",0).edit().putString("address","Upgrade-Test").commit();
                } else {
                    try(Cursor c=db.rawQuery("SELECT r.meters,s.volts,s.amps FROM rides r JOIN samples s ON r.id=s.ride WHERE r.id=321",null)) {
                        if(!c.moveToFirst() || c.getDouble(0)!=1250 || c.getDouble(1)!=38.2 || c.getDouble(2)!=2.5
                            || !"Upgrade-Test".equals(target.getSharedPreferences("local_bike",0).getString("address",""))) throw new AssertionError("Altdaten fehlen");
                    }
                    try(Cursor c=db.rawQuery("SELECT COUNT(*) FROM diagnostics",null)) {
                        if(!c.moveToFirst() || c.getInt(0)!=0) throw new AssertionError("Unerwartete historische Diagnosewerte");
                    }
                }
            } finally { runOnMainSync(screen::finish); }
            result.putString("result",seed?"PASS old APK fixture":"PASS archive, original samples and bike preserved across in-place update");
            finish(Activity.RESULT_OK,result);
        } catch(Throwable t) { result.putString("error",android.util.Log.getStackTraceString(t)); finish(Activity.RESULT_CANCELED,result); }
    }
}

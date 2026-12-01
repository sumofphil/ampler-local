package de.philipp.amplerlocal;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.location.Location;
import android.os.*;
import android.service.notification.StatusBarNotification;
import android.view.*;
import android.widget.*;
import java.lang.reflect.Field;
import java.util.List;
import java.io.StringWriter;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Instrumentation for an isolated emulator. Only the test APK supplies synthetic bike readings. */
public final class DeviceFlows extends Instrumentation {
    private final String testBike="02:00:00:00:00:20";
    private BikeApp app;
    private MainActivity activity;
    private int passed;
    @Override public void onCreate(Bundle b) { super.onCreate(b); start(); }
    private void check(boolean ok,String label) {
        if(!ok) throw new AssertionError(label);
        passed++; android.util.Log.i("AmplerDeviceTest","PASS "+label);
    }
    private void ui(Runnable r) {
        AtomicReference<Throwable> error=new AtomicReference<>();
        runOnMainSync(() -> { try { r.run(); } catch(Throwable t) { error.set(t); } });
        if(error.get()!=null) throw new AssertionError(error.get());
    }
    private static void set(Object o,String name,Object value) {
        try { Field f=o.getClass().getDeclaredField(name); f.setAccessible(true); f.set(o,value); }
        catch(ReflectiveOperationException e) { throw new AssertionError(e); }
    }
    private static View find(View v,String label) {
        if(v instanceof TextView && ((TextView)v).getText().toString().equals(label)) return v;
        if(v instanceof ViewGroup) for(int i=0;i<((ViewGroup)v).getChildCount();i++) {
            View result=find(((ViewGroup)v).getChildAt(i),label); if(result!=null) return result;
        }
        return null;
    }
    private void tap(String label) {
        if(app!=null && app.screen!=null) activity=app.screen;
        View v=find(activity.getWindow().getDecorView(),label);
        if(v==null || !v.isShown() || !v.isEnabled())
            throw new AssertionError("UI "+label+" · angehängt="+(v!=null && v.isAttachedToWindow())+" · sichtbar="+(v!=null && v.isShown())
                +" · aktiv="+(v!=null && v.isEnabled())+" · Fahrt="+(app.trip!=null)+" · "+app.tripMessage);
        check(true,"UI "+label); v.performClick();
    }
    private void bike() {
        app.getSharedPreferences("local_bike",0).edit().putString("address",testBike).putString("name","Testgerät").commit();
        set(app.ble,"ready",true); set(app.ble,"controllerFirmware",190220); set(app.ble,"module",127);
        set(app.ble,"profileFrame",new byte[]{10,20,30,40,50,60}); app.onDiagnosticSession();
        app.onState("Verbunden","Simulierte Messdaten",true);
        metrics(18,150000,80);
    }
    private void metrics(double speed,double odo,double soc) {
        app.onMetric("1565",speed);app.onMetric("1566",odo);app.onMetric("155a",soc);app.onMetric("155c",48);
        app.onMetric("1562",2);app.onMetric("1563",96);app.onMetric("1556",2);
    }
    private void storeChecks() {
        BikeStore db=app.store;
        byte[] frame={1,2,3,4,5,6}; check(app.backupProfile(frame,127),"persist old profile");
        db.preset(testBike,127,"Pendeln",frame,false);
        check(db.presets(testBike,127).size()==2 && db.presets(testBike,126).isEmpty(),"presets filtered by module");
        byte[] fault={0,32,0,0,0,0,0,0};
        int before=db.entries(testBike).size(); check(app.onFaultMask(fault,false),"archive fault");
        app.onFaultMask(fault,false); check(db.entries(testBike).size()==before+1,"duplicate fault suppressed");
        check(app.onFaultMask(fault,true),"explicit before-clear snapshot"); app.onCalibrationConfirmed();
        check(db.entries(testBike).get(0).title.contains("kalibriert"),"calibration history");
        db.addEntry(testBike,"Kassette","Testarbeit",130,10); BikeStore.Entry e=db.entries(testBike).get(0);
        check(e.due(150),"maintenance due");
        check(db.pendingReminders(testBike,150).size()==1,"indexed due maintenance selection");
        app.reminders(); check(db.pendingReminders(testBike,150).isEmpty(),"maintenance reminder delivered once"); db.complete(testBike,e,150); db.complete(testBike,e,150);
        check(db.entries(testBike).get(0).odo==150 && !db.entries(testBike).get(0).due(151),"renew interval once");
        long id=db.startRide(testBike,true); RideMath m=new RideMath(); m.meters=4000; m.firstSoc=80;m.lastSoc=72;
        m.movingMs=800000;m.observedMs=800000;m.energyMs=800000;m.wh=30;m.maxSpeed=25;m.energyMeters=4000;
        db.checkpoint(id,System.currentTimeMillis(),m,new RideMath.Sample(1,18,150000,48,2,96,72,1));
        db.addFix(id,1,1000,54,12,5); db.addFix(id,2,2000,54.001,12.01,Double.NaN); db.endRide(id,"beendet");
        app.refreshRange();
        check(app.range(50)==25,"personal range from stored comparison");
        BikeStore.Ride ride=db.rides(testBike).get(0);
        check(db.distanceBins(ride).size()==1 && db.speedBins(id,id,1).size()==1,"chart queries");
        check(db.fixes(id)==2 && db.rides("other").isEmpty(),"GPS points and bike isolation");
        long abandoned=db.startRide(testBike,false); db.recoverRides();
        check(db.rides(testBike).get(0).id==abandoned && db.rides(testBike).get(0).status.equals("unterbrochen"),"process restart recovery");
    }
    private void waitForTrip(boolean started) {
        for(int i=0;i<60;i++) { AtomicReference<Boolean> ok=new AtomicReference<>();
            ui(() -> ok.set((app.trip!=null)==started)); if(ok.get()) return; SystemClock.sleep(250); }
        throw new AssertionError("Service start/stop timeout: "+app.tripMessage);
    }
    private void waitForForeground() {
        for(int i=0;i<180;i++) {
            AtomicReference<Boolean> visible=new AtomicReference<>();
            ui(() -> {
                MainActivity current=app.screen;
                visible.set(current!=null && current.hasWindowFocus() && current.getWindow().getDecorView().isShown());
                if(visible.get()) activity=current;
            });
            if(visible.get()) return;
            SystemClock.sleep(250);
        }
        throw new AssertionError("Kein sichtbares App-Fenster im Emulator");
    }
    private void shell(String command) throws Exception {
        try(android.os.ParcelFileDescriptor fd=getUiAutomation().executeShellCommand(command);
            java.io.InputStream in=new android.os.ParcelFileDescriptor.AutoCloseInputStream(fd)) { byte[] b=new byte[200]; while(in.read(b)>=0){} }
    }
    private String report(long ride,long session,long through) throws Exception {
        CountDownLatch done=new CountDownLatch(1);
        AtomicReference<String> result=new AtomicReference<>();
        ui(() -> app.journal.afterFlush(() -> {
            try { StringWriter out=new StringWriter(); app.journal.writeReport(out,ride,session,through,""); result.set(out.toString()); }
            catch(Exception e) { result.set("ERROR "+e); }
            finally { done.countDown(); }
        }));
        check(done.await(30,TimeUnit.SECONDS),"diagnostic writer finishes");
        return result.get();
    }
    private void journalChecks() throws Exception {
        final long[] key=new long[3];
        ui(() -> {
            key[0]=app.store.rides(testBike).get(0).id;
            key[1]=app.journal.lastSession();
            app.ble.log("TEST erste Meldung · "+testBike);
            for(int i=0;i<700;i++) app.onMetric("155d",18+i%3);
            app.onMetric("1565",2); app.onMetric("155c",40); app.onMetric("1562",.5);
        });
        SystemClock.sleep(50);
        ui(() -> {
            app.onMetric("1565",14); app.onMetric("155c",38.4); app.onMetric("1562",5);
            app.onSignalStrength(-73); app.onFaultMask(new byte[8],false);
            app.onFaultMask(new byte[]{(byte)128,0,0,0,0,0,0,0},false);
            app.ble.log("TEST letzte Meldung"); key[2]=app.journal.through();
            app.ble.log("TEST nach Exportgrenze");
        });
        String text=report(key[0],0,key[2]);
        check(text.contains("TEST erste Meldung") && text.contains("TEST letzte Meldung") && !text.contains("TEST nach Exportgrenze"),"full ride beyond 600 events with fixed export boundary");
        check(text.split("\tTemperatur\t",-1).length-1==700 && text.contains("18 bis 20 °C"),"all 700 individual temperature readings exported");
        check(text.contains("1.6 V") && text.contains("40,0 → 38,4 V") && text.contains("2,0 → 14,0 km/h"),"measured sag with current and speed context");
        check(text.contains("\tBluetooth-RSSI\t-73\tdBm") && text.contains("1 bekanntes Fehlerbit gesetzt"),"signal strength and fault counts");
        check(text.contains("Maske 0000000000000000") && text.contains("Maske 8000000000000000") && text.contains("Unterspannung"),"clear and newly set controller bits exported");
        check(text.contains("Modul 127 · Normal") && text.contains("Boost") && text.contains("\tUnterstützung\t2"),"profile and confirmed assist included");
        check(!text.contains(testBike),"diagnosis omits bike address");
        String latest=report(0,key[1],app.journal.through());
        check(latest.contains("TEST nach Exportgrenze") && latest.contains("Diagnosesitzung begonnen"),"connection export begins before explicit ride");
        long old=app.store.rides(testBike).get(2).id;
        String legacy=report(old,0,key[2]);
        check(legacy.contains("Fahrtenbuch-Stichproben") && legacy.contains("\t96\t48\t2\t1\t72"),"historical samples exported without fabricated measurements");
    }
    private void verifyExport() throws Exception {
        android.content.ContentResolver resolver=app.getContentResolver();
        android.net.Uri uri=TestDocument.URI;
        resolver.delete(uri,null,null);
        try {
            ui(() -> {
                set(activity.rides,"exportRide",app.store.rides(testBike).get(0).id);
                activity.rides.exportResult(Activity.RESULT_OK,new Intent().setData(uri));
            });
            String xml="";
            for(int i=0;i<35 && !xml.contains("</gpx>");i++) {
                SystemClock.sleep(200);
                try(java.io.InputStream in=resolver.openInputStream(uri); java.io.ByteArrayOutputStream buffer=new java.io.ByteArrayOutputStream()) {
                    byte[] data=new byte[1024]; int n;
                    while((n=in.read(data))!=-1) buffer.write(data,0,n);
                    xml=buffer.toString("UTF-8");
                } catch(java.io.FileNotFoundException pendingWrite) { /* The writer creates the document asynchronously. */ }
            }
            check(xml.contains("<trkpt ") && xml.contains("</gpx>"),"GPX written to Android document URI");
        } finally { resolver.delete(uri,null,null); }
    }
    @Override public void onStart() {
        Bundle results=new Bundle();
        try {
            activity=(MainActivity)startActivitySync(new Intent(getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            app=(BikeApp)activity.getApplication();
            if(app.bike()!=null || !(Build.MODEL.contains("sdk") || Build.HARDWARE.contains("ranchu") || Build.HARDWARE.contains("goldfish")))
                throw new IllegalStateException("Für diesen Test ist ein leerer Emulator erforderlich.");
            waitForForeground();
            ui(() -> { bike(); storeChecks(); });
            waitForForeground();
            ui(() -> { tap("Fahrten"); tap("Fahrt starten"); }); waitForTrip(true);
            journalChecks();
            SystemClock.sleep(2200); ui(() -> metrics(18,150010,80)); SystemClock.sleep(2300);
            shell("input keyevent 3"); shell("input keyevent 223");
            for(int i=0;i<60;i++) {
                AtomicReference<Boolean> stoppedScreen=new AtomicReference<>();
                ui(() -> stoppedScreen.set(app.screen==null && !app.getSystemService(PowerManager.class).isInteractive()));
                if(stoppedScreen.get()) break;
                SystemClock.sleep(250);
            }
            ui(() -> { check(app.trip!=null && app.screen==null && !app.getSystemService(PowerManager.class).isInteractive(),"foreground service with display off"); metrics(18,150035,79); });
            SystemClock.sleep(2300);
            ui(() -> { check(app.trip.math.meters>0 && app.trip.math.wh>0,"record distance and Wh while locked"); metrics(0,150035,79); });
            SystemClock.sleep(2300); ui(() -> check(app.trip.state.equals("Auto-Pause"),"automatic pause"));
            boolean stopSent=false;
            for(StatusBarNotification n:app.getSystemService(NotificationManager.class).getActiveNotifications()) {
                if(n.getId()==43) { n.getNotification().actions[0].actionIntent.send(); stopSent=true; }
            }
            check(stopSent,"stop from notification"); waitForTrip(false);
            ui(() -> check(app.store.rides(testBike).get(0).status.equals("beendet"),"background ride persisted"));
            long completed=app.store.rides(testBike).get(0).id;
            String closed=report(completed,0,app.journal.through());
            check(closed.contains("Aufzeichnung begonnen") && closed.contains("Aufzeichnung beendet"),"start and stop included in saved ride");
            shell("input keyevent 224"); shell("wm dismiss-keyguard");
            shell("am start -W -f 0x34000000 -n de.philipp.amplerlocal/.MainActivity --ei tab 2");
            waitForForeground();
            ui(() -> { activity=app.screen; bike(); tap("Fahrten"); tap("Route mit Handy-GPS aufzeichnen"); tap("Fahrt starten"); }); waitForTrip(true);
            SystemClock.sleep(2300);
            waitForForeground();
            ui(() -> { Location l=new Location("gps"); l.setLatitude(54.09);l.setLongitude(12.09);l.setAccuracy(3);
                l.setTime(System.currentTimeMillis());l.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
                app.trip.onLocationChanged(l); tap("Fahrt beenden");
                check(app.store.fixes(app.store.rides(testBike).get(0).id)>0,"optional GPS recording with precise permission");
            });
            verifyExport();
            verifyDiagnosisDocument(completed);
            results.putString("result","PASS "+passed+" Android flow checks (simulated bike readings)");
            finish(Activity.RESULT_OK,results);
        } catch(Throwable t) { results.putString("error",android.util.Log.getStackTraceString(t)); finish(Activity.RESULT_CANCELED,results); }
    }
    private void verifyDiagnosisDocument(long ride) throws Exception {
        android.content.ContentResolver resolver=app.getContentResolver();
        android.net.Uri uri=TestDocument.URI;
        resolver.delete(uri,null,null);
        try {
            ui(() -> {
                set(activity,"reportRide",ride); set(activity,"reportSession",0L);
                set(activity,"reportThrough",app.journal.through());
                activity.onActivityResult(12,Activity.RESULT_OK,new Intent().setData(uri));
            });
            String content="";
            for(int i=0;i<80 && !content.endsWith(" Ereignisse\n");i++) {
                SystemClock.sleep(200);
                try(java.io.InputStream in=resolver.openInputStream(uri); java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream()) {
                    byte[] buf=new byte[8192]; int n;
                    while((n=in.read(buf))!=-1) bytes.write(buf,0,n);
                    content=bytes.toString("UTF-8");
                } catch(java.io.FileNotFoundException pendingWrite) { /* Waiting for the asynchronous Android document write. */ }
            }
            check(content.endsWith(" Ereignisse\n") && content.contains("TEST erste Meldung") && content.contains("Aufzeichnung beendet"),
                "whole ride from the earlier connection written to the selected Android document");
        } finally { resolver.delete(uri,null,null); }
    }
}

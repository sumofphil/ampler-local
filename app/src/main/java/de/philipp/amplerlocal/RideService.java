package de.philipp.amplerlocal;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.*;
import java.util.Locale;

public final class RideService extends Service implements LocationListener {
    static final String STOP="de.philipp.amplerlocal.STOP_RIDE";
    private static final int NOTICE=43;
    private final Handler handler=new Handler(Looper.getMainLooper());
    final RideMath math=new RideMath();
    private BikeApp app;
    private PowerManager.WakeLock wake;
    private LocationManager locations;
    private long ride=-1, nextAttempt, lastFix, lastNotice;
    private int gpsSegment;
    private boolean trackingPoints, ending;
    String gpsState="GPS aus", state="Warte auf Raddaten";
    private String bike;
    private final Runnable tick=new Runnable() {
        @Override public void run() {
            if (ending || ride<0) return;
            try {
                long now=SystemClock.elapsedRealtime();
                RideMath.Sample s=app.sample(now);
                if (!app.ble.isReady() || !bike.equals(app.bike()) || !RideMath.valid(s.speed)) {
                    if (!math.inGap()) {
                        app.journal.note(DiagnosticJournal.Signal.RIDE,RideCoverage.GAP+" · aktuelle Raddaten fehlen");
                        math.breakSegment(); app.store.checkpoint(ride,System.currentTimeMillis(),math,null);
                    }
                    trackingPoints=false; state="Pause · warte auf Raddaten"+app.ble.recoveryProgress(now);
                    if (!app.ble.isReady() && !app.ble.connecting() && now>=nextAttempt && bike.equals(app.bike()) && app.ble.enabled()) {
                        nextAttempt=now+35000; app.ble.connectLast();
                    }
                } else {
                    if(math.previous!=null && now-math.previous.elapsed>RideMath.MAX_GAP) {
                        trackingPoints=false;
                        app.journal.add(DiagnosticJournal.Signal.RIDE,now-math.previous.elapsed,RideCoverage.SAMPLE_GAP,now);
                    } else if(math.incomplete && math.previous==null)
                        app.journal.note(DiagnosticJournal.Signal.RIDE,RideCoverage.RESUME);
                    int oldChange=math.socChange;
                    math.add(s);
                    if (oldChange!=math.socChange)
                        app.journal.note(DiagnosticJournal.Signal.RIDE,RideMath.socNote(math.socChange)+" · "+DiagnosticJournal.number(s.soc)+" %");
                    if (!s.moving()) trackingPoints=false;
                    state=s.moving()?"Fahrt läuft":"Auto-Pause";
                    app.store.checkpoint(ride,System.currentTimeMillis(),math,s);
                }
                if (now-lastNotice>=8000) {
                    getSystemService(NotificationManager.class).notify(NOTICE,notification()); lastNotice=now;
                }
                app.rideChanged(); handler.postDelayed(this,2000);
            } catch(RuntimeException e) { finish("unterbrochen","Aufzeichnung unterbrochen: "+e.getMessage()); }
        }
    };
    void linkLost() {
        if (ride<0 || math.inGap()) return;
        app.journal.note(DiagnosticJournal.Signal.RIDE,RideCoverage.GAP+" · Verbindung unterbrochen");
        math.breakSegment(); trackingPoints=false;
        try { app.store.checkpoint(ride,System.currentTimeMillis(),math,null); }
        catch(RuntimeException e) { finish("unterbrochen","Fahrt konnte nicht weiter gespeichert werden."); }
    }
    @Override public void onCreate() {
        super.onCreate(); app=(BikeApp)getApplication();
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("fahrten","Laufende Fahrt",NotificationManager.IMPORTANCE_LOW));
    }
    private Notification notification() {
        Intent open=new Intent(this,MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("tab",2);
        PendingIntent show=PendingIntent.getActivity(this,2,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,4,new Intent(this,RideService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this,"fahrten").setSmallIcon(getApplicationInfo().icon).setContentIntent(show)
            .setContentTitle("Ampler · "+state).setContentText(String.format(Locale.GERMANY,"%.2f km · %s",math.meters/1000,gpsState))
            .setOnlyAlertOnce(true).setOngoing(true).addAction(new Notification.Action.Builder(null,"Fahrt beenden",stop).build()).build();
    }
    @SuppressLint({"MissingPermission","WakelockTimeout"})
    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        if (intent==null || STOP.equals(intent.getAction())) { finish("beendet","Fahrt gespeichert."); return START_NOT_STICKY; }
        if(ride>=0) return START_NOT_STICKY;
        try {
            bike=intent.getStringExtra("bike");
            boolean gps=intent.getBooleanExtra("gps",false);
            if(gps && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED)
                throw new IllegalStateException("Präziser Standort für GPS fehlt.");
            if (Build.VERSION.SDK_INT>=29) startForeground(NOTICE,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                | (gps?ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION:0));
            else startForeground(NOTICE,notification());
            if (!app.ble.isReady() || bike==null || !bike.equals(app.bike())) throw new IllegalStateException("Fahrradverbindung fehlt.");
            if (gps) {
                locations=getSystemService(LocationManager.class);
                if(!locations.isProviderEnabled(LocationManager.GPS_PROVIDER)) throw new IllegalStateException("GPS ist ausgeschaltet.");
                locations.requestLocationUpdates(LocationManager.GPS_PROVIDER,2000,2,this,Looper.getMainLooper());
                gpsState="GPS sucht Signal";
            }
            ride=app.store.startRide(bike,gps); app.trip=this; app.startingTrip=false; app.tripMessage="";
            app.beginRideDiagnostics(ride);
            wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Ampler:Aufzeichnung");
            wake.acquire(); handler.post(tick); app.rideChanged();
        } catch(RuntimeException e) { finish("unterbrochen","Aufzeichnung konnte nicht laufen: "+e.getMessage()); }
        return START_NOT_STICKY;
    }
    void stopTrip() { finish("beendet","Fahrt gespeichert."); }
    private void finish(String status,String message) {
        if(ending) return; ending=true;
        handler.removeCallbacks(tick);
        if(locations!=null) try { locations.removeUpdates(this); } catch(RuntimeException ignored) {}
        if(wake!=null && wake.isHeld()) wake.release();
        if(ride>=0) {
            try { app.store.endRide(ride,status); } catch(RuntimeException e) { message="Letzter Speicherstand bleibt als unterbrochene Fahrt erhalten."; }
            app.journal.endRide(status);
            ride=-1;
        }
        app.startingTrip=false; app.trip=null; app.tripMessage=message; app.refreshRange(); app.rideChanged();
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf();
        if(app.screen==null) app.ble.disconnect(true);
    }
    @Override public void onLocationChanged(Location l) {
        if(ride<0 || ending || l==null || !l.hasAccuracy() || l.getAccuracy()>50) return;
        long fix=l.getElapsedRealtimeNanos()/1000000, now=SystemClock.elapsedRealtime();
        if(fix<=lastFix || now-fix>12000 || fix>now+1000) return;
        gpsState="GPS aktiv";
        if(math.previous==null || !math.previous.moving() || now-math.previous.elapsed>RideMath.MAX_GAP) { trackingPoints=false; return; }
        if (!trackingPoints || fix-lastFix>RideMath.MAX_GAP) gpsSegment++;
        trackingPoints=true; lastFix=fix;
        try { app.store.addFix(ride,gpsSegment,l.getTime(),l.getLatitude(),l.getLongitude(),l.hasAltitude()?l.getAltitude():Double.NaN); }
        catch(RuntimeException e) { finish("unterbrochen","GPS-Punkt konnte nicht gespeichert werden."); }
    }
    @Override public void onProviderDisabled(String provider) { gpsState="GPS ausgeschaltet"; trackingPoints=false; }
    @Override public void onProviderEnabled(String provider) { gpsState="GPS sucht Signal"; }
    @Override public void onStatusChanged(String provider,int status,Bundle extras) {}
    @Override public void onDestroy() { if(!ending) finish("unterbrochen","Fahrt durch Android unterbrochen."); super.onDestroy(); }
    @Override public IBinder onBind(Intent i) { return null; }
}

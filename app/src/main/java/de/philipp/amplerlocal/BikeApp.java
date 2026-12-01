package de.philipp.amplerlocal;

import android.Manifest;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Locale;
import de.philipp.amplerlocal.DiagnosticJournal.Signal;

public final class BikeApp extends Application implements BleClient.Listener {
    BleClient ble;
    BikeStore store;
    DiagnosticJournal journal;
    private final LoadDrop loadDrop=new LoadDrop();
    private SharedPreferences history;
    MainActivity screen;
    private final java.util.concurrent.ExecutorService shareImports=java.util.concurrent.Executors.newSingleThreadExecutor();
    private final android.os.Handler main=new android.os.Handler(android.os.Looper.getMainLooper());
    boolean importingShare;
    String shareNotice="";
    RideService trip;
    boolean startingTrip;
    String tripMessage="";
    private String title="Nicht verbunden", detail="Schalte dein Fahrrad ein und starte die Suche.";
    private String firmware="", maintenance="Für die Wartung zuerst das Fahrrad verbinden.";
    private String deviceKey="";
    private boolean scanning;
    private ArrayList<BleClient.FoundDevice> devices=new ArrayList<>();
    private final Map<String,Double> values=new HashMap<>();
    private final Map<String,Long> timestamps=new HashMap<>();
    private double checkedOdo=Double.NaN;
    private double kmPerPercent=Double.NaN;
    @Override public void onCreate() {
        super.onCreate();
        store=new BikeStore(this); store.recoverRides();
        journal=new DiagnosticJournal(this,store);
        history=getSharedPreferences("radarchiv",MODE_PRIVATE);
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel("wartung","Wartungserinnerungen",NotificationManager.IMPORTANCE_DEFAULT));
        ble=new BleClient(this,this);
    }
    void importShare(android.net.Uri image) {
        if (importingShare) return;
        importingShare=true; shareNotice="QR-Code wird gelesen …";
        if (screen!=null) screen.showShares();
        shareImports.execute(() -> {
            String message, bikeId=null;
            try {
                G1Share grant=ShareImage.read(getContentResolver(),image);
                ble.shares.put(grant);
                bikeId=grant.bikeId;
                message="Freigabe gespeichert. Wähle dein Rad über „Fahrrad suchen“.";
            } catch (G1Share.Invalid e) { message=e.getMessage(); }
            catch (java.io.IOException | SecurityException e) { message="Bildzugriff oder Speichern fehlgeschlagen. Bitte erneut auswählen."; }
            catch (java.security.GeneralSecurityException e) { message="Freigabe konnte nicht sicher gespeichert werden. Entsperre das Handy und versuche es erneut."; }
            catch (RuntimeException e) { message="Der QR-Import konnte nicht abgeschlossen werden."; }
            final String imported=bikeId, result=message;
            main.post(() -> {
                if (imported!=null) ble.shareChanged(imported);
                importingShare=false; shareNotice=result;
                if (screen!=null) screen.showShares();
            });
        });
    }

    void attach(MainActivity activity) {
        screen=activity;
        activity.onState(title,detail,ble.isReady());
        activity.onDevices(new ArrayList<>(devices),scanning);
        activity.showFirmware(firmware); activity.onMaintenance(maintenance);
        for (Map.Entry<String,Double> e:values.entrySet()) activity.onMetric(e.getKey(),e.getValue());
        activity.toolsChanged(); activity.rideChanged();
    }
    void detach(MainActivity activity,boolean configurationChange) {
        if (screen!=activity) return;
        screen=null;
        if (!recording() && !configurationChange && !activity.rides.awaitingPermission()) {
            ble.stopScan(); ble.disconnect(true);
        }
        journal.flush();
    }
    boolean recording() { return startingTrip || trip!=null; }
    String bike() { return ble.lastAddress(); }
    private void resetLive() { values.clear(); timestamps.clear(); checkedOdo=Double.NaN; loadDrop.reset(); }
    @Override public void onState(String title,String detail,boolean ready) {
        if(!title.equals(this.title)) journal.note(Signal.LINK,title);
        this.title=title; this.detail=detail;
        if (!ready && !ble.modernConnected()) { resetLive(); if (trip!=null) trip.linkLost(); }
        else if (!deviceKey.equals(bike())) { deviceKey=bike(); refreshRange(); }
        if ("Verbinden".equals(title)) { firmware=""; if (screen!=null) screen.showFirmware(""); }
        if (screen!=null) screen.onState(title,detail,ready);
    }
    @Override public void onDevices(ArrayList<BleClient.FoundDevice> list,boolean scanning) {
        devices=new ArrayList<>(list); this.scanning=scanning;
        if (screen!=null) screen.onDevices(list,scanning);
    }
    @Override public void onMetric(String id,double value) {
        if (!Double.isFinite(value) || (id.equals("155a") && !RideMath.charge(value))) {
            journal.note(Signal.TRANSPORT,"Messwert "+id+" verworfen · "+value);
            return;
        }
        long now=SystemClock.elapsedRealtime();
        values.put(id,value); timestamps.put(id,now);
        Signal signal=Signal.metric(id);
        if(signal!=null) journal.add(signal,value,signal==Signal.ASSIST?assistName(value):"",now);
        LoadDrop.Observation drop=loadDrop.accept(id,value,now);
        if(drop!=null) journal.add(Signal.DROP,drop.drop(),String.format(Locale.GERMANY,
            "%.1f → %.1f V · %.1f → %.1f A · %.1f → %.1f km/h · %.1f s",
            drop.beforeV,drop.afterV,drop.beforeA,drop.afterA,drop.beforeSpeed,drop.afterSpeed,drop.interval/1000.0),now);
        if (id.equals("1566") && value>=0 && bike()!=null) {
            double km=value/1000;
            history.edit().putLong("odo:"+bike(),Double.doubleToLongBits(km)).apply();
            if (!Double.isFinite(checkedOdo) || Math.abs(checkedOdo-km)>=.05) { checkedOdo=km; reminders(); }
        }
        if (screen!=null) screen.onMetric(id,value);
    }
    @Override public void onFirmware(String s) {
        firmware=firmware.isEmpty()?s:firmware+"\n"+s;
        if (screen!=null) screen.showFirmware(firmware);
    }
    @Override public void onMaintenance(String s) { maintenance=s; if(screen!=null) screen.onMaintenance(s); }
    @Override public void onLog(String s) { journal.note(Signal.TRANSPORT,s); }
    @Override public void onDiagnosticSession() { loadDrop.reset(); journal.beginSession(); }
    @Override public void onDiagnosticEnd() { journal.endConnection(); }
    @Override public void onSignalStrength(int rssi) { journal.add(Signal.RSSI,rssi,"",SystemClock.elapsedRealtime()); }
    private String assistName(double level) {
        if(level==0) return "Aus";
        if(level==1) return "Normal";
        if(level==2) return "Boost";
        return "Unbekannte Stufe";
    }
    @Override public void onProfile(byte[] frame,int module) { recordProfile(frame,module,"Vom Rad gelesen"); }
    private void recordProfile(byte[] frame,int module,String source) {
        if(frame==null || module<0) { journal.note(Signal.PROFILE,"Profilwerte noch unbekannt"); return; }
        int[] p=BikeSettings.decode(frame,module);
        journal.note(Signal.PROFILE,String.format(Locale.GERMANY,
            "%s · Modul %d · Normal %d km/h, %d W, %d %% · Boost %d km/h, %d W, %d %%",
            source,module,p[0],p[1],p[2],p[3],p[4],p[5]));
    }
    void beginRideDiagnostics(long id) {
        loadDrop.reset(); journal.beginRide(id);
        recordProfile(ble.profile(),ble.module(),"Zuletzt in dieser Verbindung bestätigt");
        long now=SystemClock.elapsedRealtime();
        double assist=fresh("1556",now,15000);
        if(Double.isFinite(assist)) journal.add(Signal.ASSIST,assist,assistName(assist)+" · letzter bekannter Stand bei Fahrtbeginn",now);
        if(!firmware.isEmpty()) journal.note(Signal.LINK,firmware);
        ble.requestRideDiagnostics();
    }
    @Override public void onTools() { if(screen!=null) screen.toolsChanged(); }
    @Override public boolean backupProfile(byte[] frame,int module) {
        try { store.preset(bike(),module,"Vor letzter Änderung",frame,true); return true; }
        catch (RuntimeException e) { ble.log("Profilsicherung fehlgeschlagen"); return false; }
    }
    @Override public boolean onFaultMask(byte[] mask,boolean beforeClear) {
        String bike=bike(), key="befund:"+bike, hex=Protocol.hex(mask);
        BikeSettings.FaultReport report=new BikeSettings.FaultReport(mask);
        String description=report.summary();
        if (!report.known.isEmpty()) description+=" · "+String.join(", ",report.known);
        journal.add(Signal.FAULT,report.known.size()+report.unknown.size(),(beforeClear?"Vor manuellem Zurücksetzen · ":"")+
            "Maske "+hex+" · "+description,SystemClock.elapsedRealtime());
        if (!beforeClear && hex.equals(history.getString(key,""))) return true;
        try {
            if (!report.known.isEmpty() || !report.unknown.isEmpty() || beforeClear)
                store.addEntry(bike,beforeClear?"Befund vor Zurücksetzen":"Controller-Befund",
                    description+"\nMaske "+hex,odometer(),0);
            history.edit().putString(key,hex).apply();
            if(screen!=null) screen.bookChanged();
            return true;
        } catch(RuntimeException e) { return false; }
    }
    @Override public void onCalibrationConfirmed() {
        try { store.addEntry(bike(),"Drehmomentsensor kalibriert","Grüne LED am Fahrrad bestätigt.",odometer(),0);
              if(screen!=null) screen.bookChanged(); }
        catch(RuntimeException e) { ble.log("Wartungseintrag konnte nicht gespeichert werden"); }
    }
    double odometer() {
        return bike()==null?Double.NaN:Double.longBitsToDouble(history.getLong("odo:"+bike(),Double.doubleToLongBits(Double.NaN)));
    }
    double fresh(String id,long now,long lifetime) {
        Long time=timestamps.get(id);
        return time==null || now-time>lifetime ? Double.NaN : values.get(id);
    }
    RideMath.Sample sample(long now) {
        double assist=fresh("1556",now,15000);
        return new RideMath.Sample(now,fresh("1565",now,12000),fresh("1566",now,12000),fresh("155c",now,12000),
            fresh("1562",now,12000),fresh("1563",now,12000),fresh("155a",now,30000),Double.isFinite(assist)?(int)assist:-1);
    }
    void refreshRange() { kmPerPercent=bike()==null?Double.NaN:store.kmPerPercent(bike()); }
    double range(double soc) { return kmPerPercent*soc; }
    void rideChanged() { if(screen!=null) screen.rideChanged(); }
    boolean notificationsAllowed() {
        return (Build.VERSION.SDK_INT<33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)
            && getSystemService(NotificationManager.class).areNotificationsEnabled();
    }
    void reminders() {
        if (bike()==null || !notificationsAllowed()) return;
        double km=odometer();
        if(getSystemService(NotificationManager.class).getNotificationChannel("wartung").getImportance()==NotificationManager.IMPORTANCE_NONE) return;
        for (BikeStore.Entry e:store.pendingReminders(bike(),km)) {
            if (!e.due(km) || e.notified) continue;
            Intent i=new Intent(this,MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("tab",3);
            PendingIntent open=PendingIntent.getActivity(this,3,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            Notification n=new Notification.Builder(this,"wartung").setSmallIcon(getApplicationInfo().icon)
                .setContentTitle("Wartung fällig").setContentText(e.title).setAutoCancel(true).setContentIntent(open).build();
            try {
                getSystemService(NotificationManager.class).notify("wartung",(int)e.id,n); store.notified(e.id);
            } catch(SecurityException denied) { return; }
        }
    }
}

package de.philipp.amplerlocal;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

final class RidesPane {
    private final MainActivity a;
    private final TextView status;
    private final CheckBox gps;
    private final Button start,stop;
    private final LinearLayout history;
    boolean awaitingPermission() { return pending; }
    private boolean wasRecording,pending,pendingGps;
    private String requestedBike;
    private long exportRide=-1;
    private int exportFormat;
    private int shown=15;
    RidesPane(MainActivity activity,LinearLayout page) {
        a=activity; a.add(page,a.text("Fahrtenbuch",23,a.INK,true),12);
        LinearLayout card=a.card(); a.add(page,card,12);
        status=a.text("",15,a.INK,true); a.add(card,status,0);
        gps=new CheckBox(a); gps.setText(a.s("Route mit Handy-GPS aufzeichnen")); a.add(card,gps,8);
        start=a.button("Fahrt starten",true); stop=a.button("Fahrt beenden",true);
        a.add(card,start,8); a.add(card,stop,8);
        start.setOnClickListener(v -> { pending=true; pendingGps=gps.isChecked(); requestedBike=a.app.bike(); prepare(); });
        stop.setOnClickListener(v -> { if(a.app.trip!=null) a.app.trip.stopTrip(); });
        a.add(page,a.text("Gespeicherte Fahrten",19,a.INK,true),18);
        history=a.column(); a.add(page,history,0);
    }
    void sync() {
        boolean recording=a.app.recording(); start.setVisibility(recording?View.GONE:View.VISIBLE);
        stop.setVisibility(recording?View.VISIBLE:View.GONE); stop.setEnabled(a.app.trip!=null);
        start.setEnabled(a.client.isReady() && !a.demoMode() && !pending);
        gps.setEnabled(!recording && !pending);
        if(a.app.trip!=null) {
            RideService trip=a.app.trip; RideMath m=trip.math;
            status.setText(trip.state+" · "+trip.gpsState+"\n"+km(m.meters)+" · "+duration(m.movingMs)
                +" · "+(m.energyMs>0?fmt("%.1f Wh",m.wh):"— Wh"));
        }         else if(recording) status.setText(a.s("Aufzeichnung startet …"));
        else status.setText(!a.app.tripMessage.isEmpty()?a.app.tripMessage:
            a.client.isReady()?"Fahrt bereit · Auto-Pause unter 1 km/h":"Zum Aufzeichnen zuerst das Fahrrad verbinden.");
        if(wasRecording && !recording) history();
        wasRecording=recording;
    }
    private void prepare() {
        if(!pending) return;
        if(!a.client.isReady() || !java.util.Objects.equals(a.app.bike(),requestedBike) || a.app.recording() || a.demoMode()) {
            pending=false; sync();             a.message(a.s("Zum Start das gewünschte Rad verbinden.")); return;
        }
        if(pendingGps && a.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION},31); return;
        }
        LocationManager locations=a.getSystemService(LocationManager.class);
        if(pendingGps && (locations==null || !locations.isProviderEnabled(LocationManager.GPS_PROVIDER))) {
            offerWithoutGps("GPS ist auf dem Handy ausgeschaltet."); return;
        }
        if(Build.VERSION.SDK_INT>=33 && a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED
            && !a.getPreferences(0).getBoolean("askedTripNotice",false)) {
            a.getPreferences(0).edit().putBoolean("askedTripNotice",true).apply();
            a.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},32); return;
        }
        pending=false; a.app.startingTrip=true; a.app.tripMessage="";
        Intent i=new Intent(a,RideService.class).putExtra("bike",requestedBike).putExtra("gps",pendingGps);
        try { a.startForegroundService(i); }
        catch(RuntimeException e) { a.app.startingTrip=false; a.app.tripMessage="Aufzeichnung konnte nicht starten: "+e.getMessage(); }
        a.app.rideChanged();
    }
    private void offerWithoutGps(String reason) {
        pending=false; sync();
        new AlertDialog.Builder(a).setTitle(a.s("Fahrt ohne Route aufzeichnen?")).setMessage(a.s(reason+" Die Fahrraddaten lassen sich weiterhin aufzeichnen."))
            .setNegativeButton("Abbrechen",null).setPositiveButton("Ohne GPS starten",(d,w) -> {
                gps.setChecked(false); pending=true; pendingGps=false; prepare();
            }).show();
    }
    void permissionResult(int request) {
        if(!pending) return;
        if(request==31 && a.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED)
            offerWithoutGps("Für eine GPS-Route braucht die App den präzisen Standort.");
        else prepare();
    }
    static String date(long time) { return new SimpleDateFormat("dd.MM.yyyy · HH:mm",Locale.GERMANY).format(new Date(time)); }
    static String fmt(String format,Object... args) { return String.format(Locale.GERMANY,format,args); }
    static String km(double metres) { return fmt("%.2f km",metres/1000); }
    static String duration(long ms) {
        long seconds=ms/1000; return fmt("%d:%02d:%02d",seconds/3600,(seconds/60)%60,seconds%60);
    }
    void history() {
        history.removeAllViews(); String bike=a.app.bike();
        if(bike==null) { a.add(history,a.text("Noch kein Fahrrad verbunden.",14,a.MUTED,false),8); return; }
        List<BikeStore.Ride> rides=a.app.store.rides(bike);
        int count=0;
        for(BikeStore.Ride ride:rides) {
            if(ride.status.equals("aktiv")) continue;
            if(++count>shown) break;
            Button b=a.button(date(ride.start)+"\n"+km(ride.meters)+" · "+duration(ride.moving)+(ride.status.equals("unterbrochen")?" · unterbrochen":""),false);
            b.setGravity(android.view.Gravity.START|android.view.Gravity.CENTER_VERTICAL);
            b.setOnClickListener(v -> detail(ride,null)); a.add(history,b,8);
        }
        if(count==0) a.add(history,a.text("Hier erscheinen deine beendeten Fahrten.",14,a.MUTED,false),8);
        if(count>shown) { Button more=a.button("Weitere Fahrten",false); more.setOnClickListener(v -> { shown+=15; history(); }); a.add(history,more,8); }
    }
    private String stats(BikeStore.Ride r) {
        String average=r.moving>0?fmt("%.1f km/h",r.meters*3600/r.moving):"—";
        String energy=r.energyMs>0?fmt("%.1f Wh",r.wh):"—";
        String consumption=r.energyMs>0 && r.energyMeters>0?fmt("%.1f Wh/km",r.wh*1000/r.energyMeters):"—";
        return date(r.start)+"\n"+km(r.meters)+" · Fahrzeit "+duration(r.moving)+"\nØ "+average+" · Max. "+fmt("%.1f km/h",r.max)+
            "\nEnergie "+energy+" · Verbrauch "+consumption+
            (RideMath.charge(r.firstSoc)&&RideMath.charge(r.lastSoc)?fmt("\nAkku %.0f → %.0f %%",r.firstSoc,r.lastSoc):"")+
            (r.socChange==RideMath.SOC_STABLE?"":"\n"+RideMath.socNote(r.socChange))+
            (r.status.equals("unterbrochen")?"\nAufzeichnung unterbrochen":"");
    }
    private void chart(LinearLayout p,String title,List<double[]> one,List<double[]> two,int val,String unit) {
        a.add(p,a.text(title,14,a.INK,true),12);
        RideChart chart=new RideChart(a,one,two,val,unit,title+" im Verlauf über "+unit);
        p.addView(chart,new LinearLayout.LayoutParams(-1,a.dp(112)));
    }
    private void detail(BikeStore.Ride first,BikeStore.Ride second) {
        ScrollView scroll=new ScrollView(a); LinearLayout body=a.column(); body.setPadding(a.dp(16),a.dp(4),a.dp(16),a.dp(12)); scroll.addView(body);
        TextView firstStats=a.text((second==null?"":"A · ")+stats(first),15,a.INK,false);
        TextView secondStats=second==null?null:a.text("B · "+stats(second),15,RideChart.ORANGE,false);
        a.add(body,firstStats,8);
        if(secondStats!=null) a.add(body,secondStats,10);
        LinearLayout actions=a.row(); Button compare=a.button("Vergleichen",false), export=a.button("GPX exportieren",false);
        boolean hasTrack=a.app.store.fixes(first.id)>0;
        a.weighted(actions,compare,hasTrack?6:0); if(hasTrack) a.weighted(actions,export,0);
        a.add(body,actions,12);
        Button diagnosis=a.button("Fahrtdiagnose exportieren",false);
        TextView diagnosisText=a.text("",14,a.INK,false);
        if(second==null) {
            a.add(body,diagnosis,8);
            a.add(body,diagnosisText,8);
            LinearLayout reportActions=a.row();
            Button csv=a.button("CSV exportieren",false), pdf=a.button("PDF-Bericht",false);
            a.weighted(reportActions,csv,6); a.weighted(reportActions,pdf,0);
            a.add(body,reportActions,8);
            csv.setOnClickListener(v -> { dialog.dismiss(); pickReport(first,35,".csv","text/csv"); });
            pdf.setOnClickListener(v -> { dialog.dismiss(); pickReport(first,36,".pdf","application/pdf"); });
        }
        List<double[]> one=a.app.store.distanceBins(first), two=second==null?Collections.emptyList():a.app.store.distanceBins(second);
        a.add(body,a.text("Verlauf ab Fahrtbeginn",18,a.INK,true),18);
        a.add(body,a.text(second==null?"Strecke in Kilometern":"Grün · Fahrt A     Orange · Fahrt B",13,a.MUTED,false),4);
        chart(body,"Geschwindigkeit (km/h)",one,two,2,"km"); chart(body,"Leistung (W)",one,two,3,"km"); chart(body,"Spannung (V)",one,two,4,"km");
        long other=second==null?first.id:second.id;
        List<double[]> normal=a.app.store.speedBins(first.id,other,1), boost=a.app.store.speedBins(first.id,other,2);
        a.add(body,a.text("Normal und Boost nach Tempo",18,a.INK,true),18);
        a.add(body,a.text("Grün · Normal     Orange · Boost\nMittelwerte je km/h in der Auswahl",13,a.MUTED,false),4);
        chart(body,"Leistung nach Tempo (W)",normal,boost,2,"km/h"); chart(body,"Spannung nach Tempo (V)",normal,boost,3,"km/h");
        if(first.gps && !hasTrack) a.add(body,a.text("Für diese Fahrt sind keine GPS-Punkte vorhanden.",13,a.MUTED,false),12);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(a.s(second==null?"Fahrtdetails":"Fahrtenvergleich")).setView(scroll)
            .setPositiveButton("Schließen",null).show();
        long through=a.app.journal.through();
        a.app.journal.afterFlush(() -> {
            try {
                String firstCoverage=a.app.store.coverage(first,through).summary();
                String secondCoverage=second==null?"":a.app.store.coverage(second,through).summary();
                String summary=second==null?a.app.journal.summary(first.id,0,through).trim():"";
                a.runOnUiThread(() -> {
                    if(!dialog.isShowing()) return;
                    firstStats.append("\n"+firstCoverage);
                    if(secondStats!=null) secondStats.append("\n"+secondCoverage);
                    else diagnosisText.setText(summary);
                });
            } catch(RuntimeException e) {
                a.runOnUiThread(() -> { if(dialog.isShowing()) firstStats.append("\nMessabdeckung konnte nicht gelesen werden."); });
            }
        });
        diagnosis.setOnClickListener(v -> { dialog.dismiss(); a.exportDiagnosis(first.id,first.start); });
        export.setOnClickListener(v -> { dialog.dismiss(); pickExport(first); });
        compare.setOnClickListener(v -> {
            List<BikeStore.Ride> options=a.app.store.rides(a.app.bike()); options.removeIf(r -> r.id==first.id || r.status.equals("aktiv"));
            if(options.isEmpty()) { a.message("Für den Vergleich eine zweite Fahrt aufzeichnen."); return; }
            new AlertDialog.Builder(a).setTitle("Zweite Fahrt wählen").setItems(options.stream().map(r -> date(r.start)+" · "+km(r.meters)).toArray(String[]::new),
                (d,w) -> { dialog.dismiss(); detail(first,options.get(w)); }).show();
        });
    }
    private void pickExport(BikeStore.Ride r) {
        exportRide=r.id; exportFormat=34;
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/gpx+xml").addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_TITLE,"Ampler_"+new SimpleDateFormat("yyyyMMdd_HHmm",Locale.ROOT).format(new Date(r.start))+".gpx");
        try { a.startActivityForResult(i,34); } catch(RuntimeException e) { exportRide=-1; a.message("Dateiauswahl nicht verfügbar."); }
    }
    private void pickReport(BikeStore.Ride r,int request,String suffix,String mime) {
        exportRide=r.id; exportFormat=request;
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType(mime).addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_TITLE,"Ampler_"+new SimpleDateFormat("yyyyMMdd_HHmm",Locale.ROOT).format(new Date(r.start))+suffix);
        try { a.startActivityForResult(i,request); } catch(RuntimeException e) { exportRide=-1; a.message("Dateiauswahl nicht verfügbar."); }
    }
    private static String csv(Cursor c,int index) {
        if(c.isNull(index)) return "";
        return String.format(Locale.ROOT,"%.3f",c.getDouble(index)).replace(',', '.');
    }
    void exportResult(int result,Intent data) {
        final long id=exportRide; exportRide=-1;
        if(result!=Activity.RESULT_OK || data==null || data.getData()==null || id<0) return;
        Uri uri=data.getData(); BikeApp app=a.app;
        if(exportFormat==35) {
            new Thread(() -> {
                String msg;
                try(OutputStream stream=app.getContentResolver().openOutputStream(uri,"wt");
                    Cursor samples=app.store.samples(id);
                    Writer out=stream==null?null:new BufferedWriter(new OutputStreamWriter(stream,StandardCharsets.UTF_8))) {
                    if(out==null) throw new IOException("Datei nicht verfügbar");
                    out.write("Zeit,Segment,Strecke_m,Geschwindigkeit_kmh,Leistung_W,Spannung_V,Strom_A,Unterstuetzung,Akkustand_pct\n");
                    while(samples.moveToNext()) {
                        out.write(String.format(Locale.ROOT,"%d,%d,%.2f,%s,%s,%s,%s,%s,%s\n",
                            samples.getLong(0),samples.getInt(1),samples.getDouble(2),
                            csv(samples,3),csv(samples,4),csv(samples,5),csv(samples,6),csv(samples,7),csv(samples,8)));
                    }
                    out.flush(); msg="CSV-Fahrdaten gespeichert.";
                } catch(Exception e) { msg="CSV-Export fehlgeschlagen: "+e.getMessage(); }
                final String feedback=msg; a.runOnUiThread(() -> a.message(feedback));
            },"CSV-Export").start();
            exportFormat=0; return;
        }
        if(exportFormat==36) {
            BikeStore.Ride ride=app.store.ride(id);
            new Thread(() -> {
                String msg;
                try(OutputStream stream=app.getContentResolver().openOutputStream(uri,"w")) {
                    if(stream==null) throw new IOException("Datei nicht verfügbar");
                    java.util.List<String> lines=new java.util.ArrayList<>();
                    lines.add("Ampler Local 0.2.7 - Fahrbericht");
                    lines.add(date(ride.start));
                    lines.add(km(ride.meters)+"  Fahrzeit "+duration(ride.moving));
                    lines.add("Maximaltempo "+fmt("%.1f km/h",ride.max));
                    lines.add("Energie "+fmt("%.1f Wh",ride.wh)+"  Verbrauch "+(ride.energyMeters>0?fmt("%.1f Wh/km",ride.wh*1000/ride.energyMeters):"nicht verfuegbar"));
                    if(RideMath.charge(ride.firstSoc)&&RideMath.charge(ride.lastSoc))
                        lines.add(fmt("Akku %.0f -> %.0f Prozent",ride.firstSoc,ride.lastSoc));
                    lines.add("Aufzeichnungsstatus: "+ride.status);
                    PdfWriter.write(stream,lines); msg="PDF-Bericht gespeichert.";
                } catch(Exception e) { msg="PDF-Export fehlgeschlagen: "+e.getMessage(); }
                final String feedback=msg; a.runOnUiThread(() -> a.message(feedback));
            },"PDF-Export").start();
            exportFormat=0; return;
        }
        new Thread(() -> {
            String msg;
            try(OutputStream stream=app.getContentResolver().openOutputStream(uri,"wt");
                Cursor points=app.store.track(id)) {
                if(stream==null || !points.moveToFirst()) throw new IOException("Keine Ausgabedatei oder GPS-Punkte");
                try(Writer out=new BufferedWriter(new OutputStreamWriter(stream,StandardCharsets.UTF_8))) {
                    GpxWriter writer=new GpxWriter(out); writer.start(id);
                    do { writer.point(points.getInt(1),points.getLong(0),points.getDouble(2),points.getDouble(3),BikeStore.decimal(points,4)); } while(points.moveToNext());
                    writer.end();
                }
                msg="GPX-Route gespeichert.";
            } catch(Exception e) { msg="GPX-Export fehlgeschlagen: "+e.getMessage(); }
            final String feedback=msg; a.runOnUiThread(() -> a.message(feedback));
        },"GPX-Export").start();
    }
    void save(Bundle b) {
        b.putLong("gpx",exportRide); b.putBoolean("gps",gps.isChecked()); b.putBoolean("ridePending",pending);
        b.putInt("exportFormat",exportFormat);
        b.putBoolean("pendingGps",pendingGps); b.putString("pendingBike",requestedBike);
    }
    void restore(Bundle b) {
        exportRide=b.getLong("gpx",-1); gps.setChecked(b.getBoolean("gps")); pending=b.getBoolean("ridePending");
        exportFormat=b.getInt("exportFormat");
        pendingGps=b.getBoolean("pendingGps"); requestedBike=b.getString("pendingBike");
    }
}

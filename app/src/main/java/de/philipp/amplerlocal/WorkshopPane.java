package de.philipp.amplerlocal;

import android.Manifest;
import android.app.AlertDialog;
import android.os.Build;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import java.util.List;
import java.util.Locale;

final class WorkshopPane {
    private final MainActivity a;
    private final TextView faults, unknown, dueText;
    private final Button read,clear,probe,add,notify;
    private final LinearLayout entries;
    WorkshopPane(MainActivity activity,LinearLayout page) {
        a=activity;
        a.add(page,a.text("Werkstatt",23,a.INK,true),12);
        LinearLayout diag=a.card(); a.add(page,diag,12);
        a.add(diag,a.text("Controller-Diagnose",19,a.INK,true),0);
        faults=a.text("",14,a.INK,false); faults.setTextIsSelectable(true); a.add(diag,faults,8);
        read=a.button("Befund lesen",false); clear=a.button("Fehler zurücksetzen",false);
        a.add(diag,read,10); a.add(diag,clear,6);
        read.setOnClickListener(v -> a.client.readFaults()); clear.setOnClickListener(v -> confirmClear());
        LinearLayout log=a.card(); a.add(page,log,12); a.add(log,a.text("Wartungsbuch",19,a.INK,true),0);
        dueText=a.text("",14,a.GREEN,true); a.add(log,dueText,6);
        add=a.button("Arbeit eintragen",false); a.add(log,add,10); add.setOnClickListener(v -> newEntry());
        notify=a.button("Wartungsmitteilungen erlauben",false); a.add(log,notify,6);
        notify.setOnClickListener(v -> {
            if(Build.VERSION.SDK_INT>=33 && a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED
                && (!a.getPreferences(0).getBoolean("askedTripNotice",false) || a.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
                a.getPreferences(0).edit().putBoolean("askedTripNotice",true).apply();
                a.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},33);
            }
            else a.startActivity(new android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,a.getPackageName()));
        });
        entries=a.column(); a.add(log,entries,6);
        LinearLayout inspect=a.card(); a.add(page,inspect,12); a.add(inspect,a.text("Protokollfeld 1567",17,a.INK,true),0);
        unknown=a.text("",13,a.MUTED,false); unknown.setTextIsSelectable(true); a.add(inspect,unknown,6);
        probe=a.button("Rohwert lesen",false); a.add(inspect,probe,8);
        probe.setOnClickListener(v -> a.client.readUnknown());
    }
    void sync() {
        BleClient b=a.client; byte[] mask=b.faultMask();
        BikeSettings.FaultReport report=mask==null?null:new BikeSettings.FaultReport(mask);
        String labels=report==null?"":report.details();
        faults.setText(b.faultMessage()+(labels.isEmpty()?"":"\n"+labels));
        boolean idle=!b.maintenanceBusy() && !a.demoMode();
        read.setEnabled(b.faultsAvailable() && idle);
        clear.setEnabled(b.clearAvailable() && idle && report!=null && !report.known.isEmpty());
        probe.setEnabled(b.probeAvailable() && idle);
        unknown.setText(b.probeMessage()+"\nBedeutung und Einheit sind unbekannt.");
        add.setEnabled(a.app.bike()!=null); notify.setVisibility(a.app.notificationsAllowed()?View.GONE:View.VISIBLE);
    }
    private void confirmClear() {
        byte[] mask=a.client.faultMask(); String bike=a.app.bike(); if(mask==null || bike==null) return;
        new AlertDialog.Builder(a).setTitle(a.s("Fehlermeldungen zurücksetzen?"))
            .setMessage(new BikeSettings.FaultReport(mask).details()+"\n\nDie App sichert den Befund im Wartungsbuch und liest die Fehlerbits anschließend erneut.")
            .setNegativeButton("Abbrechen",null).setPositiveButton("Zurücksetzen",(d,w) -> a.client.clearFaults(bike,mask)).show();
    }
    void book() {
        sync(); entries.removeAllViews(); String bike=a.app.bike();
        if(bike==null) { dueText.setText(a.s("Zuerst ein Fahrrad verbinden.")); return; }
        List<BikeStore.Entry> all=a.app.store.entries(bike); double km=a.app.odometer(); int due=0;
        for(BikeStore.Entry e:all) {
            boolean now=e.due(km); if(now) due++;
            String unit=Double.isFinite(e.odo)?String.format(Locale.GERMANY," · %,.1f km",e.odo):" · Kilometerstand unbekannt";
            TextView row=a.text(e.title+"\n"+RidesPane.date(e.time)+unit,15,a.INK,true); a.add(entries,row,14);
            if(!e.note.isEmpty()) a.add(entries,a.text(e.note,13,a.MUTED,false),3);
            if(e.interval>0 && !e.retired) a.add(entries,a.text(String.format(Locale.GERMANY,"Fällig bei %,.1f km",e.odo+e.interval),13,now?a.GREEN:a.MUTED,now),4);
            if(now) {
                Button done=a.button("Als erledigt eintragen",false); a.add(entries,done,4);
                done.setOnClickListener(v -> new AlertDialog.Builder(a).setTitle(a.s("Wartung als erledigt eintragen?")).setMessage(e.title)
                    .setNegativeButton("Abbrechen",null).setPositiveButton("Erledigt",(d,w) -> {
                        if(!bike.equals(a.app.bike())) return;
                        try { a.app.store.complete(bike,e,a.app.odometer()); book(); }
                        catch(RuntimeException error) { a.message("Wartung konnte nicht gespeichert werden."); }
                    }).show());
            }
        }
        dueText.setText(due>0?due+" Wartung fällig":all.isEmpty()?"Noch keine Einträge.":"Keine Wartung fällig.");
    }
    private void newEntry() {
        String bike=a.app.bike(); if(bike==null) return;
        LinearLayout fields=a.column(); fields.setPadding(a.dp(20),a.dp(6),a.dp(20),0);
        EditText title=input(fields,"Arbeit, z. B. Kette gewechselt",false);
        EditText note=input(fields,"Notiz (optional)",false); note.setSingleLine(false);
        EditText odo=input(fields,"Kilometerstand",true); double current=a.app.odometer();
        if(Double.isFinite(current)) odo.setText(String.format(Locale.GERMANY,"%.1f",current));
        EditText interval=input(fields,"Erinnerung nach km (optional)",true);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(a.s("Arbeit eintragen")).setView(fields)
            .setNegativeButton("Abbrechen",null).setPositiveButton("Speichern",null).create();
        dialog.setOnShowListener(v -> dialog.getButton(-1).setOnClickListener(btn -> {
            String name=title.getText().toString().trim(); if(name.isEmpty()) { title.setError("Bezeichnung eingeben"); return; }
            double km=Double.NaN; int repeat=0;
            try {
                if(!odo.getText().toString().trim().isEmpty()) {
                    km=Double.parseDouble(odo.getText().toString().trim().replace(',','.')); if(!RideMath.valid(km)) throw new NumberFormatException();
                }
            } catch(NumberFormatException e) { odo.setError("Gültigen Kilometerstand eingeben"); return; }
            try {
                if(!interval.getText().toString().trim().isEmpty()) {
                    repeat=Integer.parseInt(interval.getText().toString().trim());
                    if (repeat<1 || !Double.isFinite(km)) throw new NumberFormatException();
                }
            } catch(NumberFormatException e) { interval.setError("Positive ganze km und Kilometerstand angeben"); return; }
            try { a.app.store.addEntry(bike,name,note.getText().toString().trim(),km,repeat); dialog.dismiss(); book(); a.app.reminders(); }
            catch(RuntimeException error) { a.message("Wartung konnte nicht gespeichert werden."); }
        })); dialog.show();
    }
    private EditText input(LinearLayout p,String hint,boolean number) {
        EditText e=new EditText(a); e.setHint(hint); e.setSingleLine();
        if(number) e.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        a.add(p,e,4); return e;
    }
}

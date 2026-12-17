package de.philipp.amplerlocal;

import android.app.AlertDialog;
import android.os.Bundle;
import android.view.View;
import android.widget.*;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

final class ProfilesPane {
    private final MainActivity a;
    private final LinearLayout editor;
    private final TextView status, draft;
    private final TextView[] labels=new TextView[6];
    private final SeekBar[] sliders=new SeekBar[6];
    private final Button read,apply,save,load;
    private byte[] baseline, template;
    private String bike;
    private int module=-1, revision=-1;
    private boolean binding;
    ProfilesPane(MainActivity activity,LinearLayout page) {
        a=activity;
        a.add(page,a.text("Fahrprofile",23,a.INK,true),12);
        status=a.text("",14,a.MUTED,false); a.add(page,status,6);
        LinearLayout actions=a.row();
        read=a.button("Vom Rad lesen",false); load=a.button("Vorlagen öffnen",false);
        a.weighted(actions,read,6); a.weighted(actions,load,0); a.add(page,actions,12);
        editor=a.column(); a.add(page,editor,4);
        for(int mode=0;mode<2;mode++) {
            LinearLayout card=a.card(); a.add(editor,card,12);
            a.add(card,a.text(mode==0?"Normal · Stufe 1":"Boost · Stufe 2",19,a.INK,true),0);
            for(int field=0;field<3;field++) {
                int i=mode*3+field;
                labels[i]=a.text("",14,a.INK,false); a.add(card,labels[i],12);
                sliders[i]=new SeekBar(a); sliders[i].setContentDescription((mode==0?"Normal, ":"Boost, ")+BikeSettings.LABELS[field]);
                a.add(card,sliders[i],3);
                sliders[i].setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                    public void onProgressChanged(SeekBar bar,int v,boolean fromUser) {
                        label(i); if(!binding && fromUser) updateButtons();
                    }
                    public void onStartTrackingTouch(SeekBar bar) {}
                    public void onStopTrackingTouch(SeekBar bar) {}
                });
            }
        }
        draft=a.text("",13,a.MUTED,false); a.add(editor,draft,10);
        apply=a.button("Beide Stufen aufs Rad übertragen",true); a.add(editor,apply,10);
        save=a.button("Als Vorlage speichern",false); a.add(editor,save,8);
        read.setOnClickListener(v -> a.client.readProfiles());
        apply.setOnClickListener(v -> confirmWrite()); save.setOnClickListener(v -> savePreset());
        load.setOnClickListener(v -> loadPreset());
    }
    private void label(int i) {
        int value=BikeSettings.min(i)+sliders[i].getProgress();
        labels[i].setText(BikeSettings.LABELS[i%3]+"  ·  "+value+" "+BikeSettings.UNITS[i%3]);
    }
    private int[] values() {
        int[] v=new int[6]; for(int i=0;i<6;i++) v[i]=BikeSettings.min(i)+sliders[i].getProgress(); return v;
    }
    private void setDraft(byte[] raw,int type) {
        template=raw.clone(); module=type;
        int[] v=BikeSettings.decode(raw,type); binding=true;
        for(int i=0;i<6;i++) {
            sliders[i].setMax(BikeSettings.max(i,type)-BikeSettings.min(i)); sliders[i].setProgress(v[i]-BikeSettings.min(i)); label(i);
        }
        binding=false;
    }
    void sync() {
        BleClient b=a.client;
        if(revision!=b.profileRevision() || !java.util.Objects.equals(bike,a.app.bike())) {
            revision=b.profileRevision(); bike=a.app.bike(); baseline=b.profile(); template=null; module=-1;
            if (baseline!=null && b.module()>=0 && bike!=null) {
                setDraft(baseline,b.module());
                a.getSharedPreferences("profilmodule",0).edit().putInt(bike,module).apply();
            }
        }
        status.setText(a.s(b.profileMessage()));
        updateButtons();
    }
    private int archiveModule() {
        return module>=0?module:bike==null?-1:a.getSharedPreferences("profilmodule",0).getInt(bike,-1);
    }
    private void updateButtons() {
        BleClient b=a.client; boolean idle=!b.maintenanceBusy();
        read.setEnabled(b.profilesAvailable() && idle && !a.demoMode());
        load.setEnabled(bike!=null && archiveModule()>=0 && idle);
        editor.setVisibility(template==null?View.GONE:View.VISIBLE);
        if(template==null) return;
        byte[] result=BikeSettings.encode(template,values(),module);
        boolean changed=baseline!=null && !BikeSettings.sameFields(baseline,result);
        draft.setText(baseline==null?"Lokale Vorlage":"Modul "+module+(changed?" · Entwurf geändert":" · Eingelesener Stand"));
        apply.setEnabled(b.profilesWritable() && !a.demoMode() && idle && changed);
        save.setEnabled(idle); for(SeekBar bar:sliders) bar.setEnabled(idle);
    }
    private static String format(int[] values,int start) {
        return String.format(Locale.GERMANY,"%d km/h · %d W · %d %%",values[start],values[start+1],values[start+2]);
    }
    private void confirmWrite() {
        if(baseline==null || template==null || bike==null) return;
        byte[] expected=baseline.clone(), target=BikeSettings.encode(template,values(),module);
        int m=module; String addr=bike; int[] values=BikeSettings.decode(target,m);
        new AlertDialog.Builder(a).setTitle(a.s("Fahrprofile übertragen?"))
            .setMessage("Normal  "+format(values,0)+"\nBoost    "+format(values,3)+"\n\nDer bisherige Stand wird vor dem Schreiben als Vorlage gesichert.")
            .setNegativeButton("Abbrechen",null).setPositiveButton("Übertragen",(d,w) -> a.client.writeProfiles(addr,m,expected,target)).show();
    }
    private void savePreset() {
        EditText name=new EditText(a); name.setSingleLine(); name.setHint("z. B. Pendeln");
        final byte[] raw=BikeSettings.encode(template,values(),module); final int m=module; String addr=bike;
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(a.s("Vorlage speichern")).setView(name)
            .setNegativeButton("Abbrechen",null).setPositiveButton("Speichern",null).create();
        dialog.setOnShowListener(v -> dialog.getButton(-1).setOnClickListener(b -> {
            String n=name.getText().toString().trim();
            if(n.isEmpty() || n.length()>60) { name.setError("1 bis 60 Zeichen"); return; }
            if(n.equals("Vor letzter Änderung")) { name.setError("Name der automatischen Sicherung"); return; }
            Runnable store=() -> {
                try { a.app.store.preset(addr,m,n,raw,false); a.message("Vorlage gespeichert"); dialog.dismiss(); }
                catch(RuntimeException e) { a.message("Vorlage konnte nicht gespeichert werden."); }
            };
            for(BikeStore.Preset p:a.app.store.presets(addr,m)) if(p.name.equals(n)) {
                new AlertDialog.Builder(a).setTitle(a.s("Vorlage ersetzen?")).setMessage(n).setNegativeButton(a.s("Abbrechen"),null)
                    .setPositiveButton("Ersetzen",(d,w) -> store.run()).show(); return;
            }
            store.run();
        })); dialog.show();
    }
    private void loadPreset() {
        int m=archiveModule(); if(bike==null || m<0) return;
        List<BikeStore.Preset> presets=a.app.store.presets(bike,m);
        if(presets.isEmpty()) { a.message("Noch keine Vorlage für dieses Fahrrad gespeichert."); return; }
        String addr=bike;
        new AlertDialog.Builder(a).setTitle(a.s("Vorlage in den Editor laden"))
            .setItems(presets.stream().map(p->p.name).toArray(String[]::new),(d,w) -> {
                if(!addr.equals(a.app.bike()) || (a.client.module()>=0 && m!=a.client.module())) return;
                setDraft(presets.get(w).raw,m); updateButtons();
            }).show();
    }
    void save(Bundle b) {
        if(template==null) return;
        b.putByteArray("editBase",baseline); b.putByteArray("editRaw",BikeSettings.encode(template,values(),module));
        b.putInt("editModule",module); b.putString("editBike",bike);
    }
    void restore(Bundle b) {
        sync(); byte[] raw=b.getByteArray("editRaw");
        if(raw!=null && bike!=null && bike.equals(b.getString("editBike")) && archiveModule()==b.getInt("editModule")
            && Arrays.equals(baseline,b.getByteArray("editBase"))) { setDraft(raw,archiveModule()); updateButtons(); }
    }
}

package de.philipp.amplerlocal;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.OutputStream;
import java.io.BufferedWriter;
import java.io.OutputStreamWriter;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;

public final class MainActivity extends Activity  {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(AppLocale.apply(base));
    }
    static final int INK=Color.rgb(26,43,36), GREEN=Color.rgb(39,99,78), PAPER=Color.rgb(245,245,239);
    static final int MUTED=Color.rgb(100,114,103), LINE=Color.rgb(221,226,216), WHITE=Color.WHITE;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final HashMap<String,TextView> metrics=new HashMap<>();
    private final HashMap<String,Double> readings=new HashMap<>();
    BikeApp app;
    BleClient client;
    ProfilesPane profiles;
    WorkshopPane workshop;
    RidesPane rides;
    private final LinearLayout[] pages=new LinearLayout[4];
    private final Button[] tabs=new Button[4];
    private ScrollView scroll;
    private TextView range, shareStatus;
    private Button importShare, removeShare;
    private long nextShareExpiry=Long.MAX_VALUE;
    private static final int PICK_SHARE=40;
    private static final int BACKUP=41, RESTORE=42;
    private Button assistZero, demoButton, forget;
    private int tab;
    boolean demoMode() { return demo; }
    String s(String text) { return AppLocale.tr(this,text); }
    void message(String text) { Toast.makeText(this,s(text),Toast.LENGTH_LONG).show(); }
    private TextView stateTitle,stateDetail,battery,age,firmware,controlState,logText,deviceHint;
    private ProgressBar batteryBar;
    private LinearLayout deviceList,logPanel;
    private Button scanButton,lastButton,disconnectButton,lightOn,lightOff,assistOne,assistTwo,refreshButton;
    private Button calibrateButton,restartButton,calibrationDoneButton;
    private TextView maintenanceStatus;
    private CheckBox allDevices;
    private boolean demo;
    private boolean scanning;
    private boolean pendingLast;
    private boolean permissionAction;
    private long lastReading;
    private long reportRide, reportSession, reportThrough;
    private String firmwareDetails="";
    private final Runnable ageTick=new Runnable() {
        @Override public void run() {
            if (demo) age.setText(s("Demo · Beispieldaten"));
            else if (lastReading==0) age.setText(s("Noch keine Messwerte"));
            else {
                long seconds=(SystemClock.elapsedRealtime()-lastReading)/1000;
                age.setText(seconds<2 ? s("Gerade aktualisiert") : s("Letzter Messwert vor ") + seconds + ("en".equals(AppLocale.language(this))?" s":" s"));
            }
            if (System.currentTimeMillis()>=nextShareExpiry) showShares();
            if(tab==0 && logPanel.getVisibility()==View.VISIBLE) showLog();
            handler.postDelayed(this,1000);
        }
    };
    public void onCreate(Bundle state) {
        super.onCreate(state);
        app=(BikeApp)getApplication(); client=app.ble;
        buildUi();
        tab=state!=null ? state.getInt("tab",0) : getIntent().getIntExtra("tab",0);
        if(state!=null) {
            profiles.restore(state); rides.restore(state);
            reportRide=state.getLong("reportRide"); reportSession=state.getLong("reportSession"); reportThrough=state.getLong("reportThrough");
        }
        showTab(tab);
        updateLastButton(); updateControls(false); 
        scanButton.setOnClickListener(v -> { if (scanning) client.stopScan(); else begin(false); });
        lastButton.setOnClickListener(v -> begin(true));
        disconnectButton.setOnClickListener(v -> {
            demo=false; client.stopScan(); client.disconnect(true); updateLastButton();
        });
        refreshButton.setOnClickListener(v -> client.refresh());
        lightOn.setOnClickListener(v -> client.setLight(true));
        lightOff.setOnClickListener(v -> client.setLight(false));
        assistZero.setOnClickListener(v -> client.setAssist(0));
        assistOne.setOnClickListener(v -> client.setAssist(1));
        assistTwo.setOnClickListener(v -> client.setAssist(2));
        calibrateButton.setOnClickListener(v -> new AlertDialog.Builder(this)
            .setTitle(s("Drehmomentsensor kalibrieren"))
            .setMessage("Stelle das Fahrrad ruhig ab. Nimm die Füße von den Pedalen und richte die linke Tretkurbel waagerecht nach vorn aus.\n\nWährend der Kalibrierung die Pedale unbelastet lassen. Die LED am Rad leuchtet orange und wird zum Abschluss grün.")
            .setNegativeButton(s("Abbrechen"),null)
            .setPositiveButton(s("Kalibrierung starten"),(d,w) -> client.calibrateSensor()).show());
        restartButton.setOnClickListener(v -> new AlertDialog.Builder(this)
            .setTitle(s("Software-Neustart auslösen?"))
            .setMessage("Laut Hersteller werden dabei Einstellungen des Fahrrads zurückgesetzt. Das Rad schaltet sich aus und die Bluetooth-Verbindung endet.\n\nSchalte das Rad danach am Powerknopf wieder ein und verbinde die App erneut.")
            .setNegativeButton(s("Abbrechen"),null)
            .setPositiveButton(s("Neustart auslösen"),(d,w) -> client.restartSoftware()).show());
        calibrationDoneButton.setOnClickListener(v -> client.finishCalibration());
    }
    int dp(float n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    private GradientDrawable shape(int color,int border) {
        GradientDrawable d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(18));
        if (border!=0) d.setStroke(dp(1),border); return d;
    }
    TextView text(String value,float size,int color,boolean bold) {
        TextView t=new TextView(this); t.setText(AppLocale.tr(this,value)); t.setTextSize(size); t.setTextColor(color);
        t.setFontFeatureSettings("tnum");
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return t;
    }
    LinearLayout column() { LinearLayout l=new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    LinearLayout row() { LinearLayout l=new LinearLayout(this); l.setOrientation(LinearLayout.HORIZONTAL); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    void add(LinearLayout parent,View child,int top) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2); p.topMargin=dp(top); parent.addView(child,p);
    }
    void weighted(LinearLayout parent,View child,int right) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1); p.rightMargin=dp(right); parent.addView(child,p);
    }
    Button button(String label,boolean primary) {
        Button b=new Button(this); b.setText(AppLocale.tr(this,label)); b.setTextSize(14); b.setAllCaps(false);
        b.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},
            new int[]{Color.rgb(135,145,136),primary ? WHITE : GREEN}));
        b.setBackground(shape(primary ? GREEN : Color.rgb(231,237,225),0));
        b.setPadding(dp(12),dp(9),dp(12),dp(9)); b.setMinHeight(dp(48));
        b.setStateListAnimator(null); return b;
    }
    LinearLayout card() {
        LinearLayout c=column(); c.setPadding(dp(18),dp(18),dp(18),dp(18)); c.setBackground(shape(WHITE,LINE)); return c;
    }
    private void buildUi() {
        LinearLayout root=column(); root.setBackgroundColor(PAPER);
        root.setOnApplyWindowInsetsListener((v,insets) -> {
            root.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        setContentView(root);
        LinearLayout header=row(); header.setPadding(dp(16),dp(8),dp(16),dp(4));
        weighted(header,text("Ampler Local",27,INK,true),8); Button info=button("Info",false);
        header.addView(info); info.setOnClickListener(v -> info()); add(root,header,0);
        android.widget.HorizontalScrollView navScroll=new android.widget.HorizontalScrollView(this);
        navScroll.setHorizontalScrollBarEnabled(false); navScroll.setFillViewport(true);
        LinearLayout nav=row(); nav.setPadding(dp(12),dp(3),dp(12),dp(5)); navScroll.addView(nav);
        String[] labels={"Rad","Profile","Fahrten","Werkstatt"};
        for(int i=0;i<tabs.length;i++) {
            final int index=i; tabs[i]=button(labels[i],false); tabs[i].setTextSize(14);
            tabs[i].setMinWidth(dp(56)); tabs[i].setMinimumWidth(dp(56)); tabs[i].setPadding(dp(10),dp(6),dp(10),dp(6));
            LinearLayout.LayoutParams n=new LinearLayout.LayoutParams(-2,-2,1); n.rightMargin=dp(3); nav.addView(tabs[i],n);
            tabs[i].setOnClickListener(v -> showTab(index));
        }
        add(root,navScroll,0);
        scroll=new ScrollView(this); scroll.setFillViewport(true); root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout body=column(); body.setPadding(dp(16),dp(4),dp(16),dp(24)); scroll.addView(body);
        for(int i=0;i<pages.length;i++) { pages[i]=column(); add(body,pages[i],0); }
        LinearLayout page=pages[0];
        LinearLayout status=card();
        stateTitle=text("Nicht verbunden",19,INK,true); stateDetail=text("Schalte dein Fahrrad ein und starte die Suche.",14,MUTED,false);
        add(status,stateTitle,0); add(status,stateDetail,6); add(page,status,20);

        LinearLayout setup=card();
        add(setup,text("Schnelleinrichtung",17,INK,true),0);
        add(setup,text("1. Fahrrad einschalten\n2. QR-Freigabe importieren, falls vorhanden\n3. Fahrrad suchen und auswählen",13,MUTED,false),6);
        Button setupCheck=button("Bluetooth-Einrichtung prüfen",false); add(setup,setupCheck,10);
        setupCheck.setOnClickListener(v -> begin(false));
        add(page,setup,12);

        LinearLayout hero=column(); hero.setPadding(dp(22),dp(20),dp(22),dp(20)); hero.setBackground(shape(GREEN,0));
        add(hero,text("AKKUSTAND",11,Color.rgb(209,231,210),true),0);
        battery=text("— %",54,WHITE,true); add(hero,battery,3);
        batteryBar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        batteryBar.setMax(100); batteryBar.setProgressTintList(ColorStateList.valueOf(Color.rgb(191,222,155)));
        batteryBar.setProgressBackgroundTintList(ColorStateList.valueOf(Color.rgb(81,130,106)));
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,dp(7)); bp.topMargin=dp(5); hero.addView(batteryBar,bp);
        range=text("Persönliche Reichweite · noch keine Fahrtdaten",13,WHITE,false); add(hero,range,12); add(page,hero,14);

        LinearLayout dataHeader=row(); weighted(dataHeader,text("Fahrraddaten",20,INK,true),8);
        refreshButton=button("Aktualisieren",false); dataHeader.addView(refreshButton); add(page,dataHeader,22);
        age=text("Noch keine Messwerte",12,MUTED,false); add(page,age,2);
        String[][] entries={{"1565","Geschwindigkeit","km/h"},{"1566","Gesamtstrecke","km"},{"155c","Spannung","V"},{"155d","Temperatur","°C"},{"1562","Strom","A"},{"1563","Leistung","W"}};
        for (int i=0;i<entries.length;i+=2) {
            LinearLayout metricRow=row();
            for (int j=0;j<2;j++) {
                String[] entry=entries[i+j]; LinearLayout c=card(); add(c,text(entry[1],12,MUTED,false),0);
                TextView value=text("— " + entry[2],24,INK,true); metrics.put(entry[0],value); add(c,value,7); weighted(metricRow,c,j==0 ? 10 : 0);
            }
            add(page,metricRow,10);
        }

        add(page,text("Steuerung",20,INK,true),24);
        LinearLayout controls=card();
        controlState=text("Verbinde dein Fahrrad, um Licht und Stufe zu steuern.",13,MUTED,false); add(controls,controlState,0);
        add(controls,text("Licht",14,INK,true),14);
        LinearLayout lightRow=row(); lightOn=button("An",false); lightOff=button("Aus",false);
        weighted(lightRow,lightOn,8); weighted(lightRow,lightOff,0); add(controls,lightRow,8);
        add(controls,text("Unterstützung",14,INK,true),18);
        LinearLayout assistRow=row(); assistOne=button("Stufe 1",false); assistTwo=button("Stufe 2",false);
        assistZero=button("Stufe 0",false); weighted(assistRow,assistZero,6); weighted(assistRow,assistOne,6); weighted(assistRow,assistTwo,0); add(controls,assistRow,8);
        add(controls,text("Stufe 0 schaltet die Motorunterstützung aus. Das Licht lässt sich separat einschalten.",12,MUTED,false),12); add(page,controls,10);

        profiles=new ProfilesPane(this,pages[1]);
        rides=new RidesPane(this,pages[2]);
        workshop=new WorkshopPane(this,pages[3]);
        add(pages[3],text("Fahrradwartung",20,INK,true),20);
        LinearLayout maintenanceCard=card();
        maintenanceStatus=text("Nach der Verbindung wird die Controller-Version geprüft.",13,MUTED,false);
        add(maintenanceCard,maintenanceStatus,0);
        calibrateButton=button("Drehmomentsensor kalibrieren",false); add(maintenanceCard,calibrateButton,14);
        restartButton=button("Software-Neustart",false); add(maintenanceCard,restartButton,10);
        calibrationDoneButton=button("LED ist grün – abschließen",true);
        calibrationDoneButton.setVisibility(View.GONE); add(maintenanceCard,calibrationDoneButton,12);
        add(pages[3],maintenanceCard,10);

        LinearLayout connect=card();
        lastButton=button("Gespeichertes Fahrrad verbinden",false); add(connect,lastButton,0);
        scanButton=button("Fahrrad suchen",true); add(connect,scanButton,10);
        importShare=button("QR-Freigabe importieren",false); add(connect,importShare,8);
        importShare.setOnClickListener(v -> pickShare());
        shareStatus=text("",13,MUTED,false); shareStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(connect,shareStatus,6);
        removeShare=button("Freigabe entfernen",false); add(connect,removeShare,6);
        removeShare.setOnClickListener(v -> chooseShareToRemove());
        allDevices=new CheckBox(this); allDevices.setText("Auch andere BLE-Geräte anzeigen"); allDevices.setTextSize(12); allDevices.setTextColor(MUTED); add(connect,allDevices,10);
        deviceHint=text("Zum Verbinden ist keine Kopplung in den Android-Einstellungen nötig.",12,MUTED,false); add(connect,deviceHint,4);
        deviceList=column(); add(connect,deviceList,0);
        disconnectButton=button("Verbindung trennen",false); add(connect,disconnectButton,12);
        // Connection is the first action on launch, directly below the status.
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2); cp.topMargin=dp(10);
        page.addView(connect,page.indexOfChild(status)+1,cp);

        firmware=text("",12,MUTED,false); add(page,firmware,18);
        Button diagnostic=button("Diagnose & Protokoll",false); add(page,diagnostic,14);
        logPanel=card(); logPanel.setVisibility(View.GONE);
        add(logPanel,text("Exportieren speichert die letzte Verbindung von Beginn an. Die Vorschau zeigt bis zu 40 aktuelle Meldungen.",13,MUTED,false),0);
        LinearLayout diagActions=row(); Button export=button("Exportieren",false); Button copy=button("Vorschau kopieren",false);
        weighted(diagActions,export,8); weighted(diagActions,copy,0); add(logPanel,diagActions,0);
        logText=text("",10,MUTED,false); logText.setTypeface(Typeface.MONOSPACE); logText.setTextIsSelectable(true); add(logPanel,logText,12); add(page,logPanel,10);
        diagnostic.setOnClickListener(v -> { logPanel.setVisibility(logPanel.getVisibility()==View.VISIBLE ? View.GONE : View.VISIBLE); showLog(); });
        export.setOnClickListener(v -> exportDiagnosis(0,System.currentTimeMillis()));
        copy.setOnClickListener(v -> {
            android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Ampler Diagnose",app.journal.preview()));
            Toast.makeText(this,"Vorschau kopiert",Toast.LENGTH_SHORT).show();
        });
        LinearLayout footer=row(); demoButton=button("Demo ansehen",false); forget=button("Rad vergessen",false);
        weighted(footer,demoButton,8); weighted(footer,forget,0); add(page,footer,18);
        demoButton.setOnClickListener(v -> showDemo());
        forget.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Gespeichertes Rad entfernen?")
            .setMessage("Die App entfernt die gespeicherte Verbindung und die zugeordnete QR-Freigabe von diesem Handy.")
            .setNegativeButton("Abbrechen",null).setPositiveButton("Entfernen",(d,w) -> {
                demo=false; client.stopScan(); client.disconnect(true); client.forget(); app.shareNotice=""; showShares(); updateLastButton();
            }).show());
        LinearLayout archive=row();
        Button bikes=button("Meine Räder",false), backup=button("Sicherung",false), restore=button("Wiederherstellen",false);
        weighted(archive,bikes,6); weighted(archive,backup,6); weighted(archive,restore,0);
        add(page,archive,8);
        bikes.setOnClickListener(v -> showBikes());
        backup.setOnClickListener(v -> pickBackup());
        restore.setOnClickListener(v -> pickRestore());
        Button language=button(s("Sprache")+": "+("en".equals(AppLocale.language(this))?"English":"Deutsch"),false);
        add(page,language,10);
        language.setOnClickListener(v -> new AlertDialog.Builder(this)
            .setTitle(s("Sprache"))
            .setItems(new String[]{getString(R.string.language_system),getString(R.string.language_de),getString(R.string.language_en)},(d,w) -> {
                String[] values={AppLocale.SYSTEM,AppLocale.GERMAN,AppLocale.ENGLISH};
                AppLocale.setLanguage(this,values[w]);
                recreate();
            }).show());
        add(page,text("Ampler Local 0.2.7 · Offline",11,MUTED,false),18);
    }
    private void showBikes() {
        java.util.List<String> bikes=app.store.bikes();
        if(bikes.isEmpty()) { message("Noch kein Fahrradarchiv vorhanden."); return; }
        String current=app.bike();
        String[] labels=new String[bikes.size()];
        for(int i=0;i<bikes.size();i++) {
            String bike=bikes.get(i);
            int rides=app.store.rides(bike).size();
            labels[i]=(bike.equals(current)?"> ":"")+"Rad …"+bike.substring(Math.max(0,bike.length()-6))+" · "+rides+" Fahrten";
        }
        new AlertDialog.Builder(this).setTitle("Meine Räder").setItems(labels,null).setPositiveButton("Schließen",null).show();
    }
    private void pickBackup() {
        Intent picker=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip").addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_TITLE,"Ampler_Local_Sicherung_"+new SimpleDateFormat("yyyyMMdd_HHmm",Locale.ROOT).format(new Date())+".zip");
        try { startActivityForResult(picker,BACKUP); } catch(RuntimeException e) { message("Dateiauswahl nicht verfügbar."); }
    }
    private void pickRestore() {
        Intent picker=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip");
        try { startActivityForResult(picker,RESTORE); } catch(RuntimeException e) { message("Dateiauswahl nicht verfügbar."); }
    }
    private void writeBackup(Uri uri) {
        new Thread(() -> {
            try(OutputStream stream=getContentResolver().openOutputStream(uri,"w")) {
                if(stream==null) throw new IOException("Datei nicht verfügbar");
                ArchiveBackup.export(this,stream);
                runOnUiThread(() -> message("Sicherung gespeichert."));
            } catch(Exception e) {
                runOnUiThread(() -> message("Sicherung fehlgeschlagen: "+e.getMessage()));
            }
        },"Backup").start();
    }
    private void restoreBackup(Uri uri) {
        new Thread(() -> {
            try(InputStream stream=getContentResolver().openInputStream(uri)) {
                if(stream==null) throw new IOException("Datei nicht verfügbar");
                app.store.close();
                ArchiveBackup.restore(this,stream);
                app.store=new BikeStore(this);
                app.store.recoverRides();
                runOnUiThread(() -> new AlertDialog.Builder(this).setTitle("Wiederherstellung abgeschlossen")
                    .setMessage("Bitte die App neu starten, damit alle wiederhergestellten Einstellungen geladen werden.")
                    .setPositiveButton("OK",null).show());
            } catch(Exception e) {
                runOnUiThread(() -> message("Wiederherstellung fehlgeschlagen: "+e.getMessage()));
            }
        },"Restore").start();
    }
    private void pickShare() {
        Intent picker=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
        try { startActivityForResult(picker,PICK_SHARE); }
        catch (android.content.ActivityNotFoundException e) { message("Auf diesem Handy ist keine Bildauswahl verfügbar."); }
    }

    private String shareLabel(String id,long expires) {
        java.text.DateFormat format=java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM,java.text.DateFormat.SHORT,Locale.GERMANY);
        return "G1 · …"+id.substring(id.length()-6)+" · gültig bis "+format.format(new Date(expires));
    }

    void showShares() {
        long now=System.currentTimeMillis();
        java.util.Map<String,Long> grants=client.shares.active(now);
        if (nextShareExpiry<=now && grants.isEmpty() && !app.importingShare)
            app.shareNotice="QR-Freigabe abgelaufen. Bitte eine neue Freigabe importieren.";
        StringBuilder status=new StringBuilder(app.shareNotice);
        nextShareExpiry=Long.MAX_VALUE;
        for (java.util.Map.Entry<String,Long> entry:grants.entrySet()) {
            if (status.length()>0) status.append('\n');
            status.append(shareLabel(entry.getKey(),entry.getValue()));
            nextShareExpiry=Math.min(nextShareExpiry,entry.getValue());
        }
        shareStatus.setText(status.toString());
        shareStatus.setVisibility(status.length()>0 ? View.VISIBLE : View.GONE);
        importShare.setEnabled(!app.importingShare);
        removeShare.setVisibility(grants.isEmpty() ? View.GONE : View.VISIBLE);
        removeShare.setEnabled(!app.importingShare);
    }

    private void chooseShareToRemove() {
        java.util.Map<String,Long> grants=client.shares.active(System.currentTimeMillis());
        String[] ids=grants.keySet().toArray(new String[0]);
        if (ids.length==0) { showShares(); return; }
        String[] labels=new String[ids.length];
        for (int i=0;i<ids.length;i++) labels[i]=ids[i]+" · "+java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM,Locale.GERMANY).format(new Date(grants.get(ids[i])));
        new AlertDialog.Builder(this).setTitle("Freigabe auf diesem Handy entfernen")
            .setItems(labels,(dialog,index) -> {
                client.shares.remove(ids[index]); client.shareChanged(ids[index]);
                app.shareNotice="Freigabe von diesem Handy entfernt."; showShares();
            }).setNegativeButton("Abbrechen",null).show();
    }

    private boolean permissionsGranted() {
        if (Build.VERSION.SDK_INT>=31)
            return checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)==PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED;
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;
    }
    private void begin(boolean last) {
        demo=false; pendingLast=last;
        if (!client.available()) { onState("Bluetooth fehlt","Dieses Gerät unterstützt kein Bluetooth LE.",false); return; }
        if (!permissionsGranted()) {
            permissionAction=true;
            if (Build.VERSION.SDK_INT>=31) requestPermissions(new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT},10);
            else requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION},10);
            return;
        }
        if (!client.enabled()) {
            try { startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),11); }
            catch (RuntimeException e) { onState("Bluetooth ausgeschaltet","Bitte Bluetooth in den Android-Einstellungen aktivieren.",false); }
            return;
        }
        if (Build.VERSION.SDK_INT<31 && !last) {
            LocationManager location=(LocationManager)getSystemService(LOCATION_SERVICE);
            boolean enabled=false;
            try { enabled=location!=null && (location.isProviderEnabled(LocationManager.GPS_PROVIDER) || location.isProviderEnabled(LocationManager.NETWORK_PROVIDER)); }
            catch (RuntimeException ignored) {}
            if (!enabled) {
                new AlertDialog.Builder(this).setTitle("Standortdienste einschalten")
                    .setMessage("Android 8–11 benötigt eingeschaltete Standortdienste für die Bluetooth-Suche. GPS wird nur bei einer ausdrücklich mit Route gestarteten Fahrt aufgezeichnet. Starte danach die Suche erneut.")
                    .setNegativeButton("Schließen",null).setPositiveButton("Einstellungen",(d,w) -> startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))).show();
                return;
            }
        }
        firmwareDetails=""; firmware.setText(""); deviceList.removeAllViews();
        if (last) client.connectLast(); else client.scan(allDevices.isChecked());
    }
    public void onRequestPermissionsResult(int request,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(request,permissions,results);
        if(request==31 || request==32) { rides.permissionResult(request); return; }
        if(request==33) { app.reminders(); workshop.sync(); return; }
        if (request!=10) return;
        permissionAction=false;
        if (permissionsGranted()) begin(pendingLast);
        else new AlertDialog.Builder(this).setTitle("Bluetooth-Zugriff fehlt")
            .setMessage("Erlaube der App Geräte in der Nähe. Auf Android 8–11 ist dafür die Standortberechtigung erforderlich.")
            .setNegativeButton("Schließen",null).setPositiveButton("App-Einstellungen",(d,w) -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())))).show();
    }
    private void updateLastButton() {
        if (client==null) return;
        lastButton.setVisibility(client.lastAddress()==null ? View.GONE : View.VISIBLE);
        lastButton.setText(client.lastName() + " verbinden");
    }
    private void clearReadings() {
        readings.clear(); lastReading=0; battery.setText("— %"); batteryBar.setProgress(0);
        range.setText(s("Persönliche Reichweite · noch keine Fahrtdaten")); assistZero.setText(s("Stufe 0"));
        lightOn.setText(s("An")); lightOff.setText(s("Aus")); assistOne.setText(s("Stufe 1")); assistTwo.setText(s("Stufe 2"));
        String[][] units={{"1565","km/h"},{"1566","km"},{"155c","V"},{"155d","°C"},{"1562","A"},{"1563","W"}};
        for (String[] u:units) metrics.get(u[0]).setText("— " + u[1]);
    }
    public void onState(String title,String detail,boolean ready) {
        demo=false; stateTitle.setText(s(title)); stateDetail.setText(s(detail));
        boolean g1=client!=null && client.modernConnected();
        if (!ready && !g1) clearReadings();
        if (g1) maintenanceStatus.setText(s("G1 · Die Werkstattfunktionen sind für dieses Profil nicht verfügbar."));
        else if (!ready) maintenanceStatus.setText(s("Für die Wartung zuerst das Fahrrad verbinden."));
        else if (!client.maintenanceBusy() && !client.canCalibrate() && !client.canRestart())
            maintenanceStatus.setText(s("Controller-Version wird geprüft …"));
        updateControls(ready); updateLastButton();
        if(rides!=null) rides.sync();
        if(ready || g1) deviceList.removeAllViews();
        if (ready) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    private void updateControls(boolean enabled) {
        boolean recording=app!=null && app.recording();
        scanButton.setEnabled(!recording); lastButton.setEnabled(!recording); disconnectButton.setEnabled(!recording && (enabled || client.modernConnected()));
        demoButton.setEnabled(!recording); forget.setEnabled(!recording); allDevices.setEnabled(!recording);
        boolean busy=client!=null && client.maintenanceBusy();
        boolean operable=(enabled || client.g1CanSwitch()) && !demo && !busy;
        for (Button b:new Button[]{lightOn,lightOff,assistOne,assistTwo}) b.setEnabled(operable);
        boolean g1=client!=null && client.modernConnected();
        refreshButton.setEnabled(operable || (g1 && !demo));
        lightOn.setAlpha(operable ? 1f : 0.55f); lightOff.setAlpha(operable ? 1f : 0.55f);
        assistOne.setAlpha(operable ? 1f : 0.55f); assistTwo.setAlpha(operable ? 1f : 0.55f);
        assistZero.setEnabled(operable && client.zeroSupported());
        calibrateButton.setEnabled(!demo && client!=null && client.canCalibrate());
        restartButton.setEnabled(!demo && client!=null && client.canRestart());
        calibrationDoneButton.setVisibility(!demo && enabled && client!=null && client.waitingForCalibrationLed() ? View.VISIBLE : View.GONE);
        if (g1 && !demo) controlsText();
        else if (!enabled) controlState.setText(demo ? s("Demo: Die Steuerung ist deaktiviert.") : s("Verbinde dein Fahrrad, um Licht und Stufe zu steuern."));
        else if (busy) controlState.setText(s("Bluetooth-Vorgang läuft …"));
        else controlsText();
    }
    private void controlsText() {
        Double light=readings.get("1555"),assist=readings.get("1556");
        String l=light==null ? "unbekannt" : light==0 ? "aus" : light==1 ? "an" : "Wert " + light.intValue();
        String a=assist==null ? "unbekannt" : assist==0 ? "Motor aus" : assist==6 ? "Kalibrierung" : assist==7 ? "Diagnose zurücksetzen" : assist==9 ? "Neustart" : "Stufe " + assist.intValue();
        controlState.setText(s("Licht")+": " + s(l) + " · "+s("Unterstützung")+": " + s(a));
        lightOn.setText(light!=null && light==1 ? "✓ "+s("An") : s("An")); lightOff.setText(light!=null && light==0 ? "✓ "+s("Aus") : s("Aus"));
        assistZero.setText(assist!=null && assist==0 ? "✓ "+s("Stufe 0") : s("Stufe 0"));
        assistOne.setText(assist!=null && assist==1 ? "✓ "+s("Stufe 1") : s("Stufe 1")); assistTwo.setText(assist!=null && assist==2 ? "✓ "+s("Stufe 2") : s("Stufe 2"));
    }
    public void onDevices(ArrayList<BleClient.FoundDevice> devices,boolean searching) {
        scanning=searching; scanButton.setText(searching ? "Suche beenden" : "Fahrrad suchen");
        deviceHint.setText(searching ? "Suche läuft · " + devices.size() + " Gerät(e) gefunden" :
            devices.isEmpty() ? "Keine Geräte angezeigt. Optional auch andere BLE-Geräte einblenden." : "Wähle dein Fahrrad:");
        deviceList.removeAllViews();
        if(client.isReady() || client.modernConnected()) return;
        for (BleClient.FoundDevice found:devices) {
            Button b=button(found.name + "\n" + found.device.getAddress() + " · " + found.rssi + " dBm",false);
            b.setEnabled(!app.recording()); b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL); b.setTextSize(12);
            b.setOnClickListener(v -> {
                if(app.recording()) return;
                demo=false; firmwareDetails=""; firmware.setText(""); client.connect(found);
            }); add(deviceList,b,10);
        }
    }
    public void onMetric(String id,double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return;
        if (id.equals("155a") && (value<0 || value>100)) { client.log("Akkustand außerhalb 0–100 % verworfen"); return; }
        readings.put(id,value); lastReading=SystemClock.elapsedRealtime();
        String formatted;
        switch (id) {
            case "155a":
                double km=demo?Double.NaN:app.range(value);
                range.setText(Double.isFinite(km)?String.format(AppLocale.numberLocale(this),"%s · %.0f km",s("Geschätzte Reichweite"),km):
                    s("Reichweite · benötigt eine aufgezeichnete Vergleichsfahrt"));
                battery.setText(String.format(Locale.GERMANY,"%.0f %%",value)); batteryBar.setProgress((int)value); return;
            case "1555": case "1556": controlsText(); return;
            case "1565": formatted=String.format(Locale.GERMANY,"%.1f km/h",value); break;
            case "1566": formatted=String.format(Locale.GERMANY,"%,.1f km",value/1000); break;
            case "155c": formatted=String.format(Locale.GERMANY,"%.1f V",value); break;
            case "155d": formatted=String.format(Locale.GERMANY,"%.1f °C",value); break;
            case "1562": formatted=String.format(Locale.GERMANY,"%.1f A",value); break;
            case "1563": formatted=String.format(Locale.GERMANY,"%.0f W",value); break;
            default: return;
        }
        if (metrics.containsKey(id)) metrics.get(id).setText(formatted);
    }
    void showFirmware(String value) { firmwareDetails=value; firmware.setText(value); }
    public void onMaintenance(String message) {
        maintenanceStatus.setText(message);
        updateControls(client!=null && client.isReady());
    }
    private void showLog() { logText.setText(app.journal.preview()); }
    private void showDemo() {
        if(app.recording()) return;
        client.stopScan(); client.disconnect(true); demo=true;
        stateTitle.setText("DEMO · Beispieldaten"); stateDetail.setText("Vorschau ohne Fahrrad. Die angezeigten Werte sind erfunden.");
        clearReadings();
        onMetric("155a",76); onMetric("1565",0); onMetric("1566",2841600); onMetric("155c",39.4);
        onMetric("155d",22.1); onMetric("1562",0); onMetric("1563",0); onMetric("1555",1); onMetric("1556",1);
        firmware.setText("Demo · kein Fahrrad verbunden"); updateControls(false);
        maintenanceStatus.setText("Demo: Wartungsfunktionen sind deaktiviert.");
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    private void info() {
        new AlertDialog.Builder(this).setTitle("Ampler Local 0.2.7")
            .setMessage("Unabhängige Offline-App für ältere Ampler-Räder. Profile, Werkstattbefunde und Fahrten bleiben auf diesem Handy. Während einer gestarteten Fahrt bleibt Bluetooth auch bei gesperrtem Display verbunden. GPS ist optional. Ohne laufende Fahrt endet die Verbindung beim Verlassen der App.")
            .setPositiveButton("Schließen",null).show();
    }
    void exportDiagnosis(long ride,long date) {
        reportRide=ride; reportSession=app.journal.lastSession(); reportThrough=app.journal.through(); app.journal.flush();
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain").addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_TITLE,(ride>0?"Ampler_Fahrtdiagnose_":"Ampler_Diagnose_")
                +new SimpleDateFormat("yyyyMMdd_HHmm",Locale.ROOT).format(new Date(date))+".txt");
        try { startActivityForResult(i,12); }
        catch (RuntimeException e) { message("Dateiauswahl nicht verfügbar."); }
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==BACKUP) {
            if(result==RESULT_OK && data!=null && data.getData()!=null) writeBackup(data.getData());
            return;
        }
        if(request==RESTORE) {
            if(result==RESULT_OK && data!=null && data.getData()!=null)
                new AlertDialog.Builder(this).setTitle("Sicherung wiederherstellen?")
                    .setMessage("Die vorhandenen lokalen Fahrten, Vorlagen und Einstellungen werden ersetzt.")
                    .setNegativeButton("Abbrechen",null).setPositiveButton("Wiederherstellen",(d,w) -> restoreBackup(data.getData())).show();
            return;
        }
        if (request==PICK_SHARE) {
            if (result==RESULT_OK && data!=null && data.getData()!=null) app.importShare(data.getData());
            return;
        }
        if (request==11 && result==RESULT_OK) begin(pendingLast);
        if (request==34 || request==35 || request==36) { rides.exportResult(result,data); return; }
        if(request==12 && result==RESULT_OK && data!=null && data.getData()!=null)
            writeDiagnosis(data.getData(),reportRide,reportSession,reportThrough);
    }
    void writeDiagnosis(Uri uri,long ride,long session,long through) {
        String fallback=app.journal.preview();
        app.journal.afterFlush(() -> {
            try(OutputStream stream=app.getContentResolver().openOutputStream(uri,"wt")) {
                if(stream==null) throw new IOException("Datei nicht verfügbar");
                try(Writer out=new BufferedWriter(new OutputStreamWriter(stream,StandardCharsets.UTF_8))) {
                    app.journal.writeReport(out,ride,session,through,fallback);
                }
            } catch(Exception e) { runOnUiThread(() -> message("Export fehlgeschlagen: "+e.getMessage())); return; }
            runOnUiThread(() -> message("Diagnoseprotokoll gespeichert."));
        });
    }
    void toolsChanged() {
        if(profiles==null || workshop==null) return;
        profiles.sync(); workshop.sync(); updateControls(client.isReady());
    }
    void rideChanged() {
        if(rides==null) return;
        rides.sync(); updateControls(client.isReady());
        if(readings.containsKey("155a") && !demo) {
            double km=app.range(readings.get("155a"));
            if(Double.isFinite(km)) range.setText(String.format(Locale.GERMANY,"Geschätzte Reichweite · %.0f km",km));
        }
    }
    void bookChanged() { if(tab==3 && workshop!=null) workshop.book(); }
    void showTab(int index) {
        tab=index>=0 && index<pages.length?index:0;
        for(int i=0;i<pages.length;i++) {
            pages[i].setVisibility(i==tab?View.VISIBLE:View.GONE);
            tabs[i].setSelected(i==tab); tabs[i].setTextColor(i==tab?WHITE:GREEN);
            tabs[i].setBackground(shape(i==tab?GREEN:Color.rgb(231,237,225),0));
        }
        if(tab==1) profiles.sync();
        if(tab==2) { rides.sync(); rides.history(); }
        if(tab==3) { workshop.sync(); workshop.book(); }
        scroll.scrollTo(0,0);
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); showTab(i.getIntExtra("tab",tab)); }
    @Override protected void onStart() {
        super.onStart(); app.attach(this); showShares();
        if(tab==2) rides.history(); if(tab==3) { app.reminders(); workshop.book(); }
        handler.removeCallbacks(ageTick); handler.post(ageTick);
    }
    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b); b.putInt("tab",tab); profiles.save(b); rides.save(b);
        b.putLong("reportRide",reportRide); b.putLong("reportSession",reportSession); b.putLong("reportThrough",reportThrough);
    }
    @Override protected void onStop() {
        handler.removeCallbacks(ageTick); app.detach(this,isChangingConfigurations()); super.onStop();
    }
    @Override protected void onDestroy() { handler.removeCallbacksAndMessages(null); super.onDestroy(); }
}

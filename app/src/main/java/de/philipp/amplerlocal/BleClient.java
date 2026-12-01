package de.philipp.amplerlocal;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@SuppressLint("MissingPermission")
@SuppressWarnings("deprecation")
public final class BleClient {
    public interface Listener {
        void onState(String state, String detail, boolean ready);
        void onDevices(ArrayList<FoundDevice> devices, boolean scanning);
        void onMetric(String id, double value);
        void onFirmware(String value);
        void onMaintenance(String message);
        void onLog(String line);
        void onDiagnosticSession();
        void onDiagnosticEnd();
        void onSignalStrength(int rssi);
        void onProfile(byte[] frame,int module);
        void onTools();
        boolean backupProfile(byte[] frame, int module);
        boolean onFaultMask(byte[] mask, boolean beforeClear);
        void onCalibrationConfirmed();
    }
    public static final class FoundDevice {
        public final BluetoothDevice device;
        public final String name;
        public final int rssi;
        final String bikeId;
        final long seenAt;
        FoundDevice(BluetoothDevice device, String name, int rssi, String bikeId) {
            this.bikeId=bikeId; this.seenAt=android.os.SystemClock.elapsedRealtime();
            this.device=device; this.name=name; this.rssi=rssi;
        }
    }
    private final Context context;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final BluetoothAdapter adapter;
    private final SharedPreferences preferences;
    final G1ShareStore shares;
    private String selectedBikeId, scanForId;
    private G1Login g1Login;
    private boolean g1Switching;
    private String g1Detail;
    private final SerialQueue queue;
    private final SerialQueue.Scheduler scheduler;
    private final Map<String, FoundDevice> devices = new LinkedHashMap<>();
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private boolean scanning;
    private boolean showAll;
    private boolean ready;
    private int session;
    private boolean stopped = true;
    private final ConnectionStatus connectionStatus=new ConnectionStatus();
    private BluetoothDevice targetDevice;
    private String targetName;
    private int recoveryAttempt;
    private boolean initializing;
    private boolean firmwareProbeWorked;
    private Integer controllerFirmware;
    private int module = -1;
    private boolean loadingController;
    private long nextControllerProbe;
    private long nextRssi, nextFaultRead;
    private boolean skipRssi, scanSession;
    private byte[] profileFrame, faults;
    private boolean extraBusy, writingProfiles, clearingFaults;
    private int profileRevision;
    private String profileMessage = "Zum Auslesen das Fahrrad verbinden.";
    private String faultMessage = "Noch kein Befund ausgelesen.";
    private String probeMessage = "Noch kein Messwert.";
    private final MaintenanceSession maintenance=new MaintenanceSession();
    private final Runnable endScan = () -> stopScan();
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if(modernConnected && gatt!=null) {
                refresh();
                handler.postDelayed(this,15000);
                return;
            }
            if (!ready || gatt == null || maintenance.busy()) return;
            if (!extraBusy && queue.isIdle()) refresh();
            handler.postDelayed(this, 5000);
        }
    };

    public BleClient(Context context, Listener listener) {
        this.context=context.getApplicationContext(); this.listener=listener;
        BluetoothManager manager=(BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        adapter=manager == null ? null : manager.getAdapter();
        shares=new G1ShareStore(context);
        preferences=context.getSharedPreferences("local_bike",Context.MODE_PRIVATE);
        scheduler=(task,ms) -> {
            handler.postDelayed(task,ms); return () -> handler.removeCallbacks(task);
        };
        queue=new SerialQueue(scheduler, key -> {
            String error="Zeitüberschreitung bei " + key;
            if (maintenance.restartDispatched()) { finishRestart(false,error); return; }
            if (!recoverBootstrap(error)) fail(error + ". Bitte erneut verbinden.");
        },8000,120);
        log("Ampler Local 0.2.6 · Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        log("Lokaler Betrieb · keine Internetberechtigung · kein Konto");
    }
    public boolean available() { return adapter != null; }
    public boolean enabled() {
        try { return adapter != null && adapter.isEnabled(); }
        catch (SecurityException e) { return false; }
    }
    public boolean connecting() { return !stopped && gatt!=null && !ready && !modernConnected; }
    public boolean isReady() { return ready; }
    public boolean maintenanceBusy() { return maintenance.busy() || extraBusy; }
    boolean g1Authorized() { return modernConnected && g1Login!=null && g1Login.authorized(System.currentTimeMillis()); }
    boolean g1CanSwitch() { return g1Authorized() && !g1Switching; }
    public boolean zeroSupported() { return g1CanSwitch() || ready && controllerFirmware != null && controllerFirmware >= 170106; }
    private boolean property(String id,int required) {
        BluetoothGattCharacteristic c=characteristic(Protocol.METRICS,Protocol.uuid(id));
        return c!=null && (c.getProperties() & required)==required;
    }
    public boolean profilesAvailable() { return ready && module>=0 && property("1559",BluetoothGattCharacteristic.PROPERTY_READ); }
    public boolean profilesWritable() { return profilesAvailable() && property("1559",BluetoothGattCharacteristic.PROPERTY_WRITE); }
    public boolean faultsAvailable() { return ready && controllerFirmware!=null && controllerFirmware>=180412
        && property("1564",BluetoothGattCharacteristic.PROPERTY_WRITE) && property("155f",BluetoothGattCharacteristic.PROPERTY_READ); }
    public boolean clearAvailable() { return faultsAvailable() && property("1556",BluetoothGattCharacteristic.PROPERTY_WRITE); }
    public boolean probeAvailable() { return ready && property("1567",BluetoothGattCharacteristic.PROPERTY_READ); }
    public int module() { return module; }
    public int profileRevision() { return profileRevision; }
    public byte[] profile() { return profileFrame==null ? null : profileFrame.clone(); }
    public byte[] faultMask() { return faults==null ? null : faults.clone(); }
    public String profileMessage() { return profileMessage; }
    public String faultMessage() { return faultMessage; }
    public String probeMessage() { return probeMessage; }
    public boolean waitingForCalibrationLed() { return maintenance.waitingForLed(); }
    private boolean maintenanceSupported(MaintenanceSession.Action action) {
        BluetoothGattCharacteristic c=characteristic(Protocol.METRICS,Protocol.uuid("1556"));
        return ready && !maintenanceBusy() && MaintenanceSession.supported(action,controllerFirmware)
            && c!=null && (c.getProperties() & (BluetoothGattCharacteristic.PROPERTY_WRITE | BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE))!=0;
    }
    public boolean canRestart() { return maintenanceSupported(MaintenanceSession.Action.RESTART); }
    public boolean canCalibrate() { return maintenanceSupported(MaintenanceSession.Action.CALIBRATE); }
    public String lastName() { return preferences.getString("name","Mein Ampler"); }
    public String lastAddress() { return preferences.getString("address",null); }
    public void forget() {
        String id=preferences.getString("g1BikeId",null);
        if (id!=null) shares.remove(id);
        preferences.edit().clear().apply();
    }
    public void log(String message) { listener.onLog(message); }
    private void state(String title,String detail) { listener.onState(title,detail,ready); }
    public void scan(boolean all) {
        stopScan(); disconnect(false); showAll=all; devices.clear();
        listener.onDiagnosticSession(); scanSession=true;
        if (!enabled()) { state("Bluetooth fehlt","Bitte Bluetooth einschalten und die Berechtigungen erteilen."); return; }
        try {
            scanner=adapter.getBluetoothLeScanner();
            if (scanner==null) { state("Suche nicht möglich","Bluetooth-Scanner ist nicht verfügbar."); return; }
            scanning=true;
            scanner.startScan(null,new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),scanCallback);
            listener.onDevices(new ArrayList<>(devices.values()),true);
            state("Fahrrad suchen","Rad einschalten und das Handy in die Nähe halten.");
            log("BLE-Suche gestartet" + (all ? " (alle Geräte)" : " (Ampler/Comodule)"));
            handler.postDelayed(endScan,15000);
        } catch (RuntimeException e) {
            scanning=false;
            state("Suche fehlgeschlagen",e.getClass().getSimpleName() + ": " + e.getMessage());
            listener.onDevices(new ArrayList<>(devices.values()),false);
        }
    }
    public void stopScan() {
        scanForId=null;
        handler.removeCallbacks(endScan);
        if (scanning && scanner!=null) {
            try { scanner.stopScan(scanCallback); } catch (RuntimeException ignored) {}
        }
        if (scanning) {
            scanning=false;
            listener.onDevices(new ArrayList<>(devices.values()),false);
            if (gatt==null) state(devices.isEmpty() ? "Kein Fahrrad gefunden" : "Fahrrad auswählen",
                devices.isEmpty() ? "Rad einschalten, andere Fahrrad-Apps schließen und erneut suchen." : "Tippe auf dein Fahrrad, um dich zu verbinden.");
            log("BLE-Suche beendet: " + devices.size() + " Gerät(e)");
        }
    }
    private final ScanCallback scanCallback = new ScanCallback() {
        @Override public void onScanResult(int callbackType, ScanResult result) {
            handler.post(() -> acceptScan(result));
        }
        @Override public void onBatchScanResults(java.util.List<ScanResult> results) {
            handler.post(() -> { for (ScanResult r:results) acceptScan(r); });
        }
        @Override public void onScanFailed(int errorCode) {
            handler.post(() -> { stopScan(); state("Suche fehlgeschlagen","Android BLE-Fehler " + errorCode + ". Kurz warten und erneut suchen."); });
        }
    };
    private void acceptScan(ScanResult result) {
        if (!scanning || result==null || devices.size()>100) return;
        try {
            ScanRecord record=result.getScanRecord();
            String name=record==null ? null : record.getDeviceName();
            if (name==null) name=result.getDevice().getName();
            boolean known=name!=null && name.toLowerCase(Locale.ROOT).contains("ampler");
            String bikeId=null;
            if (record!=null) {
                bikeId=G1Share.advertisedId(record.getManufacturerSpecificData(0x0a00),record.getManufacturerSpecificData(0x020f));
                known |= bikeId!=null;
                known |= record.getManufacturerSpecificData(527)!=null || record.getManufacturerSpecificData(65535)!=null;
                if (record.getServiceUuids()!=null)
                    for (android.os.ParcelUuid uuid:record.getServiceUuids())
                        known |= uuid.getUuid().equals(Protocol.METRICS) || uuid.getUuid().equals(Protocol.SECURITY) || uuid.getUuid().equals(G1Reading.SERVICE);
            }
            if (!known && !showAll) return;
            if (name==null || name.trim().isEmpty()) name="BLE-Gerät";
            FoundDevice found=new FoundDevice(result.getDevice(),name,result.getRssi(),bikeId);
            if (bikeId!=null && bikeId.equals(scanForId)) { connect(found); return; }
            devices.put(found.device.getAddress(),found);
            listener.onDevices(new ArrayList<>(devices.values()),true);
        } catch (SecurityException e) { stopScan(); state("Berechtigung fehlt","Bitte Geräte in der Nähe erlauben."); }
    }
    public void connectLast() {
        String address=lastAddress();
        if (address==null) return;
        String lastId=preferences.getString("g1BikeId",null);
        if (lastId!=null && shares.active(System.currentTimeMillis()).containsKey(lastId)) {
            scan(false);
            if (scanning) scanForId=lastId;
            return;
        }
        try { scanSession=false; connect(adapter.getRemoteDevice(address),lastName()); }
        catch (RuntimeException e) { fail("Gespeichertes Fahrrad nicht erreichbar. Bitte neu suchen."); }
    }
    void connect(FoundDevice found) {
        String id=android.os.SystemClock.elapsedRealtime()-found.seenAt <= 60000 ? found.bikeId : null;
        connect(found.device,found.name,id);
    }
    public void connect(BluetoothDevice device,String name) { connect(device,name,null); }
    private void connect(BluetoothDevice device,String name,String id) {
        if(!scanSession) listener.onDiagnosticSession();
        scanSession=false;
        startConnection(device,name,id,0);
    }
    private void startConnection(BluetoothDevice device,String name,String id,int recovery) {
        stopScan(); disconnect(false); stopped=false;
        selectedBikeId=id; targetDevice=device; targetName=name; recoveryAttempt=recovery;
        initializing=false; firmwareProbeWorked=false;
        final int token=++session;
        try {
            connectionStatus.begin(device.getAddress(),id);
            String progress=recoveryProgress(android.os.SystemClock.elapsedRealtime());
            state("Verbinden",name + " · Bluetooth-Verbindung wird aufgebaut …"+progress);
            log("Verbindung zum gewählten Fahrrad wird aufgebaut"+progress);
            log("Kopplungsstatus " + device.getBondState() + " · Neuaufbau " + recovery);
            gatt=device.connectGatt(context,false,callbacks,BluetoothDevice.TRANSPORT_LE,
                BluetoothDevice.PHY_LE_1M_MASK,handler);
            if (gatt==null) { connectionFailed("Android konnte keine Bluetooth-Verbindung anlegen.",false); return; }
            handler.postDelayed(() -> {
                if (session==token && !ready && !modernConnected && !stopped) connectionFailed("Zeitüberschreitung beim Verbindungsaufbau.",false);
            },60000);
        } catch (RuntimeException e) { connectionFailed("Verbindungsaufbau fehlgeschlagen · " + e.getMessage(),false); }
    }
    private void afterSession(long delay,Runnable work) {
        final int token=session;
        handler.postDelayed(() -> { if (token==session && gatt!=null && !stopped) work.run(); },delay);
    }
    private boolean recoverBootstrap(String reason) {
        if (ready || modernConnected || stopped || gatt==null || recoveryAttempt>=1 || targetDevice==null) return false;
        BluetoothDevice device=targetDevice; String name=targetName, id=selectedBikeId;
        log("Initialisierung fehlgeschlagen: " + reason);
        disconnect(false);
        final int token=session;
        log("Einmaliger frischer Verbindungsaufbau nach 1800 ms");
        state("Erneut verbinden","Bluetooth-Verbindung wird einmal neu aufgebaut …");
        handler.postDelayed(() -> { if (token==session) startConnection(device,name,id,1); },1800);
        return true;
    }
    public void disconnect(boolean announce) {
        boolean hadConnection=gatt!=null;
        ++session; stopped=true; ready=false; modernConnected=false;
        g1Retired.clear(); g1Received=false; g1Login=null; selectedBikeId=null; g1Switching=false; g1Detail=null;
        handler.removeCallbacks(poll); queue.clear();
        maintenance.reset(); controllerFirmware=null; module=-1; loadingController=false; nextControllerProbe=0; extraBusy=false;
        nextRssi=0; nextFaultRead=0; skipRssi=false;
        profileFrame=null; faults=null; profileRevision++;
        profileMessage=writingProfiles?"Verbindung beendet. Profilübernahme unbestätigt.":"Zum Auslesen das Fahrrad verbinden.";
        faultMessage=clearingFaults?"Verbindung beendet. Zurücksetzen unbestätigt.":"Noch kein Befund ausgelesen.";
        writingProfiles=false; clearingFaults=false;
        probeMessage="Noch kein Messwert."; listener.onTools();
        BluetoothGatt old=gatt; gatt=null;
        if (old!=null) {
            try { old.disconnect(); } catch (RuntimeException ignored) {}
            try { old.close(); } catch (RuntimeException ignored) {}
        }
        listener.onMaintenance("Für die Wartungsfunktionen zuerst das Fahrrad verbinden.");
        if (announce) {
            connectionStatus.reset();
            scanSession=false;
            state("Nicht verbunden",hadConnection ? "Verbindung beendet. Dein Fahrrad bleibt gespeichert." : "Wähle dein Fahrrad aus.");
            log("Verbindung beendet");
            listener.onDiagnosticEnd();
        }
    }
    private void fail(String message) {
        fail("Verbindung unterbrochen",message);
    }
    private void fail(String title,String message) {
        log("FEHLER: " + message); disconnect(false); scanSession=false;
        state(title,message); listener.onDiagnosticEnd();
    }
    String recoveryProgress(long now) { return connectionStatus.progress(now); }
    private void connectionFailed(String reason,boolean retryBootstrap) {
        String title=connectionStatus.failed();
        String detail=reason+recoveryProgress(android.os.SystemClock.elapsedRealtime());
        if (retryBootstrap && recoverBootstrap(title+" · "+detail)) return;
        fail(title,detail);
    }
    private boolean modernConnected;
    private final EnumSet<G1Reading> g1Retired=EnumSet.noneOf(G1Reading.class);
    private boolean g1Received;
    boolean modernConnected() { return modernConnected; }
    private void servicesDiscovered() {
        if (gatt==null || initializing) return;
        initializing=true;
        log("GATT-Dienste: " + gatt.getServices().size());
        for (BluetoothGattService service:gatt.getServices()) {
            log("Service " + service.getUuid());
            for (BluetoothGattCharacteristic c:service.getCharacteristics())
                log("  " + c.getUuid() + " Eigenschaften 0x" + Integer.toHexString(c.getProperties()) + " Instanz " + c.getInstanceId());
        }
        if (characteristic(Protocol.SECURITY,Protocol.CHALLENGE)==null || characteristic(Protocol.SECURITY,Protocol.HASH)==null || characteristic(Protocol.SECURITY,Protocol.AUTH)==null) {
            if(gatt.getService(G1Reading.SERVICE)!=null) {
                modernConnected=true;
                rememberBike();
                log("G1-Profil erkannt. Akku, Kilometerstand, Lichtzustand, Unterstützungsstufe und Firmware werden lokal angefragt.");
                listener.onMaintenance("G1 · Die Werkstattfunktionen sind für dieses Profil nicht verfügbar.");
                startG1Share();
                handler.post(poll);
                return;
            }
            fail("Das erwartete alte Comodule-Anmeldeprotokoll fehlt. Die Dienste stehen im Diagnoseprotokoll."); return;
        }
        state("Verbindung prüfen","Normale Geräteinformation wird vor der Anmeldung gelesen …");
        afterSession(600,() -> read(Protocol.DEVICE_INFO,Protocol.FIRMWARE,(ok,value,error) -> {
            firmwareProbeWorked=ok;
            if (ok) {
                String version=Protocol.firmwareText(value);
                log("Firmware-Probe erfolgreich: " + version);
                listener.onFirmware("Bluetooth-Firmware: " + version);
            } else log("Firmware-Probe fehlgeschlagen: " + error);
            state("Anmelden","Lokale Anmeldung am Fahrrad …");
            afterSession(300,() -> authenticate(0));
        }));
    }
    void shareChanged(String bikeId) {
        if (modernConnected && bikeId.equals(selectedBikeId)) disconnect(true);
    }

    private void g1Status(String detail) {
        g1Detail=detail;
        log("G1 · " + detail);
        state("Stellar 2021 verbunden",detail);
    }

    private void startG1Share() {
        if (selectedBikeId==null) {
            g1Status("Lesemodus. Für die QR-Anmeldung das Rad über „Fahrrad suchen“ mit seiner Bluetooth-ID auswählen.");
            return;
        }
        G1Share share;
        try { share=shares.get(selectedBikeId,System.currentTimeMillis()); }
        catch (Exception e) { g1Status("Freigabe auf diesem Handy nicht lesbar. Bitte erneut importieren."); return; }
        if (share==null) { g1Status("Lesemodus. Für dieses Fahrrad fehlt eine gültige QR-Freigabe."); return; }
        G1Login login=new G1Login(share.expires);
        g1Login=login;
        g1Status("Freigabe zugeordnet. Anmeldung am Fahrrad läuft …");
        subscribe(G1Reading.SERVICE,G1Share.AUTH,(ok,unused,error) -> {
            if (login!=g1Login) return;
            if (!ok) { login.deny(); g1Status("Anmeldung nicht möglich. Bluetooth-Benachrichtigung fehlgeschlagen."); return; }
            write(G1Reading.SERVICE,G1Share.AUTH,share.auth,(written,ignored,writeError) -> {
                if (login!=g1Login) return;
                login.written(written);
                if (!written) { g1Status("Fahrrad-Anmeldung konnte nicht übertragen werden."); return; }
                showG1Result(login);
            },() -> {
                login.sent();
                afterSession(8000,() -> {
                    if (login!=g1Login || login.state()!=G1Login.State.WAITING && login.state()!=G1Login.State.SENT) return;
                    login.deny(); g1Status("Keine Anmeldebestätigung vom Fahrrad. Die Werte bleiben lesbar.");
                });
            });
        });
    }

    private void showG1Result(G1Login login) {
        if (login.state()==G1Login.State.ACCEPTED) {
            if (!login.valid(System.currentTimeMillis())) { checkG1Expiry(); return; }
            g1Status("Anmeldung vom Fahrrad bestätigt. Licht und Unterstützung sind bedienbar.");
            afterSession(login.expires-System.currentTimeMillis(),this::checkG1Expiry);
        } else if (login.state()==G1Login.State.DENIED) {
            g1Status("Fahrrad hat die Anmeldung nicht bestätigt. Die Werte bleiben lesbar.");
        }
    }

    private void checkG1Expiry() {
        if (g1Login!=null && g1Login.state()!=G1Login.State.DENIED && !g1Login.valid(System.currentTimeMillis())) {
            g1Login.deny(); g1Status("QR-Freigabe abgelaufen. Bitte eine neue Freigabe importieren.");
        }
    }

    private void authenticate(int attempt) {
        read(Protocol.SECURITY,Protocol.CHALLENGE,(ok,challenge,error) -> {
            if (!ok) {
                String detail=firmwareProbeWorked ? " Normale Firmwaredaten sind lesbar." : " Auch die normale Firmware-Probe war nicht erfolgreich.";
                String message="Anmeldeeingabe konnte nicht gelesen werden: " + error + detail;
                if (!ReadRetry.transientError(error) || !recoverBootstrap(message)) fail(message);
                return;
            }
            byte[] response;
            try { response=Protocol.securityResponse(challenge); }
            catch (IllegalArgumentException e) { fail(e.getMessage()); return; }
            log("Anmeldeeingabe empfangen (" + challenge.length + " Bytes); Antwort lokal berechnet");
            write(Protocol.SECURITY,Protocol.HASH,response,(written,ignored,writeError) -> {
                if (!written) { fail("Anmeldeantwort konnte nicht geschrieben werden: " + writeError); return; }
                read(Protocol.SECURITY,Protocol.AUTH,(accepted,value,authError) -> {
                    if (!accepted) { fail("Anmeldeergebnis konnte nicht gelesen werden: " + authError); return; }
                    if (!Protocol.authenticated(value)) {
                        if (attempt==0) { log("Anmeldung abgelehnt; einmalige Wiederholung"); authenticate(1); }
                        else fail("Fahrrad lehnt die alte Anmeldung ab. Eine andere Controller-Firmware kann einen anderen Schlüssel benötigen.");
                        return;
                    }
                    authenticated();
                });
            });
        });
    }
    private void authenticated() {
        ready=true;
        String name=rememberBike();
        log("Lokale Anmeldung erfolgreich");
        state("Verbunden",name + " · Daten werden direkt vom Fahrrad gelesen.");
        enqueueMetricReads();
        for (String id:Protocol.METRIC_IDS) subscribe(Protocol.METRICS,Protocol.uuid(id));
        if (!firmwareProbeWorked) read(Protocol.DEVICE_INFO,Protocol.FIRMWARE,(ok,value,error) -> {
            if (ok) { String text=Protocol.firmwareText(value); listener.onFirmware("Bluetooth-Firmware: " + text); log("Bluetooth-Firmware: " + text); }
            else log("Firmwareinformation nicht verfügbar: " + error);
        });
        readController();
        handler.removeCallbacks(poll); handler.postDelayed(poll,5000);
    }
    private String rememberBike() {
        String name="Mein Ampler";
        try { if (gatt.getDevice().getName()!=null) name=gatt.getDevice().getName(); } catch (SecurityException ignored) {}
        String address=gatt.getDevice().getAddress();
        SharedPreferences.Editor saved=preferences.edit().putString("address",address).putString("name",name);
        if (modernConnected && selectedBikeId!=null) saved.putString("g1BikeId",selectedBikeId);
        else if (!modernConnected || !address.equals(lastAddress())) saved.remove("g1BikeId");
        saved.apply();
        return name;
    }
    private void readController() {
        if (controllerFirmware!=null || loadingController || maintenanceBusy()
            || android.os.SystemClock.elapsedRealtime()<nextControllerProbe
            || !property("1564",BluetoothGattCharacteristic.PROPERTY_WRITE) || !property("155f",BluetoothGattCharacteristic.PROPERTY_READ)) return;
        loadingController=true;
        nextControllerProbe=android.os.SystemClock.elapsedRealtime()+30000;
        write(Protocol.METRICS,Protocol.REGISTER_ID,new byte[]{(byte)0xfc,(byte)0xfc},(ok,value,error) -> {
            if (!ok) { controllerUnavailable(error); return; }
            read(Protocol.METRICS,Protocol.REGISTER,(got,bytes,readError) -> {
                loadingController=false;
                if (!got) { controllerUnavailable(readError); return; }
                try {
                    controllerFirmware=Protocol.controllerVersion(bytes); module=bytes[5] & 255;
                    String text=Protocol.deviceInfo(bytes); log(text); listener.onFirmware(text);
                    listener.onMaintenance("Controller-Firmware " + controllerFirmware + " · Wartungsfunktionen verfügbar.");
                    if (profilesAvailable()) fetchProfiles(() -> { if (faultsAvailable()) readFaults(); });
                    else if (faultsAvailable()) readFaults();
                    listener.onTools();
                } catch (IllegalArgumentException e) { controllerUnavailable(e.getMessage()); }
            });
        });
    }
    private void controllerUnavailable(String error) {
        loadingController=false;
        log("Controllerinformation nicht verfügbar: "+error);
        listener.onMaintenance("Controllerinformation noch nicht verfügbar. Die App versucht es erneut.");
    }
    public void refresh() {
        if (gatt==null || maintenanceBusy() || !queue.isIdle()) return;
        long now=android.os.SystemClock.elapsedRealtime();
        if (modernConnected) {
            checkG1Expiry();
            readG1Values();
            if (!skipRssi && now>=nextRssi) readSignalStrength(now);
            return;
        }
        if (!ready) return;
        enqueueMetricReads(); readController();
        if(!skipRssi && now>=nextRssi) readSignalStrength(now);
        if(!loadingController && faultsAvailable() && now>=nextFaultRead) readFaults();
    }
    private void readG1Values() {
        for (G1Reading reading:G1Reading.values()) {
            if (g1Retired.contains(reading)) continue;
            BluetoothGattCharacteristic c=characteristic(G1Reading.SERVICE,reading.id);
            if (c==null || (c.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ)==0) {
                retireG1(reading,"kein lesbares Merkmal");
                continue;
            }
            queue.addOptional("R:"+reading.id,() -> gatt!=null && gatt.readCharacteristic(c),(ok,frame,error) -> {
                if (!ok) { retireG1(reading,error); return; }
                try {
                    if (reading==G1Reading.FIRMWARE) {
                        String version=G1Reading.firmware(frame);
                        listener.onFirmware(version);
                        log("G1 Firmware · "+version);
                        g1Retired.add(reading);
                    } else {
                        publishMetric(reading.metricId,reading.metric(frame));
                    }
                    if (!g1Received) {
                        g1Received=true;
                        state("Stellar 2021 verbunden",g1Detail);
                    }
                } catch (IllegalArgumentException e) { retireG1(reading,e.getMessage()); }
            },8000);
        }
    }
    private void retireG1(G1Reading reading,String reason) {
        g1Retired.add(reading);
        log("G1 "+reading.label+" · "+reading.id+" · "+reason);
        if (!g1Received && g1Retired.size()==G1Reading.values().length)
            state("Stellar 2021 verbunden","Keine gültigen Fahrradwerte empfangen. Der Diagnoseexport zeigt den Status je Merkmal.");
    }
    void requestRideDiagnostics() {
        nextRssi=0; nextFaultRead=0;
    }
    private void readSignalStrength(long now) {
        nextRssi=now+15000;
        queue.addOptional("RSSI",() -> gatt!=null && gatt.readRemoteRssi(),(ok,value,error) -> {
            if(ok && value!=null) listener.onSignalStrength(value[0]);
            else {
                // Android cannot identify a late reply. Retire this key until the next connection.
                skipRssi=true; log("RSSI für diese Verbindung nicht verfügbar · "+error);
            }
        },2000);
    }
    private void enqueueMetricReads() {
        for (String id:Protocol.METRIC_IDS) {
            BluetoothGattCharacteristic c=characteristic(Protocol.METRICS,Protocol.uuid(id));
            if (c!=null && (c.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ)!=0)
                read(Protocol.METRICS,c.getUuid(),(ok,value,error) -> {
                    if (ok) metric(c.getUuid(),value); else log("Messwert " + id + ": " + error);
                });
        }
    }
    public void setLight(boolean on) { control("1555",on ? 1 : 0); }
    public void setAssist(int level) {
        if (level!=1 && level!=2 && !(level==0 && zeroSupported())) return;
        control("1556",level);
    }
    private void controlG1(G1Reading reading,int value) {
        checkG1Expiry();
        if (!g1CanSwitch()) return;
        g1Switching=true;
        state("Stellar 2021 verbunden","Schaltbefehl wird übertragen …");
        write(G1Reading.SERVICE,reading.id,new byte[]{(byte)value},(ok,unused,error) -> {
            if (!ok) { g1Switching=false; g1Status("Schaltbefehl fehlgeschlagen. " + error); return; }
            afterSession(100,() -> read(G1Reading.SERVICE,reading.id,(got,bytes,readError) -> {
                g1Switching=false;
                if (got) {
                    try {
                        double actual=reading.metric(bytes);
                        publishMetric(reading.metricId,actual);
                        g1Status(actual==value ? "Schaltzustand vom Fahrrad bestätigt." : "Das Fahrrad meldet einen anderen Schaltzustand.");
                        return;
                    } catch (IllegalArgumentException ignored) {}
                }
                g1Status("Schaltzustand konnte nicht vom Fahrrad zurückgelesen werden.");
            }));
        });
    }
    private void control(String id,int value) {
        if (modernConnected) { controlG1("1555".equals(id) ? G1Reading.LIGHT : G1Reading.ASSIST,value); return; }
        if (!ready || gatt==null || maintenanceBusy()) return;
        UUID uuid=Protocol.uuid(id);
        write(Protocol.METRICS,uuid,new byte[]{(byte)value},(ok,ignored,error) -> {
            if (!ok) { log("Schalten fehlgeschlagen (" + id + "): " + error); state("Verbunden","Schalten fehlgeschlagen: " + error); return; }
            // Read back the actual state rather than treating a write callback as confirmation.
            read(Protocol.METRICS,uuid,(read,bytes,readError) -> {
                if (read && bytes!=null && bytes.length>=1) {
                    metric(uuid,bytes);
                    state("Verbunden",(bytes[0] & 255)==value ? "Schaltzustand vom Fahrrad bestätigt." : "Das Fahrrad meldet einen anderen Schaltzustand.");
                }
                else { log("Schaltzustand konnte nicht bestätigt werden: " + readError); state("Verbunden","Befehl gesendet; Rückmeldung fehlt."); }
            });
        });
    }
    private boolean beginExtra() {
        if (!ready || maintenanceBusy()) return false;
        extraBusy=true; listener.onTools(); return true;
    }
    private void endExtra() { extraBusy=false; listener.onTools(); resumePolling(); }
    public void readProfiles() { fetchProfiles(null); }
    private void fetchProfiles(Runnable next) {
        if (!profilesAvailable() || !beginExtra()) return;
        profileMessage="Profilwerte werden gelesen …"; listener.onTools();
        read(Protocol.METRICS,Protocol.uuid("1559"),(ok,frame,error) -> {
            if (ok && frame!=null && frame.length>=BikeSettings.FIELDS) {
                profileFrame=frame.clone(); profileMessage="Beide Stufen vom Fahrrad gelesen."; profileRevision++;
                listener.onProfile(profileFrame,module);
            } else {
                profileFrame=null; profileRevision++; profileMessage="Profildaten fehlen: " + (ok ? "Antwort zu kurz" : error);
            }
            endExtra(); if (next!=null) next.run();
        });
    }
    public void writeProfiles(String bike,int expectedModule,byte[] expected,byte[] desired) {
        if (!profilesWritable() || !lastAddress().equals(bike) || module!=expectedModule ||
            !BikeSettings.sameFields(profileFrame,expected) || desired==null || desired.length<6 || !beginExtra()) {
            profileMessage="Sitzung oder Profilstand geändert. Bitte erneut auslesen."; listener.onTools(); return;
        }
        writingProfiles=true; profileMessage="Aktuellen Stand vor dem Schreiben prüfen …"; listener.onTools();
        UUID id=Protocol.uuid("1559");
        BikeTransactions.profile(new BikeTransactions.Port() {
            public void read(SerialQueue.Result r) { BleClient.this.read(Protocol.METRICS,id,r); }
            public void write(byte[] data,SerialQueue.Result r) { BleClient.this.write(Protocol.METRICS,id,data,r); }
            public boolean save(byte[] current) { return listener.backupProfile(current,module); }
        },expected.clone(),desired.clone(),(actual,message) -> {
            profileFrame=actual==null?null:actual.clone(); profileRevision++; writingProfiles=false;
            if(profileFrame!=null) listener.onProfile(profileFrame,module);
            profileMessage=message; log(message); endExtra();
        });
    }
    private void fetchMask(SerialQueue.Result result) {
        write(Protocol.METRICS,Protocol.REGISTER_ID,new byte[]{(byte)0xdd,(byte)0xdd},(ok,v,error) -> {
            if (!ok) { result.complete(false,null,error); return; }
            read(Protocol.METRICS,Protocol.REGISTER,(got,frame,readError) -> {
                if (!got) { result.complete(false,null,readError); return; }
                try { result.complete(true,BikeSettings.faultMask(frame),""); }
                catch (IllegalArgumentException e) { result.complete(false,null,e.getMessage()); }
            });
        });
    }
    private void acceptMask(boolean ok,byte[] mask,String error) {
        faults=ok ? mask.clone() : null;
        if (ok) {
            faultMessage=new BikeSettings.FaultReport(mask).summary();
            if (!listener.onFaultMask(mask,false)) faultMessage+=" Lokales Speichern fehlgeschlagen.";
        } else { faultMessage="Diagnose unbestätigt: " + error; log(faultMessage); }
    }
    public void readFaults() {
        if (!faultsAvailable() || !beginExtra()) return;
        nextFaultRead=android.os.SystemClock.elapsedRealtime()+60000;
        faultMessage="Diagnoseregister wird gelesen …"; listener.onTools();
        fetchMask((ok,mask,error) -> { acceptMask(ok,mask,error); endExtra(); });
    }
    public void clearFaults(String bike,byte[] expected) {
        if (!clearAvailable() || !lastAddress().equals(bike) || expected==null || !Arrays.equals(faults,expected)
            || new BikeSettings.FaultReport(expected).known.isEmpty() || !beginExtra()) return;
        clearingFaults=true;
        BikeTransactions.clear(new BikeTransactions.Port() {
            public void read(SerialQueue.Result r) { fetchMask(r); }
            public void write(byte[] command,SerialQueue.Result r) { BleClient.this.write(Protocol.METRICS,Protocol.uuid("1556"),command,r); }
            public boolean save(byte[] mask) { return listener.onFaultMask(mask,true); }
        },expected.clone(),(actual,message) -> {
            clearingFaults=false;
            if (actual==null) { faults=null; faultMessage=message; }
            else { acceptMask(true,actual,""); faultMessage=message+" "+faultMessage; }
            log(faultMessage); endExtra();
        });
    }
    public void readUnknown() {
        if (!probeAvailable() || !beginExtra()) return;
        read(Protocol.METRICS,Protocol.uuid("1567"),(ok,bytes,error) -> {
            probeMessage=ok && bytes!=null ? bytes.length + " Byte · " + Protocol.hex(bytes) : "Lesefehler: " + error;
            log("1567 (unbekannt): " + probeMessage); endExtra();
        });
    }
    public void calibrateSensor() { requestMaintenance(MaintenanceSession.Action.CALIBRATE); }
    public void restartSoftware() { requestMaintenance(MaintenanceSession.Action.RESTART); }
    private void requestMaintenance(MaintenanceSession.Action action) {
        if (!maintenanceSupported(action) || !maintenance.begin(action,controllerFirmware,ready)) {
            listener.onMaintenance("Wartung derzeit nicht verfügbar. Verbindung und Controller-Firmware prüfen."); return;
        }
        handler.removeCallbacks(poll);
        final int token=session;
        String label=action==MaintenanceSession.Action.CALIBRATE ? "Drehmomentsensor-Kalibrierung" : "Software-Neustart";
        log(label + " vom Benutzer angefordert");
        listener.onMaintenance(label + ": Befehl wird einmal gesendet …");
        write(Protocol.METRICS,Protocol.uuid("1556"),MaintenanceSession.command(action),(ok,value,error) -> {
            if (token!=session) return;
            if (!ok) {
                log(label + " nicht bestätigt: " + error);
                maintenance.reset();
                listener.onMaintenance(label + " wurde nicht bestätigt. Status am Rad prüfen. " + error);
                resumePolling(); return;
            }
            log(label + ": Schreibzugriff bestätigt");
            if (action==MaintenanceSession.Action.RESTART) finishRestart(true,"");
            else {
                maintenance.acknowledged();
                listener.onMaintenance("Kalibrierung angefordert. Pedale entlastet lassen. Erst bei grüner LED am Rad den Abschluss bestätigen.");
            }
        },() -> {
            maintenance.dispatched(); log(label + ": Bluetooth-Schreibzugriff gestartet");
        });
    }
    public void finishCalibration() {
        if (!ready || !maintenance.finishCalibration()) return;
        listener.onCalibrationConfirmed();
        log("Benutzer bestätigt grüne LED nach Drehmomentsensor-Kalibrierung");
        listener.onMaintenance("Kalibrierung anhand der grünen LED von dir bestätigt.");
        resumePolling();
    }
    private void resumePolling() {
        handler.removeCallbacks(poll);
        if (ready && !maintenance.busy()) handler.postDelayed(poll,300);
    }
    private void finishRestart(boolean acknowledged,String detail) {
        log(acknowledged ? "Neustartbefehl übertragen; Verbindung wird beendet" : "Verbindung während Neustart beendet, ohne abschließende Schreibbestätigung: " + detail);
        disconnect(false);
        state(acknowledged ? "Neustart angefordert" : "Neustart nicht bestätigt",
            (acknowledged ? "" : "Die Verbindung endete vor der Bestätigung. ") + "Fahrrad am Powerknopf wieder einschalten und anschließend erneut verbinden.");
        listener.onDiagnosticEnd();
    }
    private BluetoothGattCharacteristic characteristic(UUID service,UUID id) {
        if (gatt==null) return null;
        BluetoothGattService s=gatt.getService(service);
        return s==null ? null : s.getCharacteristic(id);
    }
    private void read(UUID service,UUID id,SerialQueue.Result result) {
        final int token=session;
        ReadRetry.run(scheduler,() -> token==session && gatt!=null && !stopped && !maintenance.busy(),
            outcome -> queue.add("R:"+id,() -> {
                BluetoothGattCharacteristic c=characteristic(service,id);
                if (c==null) { log("Lesewert fehlt: " + id); return false; }
                try {
                    boolean started=gatt.readCharacteristic(c);
                    log("Lesen " + id + " · gestartet=" + started);
                    return started;
                } catch (RuntimeException e) { log("Lesen " + id + " · " + e.getClass().getSimpleName()); return false; }
            },outcome),
            (number,error) -> log("Lesen " + id + " · " + error + " · Wiederholung " + number + "/2"),result);
    }
    private void write(UUID service,UUID id,byte[] value,SerialQueue.Result result) {
        write(service,id,value,result,null);
    }
    private void write(UUID service,UUID id,byte[] value,SerialQueue.Result result,Runnable onStarted) {
        byte[] copy=Arrays.copyOf(value,value.length);
        queue.add("W:"+id,() -> {
            if (G1Reading.SERVICE.equals(service)) {
                if (G1Share.AUTH.equals(id)) {
                    if (g1Login==null || g1Login.state()!=G1Login.State.SUBSCRIBING || !g1Login.valid(System.currentTimeMillis())) return false;
                } else if (!g1Authorized()) return false;
            }
            BluetoothGattCharacteristic c=characteristic(service,id);
            if (c==null) return false;
            int type;
            if ((c.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE)!=0)
                type=BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
            else if ((c.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)!=0)
                type=BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;
            else return false;
            // Auth is checked through AUTH; control state is always read back separately.
            boolean started;
            if (Build.VERSION.SDK_INT>=33) started=gatt.writeCharacteristic(c,copy,type)==BluetoothStatusCodes.SUCCESS;
            else { c.setWriteType(type); c.setValue(copy); started=gatt.writeCharacteristic(c); }
            if (started && onStarted!=null) onStarted.run();
            return started;
        },result);
    }
    private void subscribe(UUID service,UUID id) {
        subscribe(service,id,(ok,bytes,error) -> { if (!ok) log("Live-Meldungen für " + id + " nicht verfügbar; regelmäßiges Lesen bleibt aktiv."); });
    }
    private void subscribe(UUID service,UUID id,SerialQueue.Result result) {
        BluetoothGattCharacteristic c=characteristic(service,id);
        if (c==null) { result.complete(false,null,"Merkmal fehlt"); return; }
        boolean notify=(c.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY)!=0;
        boolean indicate=(c.getProperties() & BluetoothGattCharacteristic.PROPERTY_INDICATE)!=0;
        if ((!notify && !indicate) || c.getDescriptor(Protocol.CCCD)==null) { result.complete(false,null,"Benachrichtigungen fehlen"); return; }
        byte[] value=notify ? BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE : BluetoothGattDescriptor.ENABLE_INDICATION_VALUE;
        queue.add("D:"+id,() -> {
            BluetoothGattCharacteristic current=characteristic(service,id);
            if (current==null || !gatt.setCharacteristicNotification(current,true)) return false;
            BluetoothGattDescriptor descriptor=current.getDescriptor(Protocol.CCCD);
            if (descriptor==null) return false;
            if (Build.VERSION.SDK_INT>=33) return gatt.writeDescriptor(descriptor,value)==BluetoothStatusCodes.SUCCESS;
            descriptor.setValue(value); return gatt.writeDescriptor(descriptor);
        },result);
    }
    private void metric(UUID uuid,byte[] bytes) {
        if (!ready) return;
        for (String id:Protocol.METRIC_IDS) if (uuid.equals(Protocol.uuid(id))) {
            try { publishMetric(id,Protocol.metric(id,bytes)); }
            catch (IllegalArgumentException e) { log("Messwert " + id + " verworfen: " + e.getMessage()); }
            return;
        }
    }
    private void publishMetric(String id,double value) {
        if (Double.isFinite(value) && (!id.equals("155a") || RideMath.charge(value)))
            connectionStatus.measured(android.os.SystemClock.elapsedRealtime());
        listener.onMetric(id,value);
    }
    private String statusError(int status) { return status==0 ? "" : "GATT-Status " + status; }
    private final BluetoothGattCallback callbacks=new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt source,int status,int newState) {
            handler.post(() -> {
                if (source!=gatt) return;
                log("Verbindungsstatus " + newState + " · GATT " + status);
                if (maintenance.restartDispatched() && (newState==BluetoothProfile.STATE_DISCONNECTED || status!=BluetoothGatt.GATT_SUCCESS)) {
                    finishRestart(false,"GATT " + status); return;
                }
                if (status!=BluetoothGatt.GATT_SUCCESS) {
                    String reason=status==8 || status==147 ? "Bluetooth-Zeitüberschreitung" : "Bluetooth-Fehler";
                    connectionFailed(reason+" (GATT "+status+")",status==133);
                    return;
                }
                if (newState==BluetoothProfile.STATE_CONNECTED) {
                    connectionStatus.connected();
                    state("Dienste lesen","Bluetooth verbunden · kurze Initialisierungspause …");
                    log("Dienstabfrage nach 1000 ms Stabilisierungszeit");
                    afterSession(1000,() -> {
                        if (!source.discoverServices() && !recoverBootstrap("Dienstabfrage konnte nicht gestartet werden"))
                            fail("Bluetooth-Dienste konnten nicht abgefragt werden.");
                    });
                } else if (newState==BluetoothProfile.STATE_DISCONNECTED) {
                    connectionFailed("Bluetooth-Verbindung beendet (GATT 0).",false);
                }
            });
        }
        @Override public void onServicesDiscovered(BluetoothGatt source,int status) {
            handler.post(() -> {
                if (source!=gatt) return;
                if (status==0) servicesDiscovered();
                else if (status!=133 || !recoverBootstrap("Dienstabfrage: GATT-Status " + status))
                    fail("Dienstabfrage fehlgeschlagen: " + status);
            });
        }
        @Override public void onCharacteristicRead(BluetoothGatt source,BluetoothGattCharacteristic c,int status) {
            if (Build.VERSION.SDK_INT<33) receivedRead(source,c,c.getValue(),status);
        }
        @Override public void onCharacteristicRead(BluetoothGatt source,BluetoothGattCharacteristic c,byte[] value,int status) {
            receivedRead(source,c,value,status);
        }
        private void receivedRead(BluetoothGatt source,BluetoothGattCharacteristic c,byte[] value,int status) {
            byte[] copy=value==null ? null : value.clone(); UUID uuid=c.getUuid();
            handler.post(() -> {
                if (source!=gatt) return;
                log("Leserückmeldung " + uuid + " · Status " + status + " · " + (copy==null ? 0 : copy.length) + " Bytes");
                queue.finish("R:"+uuid,status==0,copy,statusError(status));
            });
        }
        @Override public void onMtuChanged(BluetoothGatt source,int mtu,int status) {
            handler.post(() -> { if (source==gatt) log("MTU " + mtu + " · Status " + status); });
        }
        @Override public void onReadRemoteRssi(BluetoothGatt source,int rssi,int status) {
            handler.post(() -> {
                if(source!=gatt) return;
                boolean valid=status==BluetoothGatt.GATT_SUCCESS && rssi>=-127 && rssi<=20;
                queue.finish("RSSI",valid,valid?new byte[]{(byte)rssi}:null,status==0?"ungültiger Signalwert":statusError(status));
            });
        }
        @Override public void onCharacteristicWrite(BluetoothGatt source,BluetoothGattCharacteristic c,int status) {
            UUID uuid=c.getUuid();
            handler.post(() -> { if (source==gatt) queue.finish("W:"+uuid,status==0,null,statusError(status)); });
        }
        @Override public void onDescriptorWrite(BluetoothGatt source,BluetoothGattDescriptor d,int status) {
            UUID uuid=d.getCharacteristic().getUuid();
            handler.post(() -> { if (source==gatt) queue.finish("D:"+uuid,status==0,null,statusError(status)); });
        }
        @Override public void onCharacteristicChanged(BluetoothGatt source,BluetoothGattCharacteristic c) {
            if (Build.VERSION.SDK_INT<33) receivedNotification(source,c,c.getValue());
        }
        @Override public void onCharacteristicChanged(BluetoothGatt source,BluetoothGattCharacteristic c,byte[] value) {
            receivedNotification(source,c,value);
        }
        private void receivedNotification(BluetoothGatt source,BluetoothGattCharacteristic c,byte[] value) {
            byte[] copy=value==null ? null : value.clone(); UUID uuid=c.getUuid();
            handler.post(() -> {
                if (source!=gatt) return;
                if (modernConnected && G1Share.AUTH.equals(uuid)) {
                    if (g1Login==null) return;
                    G1Login.State before=g1Login.state();
                    g1Login.reply(G1Share.accepted(copy));
                    if (before!=g1Login.state()) showG1Result(g1Login);
                } else metric(uuid,copy);
            });
        }
    };
}

package de.philipp.amplerlocal;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.IOException;
import java.io.Writer;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import java.util.regex.Matcher;

/** The foreground owns event order. SQLite writes are batched on one background thread. */
final class DiagnosticJournal {
    enum Signal {
        CHARGE("Akkustand","%"), SPEED("Geschwindigkeit","km/h"), ODO("Gesamtstrecke","m"),
        VOLTAGE("Spannung","V"), CURRENT("Strom","A"), POWER("Leistung","W"), TEMP("Temperatur","°C"),
        LIGHT("Licht",""), ASSIST("Unterstützung",""), RSSI("Bluetooth-RSSI","dBm"),
        DROP("Spannungsabfall bei Beschleunigung","V"), FAULT("Controller-Fehlerbits","Bits"),
        PROFILE("Fahrprofil",""), LINK("Verbindung",""), TRANSPORT("Bluetooth",""), RIDE("Fahrt","");
        final String label, unit;
        Signal(String label,String unit) { this.label=label; this.unit=unit; }
        static Signal metric(String id) {
            switch(id) {
                case "155a": return CHARGE; case "1565": return SPEED; case "1566": return ODO;
                case "155c": return VOLTAGE; case "1562": return CURRENT; case "1563": return POWER;
                case "155d": return TEMP; case "1555": return LIGHT; case "1556": return ASSIST;
                default: return null;
            }
        }
    }
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm:ss.SSS",Locale.ROOT).withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter STAMP=DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSXXX",Locale.ROOT).withZone(ZoneId.systemDefault());
    private static final Pattern ADDRESS=Pattern.compile("(?i)\\b(?:[0-9a-f]{2}:){5}[0-9a-f]{2}\\b");
    private static final Pattern RAW_MASK=Pattern.compile("\\bMaske ([A-Fa-f0-9]{16})\\b");
    private final BikeStore store;
    private final SharedPreferences trouble;
    private final ExecutorService writer=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable drain=this::flush;
    private final ArrayDeque<String> preview=new ArrayDeque<>();
    private ArrayList<Event> pending=new ArrayList<>();
    private long session, lastSession, ride, sequence;

    private static final class Event {
        final long id, session, ride, wall, elapsed;
        final Signal signal;
        final double value;
        final String note;
        Event(long id,long session,long ride,long wall,long elapsed,Signal signal,double value,String note) {
            this.id=id; this.session=session; this.ride=ride; this.wall=wall; this.elapsed=elapsed;
            this.signal=signal; this.value=value; this.note=note;
        }
    }
    DiagnosticJournal(Context context,BikeStore store) {
        this.store=store;
        trouble=context.getSharedPreferences("diagnoseluecken",Context.MODE_PRIVATE);
        try(Cursor c=store.getReadableDatabase().rawQuery("SELECT (SELECT MAX(session) FROM diagnostics),MAX(id) FROM diagnostics",null)) {
            c.moveToFirst(); lastSession=c.getLong(0); sequence=c.getLong(1);
        }
    }
    long lastSession() { return lastSession; }
    long through() { return sequence; }
    void beginSession() {
        if(ride>0 && session>0) return; // Reconnects during a ride belong to the same recording.
        if(session>0) note(Signal.LINK,"Sitzung durch neue Auswahl beendet");
        flush();
        session=++lastSession;
        final long oldest=session-2;
        writer.execute(() -> {
            try { store.getWritableDatabase().delete("diagnostics","session<? AND ride IS NULL",new String[]{Long.toString(oldest)}); }
            catch (RuntimeException ignored) { /* Pruning can be retried at the next session. */ }
        });
        preview.clear();
        note(Signal.LINK,"Diagnosesitzung begonnen · Android "+android.os.Build.VERSION.RELEASE);
    }
    void endConnection() {
        flush();
        if(ride==0) session=0;
    }
    void beginRide(long id) {
        if(session==0) beginSession();
        ride=id; note(Signal.RIDE,"Aufzeichnung begonnen"); flush();
    }
    void endRide(String status) {
        if(ride<=0) return;
        note(Signal.RIDE,"Aufzeichnung "+status); ride=0; flush();
    }
    static String number(double value) {
        return Double.isFinite(value)?BigDecimal.valueOf(value).setScale(4,RoundingMode.HALF_UP).stripTrailingZeros().toPlainString():"";
    }
    private static String lineText(String s) {
        String line=s.replace('\t',' ').replace('\r',' ').replace('\n',' ');
        return line.indexOf(':')<0?line:ADDRESS.matcher(line).replaceAll("[Geräteadresse]");
    }
    void note(Signal signal,String note) { add(signal,Double.NaN,note,SystemClock.elapsedRealtime()); }
    void add(Signal signal,double value,String detail,long elapsed) {
        String note=lineText(detail);
        long wall=System.currentTimeMillis();
        String text=signal.label+(Double.isFinite(value)?" "+number(value)+" "+signal.unit:"")+(note.isEmpty()?"":" · "+note);
        if(preview.size()==40) preview.removeFirst();
        preview.addLast(CLOCK.format(Instant.ofEpochMilli(wall))+"  "+text);
        if(session==0) return;
        pending.add(new Event(++sequence,session,ride,wall,elapsed,signal,value,note));
        if(pending.size()==1) main.postDelayed(drain,750);
        if(pending.size()>=48) flush();
    }
    String preview() { return String.join("\n",preview); }
    void flush() {
        main.removeCallbacks(drain);
        if(pending.isEmpty()) return;
        ArrayList<Event> batch=pending; pending=new ArrayList<>();
        writer.execute(() -> persist(batch));
    }
    private void persist(ArrayList<Event> batch) {
        try {
            SQLiteDatabase db=store.getWritableDatabase();
            db.beginTransactionNonExclusive();
            try(SQLiteStatement insert=db.compileStatement("INSERT INTO diagnostics(id,session,ride,wall,elapsed,signal,value,note) VALUES(?,?,?,?,?,?,?,?)")) {
                for(Event e:batch) {
                    insert.clearBindings(); insert.bindLong(1,e.id); insert.bindLong(2,e.session);
                    if(e.ride>0) insert.bindLong(3,e.ride);
                    insert.bindLong(4,e.wall); insert.bindLong(5,e.elapsed); insert.bindString(6,e.signal.name());
                    if(Double.isFinite(e.value)) insert.bindDouble(7,e.value);
                    insert.bindString(8,e.note); insert.executeInsert();
                }
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        } catch(RuntimeException e) {
            SharedPreferences.Editor flags=trouble.edit();
            for(Event event:batch) {
                flags.putBoolean("s"+event.session,true);
                if(event.ride>0) flags.putBoolean("r"+event.ride,true);
            }
            flags.apply();
        }
    }
    /** Wait for earlier writes, then release the writer so a slow document provider cannot stall recording. */
    void afterFlush(Runnable report) {
        flush(); writer.execute(() -> new Thread(report,"Fahrtdiagnose-Export").start());
    }
    private static String filter(long ride) { return (ride>0?"ride":"session")+"=? AND id<=?"; }
    private static String[] args(long ride,long session,long through) {
        return new String[]{Long.toString(ride>0?ride:session),Long.toString(through)};
    }
    private String faultSummary(long ride,long session,long through) {
        int reads=0, undecoded=0, known=0, unknown=0;
        String sql="SELECT note,COUNT(*) FROM diagnostics WHERE "+filter(ride)+" AND signal='FAULT' AND value IS NOT NULL GROUP BY note";
        try(Cursor c=store.getReadableDatabase().rawQuery(sql,args(ride,session,through))) {
            while(c.moveToNext()) {
                int count=c.getInt(1);
                reads+=count;
                Matcher found=RAW_MASK.matcher(c.getString(0));
                if(!found.find()) { undecoded+=count; continue; }
                String hex=found.group(1);
                byte[] mask=new byte[8];
                for(int i=0;i<mask.length;i++) mask[i]=(byte)Integer.parseInt(hex.substring(2*i,2*i+2),16);
                BikeSettings.FaultReport report=new BikeSettings.FaultReport(mask);
                known=Math.max(known,report.known.size()); unknown=Math.max(unknown,report.unknown.size());
            }
        }
        String result=reads+(reads==1?" Abfrage":" Abfragen");
        if(reads>undecoded) result+=(reads-undecoded>1?" · Höchstwerte je Abfrage · ":" · ")+BikeSettings.FaultReport.counts(known,unknown);
        if(undecoded>0) result+=" · ohne auswertbare Rohmaske "+undecoded;
        return result;
    }
    String summary(long ride,long session,long through) {
        StringBuilder text=new StringBuilder();
        boolean rssi=false, mask=false, drop=false;
        String query="SELECT signal,COUNT(value),MIN(value),MAX(value) FROM diagnostics WHERE "+filter(ride)
            +" AND signal IN ('VOLTAGE','CURRENT','POWER','TEMP','RSSI','DROP','FAULT') GROUP BY signal ORDER BY MIN(id)";
        try(Cursor c=store.getReadableDatabase().rawQuery(query,args(ride,session,through))) {
            while(c.moveToNext()) {
                Signal signal=Signal.valueOf(c.getString(0));
                if(c.getInt(1)==0) continue;
                text.append(signal.label).append(" · ");
                if(signal==Signal.RSSI) rssi=true;
                if(signal==Signal.FAULT) {
                    mask=true;
                    text.append(faultSummary(ride,session,through));
                } else if(signal==Signal.DROP) {
                    drop=true;
                    text.append("größter beobachteter Abfall ").append(number(c.getDouble(3))).append(" V");
                }
                else text.append(number(c.getDouble(2))).append(" bis ").append(number(c.getDouble(3))).append(' ').append(signal.unit);
                text.append('\n');
            }
        }
        if(ride>0 && text.length()==0) {
            try(Cursor c=store.getReadableDatabase().rawQuery("SELECT 1 FROM diagnostics WHERE "+filter(ride)+" LIMIT 1",args(ride,session,through))) {
                if(!c.moveToFirst()) return "Kein Ereignisprotokoll vorhanden. Der Export enthält die verfügbaren Fahrtenbuch-Stichproben.";
            }
        }
        if(!rssi) text.append("Bluetooth-RSSI · keine Messung\n");
        if(!mask) text.append("Controller-Fehlerbits · kein bestätigter Abruf\n");
        if(!drop) text.append("Spannungsabfall bei Beschleunigung · kein Abfall nach den Messkriterien erfasst\n");
        return text.toString();
    }
    void writeReport(Writer out,long ride,long session,long through,String fallback) throws IOException {
        out.write("Ampler Local 0.2.6 · "+(ride>0?"Fahrtdiagnose "+ride:"Verbindungsdiagnose")+"\n");
        if(trouble.getBoolean((ride>0?"r"+ride:"s"+session),false))
            out.write("Aufzeichnung mit Lücken: Mindestens ein Schreibvorgang ist fehlgeschlagen.\n");
        if(ride>0) {
            BikeStore.Ride saved=store.ride(ride);
            if(saved==null) throw new IOException("Fahrt fehlt.");
            out.write("Beginn "+STAMP.format(Instant.ofEpochMilli(saved.start))+" · letzter Stand "+STAMP.format(Instant.ofEpochMilli(saved.end))
                +" · "+saved.status+(saved.gaps?" · Messlücken":"")+"\n");
            out.write(store.coverage(saved,through).summary()+"\n");
            if(saved.socChange!=RideMath.SOC_STABLE) out.write(RideMath.socNote(saved.socChange)+"\n");
        }
        if(ride<=0 && session==0) { out.write("Bisherige Meldungen vor Verbindungsbeginn\n"+fallback+"\n"); return; }
        String sql="SELECT wall,elapsed,signal,value,note FROM diagnostics WHERE "+filter(ride)+" ORDER BY id";
        try(Cursor c=store.getReadableDatabase().rawQuery(sql,args(ride,session,through))) {
            if(!c.moveToFirst()) {
                if(ride>0) { writeLegacy(out,ride); return; }
                throw new IOException("Für diese Verbindung sind keine gespeicherten Ereignisse verfügbar.");
            }
            out.write(summary(ride,session,through));
            out.write("Spannungsabfall: Vergleich zweier Messgruppen innerhalb von 15 s, von höchstens 1 A auf mindestens 3 A bei mindestens 2 km/h Geschwindigkeitszunahme. Zeitversatz je Gruppe höchstens 2 s. Kurze Spitzen können zwischen Messungen liegen.\n");
            out.write("\nZeit\tSeit_Beginn_ms\tSignal\tWert\tEinheit\tHinweis\n");
            long first=c.getLong(1); int count=0;
            do {
                Signal signal=Signal.valueOf(c.getString(2));
                out.write(STAMP.format(Instant.ofEpochMilli(c.getLong(0)))+"\t"+(c.getLong(1)-first)+"\t"+signal.label+"\t"
                    +number(BikeStore.decimal(c,3))+"\t"+signal.unit+"\t"+c.getString(4)+"\n");
                count++;
            } while(c.moveToNext());
            out.write("\n"+count+" Ereignisse\n");
        }
    }
    private void writeLegacy(Writer out,long ride) throws IOException {
        out.write("Für diese Fahrt liegt kein Ereignisprotokoll vor. Gespeicherte Fahrtenbuch-Stichproben folgen.\n");
        out.write("Zeit\tAbschnitt\tStrecke_m\tTempo_kmh\tLeistung_W\tSpannung_V\tStrom_A\tStufe\tAkku_Prozent\n");
        try(Cursor c=store.getReadableDatabase().rawQuery("SELECT time,segment,meters,speed,watts,volts,amps,assist,soc FROM samples WHERE ride=? ORDER BY rowid",new String[]{Long.toString(ride)})) {
            while(c.moveToNext()) {
                out.write(STAMP.format(Instant.ofEpochMilli(c.getLong(0))));
                for(int i=1;i<c.getColumnCount();i++) out.write("\t"+number(BikeStore.decimal(c,i)));
                out.write('\n');
            }
        }
    }
}

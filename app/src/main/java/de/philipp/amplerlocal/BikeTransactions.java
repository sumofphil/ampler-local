package de.philipp.amplerlocal;

import java.util.Arrays;

/** User-initiated peripheral changes. The transport serializes operations and discards old-session callbacks. */
final class BikeTransactions {
    interface Port {
        void read(SerialQueue.Result result);
        boolean save(byte[] current);
        void write(byte[] command,SerialQueue.Result result);
    }
    interface Done { void finish(byte[] actual,String message); }

    static void profile(Port port,byte[] expected,byte[] desired,Done done) {
        port.read((ok,current,error) -> {
            if (!ok || current==null || current.length<6) { done.finish(null,"Abgebrochen: aktueller Stand nicht lesbar."); return; }
            if (!BikeSettings.sameFields(expected,current)) { done.finish(current,"Werte am Rad geändert. Bitte erneut vergleichen."); return; }
            if (BikeSettings.sameFields(desired,current)) { done.finish(current,"Diese Einstellungen sind bereits am Rad bestätigt."); return; }
            byte[] outgoing=current.clone();
            System.arraycopy(desired,0,outgoing,0,6);
            if (!port.save(current.clone())) { done.finish(current,"Sicherung fehlgeschlagen. Übertragung abgebrochen."); return; }
            port.write(outgoing,(sent,ignored,writeError) -> verifyProfile(port,outgoing,done));
        });
    }
    private static void verifyProfile(Port port,byte[] expected,Done done) {
        port.read((ok,actual,error) -> {
            if (!ok || actual==null || actual.length<6) { done.finish(null,"Übernahme unbestätigt. Bitte erneut auslesen."); return; }
            done.finish(actual,BikeSettings.sameFields(actual,expected)
                ?"Beide Stufen am Fahrrad bestätigt. Der vorherige Stand wurde gesichert."
                :"Abweichender Rücklesewert. Angezeigt wird der tatsächliche Stand am Rad.");
        });
    }
    static void clear(Port port,byte[] expected,Done done) {
        port.read((ok,mask,error) -> {
            if (!ok || mask==null || mask.length!=8) { done.finish(null,"Abgebrochen: Befund nicht lesbar."); return; }
            if (!Arrays.equals(expected,mask)) {
                done.finish(mask,"Befund geändert. Zurücksetzen abgebrochen."); return;
            }
            if (new BikeSettings.FaultReport(mask).known.isEmpty()) {
                done.finish(mask,"Kein bekanntes Fehlerbit zum Zurücksetzen."); return;
            }
            if (!port.save(mask.clone())) { done.finish(mask,"Sicherung fehlgeschlagen. Zurücksetzen abgebrochen."); return; }
            port.write(new byte[]{7},(sent,ignored,writeError) -> port.read((got,actual,readError) -> {
                if (!got || actual==null || actual.length!=8) { done.finish(null,"Zurücksetzen unbestätigt. Bitte erneut auslesen."); return; }
                done.finish(actual,sent?"Zurücksetzen angefordert.":"Schreibbestätigung fehlt.");
            }));
        });
    }
}

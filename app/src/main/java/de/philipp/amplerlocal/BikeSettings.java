package de.philipp.amplerlocal;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Field order and scaling used by the Ampler configuration and its module-specific override. */
final class BikeSettings {
    static final int FIELDS = 6;
    static final String[] LABELS = {"Unterstützung bis", "Leistungsgrenze", "Unterstützungsfaktor"};
    static final String[] UNITS = {"km/h", "W", "%"};

    private static final int[] MIN={10,100,50}, MAX_127={25,250,150}, MAX_LEGACY={35,350,150};
    private static final double[] FACTOR_127={.059,.588,.392}, FACTOR_LEGACY={.098,.98,.392};
    static int min(int index) {
        return MIN[index % 3];
    }
    static int max(int index, int module) {
        checkModule(module);
        return (module >= 127 ? MAX_127 : MAX_LEGACY)[index % 3];
    }
    private static double factor(int index, int module) {
        return (module >= 127 ? FACTOR_127 : FACTOR_LEGACY)[index % 3];
    }
    private static void checkModule(int module) {
        if (module < 0 || module > 255) throw new IllegalArgumentException("Modultyp unbekannt");
    }
    static int[] decode(byte[] raw, int module) {
        checkModule(module);
        if (raw == null || raw.length < FIELDS) throw new IllegalArgumentException("Profildaten zu kurz");
        int[] values = new int[FIELDS];
        for (int i = 0; i < FIELDS; i++) values[i] = min(i) + (int)Math.round((raw[i] & 255) * factor(i, module));
        return values;
    }
    static byte[] encode(byte[] original, int[] values, int module) {
        int[] previous = decode(original, module);
        if (values == null || values.length != FIELDS) throw new IllegalArgumentException("Sechs Profilwerte erforderlich");
        byte[] result = original.clone();
        for (int i = 0; i < FIELDS; i++) {
            if (values[i] < min(i) || values[i] > max(i, module)) throw new IllegalArgumentException("Profilwert außerhalb des Modulbereichs");
            if (values[i] != previous[i]) result[i] = (byte)Math.round((values[i] - min(i)) / factor(i, module));
        }
        return result;
    }
    static boolean sameFields(byte[] a, byte[] b) {
        return a != null && b != null && a.length >= FIELDS && b.length >= FIELDS
            && Arrays.equals(Arrays.copyOf(a, FIELDS), Arrays.copyOf(b, FIELDS));
    }
    static byte[] faultMask(byte[] frame) {
        if (frame == null || frame.length != 10 || frame[0] != (byte)0xdd || frame[1] != (byte)0xdd)
            throw new IllegalArgumentException("Unerwartete Antwort auf das Diagnoseregister");
        return Arrays.copyOfRange(frame, 2, 10);
    }
    private static final String[] FAULTS = {
        "Kurzzeitige Unterspannung am Controller", "Dynamischer Controller-Selbsttest fehlgeschlagen",
        "Interner Controllerfehler", "Kurzzeitige Übertemperatur am Controller",
        "Spannung des Drehmomentsensors außerhalb des Bereichs", "Übertemperatur am Motor",
        "Kurzzeitiger Motorüberstrom", "Zeitüberschreitung der Kommunikation", "Controllerfehler",
        "Akku-Unterspannung", "Motor-Hallsensor gestört oder Motorkabel getrennt", "Controller-Übertemperatur",
        "Überstrom am Stromsensor", "Stromsensorfehler", "Motorüberstrom", "Akku-Überspannung"
    };
    private static final String[] HIGH_FAULTS = {"Überlast der Beleuchtung", "Fehler der Spannungsskalierung",
        "Fehler der Stromskalierung", "Prüfsummenfehler der Parameter"};
    static final class FaultReport {
        final List<String> known=new ArrayList<>(), unknown=new ArrayList<>();
        FaultReport(byte[] mask) {
            if (mask==null || mask.length!=8) throw new IllegalArgumentException("Ungültige Diagnosemaske");
            // The manufacturer numbers the most significant bit of the first payload byte as zero.
            for (int bit=0;bit<64;bit++) {
                if ((mask[bit/8] & (0x80 >>> (bit%8)))==0) continue;
                if (bit<16) known.add(bit+" · "+FAULTS[bit]);
                else if (bit>=28 && bit<=31) known.add(bit+" · "+HIGH_FAULTS[bit-28]);
                else unknown.add(String.valueOf(bit));
            }
        }
        static String counts(int known,int unknown) {
            String faults=known==0?"Kein bekanntes Fehlerbit gesetzt":known==1?"1 bekanntes Fehlerbit gesetzt":known+" bekannte Fehlerbits gesetzt";
            return faults+" · "+unknown+(unknown==1?" unbekanntes Bit":" unbekannte Bits");
        }
        String summary() { return counts(known.size(),unknown.size()); }
        String details() {
            List<String> lines=new ArrayList<>(known);
            if (!unknown.isEmpty()) lines.add("Unbekannte Bitpositionen "+String.join(", ",unknown));
            return String.join("\n",lines);
        }
    }
}

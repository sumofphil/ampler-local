package de.philipp.amplerlocal;

import java.util.Locale;

/** Reconstructs marked gaps from the ride journal, including a final open gap. */
final class RideCoverage {
    static final String GAP="Messlücke beginnt", RESUME="Messung nach Unterbrechung fortgesetzt";
    static final String SAMPLE_GAP="Zeitlücke zwischen zwei Fahrtenbuch-Stichproben";
    private final long wallDuration, observed, energy;
    private final boolean flagged;
    private long start=-1, end=-1, openGap=-1, gaps;
    private boolean marked, missingLength;

    RideCoverage(long wallDuration,long observed,long energy,boolean flagged) {
        this.wallDuration=Math.max(0,wallDuration);
        this.observed=observed; this.energy=energy; this.flagged=flagged;
    }
    void event(String note,long at,double value) {
        if (note.equals("Aufzeichnung begonnen")) start=at;
        else if (note.startsWith(GAP)) {
            marked=true;
            if (openGap<0) openGap=at;
        } else if (note.equals(RESUME) && openGap>=0) {
            gaps+=Math.max(0,at-openGap); openGap=-1;
        } else if (note.equals(SAMPLE_GAP)) {
            marked=true;
            if (Double.isFinite(value) && value>=0) gaps+=Math.round(value);
            else missingLength=true;
        } else if (note.equals("Aufzeichnung beendet") || note.equals("Aufzeichnung unterbrochen")) end=at;
    }
    long duration() { return start>=0 && end>=start ? end-start : Math.max(wallDuration,observed); }
    private boolean estimated() { return missingLength || (flagged && !marked) || (openGap>=0 && end<0); }
    long gapMs() {
        long total=duration();
        if (estimated()) return observed>0 ? Math.max(0,total-observed) : -1;
        return Math.min(total,gaps+(openGap<0 ? 0 : Math.max(0,end-openGap)));
    }
    static String durationText(long ms) {
        long seconds=Math.round(ms/1000.0);
        return String.format(Locale.GERMANY,"%d:%02d:%02d",seconds/3600,(seconds/60)%60,seconds%60);
    }
    String summary() {
        long total=duration(), gap=gapMs();
        String missing=gap<0 ? "unbekannt" : (estimated()?"ca. ":"")+durationText(gap);
        long measured=Math.min(energy,total);
        String percent=total>0 ? String.format(Locale.GERMANY,"%.0f %%",100.0*measured/total) : "—";
        return "Gesamtdauer "+durationText(total)+" · Messlücken ohne Raddaten "+missing+
            "\nEnergiemessung "+durationText(measured)+" · "+percent+" der Gesamtdauer";
    }
}

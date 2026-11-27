package de.philipp.amplerlocal;

/** Compares two observed, time-aligned sets of speed, voltage and current. */
final class LoadDrop {
    private static final long ALIGN_MS=2000, BASELINE_MS=15000;
    private double speed, volts, amps, baseSpeed, baseVolts, baseAmps, largest;
    private long speedAt=-1, voltsAt=-1, ampsAt=-1, baselineAt=-1;
    static final class Observation {
        final double beforeV, afterV, beforeA, afterA, beforeSpeed, afterSpeed;
        final long interval;
        Observation(LoadDrop d,long now) {
            beforeV=d.baseVolts; afterV=d.volts; beforeA=d.baseAmps; afterA=d.amps;
            beforeSpeed=d.baseSpeed; afterSpeed=d.speed; interval=now-d.baselineAt;
        }
        double drop() { return beforeV-afterV; }
    }
    void reset() { speedAt=voltsAt=ampsAt=baselineAt=-1; largest=0; }
    Observation accept(String id,double value,long now) {
        if (!Double.isFinite(value) || value<0) return null;
        switch(id) {
            case "1565": speed=value; speedAt=now; break;
            case "155c": volts=value; voltsAt=now; break;
            case "1562": amps=value; ampsAt=now; break;
            default: return null;
        }
        long earliest=Math.min(speedAt,Math.min(voltsAt,ampsAt));
        if (earliest<0 || now-earliest>ALIGN_MS) return null;
        // Consume all three receipts. A repeated service tick or an old current cannot form a new observation.
        speedAt=voltsAt=ampsAt=-1;
        if (volts<=0) { baselineAt=-1; return null; }
        if (amps<=1) {
            baselineAt=now; baseSpeed=speed; baseVolts=volts; baseAmps=amps; largest=0;
            return null;
        }
        if (baselineAt<0 || now<=baselineAt || now-baselineAt>BASELINE_MS || amps<3 || speed-baseSpeed<2) return null;
        // Voltage resolution on this controller is 0.1 V. Compare integer tenths to avoid float noise.
        double deltaTenths=Math.round(baseVolts*10)-Math.round(volts*10);
        if (deltaTenths<=largest) return null;
        largest=deltaTenths;
        return new Observation(this,now);
    }
}

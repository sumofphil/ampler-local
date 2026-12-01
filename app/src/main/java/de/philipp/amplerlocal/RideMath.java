package de.philipp.amplerlocal;

/** Accumulates time-aligned local samples. Times are monotonic milliseconds, distances metres. */
final class RideMath {
    static final long MAX_GAP = 15000;
    static final double MOVING_KMH = 1.0;
    static final class Sample {
        final long elapsed;
        final double speed, odo, volts, amps, watts, soc;
        final int assist;
        Sample(long elapsed, double speed, double odo, double volts, double amps, double watts, double soc, int assist) {
            this.elapsed = elapsed; this.speed = speed; this.odo = odo; this.volts = volts;
            this.amps = amps; this.watts = watts; this.soc = soc; this.assist = assist;
        }
        boolean moving() { return valid(speed) && speed >= MOVING_KMH; }
        double electricPower() { return valid(volts) && volts > 0 && valid(amps) ? volts * amps : Double.NaN; }
    }
    static boolean valid(double n) { return Double.isFinite(n) && n >= 0; }
    static boolean charge(double n) { return valid(n) && n <= 100; }
    double meters, energyMeters, wh, maxSpeed, firstSoc = Double.NaN, lastSoc = Double.NaN;
    long movingMs, energyMs, observedMs;
    int segment;
    boolean incomplete;
    static final int SOC_STABLE=0, SOC_RISE=1, SOC_AFTER_GAP=2;
    int socChange;
    Sample previous;
    private boolean gap;
    private double lowestSoc=Double.POSITIVE_INFINITY;
    private double socBeforeGap=Double.NaN;
    private long firstSocAfterGap=-1;
    boolean inGap() { return gap; }
    void breakSegment() {
        if (!gap) {
            segment++; gap = true;
            beginSocSection();
        }
        previous = null; incomplete = true;
    }
    void beginSocSection() {
        socBeforeGap=lastSoc; firstSocAfterGap=-1;
        lowestSoc=Double.POSITIVE_INFINITY;
    }
    static String socNote(int change) {
        if (change==SOC_AFTER_GAP) return "Akkustand nach Verbindungspause neu gemeldet";
        if (change==SOC_RISE) return "Anstieg des gemeldeten Akkustands";
        return "";
    }
    void observeSoc(double soc,long now) {
        if (!charge(soc)) return;
        if (!charge(firstSoc)) firstSoc=soc;
        if (charge(socBeforeGap)) {
            // The first reply can still repeat the old value. Allow one refresh window.
            if (firstSocAfterGap<0) firstSocAfterGap=now;
            if (now-firstSocAfterGap>MAX_GAP) socBeforeGap=Double.NaN;
            else if (soc-socBeforeGap>3) socChange=SOC_AFTER_GAP;
        }
        lowestSoc=Math.min(lowestSoc,soc);
        if (soc-lowestSoc>3 && socChange==SOC_STABLE) socChange=SOC_RISE;
        lastSoc=soc;
    }
    void add(Sample s) {
        if (!valid(s.speed)) { breakSegment(); return; }
        if (previous != null && s.elapsed <= previous.elapsed) return;
        if (previous != null && s.elapsed - previous.elapsed > MAX_GAP) breakSegment();
        gap = false;
        observeSoc(s.soc,s.elapsed);
        maxSpeed = Math.max(maxSpeed, s.speed);
        if (previous != null) {
            long dt = s.elapsed - previous.elapsed;
            double seconds = dt / 1000.0;
            observedMs += dt;
            double p0 = previous.electricPower(), p1 = s.electricPower();
            boolean energyObserved=valid(p0) && valid(p1);
            if (energyObserved) {
                wh += (p0 + p1) * .5 * seconds / 3600; energyMs += dt;
            }
            if (previous.moving() || s.moving()) {
                double movingFraction = previous.moving() && s.moving() ? 1 : .5;
                movingMs += Math.round(movingFraction * dt);
                double delta = s.odo - previous.odo;
                double integrated = (s.speed + previous.speed) * .5 * seconds / 3.6;
                // The odometer can update in bursts. Reject resets and implausible leaps.
                boolean plausibleOdo=valid(previous.odo) && valid(s.odo) && delta>=0 && delta<=100+90*seconds/3.6;
                double distance=plausibleOdo?delta:integrated;
                meters+=distance;
                if(energyObserved) energyMeters+=distance;
            }
        }
        previous = s;
    }
    static double rangeKm(double soc, double historicMeters, double usedPercentage) {
        if (!charge(soc) || !valid(historicMeters) || !valid(usedPercentage) || historicMeters < 1000 || usedPercentage < 3) return Double.NaN;
        return soc * historicMeters / usedPercentage / 1000;
    }
}

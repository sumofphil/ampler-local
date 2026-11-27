package de.philipp.amplerlocal;

import java.util.ArrayDeque;

/** One GATT operation at a time. All methods run on the owning main thread. */
public final class SerialQueue {
    public interface Cancel { void cancel(); }
    public interface Scheduler { Cancel later(Runnable task, long milliseconds); }
    public interface Starter { boolean start(); }
    public interface Result { void complete(boolean ok, byte[] value, String error); }
    public interface Fatal { void timeout(String key); }
    private static final class Job {
        final String key; final Starter start; final Result result; final long optionalTimeout;
        Job(String k, Starter s, Result r,long optionalTimeout) { key=k; start=s; result=r; this.optionalTimeout=optionalTimeout; }
    }
    private final ArrayDeque<Job> jobs = new ArrayDeque<>();
    private final Scheduler scheduler;
    private final Fatal fatal;
    private final long timeout;
    private final long gap;
    private Job current;
    private Cancel timer;
    private Cancel gapTimer;
    private boolean coolingDown;
    private boolean draining;
    private boolean stopped;
    private int generation;

    public SerialQueue(Scheduler scheduler, Fatal fatal, long timeout) {
        this(scheduler,fatal,timeout,0);
    }
    public SerialQueue(Scheduler scheduler, Fatal fatal, long timeout,long gap) {
        this.scheduler=scheduler; this.fatal=fatal; this.timeout=timeout; this.gap=gap;
    }
    public void add(String key, Starter start, Result result) {
        addOptional(key,start,result,0);
    }
    /** A timed-out optional key must not be issued again on the same GATT connection. */
    public void addOptional(String key,Starter start,Result result,long optionalTimeout) {
        if (stopped) return;
        jobs.add(new Job(key,start,result,optionalTimeout)); drain();
    }
    public boolean finish(String key, boolean ok, byte[] value, String error) {
        if (current == null || !current.key.equals(key) || stopped) return false;
        Job done=current; current=null;
        if (timer != null) { timer.cancel(); timer=null; }
        // Set the barrier before callbacks: a callback may enqueue the next authentication step.
        if (gap>0) {
            coolingDown=true;
            final int token=generation;
            gapTimer=scheduler.later(() -> {
                if (generation!=token) return;
                coolingDown=false; gapTimer=null; drain();
            },gap);
        }
        done.result.complete(ok,value,error);
        drain(); return true;
    }
    private void drain() {
        if (draining || stopped || coolingDown) return;
        draining=true;
        try {
            while (current == null && !jobs.isEmpty() && !stopped && !coolingDown) {
                Job job=jobs.remove(); current=job;
                final int token=generation;
                timer=scheduler.later(() -> {
                    if (generation != token || current != job) return;
                    if(job.optionalTimeout>0) {
                        finish(job.key,false,null,"optionale Abfrage ohne Rückmeldung"); return;
                    }
                    // Abort the connection: late callbacks after a timeout cannot be correlated safely.
                    clear(); stopped=true; fatal.timeout(job.key);
                },job.optionalTimeout>0?job.optionalTimeout:timeout);
                boolean started;
                try { started=job.start.start(); }
                catch (RuntimeException e) { started=false; }
                if (!started && current == job)
                    finish(job.key,false,null,"Bluetooth-Vorgang konnte nicht gestartet werden");
            }
        } finally { draining=false; }
    }
    public void clear() {
        generation++;
        if (timer != null) { timer.cancel(); timer=null; }
        if (gapTimer != null) { gapTimer.cancel(); gapTimer=null; }
        current=null; jobs.clear(); stopped=false; coolingDown=false;
    }
    public boolean isIdle() { return current == null && jobs.isEmpty() && !coolingDown; }
}

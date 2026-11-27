package de.philipp.amplerlocal;

/** Bounded retries of READS only; never repeats a write or bypasses authentication. */
public final class ReadRetry {
    public interface Active { boolean valid(); }
    public interface Attempt { void run(SerialQueue.Result result); }
    public interface Notice { void retry(int number,String error); }
    public static boolean transientError(String error) {
        return "GATT-Status 133".equals(error) || "GATT-Status 132".equals(error)
            || "GATT-Status 143".equals(error)
            || "Bluetooth-Vorgang konnte nicht gestartet werden".equals(error);
    }
    public static void run(SerialQueue.Scheduler scheduler,Active active,Attempt attempt,
            Notice notice,SerialQueue.Result result) {
        step(scheduler,active,attempt,notice,result,0);
    }
    private static void step(SerialQueue.Scheduler scheduler,Active active,Attempt attempt,
            Notice notice,SerialQueue.Result result,int retry) {
        if (!active.valid()) return;
        boolean[] completed={false};
        attempt.run((ok,value,error) -> {
            if (completed[0] || !active.valid()) return;
            completed[0]=true;
            if (!ok && retry<2 && transientError(error)) {
                notice.retry(retry+1,error);
                scheduler.later(() -> step(scheduler,active,attempt,notice,result,retry+1),700L*(retry+1));
            } else result.complete(ok,value,error);
        });
    }
}

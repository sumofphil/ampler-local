package de.philipp.amplerlocal;

/** Legacy maintenance commands and their progress; a write ACK is not calibration completion. */
public final class MaintenanceSession {
    public enum Action { CALIBRATE, RESTART }
    private Action action;
    private boolean dispatched;
    private boolean waitingForLed;

    public static int minimumFirmware(Action action) {
        if (action==null) throw new IllegalArgumentException("Wartungsaktion fehlt");
        return action==Action.CALIBRATE ? 180302 : 160927;
    }
    public static boolean supported(Action action,Integer controllerFirmware) {
        return action!=null && controllerFirmware!=null && controllerFirmware>=minimumFirmware(action);
    }
    public static byte[] command(Action action) {
        if (action==null) throw new IllegalArgumentException("Wartungsaktion fehlt");
        return new byte[]{(byte)(action==Action.CALIBRATE ? 6 : 9)};
    }
    public boolean begin(Action requested,Integer firmware,boolean authenticated) {
        if (busy() || !authenticated || !supported(requested,firmware)) return false;
        action=requested; dispatched=false; waitingForLed=false; return true;
    }
    public void dispatched() { if (action!=null) dispatched=true; }
    public void acknowledged() {
        if (action==Action.CALIBRATE && dispatched) waitingForLed=true;
    }
    public boolean busy() { return action!=null; }
    public boolean waitingForLed() { return waitingForLed; }
    public boolean restartDispatched() { return action==Action.RESTART && dispatched; }
    public boolean finishCalibration() {
        if (!waitingForLed) return false;
        reset(); return true;
    }
    public void reset() { action=null; dispatched=false; waitingForLed=false; }
}

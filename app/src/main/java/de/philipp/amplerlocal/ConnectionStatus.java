package de.philipp.amplerlocal;

/** Counts actual GATT connection attempts for one interruption on one bike. */
final class ConnectionStatus {
    private String address,bikeId;
    private long lastReading=-1;
    private int retries;
    private boolean connected, interrupted;

    void reset() {
        address=null; bikeId=null; lastReading=-1; retries=0; connected=false; interrupted=false;
    }
    void begin(String newAddress,String id) {
        if (!newAddress.equals(address) && (id==null || !id.equals(bikeId))) reset();
        address=newAddress;
        if (id!=null) bikeId=id;
        connected=false;
        if (interrupted) retries++;
    }
    void connected() { connected=true; }
    void measured(long now) { lastReading=now; interrupted=false; retries=0; }
    String failed() {
        String title=connected?"Verbindung verloren":retries>0?"Rad beim Wiederverbinden nicht erreicht":"Rad beim Verbinden nicht erreicht";
        interrupted=true; connected=false;
        return title;
    }
    String progress(long now) {
        if (!interrupted) return "";
        String age=lastReading<0?"Noch kein Messwert":"Letzter Messwert vor "+RideCoverage.durationText(Math.max(0,now-lastReading));
        return " · "+age+" · Wiederverbindungsversuche "+retries;
    }
}

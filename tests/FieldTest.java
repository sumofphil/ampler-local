package de.philipp.amplerlocal;

import java.util.Arrays;
import java.io.StringWriter;
import javax.xml.parsers.DocumentBuilderFactory;
import org.xml.sax.InputSource;
import java.io.StringReader;
import org.w3c.dom.Document;

public class FieldTest {
    private static int checks;
    static void check(boolean b,String label) { checks++; if(!b) throw new AssertionError(label); }
    static void near(double actual,double expected,String label) { check(Math.abs(actual-expected)<.000001,label); }
    static void reject(Runnable action) { try{action.run();}catch(IllegalArgumentException e){checks++;return;}throw new AssertionError("accepted invalid input"); }
    static RideMath.Sample sample(long t,double speed,double metres,double volts,double amps,double charge) {
        return new RideMath.Sample(t,speed,metres,volts,amps,123,charge,2);
    }
    static LoadDrop.Observation observe(LoadDrop d,long t,double speed,double volts,double amps) {
        d.accept("1565",speed,t); d.accept("155c",volts,t+300);
        return d.accept("1562",amps,t+600);
    }
    static void loadChecks() {
        LoadDrop d=new LoadDrop();
        check(observe(d,0,4,39.6,.5)==null,"light-load reference");
        LoadDrop.Observation drop=observe(d,5000,11,38.2,4.8);
        check(drop!=null && drop.interval==5000 && drop.beforeA==.5 && drop.afterSpeed==11,"loaded acceleration context");
        near(drop.drop(),1.4,"observed voltage drop");
        check(observe(d,9000,12,38.4,5)==null,"smaller repeated drop suppressed");
        near(observe(d,12000,14,37.8,6).drop(),1.8,"deeper observed drop retained");
        check(observe(d,16000,18,35,6)==null,"expired baseline");
        observe(d,21000,4,40,.2); d.reset();
        check(observe(d,25000,14,36,5)==null,"no cross-connection reference");
        observe(d,30000,10,39,.1);
        check(observe(d,35000,10.5,37,5)==null,"speed must increase");
        check(observe(d,39000,15,37,1.9)==null,"insufficient current excluded");
        check(observe(d,42000,16,40,5)==null,"voltage rise excluded");
        d.reset(); observe(d,50000,0,39,0);
        d.accept("1565",8,55000); d.accept("155c",36,55100);
        check(d.accept("1562",5,58900)==null,"misaligned readings do not form a loaded observation");
        d.reset(); observe(d,60000,2,39,0); observe(d,62000,6,0,3);
        check(observe(d,65000,7,37,5)==null,"invalid voltage invalidates reference");
        d.reset(); observe(d,70000,3,40,1);
        check(observe(d,85000,5,39.9,3)!=null,"resolution and inclusive time, speed and load boundaries");
        check(d.accept("1562",4,85900)==null,"each observation consumes three new receipts");
    }
    static final class Port implements BikeTransactions.Port {
        byte[] initial, after, command, result;
        int reads,writes,saves; boolean canSave=true,ack=true;
        String message;
        Port(byte[] initial,byte[] after) { this.initial=initial; this.after=after; }
        public void read(SerialQueue.Result r) {
            byte[] source=reads++==0?initial:after;
            r.complete(source!=null,source==null?null:source.clone(),"simuliert");
        }
        public void write(byte[] value,SerialQueue.Result r) { writes++; command=value.clone(); r.complete(ack,null,""); }
        public boolean save(byte[] original) { saves++; check(Arrays.equals(original,initial),"backup precedes write"); return canSave; }
        void done(byte[] value,String s) { result=value; message=s; }
    }
    static void transactions() {
        byte[] original={1,2,3,4,5,6,77},target={9,8,7,6,5,4};
        Port p=new Port(original,target); BikeTransactions.profile(p,original,target,p::done);
        check(p.writes==1 && p.reads==2 && p.saves==1 && p.command[6]==77 && p.message.contains("bestätigt"),"read, merge, backup, single write, verify");
        Port stale=new Port(target,null); BikeTransactions.profile(stale,original,target,stale::done);
        check(stale.writes==0 && stale.saves==0 && Arrays.equals(stale.result,target),"stale baseline abort");
        Port unchanged=new Port(original,null); BikeTransactions.profile(unchanged,original,original,unchanged::done);
        check(unchanged.writes==0 && unchanged.saves==0,"unchanged raw never written");
        Port fail=new Port(original,null); fail.canSave=false; BikeTransactions.profile(fail,original,target,fail::done);
        check(fail.writes==0 && fail.message.contains("Sicherung"),"backup failure abort");
        Port mismatch=new Port(original,original); BikeTransactions.profile(mismatch,original,target,mismatch::done);
        check(mismatch.message.contains("Abweichender") && Arrays.equals(original,mismatch.result),"peripheral override visible");
        Port unanswered=new Port(original,null); unanswered.ack=false; BikeTransactions.profile(unanswered,original,target,unanswered::done);
        check(unanswered.writes==1 && unanswered.result==null && unanswered.message.contains("unbestätigt"),"no write retry or false confirmation");
        byte[] mask={(byte)128,0,0,0,0,0,0,0},zero=new byte[8];
        Port clean=new Port(mask,zero); BikeTransactions.clear(clean,mask,clean::done);
        check(clean.command.length==1 && clean.command[0]==7 && clean.reads==2 && clean.saves==1 && Arrays.equals(clean.result,zero),"clear and reread");
        Port persistent=new Port(mask,mask); BikeTransactions.clear(persistent,mask,persistent::done);
        check(Arrays.equals(persistent.result,mask),"persistent fault retained");
        Port newFault=new Port(mask,zero); BikeTransactions.clear(newFault,zero,newFault::done);
        check(newFault.writes==0 && newFault.saves==0,"different mask never cleared");
        Port lost=new Port(mask,null); BikeTransactions.clear(lost,mask,lost::done);
        check(lost.result==null && lost.message.contains("unbestätigt"),"missing fault readback");
    }
    static void rideDiagnostics() {
        RideMath ride=new RideMath();
        ride.add(sample(1000,0,100,50,0,62));
        ride.breakSegment();
        ride.add(sample(341000,0,100,50,0,62));
        ride.add(sample(345400,0,100,50,0,72));
        check(ride.socChange==RideMath.SOC_AFTER_GAP && ride.lastSoc==72,"delayed SOC refresh after reconnect");
        near(ride.wh,0,"SOC rebound does not create electrical energy");
        RideMath later=new RideMath();
        later.add(sample(1000,0,100,50,0,62)); later.breakSegment();
        for(int i=0;i<6;i++) later.add(sample(300000+i*4000,0,100,50,0,i==5?72:62));
        check(later.socChange==RideMath.SOC_RISE,"late rise belongs to current segment");

        RideCoverage coverage=new RideCoverage(0,800000,800000,true);
        coverage.event("Aufzeichnung begonnen",0,Double.NaN);
        coverage.event(RideCoverage.GAP,525999,Double.NaN);
        coverage.event(RideCoverage.GAP,600000,Double.NaN);
        coverage.event(RideCoverage.RESUME,867493,Double.NaN);
        coverage.event(RideCoverage.GAP,1168972,Double.NaN);
        coverage.event("Aufzeichnung beendet",1357129,Double.NaN);
        near(coverage.gapMs(),529651,"duplicate disconnect and trailing open gap");
        check(coverage.summary().contains("0:22:37") && coverage.summary().contains("0:08:50") &&
            coverage.summary().contains("59 %"),"energy share uses total elapsed recording time");
        RideCoverage legacy=new RideCoverage(60000,45000,30000,true);
        check(legacy.summary().contains("ca. 0:00:15") && legacy.summary().contains("50 %"),"label estimated gap for archived rides");
        check(new RideCoverage(0,0,0,true).summary().contains("unbekannt"),"unmeasured archive stays unknown");

        byte[] unknown={0,0,0,0,(byte)0xdd,(byte)0xdd,(byte)0xdd,(byte)0xdd};
        BikeSettings.FaultReport bits=new BikeSettings.FaultReport(unknown);
        check(bits.known.isEmpty() && bits.unknown.size()==24,"field mask has only unknown bits");
        Port noClear=new Port(unknown,unknown); BikeTransactions.clear(noClear,unknown,noClear::done);
        check(noClear.writes==0 && noClear.saves==0,"unknown bits cannot trigger a reset");
        ConnectionStatus link=new ConnectionStatus();
        link.begin("A","stable-A"); link.connected(); link.measured(1000);
        check(link.failed().equals("Verbindung verloren"),"established link lost");
        link.begin("A",null);
        check(link.failed().contains("Wiederverbinden") && link.progress(11000).contains("0:00:10 · Wiederverbindungsversuche 1"),"retry count and last data age");
        link.begin("A2","stable-A"); link.connected(); link.measured(13000);
        check(link.progress(14000).isEmpty(),"successful data resets outage");
        link.failed(); link.begin("B",null);
        check(link.failed().equals("Rad beim Verbinden nicht erreicht") && link.progress(15000).contains("Noch kein Messwert"),"bikes have separate retry history");
    }
    public static void main(String[] args) throws Exception {
        transactions();
        rideDiagnostics();
        byte[] full={(byte)255,(byte)255,(byte)255,0,0,0,63};
        check(Arrays.equals(BikeSettings.decode(full,127),new int[]{25,250,150,10,100,50}),"type 127 ends");
        check(Arrays.equals(BikeSettings.decode(full,126),new int[]{35,350,150,10,100,50}),"legacy ends");
        check(Arrays.equals(full,BikeSettings.encode(full,BikeSettings.decode(full,127),127)),"exact bytes including spare");
        for(int module:new int[]{126,127}) for(int i=0;i<6;i++) {
            boolean all=true;
            for(int n=BikeSettings.min(i);n<=BikeSettings.max(i,module);n++) {
                int[] v=BikeSettings.decode(full,module); v[i]=n; byte[] raw=BikeSettings.encode(full,v,module);
                all &= Arrays.equals(v,BikeSettings.decode(raw,module)) && raw[6]==63;
                for(int j=0;j<6;j++) if(j!=i) all &= raw[j]==full[j];
            }
            check(all,"every displayed value round-trips independently");
        }
        reject(()->BikeSettings.decode(null,127)); reject(()->BikeSettings.decode(full,-1));
        reject(()->BikeSettings.encode(full,new int[]{26,250,150,25,250,150},127));
        check(!BikeSettings.sameFields(null,null),"missing readback"); check(!BikeSettings.sameFields(new byte[4],full),"short readback");
        check(BikeSettings.sameFields(full,Arrays.copyOf(full,6)),"opaque trailing bytes ignored for field confirmation");
        byte[] fault={(byte)0xdd,(byte)0xdd,(byte)0x80,0x20,0,9,0,0,0,1};
        BikeSettings.FaultReport report=new BikeSettings.FaultReport(BikeSettings.faultMask(fault));
        java.util.List<String> labels=report.known;
        check(labels.size()==4 && labels.get(1).startsWith("10 · Motor-Hall") && labels.get(2).startsWith("28 ·") && labels.get(3).startsWith("31 ·") && report.unknown.equals(java.util.Collections.singletonList("63")),"MSB numbering and unassigned bits");
        reject(()->BikeSettings.faultMask(new byte[10])); reject(()->BikeSettings.faultMask(new byte[2]));
        check(new BikeSettings.FaultReport(new byte[8]).known.isEmpty(),"clear register");
        RideMath m=new RideMath(); m.add(sample(1000,18,100,48,2,80)); m.add(sample(11000,18,150,48,2,79));
        near(m.meters,50,"odo difference"); near(m.wh,96.0/360,"trapezoidal electrical Wh"); near(m.movingMs,10000,"moving time");
        m.add(sample(11000,60,200,48,2,79)); near(m.meters,50,"duplicate monotonic timestamp");
        m.add(sample(16000,0,160,48,0,79)); m.add(sample(21000,0,160,48,0,79));
        near(m.movingMs,12500,"auto pause"); near(m.maxSpeed,18,"maximum"); near(m.meters,60,"no distance in pause");
        m.add(sample(41000,18,1000,48,1,78)); near(m.meters,60,"timeout creates independent segment"); check(m.incomplete,"gaps flagged");
        m.add(sample(43000,18,2,48,1,78)); near(m.meters,70,"odometer reset fallback");
        m.breakSegment(); m.add(sample(45000,18,5000,Double.NaN,1,79)); m.add(sample(47000,18,5010,48,1,88));
        near(m.meters,80,"no bridge after disconnect"); near(m.energyMeters,70,"Wh/km uses distance from electrically measured intervals only"); check(m.socChange==RideMath.SOC_AFTER_GAP,"revised SOC after a gap"); near(m.energyMs,22000,"missing power intervals excluded");
        check(Double.isNaN(RideMath.rangeKm(5,1000,1)),"insufficient charge drop");
        check(Double.isNaN(RideMath.rangeKm(101,1000,3)),"invalid SOC");
        near(RideMath.rangeKm(70,20000,25),56,"per-bike range");
        RideMath charging=new RideMath();
        for(int i=0;i<6;i++) charging.add(sample(2000*i,0,1,48,0,70+i));
        check(charging.socChange==RideMath.SOC_RISE,"gradual SOC rise excludes percent-based range without establishing a charge");
        StringWriter out=new StringWriter(); GpxWriter gpx=new GpxWriter(out);
        gpx.start(2); gpx.point(1,0,54.12,12.1,10.2); gpx.point(3,20000,54.13,12.11,Double.NaN); gpx.end();
        DocumentBuilderFactory f=DocumentBuilderFactory.newInstance(); f.setNamespaceAware(true);
        Document doc=f.newDocumentBuilder().parse(new InputSource(new StringReader(out.toString())));
        check(doc.getDocumentElement().getNamespaceURI().equals("http://www.topografix.com/GPX/1/1"),"GPX namespace");
        check(doc.getElementsByTagName("trkseg").getLength()==2 && doc.getElementsByTagName("trkpt").getLength()==2,"gap split");
        check(doc.getElementsByTagName("ele").getLength()==1 && out.toString().contains("1970-01-01T00:00:00Z"),"UTC and optional elevation");
        loadChecks();
        System.out.println("PASS: "+checks+" profile, diagnostic, ride and GPX checks");
    }
}

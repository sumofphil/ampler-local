package de.philipp.amplerlocal;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class ProtocolTest {
    private static int checks;
    private static void check(boolean condition,String name) {
        checks++; if (!condition) throw new AssertionError(name);
    }
    private static void near(double actual,double expected,String name) {
        check(Math.abs(actual-expected)<0.000001,name + ": " + actual);
    }
    private static void rejects(Runnable work,String name) {
        try { work.run(); throw new AssertionError(name); }
        catch (IllegalArgumentException expected) { checks++; }
    }
    private static final class Clock implements SerialQueue.Scheduler {
        static final class Task implements SerialQueue.Cancel {
            Runnable task; boolean canceled;
            Task(Runnable r) {task=r;}
            public void cancel() {canceled=true;}
        }
        final List<Task> tasks=new ArrayList<>();
        public SerialQueue.Cancel later(Runnable r,long ms) {Task t=new Task(r);tasks.add(t);return t;}
        void fireLast() {Task t=tasks.get(tasks.size()-1);if(!t.canceled)t.task.run();}
    }
    private static void g1Readings() {
        String suffix="-a89e-4d4e-9078-06d21096ea36";
        check(G1Reading.SERVICE.toString().equals("340d1523"+suffix),"G1 service");
        check(G1Reading.BATTERY.id.toString().equals("340d1528"+suffix),"G1 battery characteristic");
        check(G1Reading.LIGHT.id.toString().equals("340d1538"+suffix),"G1 light characteristic");
        check(G1Reading.ASSIST.id.toString().equals("340d1536"+suffix),"G1 assist characteristic");
        byte[] battery=new byte[16]; battery[0]=42; battery[4]=(byte)0xff;
        near(G1Reading.BATTERY.metric(battery),42,"G1 percent in first four bytes");
        battery[1]=1;
        rejects(() -> G1Reading.BATTERY.metric(battery),"G1 percent over 100");
        rejects(() -> G1Reading.BATTERY.metric(new byte[4]),"truncated G1 direct read");
        byte[] motor={1,2,3,4,5,6,7,8,0x10,0x27,0,0};
        near(G1Reading.ODOMETER.metric(motor),1000,"G1 10000 units equal 1000 metres");
        Arrays.fill(motor,8,12,(byte)0xff);
        near(G1Reading.ODOMETER.metric(motor),429496729.5,"G1 unsigned distance");
        rejects(() -> G1Reading.ODOMETER.metric(new byte[11]),"truncated G1 odometer");
        near(G1Reading.LIGHT.metric(new byte[]{1}),1,"G1 light on");
        near(G1Reading.ASSIST.metric(new byte[]{0}),0,"G1 no assist");
        near(G1Reading.ASSIST.metric(new byte[]{2}),2,"G1 boost");
        rejects(() -> G1Reading.LIGHT.metric(new byte[]{2}),"invalid G1 light");
        rejects(() -> G1Reading.ASSIST.metric(new byte[]{3}),"invalid G1 mode");
        rejects(() -> G1Reading.ASSIST.metric(null),"missing G1 mode");
        check(G1Reading.firmware(new byte[]{3,2,1,6,5,4}).equals("nRF 1.2.3 · STM 4.5.6"),"G1 version byte order");
        rejects(() -> G1Reading.firmware(new byte[5]),"truncated G1 firmware");
    }
    public static void main(String[] args) {
        g1Readings();
        check(Protocol.hex(Protocol.securityResponse(new byte[]{1,2,3,4})).equals("F2D3B6194E40CE12D2F021D1E3046E61EBE95A26"),"independent SHA-1 reference vector");
        byte[] challenge={1,2,3,4}; byte[] copy=challenge.clone(); Protocol.securityResponse(challenge);
        check(Arrays.equals(challenge,copy),"challenge stays unmodified");
        byte[] longChallenge=new byte[20];for(int i=0;i<20;i++)longChallenge[i]=(byte)i;
        check(Protocol.hex(Protocol.securityResponse(longChallenge)).equals("1344D49A08C20A392A05F60E0C269D94D38648EC"),"20-byte challenge reference vector");
        rejects(() -> Protocol.securityResponse(null),"null challenge");
        rejects(() -> Protocol.securityResponse(new byte[0]),"empty challenge");
        check(Protocol.authenticated(new byte[]{1}),"accepted auth");
        check(!Protocol.authenticated(new byte[]{0}),"rejected auth");
        check(!Protocol.authenticated(new byte[]{1,0}),"strict auth frame");
        check(!Protocol.authenticated(null),"null auth");
        near(Protocol.metric("155a",new byte[]{76}),76,"battery");
        near(Protocol.metric("155d",new byte[]{(byte)0x9c,(byte)0xff}),-10,"negative temperature");
        near(Protocol.metric("155c",new byte[]{(byte)0x8a,1,0,0}),39.4,"voltage little endian");
        near(Protocol.metric("1565",new byte[]{0x10,0x27,0,0}),36,"speed scaling");
        near(Protocol.metric("1566",new byte[]{(byte)0xff,(byte)0xff,(byte)0xff,(byte)0xff}),429496729.5,"unsigned 32-bit distance");
        near(Protocol.metric("1562",new byte[]{10,0}),1,"current");
        near(Protocol.metric("1563",new byte[]{(byte)0x90,(byte)0xd0,3,0}),250,"power");
        rejects(() -> Protocol.metric("155c",new byte[]{1}),"truncated measurement");
        rejects(() -> Protocol.metric("invalid",new byte[]{1}),"unknown measurement");
        check(Protocol.firmwareText(new byte[]{'1','.','2',0}).equals("1.2"),"nonnumeric firmware text accepted");
        check(Protocol.firmwareText(null).equals("unbekannt"),"null firmware");
        check(Protocol.deviceInfo(new byte[]{(byte)0xfc,(byte)0xfc,1,2,3,4,0,5,0,0}).contains("66051"),"firmware register layout");
        rejects(() -> Protocol.deviceInfo(new byte[]{(byte)0xfc,(byte)0xfc}),"short firmware frame");
        rejects(() -> Protocol.deviceInfo(new byte[10]),"wrong firmware marker");

        Clock clock=new Clock(); List<String> events=new ArrayList<>();
        SerialQueue q=new SerialQueue(clock,k -> events.add("timeout:"+k),8000);
        q.add("read",() -> {events.add("start1");return true;},(ok,v,e) -> events.add(ok ? "ok1" : "failed1"));
        q.add("write",() -> {events.add("start2");return true;},(ok,v,e) -> events.add("done2"));
        check(events.equals(Arrays.asList("start1")),"operations serialized");
        check(!q.finish("other",true,null,""),"unrelated callback ignored");
        q.finish("read",false,null,"status 133");
        check(events.equals(Arrays.asList("start1","failed1","start2")),"GATT error advances queue");
        q.finish("write",true,null,"");check(q.isIdle(),"queue drained");
        check(clock.tasks.get(0).canceled,"operation timer canceled");

        events.clear();
        q.add("rejected",() -> false,(ok,v,e) -> events.add("start rejected"));
        q.add("next",() -> {events.add("next");return true;},(ok,v,e) -> {});
        check(events.equals(Arrays.asList("start rejected","next")),"rejected GATT launch does not block");
        q.clear();
        check(!q.finish("next",true,null,""),"callback after disconnect ignored");
        events.clear();
        q.add("slow",() -> true,(ok,v,e) -> events.add("unexpected"));
        q.add("pending",() -> {events.add("unsafe next");return true;},(ok,v,e) -> {});
        clock.fireLast();
        check(events.equals(Arrays.asList("timeout:slow")),"timeout aborts outstanding and queued operations");
        check(!q.finish("slow",true,null,""),"late timed-out response ignored");
        q.clear();
        q.add("new connection",() -> true,(ok,v,e) -> events.add("new success"));
        q.finish("new connection",true,null,"");
        check(events.contains("new success"),"queue reusable after reconnect");

        events.clear();
        q.addOptional("RSSI",() -> true,(ok,v,e) -> events.add(ok?"signal":"unavailable"),2000);
        q.add("metrics",() -> { events.add("regular read"); return true; },(ok,v,e) -> events.add("regular complete"));
        clock.fireLast();
        check(events.equals(Arrays.asList("unavailable","regular read")),"optional RSSI timeout keeps ordinary reads running");
        check(!q.finish("RSSI",true,new byte[]{-75},""),"late RSSI cannot complete a different read");
        q.finish("metrics",true,new byte[]{1},"");
        check(q.isIdle() && events.contains("regular complete"),"regular read succeeds after absent RSSI");

        events.clear();
        q.add("outer",() -> true,(ok,v,e) -> q.add("inner",() -> {events.add("inner");return true;},(o,b,er) -> {}));
        q.finish("outer",true,null,"");check(events.equals(Arrays.asList("inner")),"chained auth operation starts");q.clear();
        int[] completed={0};
        for (int i=0;i<1000;i++) q.add("missing"+i,() -> false,(ok,v,e) -> completed[0]++);
        check(completed[0]==1000 && q.isIdle(),"missing optional characteristics never stall queue");

        Clock gapClock=new Clock(); List<String> gapEvents=new ArrayList<>();
        SerialQueue spaced=new SerialQueue(gapClock,k -> {},8000,120);
        spaced.add("first",() -> {gapEvents.add("first");return true;},(ok,v,e) ->
            spaced.add("second",() -> {gapEvents.add("second");return true;},(o,b,er) -> {}));
        spaced.finish("first",true,null,"");
        check(gapEvents.equals(Arrays.asList("first")),"chained auth read waits until GATT callback has settled");
        check(!spaced.isIdle(),"cooldown prevents a poll from overlapping initialization");
        Clock.Task oldGap=gapClock.tasks.get(gapClock.tasks.size()-1);
        gapClock.fireLast();check(gapEvents.equals(Arrays.asList("first","second")),"queued action starts after cooldown");
        spaced.finish("second",true,null,"");spaced.clear();
        check(spaced.isIdle(),"disconnect clears cooldown");
        oldGap.task.run();check(spaced.isIdle(),"stale cooldown cannot affect a new session");

        Clock retryClock=new Clock(); boolean[] active={true}; int[] reads={0},results={0};
        List<SerialQueue.Result> replies=new ArrayList<>();
        ReadRetry.run(retryClock,() -> active[0],reply -> {reads[0]++;replies.add(reply);},
            (n,e) -> {},(ok,v,e) -> {if(ok) results[0]++;});
        replies.get(0).complete(false,null,"GATT-Status 133");
        check(reads[0]==1 && results[0]==0,"reported GATT 133 does not fail the whole connection immediately");
        retryClock.fireLast();check(reads[0]==2,"read retried after delay");
        replies.get(1).complete(true,new byte[]{7},"");
        check(results[0]==1,"retry can recover the read");
        replies.get(1).complete(true,new byte[]{7},"");check(results[0]==1,"duplicate read callback ignored");

        Clock limitClock=new Clock(); int[] limitReads={0},failures={0};
        ReadRetry.run(limitClock,() -> true,reply -> {limitReads[0]++;reply.complete(false,null,"GATT-Status 133");},
            (n,e) -> {},(ok,v,e) -> {if(!ok)failures[0]++;});
        limitClock.fireLast();limitClock.fireLast();
        check(limitReads[0]==3 && failures[0]==1,"persistent 133 has exactly two retries, no infinite loop");
        int[] authReads={0};
        ReadRetry.run(new Clock(),() -> true,reply -> {authReads[0]++;reply.complete(false,null,"GATT-Status 5");},
            (n,e) -> {throw new AssertionError("authentication errors are not transport retries");},(ok,v,e) -> {});
        check(authReads[0]==1,"authentication requirement is not retried as a transient error");
        Clock canceledClock=new Clock();int[] canceledReads={0};
        ReadRetry.run(canceledClock,() -> active[0],reply -> {canceledReads[0]++;reply.complete(false,null,"Bluetooth-Vorgang konnte nicht gestartet werden");},
            (n,e) -> {},(ok,v,e) -> {});
        active[0]=false;canceledClock.fireLast();
        check(canceledReads[0]==1,"leaving app cancels a pending read retry");
        // Command IDs and minimum controller versions independently read from the original APK.
        check(Arrays.equals(MaintenanceSession.command(MaintenanceSession.Action.CALIBRATE),new byte[]{6}),"legacy torque calibration command is 06");
        check(Arrays.equals(MaintenanceSession.command(MaintenanceSession.Action.RESTART),new byte[]{9}),"legacy software restart command is 09");
        check(!MaintenanceSession.supported(MaintenanceSession.Action.RESTART,null),"unknown controller firmware cannot enable restart");
        check(!MaintenanceSession.supported(MaintenanceSession.Action.RESTART,160926),"restart below original minimum disabled");
        check(MaintenanceSession.supported(MaintenanceSession.Action.RESTART,160927),"restart at original minimum enabled");
        check(!MaintenanceSession.supported(MaintenanceSession.Action.CALIBRATE,180301),"calibration below original minimum disabled");
        check(MaintenanceSession.supported(MaintenanceSession.Action.CALIBRATE,180302),"calibration at original minimum enabled");
        byte[] liveInfo={(byte)0xfc,(byte)0xfc,2,(byte)0xe7,12,127,0,(byte)0xfc,0,0};
        int liveVersion=Protocol.controllerVersion(liveInfo);
        check(liveVersion==190220,"controller version matches successful device log, not BLE version");
        check(MaintenanceSession.supported(MaintenanceSession.Action.CALIBRATE,liveVersion),"observed Stellar controller supports calibration");
        check(MaintenanceSession.supported(MaintenanceSession.Action.RESTART,liveVersion),"observed Stellar controller supports restart");
        rejects(() -> Protocol.controllerVersion(new byte[2]),"short controller frame cannot enable maintenance");
        MaintenanceSession maintenance=new MaintenanceSession();
        check(!maintenance.begin(MaintenanceSession.Action.CALIBRATE,liveVersion,false),"maintenance requires authentication");
        check(!maintenance.begin(MaintenanceSession.Action.CALIBRATE,160927,true),"maintenance rechecks firmware at dispatch request");
        check(!maintenance.finishCalibration(),"idle state cannot confirm calibration");
        check(maintenance.begin(MaintenanceSession.Action.CALIBRATE,liveVersion,true),"authenticated calibration starts once");
        check(!maintenance.begin(MaintenanceSession.Action.RESTART,liveVersion,true),"double action cannot enqueue another command");
        maintenance.acknowledged();check(!maintenance.waitingForLed(),"queued request without dispatch is not acknowledged");
        maintenance.dispatched();maintenance.acknowledged();
        check(maintenance.waitingForLed() && maintenance.busy(),"write ACK leaves calibration waiting for actual LED confirmation");
        check(!maintenance.restartDispatched(),"calibration disconnect is not mistaken for restart");
        check(maintenance.finishCalibration() && !maintenance.busy(),"explicit green LED confirmation completes calibration");
        check(maintenance.begin(MaintenanceSession.Action.RESTART,liveVersion,true),"restart can start after calibration completed");
        check(!maintenance.restartDispatched(),"disconnect before actual restart write is not treated as expected restart");
        maintenance.dispatched();check(maintenance.restartDispatched(),"restart disconnect recognized after actual write launch");
        check(!maintenance.finishCalibration(),"restart cannot be cleared with calibration confirmation");
        maintenance.reset();check(!maintenance.busy() && !maintenance.restartDispatched(),"disconnect resets maintenance and expected-restart flag");
        Clock maintenanceClock=new Clock(); int[] telemetryReads={0};
        ReadRetry.run(maintenanceClock,() -> !maintenance.busy(),reply -> {telemetryReads[0]++;reply.complete(false,null,"GATT-Status 133");},
            (n,e) -> {},(ok,v,e) -> {});
        maintenance.begin(MaintenanceSession.Action.CALIBRATE,liveVersion,true);
        maintenanceClock.fireLast();
        check(telemetryReads[0]==1,"already scheduled telemetry retry pauses during calibration");
        maintenance.reset();
        System.out.println("PASS: " + checks + " protocol, queue and maintenance checks");
    }
}

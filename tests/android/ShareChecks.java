package de.philipp.amplerlocal;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

/** Isolated emulator only. All credentials and bicycle identifiers here are synthetic. */
public final class ShareChecks extends Instrumentation {
    private static final String ID="0102030405060708";
    private static final String KEY="AQMDBwIDBAU=";
    private int checks;
    private MainActivity activity;
    private BikeApp app;

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    private void check(boolean ok,String label) { if (!ok) throw new AssertionError(label); checks++; }
    private String link(String json) throws Exception {
        String data=Base64.getUrlEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
        return "ampler://share?data="+URLEncoder.encode(data,"UTF-8");
    }
    private String json(long exp) {
        return "{\"bikeId\":\""+ID+"\",\"auth\":\""+KEY+"\",\"gen\":\"G1\",\"exp\":"+exp+",\"v\":1}";
    }
    private void rejects(String uri,long now,String label) throws Exception {
        try { G1Share.parse(uri,now); throw new AssertionError(label); }
        catch (G1Share.Invalid expected) { check(!expected.getMessage().contains(KEY),label); }
    }
    private void makeImage(String content) throws Exception {
        Bitmap screenshot=Bitmap.createBitmap(600,1100,Bitmap.Config.ARGB_8888);
        screenshot.eraseColor(0xff222222);
        if (content!=null) {
            BitMatrix qr=new QRCodeWriter().encode(content,BarcodeFormat.QR_CODE,340,340);
            int[] pixels=new int[340*340];
            for (int y=0;y<340;y++) for(int x=0;x<340;x++) pixels[y*340+x]=qr.get(x,y)?0xff000000:0xffffffff;
            screenshot.setPixels(pixels,0,340,130,620,340,340);
        }
        try(OutputStream out=getTargetContext().getContentResolver().openOutputStream(TestDocument.QR,"wt")) {
            if (!screenshot.compress(Bitmap.CompressFormat.PNG,100,out)) throw new AssertionError("test image");
        } finally { screenshot.recycle(); }
    }
    private View find(View v,String label) {
        if (v instanceof TextView && label.contentEquals(((TextView)v).getText())) return v;
        if (v instanceof ViewGroup) for(int i=0;i<((ViewGroup)v).getChildCount();i++) {
            View hit=find(((ViewGroup)v).getChildAt(i),label); if (hit!=null) return hit;
        }
        return null;
    }
    private void tapImport(int result) throws Exception {
        IntentFilter filter=new IntentFilter(Intent.ACTION_OPEN_DOCUMENT);
        filter.addCategory(Intent.CATEGORY_OPENABLE); filter.addDataType("image/*");
        ActivityMonitor monitor=addMonitor(filter,new ActivityResult(result,new Intent().setData(TestDocument.QR)),true);
        AtomicReference<Throwable> failed=new AtomicReference<>();
        runOnMainSync(() -> {
            try {
                View button=find(activity.getWindow().getDecorView(),"QR-Freigabe importieren");
                check(button!=null && button.isEnabled() && button.isShown(),"normal import entry");
                button.performClick();
            } catch(Throwable e) { failed.set(e); }
        });
        if (failed.get()!=null) throw new AssertionError(failed.get());
        waitForIdleSync();
        check(monitor.getHits()==1,"Android image picker"); removeMonitor(monitor);
        long until=SystemClock.elapsedRealtime()+15000;
        boolean[] busy={true};
        do {
            runOnMainSync(() -> busy[0]=app.importingShare);
            if (busy[0]) SystemClock.sleep(60);
        } while (busy[0] && SystemClock.elapsedRealtime()<until);
        check(!busy[0],"import completed");
    }
    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            activity=(MainActivity)startActivitySync(new Intent(getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            app=(BikeApp)activity.getApplication();
            long now=System.currentTimeMillis(), expiry=now+3600000;
            String json=json(expiry), good=link(json);
            G1Share grant=G1Share.parse(good,now);
            check(grant.bikeId.equals(ID) && grant.expires==expiry && Arrays.equals(grant.auth,Base64.getDecoder().decode(KEY)),"real share schema");
            rejects(link(json(expiry)),expiry,"exact expiry");
            rejects(link(json(now+java.util.concurrent.TimeUnit.DAYS.toMillis(31))),now,"outside sharing window");
            rejects(link(json.replace("\"G1\"","\"G2\"")),now,"unsupported generation");
            rejects(link(json.replace("\"v\":1","\"v\":2")),now,"unsupported version");
            rejects(link(json.replace(KEY,"AQ==")),now,"bad key length");
            rejects(link(json.replace(ID,"wrong")),now,"bad bike ID");
            rejects(link(json.replace("\"v\":1","\"v\":1,\"v\":1")),now,"duplicate field");
            rejects(good+"&data=other",now,"ambiguous link");
            rejects(good.replace("ampler://share","https://example.invalid"),now,"other QR");
            byte[] advertised={1,2,3,4,5,6,7,8,9};
            check(ID.equals(G1Share.advertisedId(advertised,null)) && ID.equals(G1Share.advertisedId(null,Arrays.copyOf(advertised,8))),"advertised identity");
            check(G1Share.advertisedId(null,advertised)==null && G1Share.advertisedId(new byte[5],null)==null,"ambiguous advertisement");
            G1Login login=new G1Login(expiry);
            login.reply(true); login.sent(); login.written(true);
            check(!login.authorized(now),"no confirmation from earlier notifications or write callback");
            login.reply(true); check(login.authorized(now) && !login.authorized(expiry),"confirmed within validity");
            login=new G1Login(expiry); login.sent(); login.reply(true);
            check(!login.authorized(now),"early response waits for write");
            login.written(false); check(!login.authorized(now),"failed write");
            login=new G1Login(expiry); login.sent(); login.reply(true); login.written(true); check(login.authorized(now),"early positive reply");
            check(G1Share.accepted("owner ok".getBytes()) && !G1Share.accepted("UNAUTHORIZED".getBytes()) && !G1Share.accepted(null),"exact bike reply");
            app.ble.shares.remove(ID);
            makeImage(good); tapImport(Activity.RESULT_OK);
            G1ShareStore reopened=new G1ShareStore(app);
            G1Share stored=reopened.get(ID,now);
            check(stored!=null && stored.expires==expiry && Arrays.equals(stored.auth,grant.auth),"screenshot to persisted grant");
            check(reopened.get("0000000000000000",now)==null,"isolation by bike");
            SharedPreferences prefs=app.getSharedPreferences("g1_shares",0);
            check(!prefs.getAll().toString().contains(KEY) && !prefs.getAll().toString().contains("ampler://"),"encrypted storage");
            check(!app.journal.preview().contains(KEY) && !app.ble.g1Authorized(),"no credential in diagnostics or grant from import alone");
            tapImport(Activity.RESULT_CANCELED); check(reopened.get(ID,now)!=null,"picker cancellation retains grant");
            makeImage(link(json(now-1))); tapImport(Activity.RESULT_OK);
            check(app.shareNotice.contains("abgelaufen") && reopened.get(ID,now).expires==expiry,"expired import retains valid grant");
            makeImage(null); tapImport(Activity.RESULT_OK);
            check(app.shareNotice.contains("QR-Code") && reopened.get(ID,now)!=null,"missing QR retains grant");
            check(reopened.get(ID,expiry)==null && !reopened.active(expiry).containsKey(ID),"expired grant discarded");
            result.putString("result",checks+" QR checks passed");
            finish(Activity.RESULT_OK,result);
        } catch(Throwable e) {
            result.putString("failure",e.getClass().getSimpleName()+" "+e.getMessage());
            android.util.Log.e("AmplerQrTest","test failed",e); finish(Activity.RESULT_CANCELED,result);
        }
    }
}

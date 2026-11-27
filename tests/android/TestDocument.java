package de.philipp.amplerlocal;

import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import java.io.*;

/** Private test data only. Allows the same-signed instrumented app to open one test URI. */
public final class TestDocument extends ContentProvider {
    public static final Uri URI=Uri.parse("content://de.philipp.amplerlocal.tests.document/route.gpx");
    @Override public boolean onCreate() { return true; }
    private File document(Uri uri) {
        if(!URI.equals(uri) || getContext().getPackageManager().checkSignatures(Binder.getCallingUid(),android.os.Process.myUid())!=PackageManager.SIGNATURE_MATCH)
            throw new SecurityException("Kein Testdokument");
        return new File(getContext().getCacheDir(),"test-route.gpx");
    }
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(document(uri),ParcelFileDescriptor.parseMode(mode));
    }
    @Override public String getType(Uri uri) { document(uri); return "application/gpx+xml"; }
    @Override public int delete(Uri uri,String where,String[] args) { return document(uri).delete()?1:0; }
    @Override public Uri insert(Uri uri,ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri,ContentValues v,String w,String[] a) { throw new UnsupportedOperationException(); }
    @Override public Cursor query(Uri uri,String[] p,String s,String[] a,String sort) { throw new UnsupportedOperationException(); }
}

package de.philipp.amplerlocal;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.ReaderException;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;

final class ShareImage {
    static G1Share read(ContentResolver resolver, Uri uri) throws IOException, G1Share.Invalid {
        if (uri == null || !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()))
            throw new IOException("Bild nicht verfügbar");
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream input = resolver.openInputStream(uri)) { BitmapFactory.decodeStream(input, null, options); }
        if (options.outWidth < 1 || options.outHeight < 1) throw new IOException("Kein lesbares Bild");
        options.inSampleSize = 1;
        while ((long) Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 2400
                || (long)options.outWidth * options.outHeight / ((long)options.inSampleSize * options.inSampleSize) > 3000000)
            options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap image;
        try (InputStream input = resolver.openInputStream(uri)) { image = BitmapFactory.decodeStream(input, null, options); }
        if (image == null) throw new IOException("Bild konnte nicht gelesen werden");
        int width = image.getWidth(), height = image.getHeight();
        int[] pixels;
        try {
            if ((long)width * height > 3200000) throw new IOException("Bild zu groß");
            pixels = new int[width * height];
            image.getPixels(pixels, 0, width, 0, 0, width, height);
        } finally { image.recycle(); }
        BinaryBitmap qr = new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(width, height, pixels)));
        try {
            String text = new QRCodeReader().decode(qr, Collections.singletonMap(DecodeHintType.TRY_HARDER, Boolean.TRUE)).getText();
            return G1Share.parse(text, System.currentTimeMillis());
        } catch (ReaderException e) {
            throw new G1Share.Invalid("Keinen lesbaren QR-Code gefunden. Wähle den vollständigen Freigabe-Screenshot.");
        }
    }
}

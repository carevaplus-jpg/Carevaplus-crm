package com.carevaplus.jarvis;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/** Shrinks a camera JPEG in memory before it is sent; nothing touches storage. */
final class Jpeg {
    private Jpeg() {}

    static final int MAX_EDGE = 1024;
    static final int QUALITY = 80;

    /** The long edge scaled down to maxEdge, never up. Returns {width, height}. */
    static int[] targetSize(int w, int h, int maxEdge) {
        int longEdge = Math.max(w, h);
        if (longEdge <= maxEdge || longEdge <= 0) return new int[]{w, h};
        double f = (double) maxEdge / longEdge;
        return new int[]{Math.max(1, (int) Math.round(w * f)), Math.max(1, (int) Math.round(h * f))};
    }

    /** EXIF rotation wins; when EXIF says normal, CameraX's own rotation is used. */
    static int rotation(int exifDegrees, int cameraXDegrees) { return exifDegrees != 0 ? exifDegrees : cameraXDegrees; }

    /** Decodes, applies EXIF rotation, scales to maxEdge and re-encodes. Returns null if it cannot be decoded (never the full-size original). */
    static byte[] shrink(byte[] jpeg, int maxEdge, int quality) { return shrink(jpeg, maxEdge, quality, 0); }

    /** As above; fallbackDegrees (from ImageInfo) is used when the EXIF orientation is normal. */
    static byte[] shrink(byte[] jpeg, int maxEdge, int quality, int fallbackDegrees) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, bounds);
            int[] t = targetSize(bounds.outWidth, bounds.outHeight, maxEdge);
            BitmapFactory.Options o = new BitmapFactory.Options();
            int sample = 1;
            while (bounds.outWidth / (sample * 2) >= t[0] && bounds.outHeight / (sample * 2) >= t[1]) sample *= 2;
            o.inSampleSize = sample;
            Bitmap src = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
            if (src == null) return null;

            int degrees = 0;
            try {
                int orient = new ExifInterface(new ByteArrayInputStream(jpeg))
                        .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                if (orient == ExifInterface.ORIENTATION_ROTATE_90) degrees = 90;
                else if (orient == ExifInterface.ORIENTATION_ROTATE_180) degrees = 180;
                else if (orient == ExifInterface.ORIENTATION_ROTATE_270) degrees = 270;
            } catch (IOException ignored) { }

            degrees = rotation(degrees, fallbackDegrees);
            Matrix m = new Matrix();
            if (degrees != 0) m.postRotate(degrees);
            float scale = (float) t[0] / src.getWidth();   // sampling already shrank src; finish to the exact target
            m.postScale(scale, scale);
            Bitmap out = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            out.compress(Bitmap.CompressFormat.JPEG, quality, bos);
            if (out != src) out.recycle();
            src.recycle();
            return bos.toByteArray();
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        }
    }

    static byte[] shrink(byte[] jpeg) { return shrink(jpeg, MAX_EDGE, QUALITY); }
}

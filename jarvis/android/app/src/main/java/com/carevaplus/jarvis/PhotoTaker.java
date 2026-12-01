package com.carevaplus.jarvis;

import android.content.Context;

import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.ImageProxy;
import androidx.core.content.ContextCompat;

import java.nio.ByteBuffer;
import java.util.function.Consumer;

/** Takes one still photo into memory. Nothing is ever written to storage. */
final class PhotoTaker {
    private final Context context;
    private ImageCapture capture;

    PhotoTaker(Context context) { this.context = context; }

    /** The use case to bind next to the preview; call once per camera binding. */
    ImageCapture newUseCase() {
        capture = new ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build();
        return capture;
    }

    /** Both callbacks run on the main thread. The JPEG is already shrunk for sending. */
    void take(Consumer<byte[]> ok, Consumer<String> err) {
        final ImageCapture c = capture;
        if (c == null) { err.accept("The camera isn't ready yet."); return; }
        c.takePicture(ContextCompat.getMainExecutor(context), new ImageCapture.OnImageCapturedCallback() {
            @Override public void onCaptureSuccess(ImageProxy image) {
                try {
                    ByteBuffer buf = image.getPlanes()[0].getBuffer();
                    byte[] raw = new byte[buf.remaining()];
                    buf.get(raw);
                    ok.accept(Jpeg.shrink(raw));
                } catch (RuntimeException e) {
                    err.accept("Couldn't read the photo.");
                } finally {
                    image.close();
                }
            }

            @Override public void onError(ImageCaptureException e) {
                err.accept("Couldn't take the photo: " + e.getMessage());
            }
        });
    }
}

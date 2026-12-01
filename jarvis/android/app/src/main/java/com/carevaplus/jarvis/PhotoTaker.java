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
    /** A captured JPEG exactly as the camera produced it, plus the rotation CameraX says it needs. */
    static final class Shot {
        final byte[] jpeg;
        final int rotationDegrees;
        Shot(byte[] jpeg, int rotationDegrees) { this.jpeg = jpeg; this.rotationDegrees = rotationDegrees; }

        /** Decode, rotate and shrink for sending. Heavy: call off the main thread. */
        byte[] shrunk() throws JarvisClient.JarvisException {
            byte[] out = Jpeg.shrink(jpeg, Jpeg.MAX_EDGE, Jpeg.QUALITY, rotationDegrees);
            if (out == null) throw new JarvisClient.JarvisException("I couldn't prepare the photo. Please try again.");
            return out;
        }
    }

    private final Context context;
    private ImageCapture capture;

    private java.util.function.BooleanSupplier destroyedCheck;

    PhotoTaker(Context context) { this.context = context; }

    /** Late camera callbacks are dropped once this says the screen is gone. */
    void setDestroyedCheck(java.util.function.BooleanSupplier check) { destroyedCheck = check; }

    /** The use case to bind next to the preview; call once per camera binding. */
    ImageCapture newUseCase(int targetRotation) {
        capture = new ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setTargetRotation(targetRotation)
                .build();
        return capture;
    }

    /**
     * Both callbacks run on the main thread. Only copies the raw bytes and closes the image here;
     * call {@link Shot#shrunk()} on a worker thread.
     */
    void take(int targetRotation, Consumer<Shot> ok, Consumer<String> err) {
        final ImageCapture c = capture;
        if (c == null) { err.accept("The camera isn't ready yet."); return; }
        c.setTargetRotation(targetRotation);
        c.takePicture(ContextCompat.getMainExecutor(context), new ImageCapture.OnImageCapturedCallback() {
            @Override public void onCaptureSuccess(ImageProxy image) {
                if (destroyedCheck != null && destroyedCheck.getAsBoolean()) { image.close(); return; }
                Shot shot = null;
                try {
                    ByteBuffer buf = image.getPlanes()[0].getBuffer();
                    byte[] raw = new byte[buf.remaining()];
                    buf.get(raw);
                    shot = new Shot(raw, image.getImageInfo().getRotationDegrees());
                } catch (RuntimeException e) {
                    // reported below
                } finally {
                    image.close();
                }
                try {
                    if (shot != null) ok.accept(shot); else err.accept("Couldn't read the photo.");
                } catch (java.util.concurrent.RejectedExecutionException e) {
                    // the screen closed while the photo was being taken: nothing left to do
                }
            }

            @Override public void onError(ImageCaptureException e) {
                err.accept("Couldn't take the photo: " + e.getMessage());
            }
        });
    }
}

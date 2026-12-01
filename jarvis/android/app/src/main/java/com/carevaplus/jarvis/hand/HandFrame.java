package com.carevaplus.jarvis.hand;

/** One camera frame of hand landmarks: 21 MediaPipe points, normalised 0..1, x already mirrored. */
public final class HandFrame {
    public final float[] x;
    public final float[] y;
    public final long tMs;

    public HandFrame(float[] x, float[] y, long tMs) {
        this.x = x;
        this.y = y;
        this.tMs = tMs;
    }
}

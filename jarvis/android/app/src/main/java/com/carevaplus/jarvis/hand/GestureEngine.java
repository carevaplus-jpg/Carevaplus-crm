package com.carevaplus.jarvis.hand;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns hand landmark frames into pointer gestures: cursor, pinch press/click/drag, swipe back.
 * Pure Java; feed it frames in time order from one thread.
 */
public final class GestureEngine {
    private static final int WRIST = 0, THUMB_TIP = 4, INDEX_TIP = 8, MIDDLE_MCP = 9;

    private static final float FAR_BELOW = 0.16f, NEAR_ABOVE = 0.20f;
    private static final float BOX_LO = 0.15f, BOX_HI = 0.85f;
    private static final float FAR_REF = 0.35f, GAIN_MIN = 1.5f, GAIN_MAX = 4.0f;
    private static final float PRESS_NEAR = 0.30f, PRESS_FAR = 0.35f;
    private static final float RELEASE_NEAR = 0.45f, RELEASE_FAR = 0.50f;
    private static final int PRESS_FRAMES = 2;
    private static final long CLICK_MAX_MS = 400;
    private static final float CLICK_TRAVEL = 0.04f;
    private static final float SWIPE_DX = -0.35f, SWIPE_MAX_DY = 0.15f;
    private static final long SWIPE_WINDOW_MS = 300, SWIPE_GAP_MS = 800;

    private boolean far;
    private boolean present;

    private OneEuroFilter nearX = near(), nearY = near(), farX = farF(), farY = farF();
    private boolean hasAnchor;
    private float anchorX, anchorY;

    private boolean hasCursor;
    private float curX, curY;

    private int pinchFrames;
    private boolean pressed, dragging;
    private long pressT;
    private float pressX, pressY;

    private final long[] histT = new long[32];
    private final float[] histX = new float[32], histY = new float[32];
    private int histN;
    private long lastSwipeT = Long.MIN_VALUE / 2;

    public boolean farMode() {
        return far;
    }

    public List<GestureEvent> update(HandFrame f) {
        List<GestureEvent> out = new ArrayList<>();
        if (f == null) {
            handLost(out);
            return out;
        }
        float scale = dist(f, WRIST, MIDDLE_MCP);
        if (scale < 1e-4f) return out; // degenerate landmarks: ignore the frame
        boolean wasFar = far;
        if (scale < FAR_BELOW) far = true;
        else if (scale > NEAR_ABOVE) far = false;
        double tSec = f.tMs / 1000.0;
        if (far != wasFar) { // restart the smoothing for the filter we switch to
            if (far) { farX = farF(); farY = farF(); } else { nearX = near(); nearY = near(); }
        }
        present = true;
        if (!hasAnchor) {
            hasAnchor = true;
            anchorX = f.x[WRIST];
            anchorY = f.y[WRIST];
        }

        float tipX, tipY;
        if (far) {
            tipX = (float) farX.filter(f.x[INDEX_TIP], tSec);
            tipY = (float) farY.filter(f.y[INDEX_TIP], tSec);
        } else {
            tipX = (float) nearX.filter(f.x[INDEX_TIP], tSec);
            tipY = (float) nearY.filter(f.y[INDEX_TIP], tSec);
        }
        float cx, cy;
        if (far) {
            float gain = clamp(FAR_REF / scale, GAIN_MIN, GAIN_MAX);
            cx = clamp01(0.5f + (tipX - anchorX) * gain);
            cy = clamp01(0.5f + (tipY - anchorY) * gain);
        } else {
            cx = clamp01((tipX - BOX_LO) / (BOX_HI - BOX_LO));
            cy = clamp01((tipY - BOX_LO) / (BOX_HI - BOX_LO));
        }
        float dx = hasCursor ? cx - curX : 0f;
        float dy = hasCursor ? cy - curY : 0f;
        hasCursor = true;
        curX = cx;
        curY = cy;
        // The cursor keeps following the hand while pressed or dragging.
        out.add(new GestureEvent(GestureEvent.CURSOR, cx, cy, dx, dy));

        float ratio = dist(f, THUMB_TIP, INDEX_TIP) / scale;
        updatePinch(f.tMs, ratio, dx, dy, out);
        detectSwipe(f, out);
        return out;
    }

    private void updatePinch(long t, float ratio, float dx, float dy, List<GestureEvent> out) {
        float pressBelow = far ? PRESS_FAR : PRESS_NEAR;
        float releaseAbove = far ? RELEASE_FAR : RELEASE_NEAR;
        if (!pressed) {
            pinchFrames = ratio < pressBelow ? pinchFrames + 1 : 0;
            if (pinchFrames >= PRESS_FRAMES) {
                pressed = true;
                dragging = false;
                pressT = t;
                pressX = curX;
                pressY = curY;
                out.add(new GestureEvent(GestureEvent.PRESS, curX, curY, 0, 0));
            }
            return;
        }
        if (ratio > releaseAbove) {
            out.add(new GestureEvent(GestureEvent.RELEASE, curX, curY, 0, 0));
            boolean click = !dragging && t - pressT <= CLICK_MAX_MS && travel() < CLICK_TRAVEL;
            if (click) out.add(new GestureEvent(GestureEvent.CLICK, curX, curY, 0, 0));
            pressed = false;
            dragging = false;
            pinchFrames = 0;
            return;
        }
        if (!dragging && (t - pressT > CLICK_MAX_MS || travel() >= CLICK_TRAVEL)) dragging = true;
        if (dragging) out.add(new GestureEvent(GestureEvent.DRAG, curX, curY, dx, dy));
    }

    private float travel() {
        return (float) Math.hypot(curX - pressX, curY - pressY);
    }

    private void detectSwipe(HandFrame f, List<GestureEvent> out) {
        long t = f.tMs;
        float wx = f.x[WRIST], wy = f.y[WRIST];
        // drop old samples, then record this one
        int keep = 0;
        for (int i = 0; i < histN; i++) {
            if (t - histT[i] <= SWIPE_WINDOW_MS && histT[i] <= t) {
                histT[keep] = histT[i]; histX[keep] = histX[i]; histY[keep] = histY[i];
                keep++;
            }
        }
        histN = keep;
        if (histN == histT.length) { // overflow guard: discard the oldest
            System.arraycopy(histT, 1, histT, 0, histN - 1);
            System.arraycopy(histX, 1, histX, 0, histN - 1);
            System.arraycopy(histY, 1, histY, 0, histN - 1);
            histN--;
        }
        histT[histN] = t; histX[histN] = wx; histY[histN] = wy;
        histN++;

        if (pressed || pinchFrames > 0) return; // a pinch is in progress: not a swipe
        if (t - lastSwipeT < SWIPE_GAP_MS) return;
        for (int i = 0; i < histN - 1; i++) {
            if (wx - histX[i] <= SWIPE_DX && Math.abs(wy - histY[i]) < SWIPE_MAX_DY) {
                lastSwipeT = t;
                histN = 0;
                out.add(new GestureEvent(GestureEvent.SWIPE_BACK, curX, curY, wx - histX[i], wy - histY[i]));
                return;
            }
        }
    }

    private void handLost(List<GestureEvent> out) {
        if (!present) return; // already lost: stay quiet
        present = false;
        if (pressed) out.add(new GestureEvent(GestureEvent.RELEASE, curX, curY, 0, 0));
        out.add(new GestureEvent(GestureEvent.HAND_LOST, curX, curY, 0, 0));
        pressed = false;
        dragging = false;
        pinchFrames = 0;
        histN = 0;
        hasAnchor = false;
        nearX = near(); nearY = near(); farX = farF(); farY = farF();
        // curX/curY stay where they were; the first frame after return reports dx = dy = 0
        hasCursor = false;
    }

    private static OneEuroFilter near() { return new OneEuroFilter(1.0, 0.02, 1.0); }
    private static OneEuroFilter farF() { return new OneEuroFilter(0.6, 0.01, 1.0); }

    private static float dist(HandFrame f, int a, int b) {
        return (float) Math.hypot(f.x[a] - f.x[b], f.y[a] - f.y[b]);
    }

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }
    private static float clamp01(float v) { return clamp(v, 0f, 1f); }
}

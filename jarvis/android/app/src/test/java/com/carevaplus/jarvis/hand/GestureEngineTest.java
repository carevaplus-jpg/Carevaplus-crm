package com.carevaplus.jarvis.hand;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class GestureEngineTest {
    private static final float NEAR = 0.25f;

    /** 21 landmarks: wrist (0), thumb tip (4), index tip (8), middle MCP (9) set; rest at the wrist. */
    private static HandFrame frame(long t, float wx, float wy, float scale,
                                   float tx, float ty, float pinchRatio) {
        float[] x = new float[21];
        float[] y = new float[21];
        for (int i = 0; i < 21; i++) { x[i] = wx; y[i] = wy; }
        x[9] = wx; y[9] = wy - scale;
        x[8] = tx; y[8] = ty;
        x[4] = tx + pinchRatio * scale; y[4] = ty;
        return new HandFrame(x, y, t);
    }

    private static HandFrame open(long t, float tx, float ty, float scale) {
        return frame(t, 0.5f, 0.7f, scale, tx, ty, 0.8f);
    }

    private static HandFrame pinch(long t, float tx, float ty, float scale) {
        return frame(t, 0.5f, 0.7f, scale, tx, ty, 0.15f);
    }

    private static boolean has(List<GestureEvent> ev, String type) {
        for (GestureEvent e : ev) if (e.type.equals(type)) return true;
        return false;
    }

    private static GestureEvent last(List<GestureEvent> ev, String type) {
        GestureEvent r = null;
        for (GestureEvent e : ev) if (e.type.equals(type)) r = e;
        return r;
    }

    private static List<GestureEvent> feed(GestureEngine g, List<GestureEvent> all, HandFrame f) {
        List<GestureEvent> ev = g.update(f);
        all.addAll(ev);
        return ev;
    }

    @Test
    public void nearCursorMapsBox() {
        float[][] cases = {{0.15f, 0f}, {0.85f, 1f}, {0.5f, 0.5f}};
        for (float[] c : cases) {
            GestureEngine g = new GestureEngine();
            GestureEvent e = last(g.update(open(0, c[0], c[0], NEAR)), GestureEvent.CURSOR);
            assertEquals(c[1], e.x, 1e-4);
            assertEquals(c[1], e.y, 1e-4);
        }
        GestureEngine g = new GestureEngine();
        GestureEvent e = last(g.update(open(0, 0.05f, 0.95f, NEAR)), GestureEvent.CURSOR);
        assertEquals(0f, e.x, 1e-6);
        assertEquals(1f, e.y, 1e-6);
    }

    @Test
    public void farModeAmplifiesMotion() {
        GestureEngine g = new GestureEngine();
        float scale = 0.10f;
        GestureEvent a = null;
        long t = 0;
        for (int i = 0; i < 20; i++, t += 33) a = last(g.update(open(t, 0.50f, 0.5f, scale)), GestureEvent.CURSOR);
        assertTrue(g.farMode());
        GestureEvent b = null;
        for (int i = 0; i < 40; i++, t += 33) b = last(g.update(open(t, 0.55f, 0.5f, scale)), GestureEvent.CURSOR);
        assertTrue("moved " + (b.x - a.x), b.x - a.x >= 0.15f);
    }

    @Test
    public void modeHysteresis() {
        GestureEngine g = new GestureEngine();
        g.update(open(0, 0.5f, 0.5f, 0.25f));
        assertFalse(g.farMode());
        g.update(open(33, 0.5f, 0.5f, 0.18f));
        assertFalse("0.18 keeps near", g.farMode());
        g.update(open(66, 0.5f, 0.5f, 0.15f));
        assertTrue(g.farMode());
        g.update(open(99, 0.5f, 0.5f, 0.18f));
        assertTrue("0.18 keeps far", g.farMode());
        g.update(open(132, 0.5f, 0.5f, 0.21f));
        assertFalse(g.farMode());
    }

    @Test
    public void quickPinchClicks() {
        GestureEngine g = new GestureEngine();
        List<GestureEvent> all = new ArrayList<>();
        long t = 0;
        for (int i = 0; i < 3; i++, t += 33) feed(g, all, open(t, 0.5f, 0.5f, NEAR));
        feed(g, all, pinch(t, 0.5f, 0.5f, NEAR)); t += 33;
        assertFalse(has(all, GestureEvent.PRESS));
        feed(g, all, pinch(t, 0.5f, 0.5f, NEAR)); t += 33;
        assertTrue(has(all, GestureEvent.PRESS));
        feed(g, all, open(t, 0.5f, 0.5f, NEAR));
        assertTrue(has(all, GestureEvent.RELEASE));
        assertTrue(has(all, GestureEvent.CLICK));
        assertFalse(has(all, GestureEvent.DRAG));
    }

    @Test
    public void longPinchDragsNoClick() {
        GestureEngine g = new GestureEngine();
        List<GestureEvent> all = new ArrayList<>();
        long t = 0;
        for (int i = 0; i < 3; i++, t += 33) feed(g, all, open(t, 0.5f, 0.5f, NEAR));
        for (int i = 0; i < 20; i++, t += 33) feed(g, all, pinch(t, 0.5f, 0.5f, NEAR)); // ~600 ms
        assertTrue(has(all, GestureEvent.DRAG));
        feed(g, all, open(t, 0.5f, 0.5f, NEAR));
        assertTrue(has(all, GestureEvent.RELEASE));
        assertFalse(has(all, GestureEvent.CLICK));
    }

    @Test
    public void movementWhilePinchedDragsWithDeltas() {
        GestureEngine g = new GestureEngine();
        List<GestureEvent> all = new ArrayList<>();
        long t = 0;
        for (int i = 0; i < 3; i++, t += 33) feed(g, all, open(t, 0.4f, 0.5f, NEAR));
        feed(g, all, pinch(t, 0.4f, 0.5f, NEAR)); t += 33;
        feed(g, all, pinch(t, 0.4f, 0.5f, NEAR)); t += 33;
        float sum = 0;
        for (int i = 0; i < 15; i++, t += 33) {
            List<GestureEvent> ev = g.update(pinch(t, 0.4f + 0.02f * (i + 1), 0.5f, NEAR));
            GestureEvent d = last(ev, GestureEvent.DRAG);
            if (d != null) sum += d.dx;
        }
        assertTrue("drag dx " + sum, sum > 0.1f);
        List<GestureEvent> ev = g.update(open(t, 0.7f, 0.5f, NEAR));
        assertTrue(has(ev, GestureEvent.RELEASE));
        assertFalse(has(ev, GestureEvent.CLICK));
    }

    private List<GestureEvent> swipe(GestureEngine g, long t0, List<GestureEvent> all) {
        // wrist 0.8 -> 0.4 over 200 ms (5 frames at 50 ms), level
        List<GestureEvent> got = new ArrayList<>();
        for (int i = 0; i <= 4; i++) {
            List<GestureEvent> ev = g.update(frame(t0 + i * 50L, 0.8f - 0.1f * i, 0.5f, NEAR, 0.5f, 0.5f, 0.8f));
            got.addAll(ev);
        }
        all.addAll(got);
        return got;
    }

    @Test
    public void swipeLeftGoesBack() {
        GestureEngine g = new GestureEngine();
        List<GestureEvent> all = new ArrayList<>();
        g.update(frame(0, 0.8f, 0.5f, NEAR, 0.5f, 0.5f, 0.8f));
        List<GestureEvent> got = swipe(g, 33, all);
        assertTrue(has(got, GestureEvent.SWIPE_BACK));
    }

    @Test
    public void slowDriftIsNotASwipe() {
        GestureEngine g = new GestureEngine();
        boolean any = false;
        for (int i = 0; i < 40; i++) {
            any |= has(g.update(frame(i * 100L, 0.9f - 0.015f * i, 0.5f, NEAR, 0.5f, 0.5f, 0.8f)),
                    GestureEvent.SWIPE_BACK);
        }
        assertFalse(any);
    }

    @Test
    public void swipeRateLimited() {
        GestureEngine g = new GestureEngine();
        List<GestureEvent> all = new ArrayList<>();
        swipe(g, 0, all);
        assertEquals(1, count(all, GestureEvent.SWIPE_BACK));
        g.update(frame(250, 0.8f, 0.5f, NEAR, 0.5f, 0.5f, 0.8f)); // hand returns
        swipe(g, 300, all);                                         // 300..500 ms: within 800 ms
        assertEquals(1, count(all, GestureEvent.SWIPE_BACK));
        g.update(frame(1100, 0.8f, 0.5f, NEAR, 0.5f, 0.5f, 0.8f));
        swipe(g, 1150, all);                                        // > 800 ms after the first
        assertEquals(2, count(all, GestureEvent.SWIPE_BACK));
    }

    @Test
    public void noSwipeWhilePressed() {
        GestureEngine g = new GestureEngine();
        boolean any = false;
        g.update(frame(0, 0.8f, 0.5f, NEAR, 0.5f, 0.5f, 0.15f));
        for (int i = 1; i <= 8; i++) {
            any |= has(g.update(frame(i * 40L, 0.8f - 0.06f * i, 0.5f, NEAR, 0.5f, 0.5f, 0.15f)),
                    GestureEvent.SWIPE_BACK);
        }
        assertFalse(any);
    }

    private static int count(List<GestureEvent> ev, String type) {
        int n = 0;
        for (GestureEvent e : ev) if (e.type.equals(type)) n++;
        return n;
    }

    @Test
    public void handLostWhilePressedReleasesWithoutClick() {
        GestureEngine g = new GestureEngine();
        List<GestureEvent> all = new ArrayList<>();
        long t = 0;
        for (int i = 0; i < 3; i++, t += 33) feed(g, all, open(t, 0.5f, 0.5f, NEAR));
        feed(g, all, pinch(t, 0.5f, 0.5f, NEAR)); t += 33;
        feed(g, all, pinch(t, 0.5f, 0.5f, NEAR));
        assertTrue(has(all, GestureEvent.PRESS));
        List<GestureEvent> lost = g.update(null);
        assertTrue(has(lost, GestureEvent.HAND_LOST));
        assertTrue(has(lost, GestureEvent.RELEASE));
        assertFalse(has(lost, GestureEvent.CLICK));
        assertFalse(has(lost, GestureEvent.CURSOR));
        assertTrue(g.update(null).isEmpty()); // repeated nulls are silent
    }

    @Test
    public void handLostWhileNotPressedOnlyReportsLost() {
        GestureEngine g = new GestureEngine();
        g.update(open(0, 0.5f, 0.5f, NEAR));
        List<GestureEvent> lost = g.update(null);
        assertEquals(1, lost.size());
        assertEquals(GestureEvent.HAND_LOST, lost.get(0).type);
    }

    @Test
    public void singleFramePinchIgnored() {
        GestureEngine g = new GestureEngine();
        List<GestureEvent> all = new ArrayList<>();
        long t = 0;
        feed(g, all, open(t, 0.5f, 0.5f, NEAR)); t += 33;
        feed(g, all, pinch(t, 0.5f, 0.5f, NEAR)); t += 33;
        feed(g, all, open(t, 0.5f, 0.5f, NEAR)); t += 33;
        feed(g, all, open(t, 0.5f, 0.5f, NEAR));
        assertFalse(has(all, GestureEvent.PRESS));
        assertFalse(has(all, GestureEvent.CLICK));
    }

    @Test
    public void farAnchorResetsAfterHandLost() {
        GestureEngine g = new GestureEngine();
        float s = 0.10f;
        long t = 0;
        for (int i = 0; i < 5; i++, t += 33) g.update(frame(t, 0.3f, 0.5f, s, 0.3f, 0.5f, 0.8f));
        g.update(null);
        // hand reappears elsewhere: first frame is the new anchor, so cursor is centred
        GestureEvent e = last(g.update(frame(t, 0.7f, 0.5f, s, 0.7f, 0.5f, 0.8f)), GestureEvent.CURSOR);
        assertEquals(0.5f, e.x, 1e-4);
        assertEquals(0.5f, e.y, 1e-4);
    }
}

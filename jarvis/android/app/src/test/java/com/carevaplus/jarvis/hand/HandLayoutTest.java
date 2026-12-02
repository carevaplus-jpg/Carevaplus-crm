package com.carevaplus.jarvis.hand;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HandLayoutTest {
    private static final float SIZE = 72f, MARGIN = 8f;

    private static void check(float w, float h, boolean far) {
        HandLayout l = HandLayout.compute(w, h, SIZE, far, MARGIN, 4);
        float half = l.effectiveSize / 2f;
        String tag = w + "x" + h + (far ? " far" : " near");
        for (int i = 0; i < 4; i++) {
            float x = l.centres[i][0], y = l.centres[i][1];
            assertTrue(tag + " button " + i + " off-screen", x - half >= MARGIN - 0.01f && x + half <= w - MARGIN + 0.01f
                    && y - half >= MARGIN - 0.01f && y + half <= h - MARGIN + 0.01f);
            for (int j = i + 1; j < 4; j++) {
                boolean overlap = Math.abs(x - l.centres[j][0]) < l.effectiveSize - 0.01f
                        && Math.abs(y - l.centres[j][1]) < l.effectiveSize - 0.01f;
                assertTrue(tag + " buttons " + i + "," + j + " overlap", !overlap);
            }
            // clear of the core's square
            boolean hitsCore = Math.abs(x - l.coreCx) < half + l.coreSize / 2f && Math.abs(y - l.coreCy) < half + l.coreSize / 2f;
            assertTrue(tag + " button " + i + " covers the core", !hitsCore);
        }
    }

    @Test
    public void fitsOnScreenWithoutOverlapForAllWidths() {
        for (float w = 360; w <= 480; w += 20) {
            float h = w * 2f;                                    // tall phone
            for (boolean far : new boolean[]{false, true}) {
                check(w, h, far);                                // portrait
                check(h, w, far);                                // landscape
            }
        }
        check(360, 640, true);
        check(360, 640, false);
        check(640, 360, true);
    }
}

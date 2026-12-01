package com.carevaplus.jarvis.hand;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class OneEuroFilterTest {
    @Test
    public void constantInputConvergesToItself() {
        OneEuroFilter f = new OneEuroFilter(1.0, 0.02, 1.0);
        double out = 0;
        for (int i = 0; i < 60; i++) out = f.filter(0.42, i / 30.0);
        assertEquals(0.42, out, 1e-6);
    }

    @Test
    public void jitterAtRestIsReducedByHalfOrMore() {
        OneEuroFilter f = new OneEuroFilter(1.0, 0.02, 1.0);
        double inMax = 0, outMax = 0;
        for (int i = 0; i < 120; i++) {
            double in = 0.5 + ((i % 2 == 0) ? 0.01 : -0.01);
            double out = f.filter(in, i / 30.0);
            if (i >= 30) {
                inMax = Math.max(inMax, Math.abs(in - 0.5));
                outMax = Math.max(outMax, Math.abs(out - 0.5));
            }
        }
        assertTrue("out " + outMax + " in " + inMax, outMax <= inMax * 0.5);
    }

    @Test
    public void firstSamplePassesThrough() {
        OneEuroFilter f = new OneEuroFilter(1.0, 0.02, 1.0);
        assertEquals(0.7, f.filter(0.7, 5.0), 1e-9);
    }
}

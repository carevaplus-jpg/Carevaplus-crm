package com.carevaplus.jarvis.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TurnPolicyTest {
    @Test public void lockedWhenKeyguardUpOrScreenOff() {
        assertFalse(TurnPolicy.isLocked(false, true));
        assertTrue(TurnPolicy.isLocked(true, true));
        assertTrue(TurnPolicy.isLocked(false, false));
        assertTrue(TurnPolicy.isLocked(true, false));
    }

    @Test public void cooldownScalesWithReplyAndIsBounded() {
        assertEquals(0, TurnPolicy.cooldownMs(0));
        assertEquals(1500, TurnPolicy.cooldownMs(5));
        assertEquals(70 * 100, TurnPolicy.cooldownMs(100));
        assertEquals(20_000, TurnPolicy.cooldownMs(5000));
    }
}

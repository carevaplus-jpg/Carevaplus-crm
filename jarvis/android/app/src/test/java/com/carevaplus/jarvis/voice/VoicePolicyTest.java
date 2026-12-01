package com.carevaplus.jarvis.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class VoicePolicyTest {
    private static final long NOW = 1_800_000_000L;
    private static final long LATER = NOW + 86_400L * 10;

    @Test public void noKeyIsOffline() {
        assertEquals("offline", VoicePolicy.choose(false, NOW, 0, 10_000, LATER, 50));
    }

    @Test public void withinCreditsIsEleven() {
        assertEquals("eleven", VoicePolicy.choose(true, NOW, 1000, 10_000, LATER, 200));
    }

    @Test public void overCreditsBeforeResetIsOffline() {
        assertEquals("offline", VoicePolicy.choose(true, NOW, 9_900, 10_000, LATER, 200));
    }

    @Test public void afterResetIsEleven() {
        assertEquals("eleven", VoicePolicy.choose(true, LATER + 1, 9_900, 10_000, LATER, 200));
    }

    @Test public void networkErrorIsNotExhaustion() {
        assertFalse(VoicePolicy.isExhaustion(new ElevenLabsTts.ElevenException(false)));
        assertTrue(VoicePolicy.isExhaustion(new ElevenLabsTts.ElevenException(true)));
    }

    @Test public void announceOnlyOnce() {
        assertTrue(VoicePolicy.shouldAnnounceOffline(false));
        assertFalse(VoicePolicy.shouldAnnounceOffline(true));
        assertFalse(VoicePolicy.shouldAnnounceBack(false, LATER + 1, LATER));
        assertFalse(VoicePolicy.shouldAnnounceBack(true, NOW, LATER));
        assertTrue(VoicePolicy.shouldAnnounceBack(true, LATER, LATER));
    }

    @Test public void speakableStripsMarkupAndCaps() {
        assertEquals("Hello there", VoicePolicy.speakable("  **Hello** • there ☐ "));
        assertEquals(3900, VoicePolicy.speakable(new String(new char[5000]).replace('\0', 'a')).length());
    }

    // ---- per-reply plan (announcement cycle)
    private static VoicePolicy.Plan plan(long now, long used, long reset, boolean announced, long forReset, boolean exhausted) {
        return VoicePolicy.plan(true, now, used, 10_000, reset, 100, announced, forReset, exhausted);
    }

    @Test public void offlineAnnouncedOncePerCycle() {
        VoicePolicy.Plan first = plan(NOW, 9_950, LATER, false, 0, false);
        assertEquals("offline", first.choice);
        assertTrue(first.announceOffline);
        assertEquals(LATER, first.forReset);
        assertFalse(plan(NOW + 5, 9_950, LATER, true, first.forReset, false).announceOffline);
        assertFalse(plan(NOW, 9_950, LATER, true, first.forReset, false).announceBack);
    }

    @Test public void noKeyNeverAnnounces() {
        VoicePolicy.Plan p = VoicePolicy.plan(false, NOW, 0, 10_000, LATER, 100, false, 0, false);
        assertEquals("offline", p.choice);
        assertFalse(p.announceOffline);
    }

    @Test public void backStaysDueUntilTheFlagIsCleared() {
        long after = LATER + 10;
        long newReset = LATER + 86_400L * 30;     // the refresh has moved the reset a month ahead; must not matter
        VoicePolicy.Plan a = plan(after, 0, newReset, true, LATER, false);
        assertEquals("eleven", a.choice);
        assertTrue(a.announceBack);
        assertTrue(plan(after + 60, 100, newReset, true, LATER, false).announceBack);   // first reply interrupted: still due
        assertFalse(plan(after + 120, 200, newReset, false, LATER, false).announceBack); // cleared: never again
    }

    @Test public void nextCycleAnnouncesOfflineAgain() {
        long newReset = LATER + 86_400L * 30;
        assertTrue(plan(LATER + 100, 9_990, newReset, false, LATER, false).announceOffline);
    }

    @Test public void networkFailureTouchesNothing() {
        VoicePolicy.Plan p = plan(NOW, 1_000, LATER, false, 0, false);   // the eleven reply that then fails
        assertEquals("eleven", p.choice);
        assertFalse(p.announceOffline);
        assertFalse(p.announceBack);
    }

    @Test public void testVoiceWritingTheResetDoesNotBreakTheCycle() {
        long overwritten = LATER + 86_400L * 30;
        assertTrue(plan(LATER + 1, 500, overwritten, true, LATER, false).announceBack);
        assertFalse(plan(NOW, 500, overwritten, true, LATER, false).announceBack);
    }

    @Test public void exhaustedWindowForcesOffline() {
        assertEquals("offline", plan(NOW, 100, LATER, false, 0, true).choice);
    }

    @Test public void privateBrainNeverUsesEleven() {
        assertFalse(VoicePolicy.mayUseEleven("local", true, true, 1000, 0));
        assertFalse(VoicePolicy.mayUseEleven("computer", true, true, 1000, 0));
        assertTrue(VoicePolicy.mayUseEleven("groq", true, true, 1000, 0));
    }

    @Test public void needsKeyAndNetwork() {
        assertFalse(VoicePolicy.mayUseEleven("groq", false, true, 1000, 0));
        assertFalse(VoicePolicy.mayUseEleven("groq", true, false, 1000, 0));
    }

    @Test public void networkFailureIsSkippedForAMinute() {
        assertFalse(VoicePolicy.mayUseEleven("groq", true, true, 1030, 1000));
        assertFalse(VoicePolicy.mayUseEleven("groq", true, true, 1059, 1000));
        assertTrue(VoicePolicy.mayUseEleven("groq", true, true, 1060, 1000));
    }
}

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
}

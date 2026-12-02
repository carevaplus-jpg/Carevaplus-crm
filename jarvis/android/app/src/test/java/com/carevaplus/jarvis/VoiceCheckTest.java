package com.carevaplus.jarvis;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class VoiceCheckTest {
    private static VoiceCheck.Facts good() {
        VoiceCheck.Facts f = new VoiceCheck.Facts();
        f.ttsEngines = Arrays.asList("com.google.android.tts");
        f.ttsInitOk = true;
        f.ukAvailable = true;
        f.taAvailable = true;
        f.sttAvailable = true;
        f.micGranted = true;
        f.notifGranted = true;
        f.wakeEnabled = true;
        f.wakeRunning = true;
        f.wakeEngineOk = true;
        f.offlineVoiceReady = true;
        f.elevenKey = "sk_x";
        f.elevenVoice = "abc";
        return f;
    }

    private static VoiceCheck.Item item(List<VoiceCheck.Item> l, String id) {
        for (VoiceCheck.Item i : l) if (i.id.equals(id)) return i;
        throw new AssertionError("no item " + id);
    }

    @Test public void noEngineFailsWithInstallFix() {
        VoiceCheck.Facts f = good();
        f.ttsEngines = Arrays.asList();
        f.ttsInitOk = false;
        VoiceCheck.Item i = item(VoiceCheck.evaluate(f), "tts_engine");
        assertFalse(i.ok);
        assertEquals("install_tts", i.fixAction);
    }

    @Test public void engineThatWillNotStartOffersSettings() {
        VoiceCheck.Facts f = good();
        f.ttsInitOk = false;
        assertEquals("tts_settings", item(VoiceCheck.evaluate(f), "tts_engine").fixAction);
    }

    @Test public void allGoodAllPass() {
        for (VoiceCheck.Item i : VoiceCheck.evaluate(good())) {
            assertTrue(i.id, i.ok);
            assertNull(i.id, i.fixAction);
        }
    }

    @Test public void micDeniedOffersGrant() {
        VoiceCheck.Facts f = good();
        f.micGranted = false;
        VoiceCheck.Item i = item(VoiceCheck.evaluate(f), "mic");
        assertFalse(i.ok);
        assertEquals("grant_mic", i.fixAction);
    }

    @Test public void wakeOffOffersEnable() {
        VoiceCheck.Facts f = good();
        f.wakeEnabled = false;
        f.wakeRunning = false;
        assertEquals("enable_wake", item(VoiceCheck.evaluate(f), "wake").fixAction);
    }

    @Test public void wakeOnButNotRunningOffersOppoGuide() {
        VoiceCheck.Facts f = good();
        f.wakeRunning = false;
        assertEquals("oppo_guide", item(VoiceCheck.evaluate(f), "wake").fixAction);
    }

    @Test public void reportListsFailures() {
        VoiceCheck.Facts f = good();
        f.micGranted = false;
        f.offlineVoiceReady = false;
        String r = VoiceCheck.report(VoiceCheck.evaluate(f));
        assertTrue(r, r.contains("Needs fixing: Microphone permission"));
        assertTrue(r, r.contains("Needs fixing: Offline English voice"));
        assertTrue(r, r.contains("OK: Phone speaker engine"));
        assertTrue(r, r.contains("2 item(s) need fixing."));
        assertFalse(r.contains("sk_x"));
    }

    @Test public void elevenRowIsOptionalAndNotCountedAsFailure() {
        VoiceCheck.Facts f = good();
        f.elevenKey = "";
        VoiceCheck.Item e = item(VoiceCheck.evaluate(f), "eleven");
        assertFalse(e.ok);
        assertTrue(e.optional);
        String r = VoiceCheck.report(VoiceCheck.evaluate(f));
        assertTrue(r, r.contains("Everything checked is fine."));
        assertFalse(r, r.contains("Needs fixing: ElevenLabs"));
    }

    @Test public void languageExtrasOffShowsResetLineThatIsInformational() {
        VoiceCheck.Facts f = good();
        f.sttExtrasOff = true;
        VoiceCheck.Item i = item(VoiceCheck.evaluate(f), "stt_extras");
        assertTrue(i.optional);
        assertEquals("reset_stt_extras", i.fixAction);
        assertTrue(i.detail, i.detail.contains("off (phone didn't accept them)"));
        assertTrue(VoiceCheck.report(VoiceCheck.evaluate(f)).contains("Everything checked is fine."));
    }
}

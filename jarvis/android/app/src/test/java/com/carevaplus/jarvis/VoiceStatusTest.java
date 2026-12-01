package com.carevaplus.jarvis;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class VoiceStatusTest {
    @Test public void sameReasonReportedOnce() {
        VoiceStatus s = new VoiceStatus();
        List<String> got = new ArrayList<>();
        s.listen(got::add);
        s.report("no_tts_engine");
        s.report("no_tts_engine");
        assertEquals(1, got.size());
    }

    @Test public void differentReasonsBothDelivered() {
        VoiceStatus s = new VoiceStatus();
        List<String> got = new ArrayList<>();
        s.listen(got::add);
        s.report("no_tts_engine");
        s.report("tts_init_failed");
        assertEquals(2, got.size());
    }

    @Test public void reasonReportedBeforeAnyoneListensIsHeldOnce() {
        VoiceStatus s = new VoiceStatus();
        s.report("tts_init_failed");
        List<String> got = new ArrayList<>();
        s.listen(got::add);
        assertEquals(1, got.size());
        List<String> later = new ArrayList<>();
        s.listen(later::add);
        assertEquals(0, later.size());
    }

    @Test public void unlistenedListenerGetsNothing() {
        VoiceStatus s = new VoiceStatus();
        List<String> got = new ArrayList<>();
        java.util.function.Consumer<String> l = got::add;
        s.listen(l);
        s.unlisten(l);
        s.report("x");
        assertEquals(0, got.size());
    }
}

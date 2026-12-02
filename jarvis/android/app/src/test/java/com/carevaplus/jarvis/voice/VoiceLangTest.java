package com.carevaplus.jarvis.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

import java.util.Arrays;
import java.util.Map;

public class VoiceLangTest {
    private static final String LANGUAGE = "android.speech.extra.LANGUAGE";
    private static final String DETECT = "android.speech.extra.ENABLE_LANGUAGE_DETECTION";
    private static final String ALLOWED = "android.speech.extra.LANGUAGE_DETECTION_ALLOWED_LANGUAGES";

    @Test public void api34AutoDetectsBothLanguages() {
        Map<String, Object> x = VoiceLang.extras(34, "auto", "");
        assertEquals("en-IN", x.get(LANGUAGE));
        assertEquals(Boolean.TRUE, x.get(DETECT));
        assertEquals(Arrays.asList("en-IN", "ta-IN"), x.get(ALLOWED));
    }

    @Test public void api30AutoUsesLastTamil() {
        Map<String, Object> x = VoiceLang.extras(30, "auto", "ta");
        assertEquals("ta-IN", x.get(LANGUAGE));
        assertFalse(x.containsKey(DETECT));
        assertFalse(x.containsKey(ALLOWED));
        assertEquals("en-IN", VoiceLang.extras(30, "auto", "en").get(LANGUAGE));
        assertEquals("en-IN", VoiceLang.extras(30, "auto", null).get(LANGUAGE));
    }

    @Test public void api30EnglishIsFixed() {
        Map<String, Object> x = VoiceLang.extras(30, "en", "ta");
        assertEquals("en-IN", x.get(LANGUAGE));
        assertFalse(x.containsKey(DETECT));
    }

    @Test public void tamilIsFixed() {
        assertEquals("ta-IN", VoiceLang.extras(30, "ta", "en").get(LANGUAGE));
        Map<String, Object> x = VoiceLang.extras(34, "ta", "en");
        assertEquals("ta-IN", x.get(LANGUAGE));
        assertFalse(x.containsKey(DETECT));
    }

    @Test public void unknownSettingMeansAuto() {
        assertEquals(Boolean.TRUE, VoiceLang.extras(35, null, "").get(DETECT));
    }
}

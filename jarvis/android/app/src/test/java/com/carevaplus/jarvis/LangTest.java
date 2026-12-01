package com.carevaplus.jarvis;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LangTest {
    @Test public void english() { assertEquals(Lang.EN, Lang.detect("turn on the TV")); }
    @Test public void tamil() { assertEquals(Lang.TA, Lang.detect("டிவி ஆன் பண்ணு")); }
    @Test public void mixedScript() {
        assertEquals(Lang.TA, Lang.detect("YouTube டிவியில் போடு"));
        assertEquals(Lang.EN, Lang.detect("open யூடியூப் on the TV please now"));
    }
    @Test public void emptyAndNull() {
        assertEquals(Lang.EN, Lang.detect(""));
        assertEquals(Lang.EN, Lang.detect(null));
    }
    @Test public void phrasesBothLanguages() {
        assertEquals("Done.", Phrases.get("done", Lang.EN));
        assertEquals("சரி, முடிந்தது.", Phrases.get("done", Lang.TA));
        assertEquals("Please unlock the phone first.", Phrases.get("unlock", Lang.EN));
    }
}

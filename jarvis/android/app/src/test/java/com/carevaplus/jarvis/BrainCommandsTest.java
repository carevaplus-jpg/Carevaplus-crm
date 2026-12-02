package com.carevaplus.jarvis;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class BrainCommandsTest {
    @Test public void heavyModelSwitchesToNvidia() {
        BrainCommands.Command c = BrainCommands.parse("use the heavy model");
        assertNotNull(c);
        assertEquals(BrainCommands.Kind.SWITCH, c.kind);
        assertEquals("nvidia", c.providerId);
    }

    @Test public void switchToGroqKeepsRemainder() {
        BrainCommands.Command c = BrainCommands.parse("Jarvis, switch to Groq and plan tomorrow's shifts");
        assertNotNull(c);
        assertEquals("groq", c.providerId);
        assertEquals("plan tomorrow's shifts", c.remainder);
    }

    @Test public void goOfflineSwitchesToLocal() {
        BrainCommands.Command c = BrainCommands.parse("go offline");
        assertNotNull(c);
        assertEquals("local", c.providerId);
    }

    @Test public void whichBrainIsStatus() {
        BrainCommands.Command c = BrainCommands.parse("which brain are you using?");
        assertNotNull(c);
        assertEquals(BrainCommands.Kind.STATUS, c.kind);
    }

    @Test public void fastLaneEntranceIsNormalMessage() {
        assertNull(BrainCommands.parse("use the fast lane entrance"));
    }

    @Test public void googleMapsIsNormalMessage() {
        assertNull(BrainCommands.parse("use Google Maps"));
    }

    @Test public void kimiMapsToNvidiaWithRemainder() {
        BrainCommands.Command c = BrainCommands.parse("use kimi for now, draft a reply");
        assertNotNull(c);
        assertEquals("nvidia", c.providerId);
        assertEquals("draft a reply", c.remainder);
    }
}

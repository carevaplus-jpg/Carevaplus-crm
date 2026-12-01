package com.carevaplus.jarvis;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PersonaTest {
    @Test public void systemPromptHasLanguageAndProfile() {
        String p = Persona.systemPrompt("x");
        assertTrue(p.contains("LANGUAGE"));
        assertTrue(p.contains("ABOUT THE USER"));
    }
    @Test public void visionPromptHasNoProfile() {
        String p = Persona.visionPrompt();
        assertFalse(p.contains("ABOUT THE USER"));
        assertTrue(p.contains("Read visible text exactly"));
    }

    @org.junit.Test public void lockedPromptHasNoProfile() {
        String locked = Persona.systemPrompt(Persona.profileFor(true, "Lives at 12 Temple Road"));
        org.junit.Assert.assertFalse(locked.contains("Temple Road"));
        org.junit.Assert.assertFalse(locked.contains("ABOUT THE USER"));
        org.junit.Assert.assertTrue(Persona.systemPrompt(Persona.profileFor(false, "Lives at 12 Temple Road")).contains("Temple Road"));
    }
}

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
}

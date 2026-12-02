package com.carevaplus.jarvis;

import static org.junit.Assert.*;

import java.util.Arrays;
import org.junit.Test;

public class VisionChainTest {
    private static VisionBrain ok(String s) {
        return new VisionBrain() {
            public String see(String q, byte[] j, String l) { return s; }
            public String label() { return "ok"; }
        };
    }
    private static VisionBrain failing(boolean retryable) { return failing(retryable, "boom"); }
    private static VisionBrain failing(boolean retryable, String msg) {
        return new VisionBrain() {
            public String see(String q, byte[] j, String l) throws JarvisClient.JarvisException {
                throw new JarvisClient.JarvisException(msg, retryable);
            }
            public String label() { return "fail"; }
        };
    }

    @Test public void retryableMovesToNext() throws Exception {
        assertEquals("a cup", new VisionChain(Arrays.asList(failing(true), ok("a cup"))).see("q", new byte[0], "en"));
    }

    @Test public void nonRetryableStops() {
        try {
            new VisionChain(Arrays.asList(failing(false), ok("a cup"))).see("q", new byte[0], "en");
            fail("expected exception");
        } catch (JarvisClient.JarvisException e) {
            assertEquals("boom", e.getMessage());
        }
    }

    @Test public void laterNonRetryableReportsItsOwnMessage() {
        try {
            new VisionChain(Arrays.asList(failing(true), failing(false, "bad key"))).see("q", new byte[0], "en");
            fail("expected exception");
        } catch (JarvisClient.JarvisException e) {
            assertTrue(e.getMessage().contains("bad key"));
        }
    }

    @Test public void allFailingThrows() {
        try {
            new VisionChain(Arrays.asList(failing(true), failing(true))).see("q", new byte[0], "en");
            fail("expected exception");
        } catch (JarvisClient.JarvisException e) {
            assertTrue(e.getMessage().contains("Backup vision brains"));
        }
    }
}

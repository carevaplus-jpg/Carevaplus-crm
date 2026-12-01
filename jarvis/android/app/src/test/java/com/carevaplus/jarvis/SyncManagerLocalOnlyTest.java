package com.carevaplus.jarvis;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SyncManagerLocalOnlyTest {
    @Test public void devicePrefsStayOnThePhone() {
        assertTrue(SyncManager.isLocalOnly("dev_tv_host"));
        assertTrue(SyncManager.isLocalOnly("cloud_key"));
        assertTrue(SyncManager.isLocalOnly("prefs_version"));
    }

    @Test public void normalPrefsSync() {
        assertFalse(SyncManager.isLocalOnly("groq_key"));
        assertFalse(SyncManager.isLocalOnly("brain"));
    }
}

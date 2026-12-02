package com.carevaplus.jarvis.tv;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class TvPinTest {
    @Test public void emptyPinWithHostIsNotPaired() {
        assertEquals(TvPin.Verdict.NOT_PAIRED, TvPin.decide("", true, false, "aa"));
        assertEquals(TvPin.Verdict.NOT_PAIRED, TvPin.decide(null, true, false, "aa"));
    }

    @Test public void noHostIsNotPaired() {
        assertEquals(TvPin.Verdict.NOT_PAIRED, TvPin.decide("aa", false, false, "aa"));
    }

    @Test public void repinPendingAcceptsAndRecords() {
        assertEquals(TvPin.Verdict.ACCEPT_AND_RECORD, TvPin.decide("aa", true, true, "bb"));
        assertEquals(TvPin.Verdict.ACCEPT_AND_RECORD, TvPin.decide("", true, true, "bb"));
    }

    @Test public void matchingPinIsAccepted() {
        assertEquals(TvPin.Verdict.ACCEPT, TvPin.decide("aa", true, false, "aa"));
    }

    @Test public void mismatchIsIdentityChanged() {
        assertEquals(TvPin.Verdict.IDENTITY_CHANGED, TvPin.decide("aa", true, false, "bb"));
    }
}

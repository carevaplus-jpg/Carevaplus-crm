package com.carevaplus.jarvis;

import static android.app.Activity.RESULT_CANCELED;
import static android.app.Activity.RESULT_OK;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SttFallbackTest {
    @Test public void quickCancelRetriesPlainOnce() {
        assertEquals(SttFallback.RETRY_PLAIN, SttFallback.decide(true, RESULT_CANCELED, false, 400));
        assertEquals(SttFallback.GIVE_UP, SttFallback.decide(false, RESULT_CANCELED, false, 400));
    }

    @Test public void normalResultDone() {
        assertEquals(SttFallback.DONE, SttFallback.decide(true, RESULT_OK, true, 3000));
        assertEquals(SttFallback.DONE, SttFallback.decide(true, RESULT_OK, true, 200));
    }

    @Test public void slowUserCancelIsDone() {
        assertEquals(SttFallback.DONE, SttFallback.decide(true, RESULT_CANCELED, false, 6000));
    }

    @Test public void errorCodeRetriesEvenWhenSlow() {
        assertEquals(SttFallback.RETRY_PLAIN,
                SttFallback.decide(true, android.speech.RecognizerIntent.RESULT_CLIENT_ERROR, false, 6000));
    }

    @Test public void remembersPlainOnlyAfterFastFailureAndPlainSuccess() {
        assertTrue(SttFallback.shouldRememberPlain(true, RESULT_CANCELED, 400, true, true));
        assertTrue(SttFallback.shouldRememberPlain(true, android.speech.RecognizerIntent.RESULT_CLIENT_ERROR, 6000, true, true));
    }

    @Test public void doesNotRememberWhenSlowBackOutOrPlainAlsoFailedOrNoRetry() {
        assertFalse(SttFallback.shouldRememberPlain(true, RESULT_CANCELED, 6000, true, true));
        assertFalse(SttFallback.shouldRememberPlain(true, RESULT_CANCELED, 400, true, false));
        assertFalse(SttFallback.shouldRememberPlain(true, RESULT_CANCELED, 400, false, true));
        assertFalse(SttFallback.shouldRememberPlain(false, RESULT_CANCELED, 400, true, true));
    }
}

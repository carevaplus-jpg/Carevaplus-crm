package com.carevaplus.jarvis;

import static android.app.Activity.RESULT_CANCELED;
import static android.app.Activity.RESULT_OK;
import static org.junit.Assert.assertEquals;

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
}

package com.carevaplus.jarvis;

import android.speech.RecognizerIntent;

/**
 * Some phones' speech screens close at once when the language extras are present. This decides whether to
 * try the plain request (no extras) once.
 */
public final class SttFallback {
    private SttFallback() { }

    public static final String RETRY_PLAIN = "retry_plain";
    public static final String DONE = "done";
    public static final String GIVE_UP = "give_up";

    public static final String K_PLAIN = "dev_stt_plain";
    private static final long QUICK_MS = 1500;

    public static String decide(boolean usedExtras, int resultCode, boolean hasResults, long elapsedMs) {
        if (hasResults) return DONE;
        boolean failedFast = elapsedMs < QUICK_MS || isError(resultCode);
        if (!failedFast) return DONE;                    // the person just said nothing, or backed out
        return usedExtras ? RETRY_PLAIN : GIVE_UP;
    }

    /**
     * Whether to remember "this phone does not accept the language extras". Only when the first attempt
     * (with extras) failed fast or with an error code AND the plain retry then produced a result. A person who
     * simply backed out slowly, or a plain retry that also failed, proves nothing.
     */
    public static boolean shouldRememberPlain(boolean firstUsedExtras, int firstResultCode, long firstElapsedMs, boolean retried, boolean retryHasResults) {
        if (!firstUsedExtras || !retried || !retryHasResults) return false;
        return firstElapsedMs < QUICK_MS || isError(firstResultCode);
    }

    private static boolean isError(int code) {
        return code == RecognizerIntent.RESULT_AUDIO_ERROR || code == RecognizerIntent.RESULT_CLIENT_ERROR
                || code == RecognizerIntent.RESULT_NETWORK_ERROR || code == RecognizerIntent.RESULT_SERVER_ERROR;
    }
}

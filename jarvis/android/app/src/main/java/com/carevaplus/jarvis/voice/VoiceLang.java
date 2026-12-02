package com.carevaplus.jarvis.voice;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Speech-recognition language extras for the "voice language" setting. Pure Java: the extra names are
 * the RecognizerIntent string values, so they compile against any SDK and older phones ignore the
 * language-detection ones (API 34+).
 */
public final class VoiceLang {
    private VoiceLang() {}

    /** Synced setting: auto | en | ta. */
    public static final String K_SETTING = "voice_lang";
    /** Device-only: "en" or "ta", the language last spoken to Jarvis by voice. */
    public static final String K_LAST = "dev_last_lang";

    public static final String AUTO = "auto";
    public static final String EN = "en";
    public static final String TA = "ta";

    static final String EXTRA_LANGUAGE = "android.speech.extra.LANGUAGE";
    static final String EXTRA_ENABLE_LANGUAGE_DETECTION = "android.speech.extra.ENABLE_LANGUAGE_DETECTION";
    static final String EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES = "android.speech.extra.LANGUAGE_DETECTION_ALLOWED_LANGUAGES";

    private static final String EN_IN = "en-IN";
    private static final String TA_IN = "ta-IN";
    private static final int DETECTION_SDK = 34;

    /**
     * @param setting  auto, en or ta (anything else counts as auto)
     * @param lastLang "ta" or "en" (may be null): guides auto on phones without language detection
     * @return extras for RecognizerIntent: String, Boolean or ArrayList&lt;String&gt; values
     */
    public static Map<String, Object> extras(int sdkInt, String setting, String lastLang) {
        Map<String, Object> x = new LinkedHashMap<>();
        if (EN.equals(setting)) {
            x.put(EXTRA_LANGUAGE, EN_IN);
        } else if (TA.equals(setting)) {
            x.put(EXTRA_LANGUAGE, TA_IN);
        } else if (sdkInt >= DETECTION_SDK) {
            x.put(EXTRA_LANGUAGE, EN_IN);
            x.put(EXTRA_ENABLE_LANGUAGE_DETECTION, true);
            x.put(EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES, new ArrayList<>(Arrays.asList(EN_IN, TA_IN)));
        } else {
            x.put(EXTRA_LANGUAGE, TA.equals(lastLang) ? TA_IN : EN_IN);
        }
        return x;
    }
}

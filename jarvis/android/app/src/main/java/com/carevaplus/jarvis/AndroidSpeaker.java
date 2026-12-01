package com.carevaplus.jarvis;

import android.content.Context;
import android.speech.tts.TextToSpeech;
import android.util.Log;

import java.util.Locale;

/** Speaks with the phone's own text-to-speech: Tamil (India) or British English, else the default voice. */
public final class AndroidSpeaker implements Speaker, TextToSpeech.OnInitListener {
    private static final int MAX_CHARS = 3900;

    private final TextToSpeech tts;
    private boolean ready;
    private String pendingText;
    private String pendingLang;

    public AndroidSpeaker(Context c) {
        tts = new TextToSpeech(c.getApplicationContext(), this);
    }

    @Override
    public synchronized void onInit(int status) {
        if (status != TextToSpeech.SUCCESS) return;
        ready = true;
        tts.setPitch(0.9f);
        tts.setSpeechRate(1.0f);
        if (pendingText != null) {
            String t = pendingText, l = pendingLang;
            pendingText = null;
            pendingLang = null;
            speakNow(t, l);
        }
    }

    @Override
    public synchronized void say(String text, String lang) {
        if (text == null || text.trim().isEmpty()) return;
        if (!ready) {            // the engine is still starting: say the latest request once it is up
            pendingText = text;
            pendingLang = lang;
            return;
        }
        speakNow(text, lang);
    }

    private void speakNow(String text, String lang) {
        applyLanguage(lang);
        String t = text.replace("•", "").replace("☐", "").replace("☑", "");
        tts.speak(t.length() > MAX_CHARS ? t.substring(0, MAX_CHARS) : t, TextToSpeech.QUEUE_FLUSH, null, "jarvis");
    }

    private void applyLanguage(String lang) {
        Locale wanted = Lang.TA.equals(lang) ? new Locale("ta", "IN") : Locale.UK;
        int r = tts.setLanguage(wanted);
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            Log.i("OfflineVoice", wanted.getLanguage() + " unavailable, using default");
            tts.setLanguage(Locale.getDefault());
        }
    }

    @Override
    public synchronized void stop() {
        pendingText = null;
        pendingLang = null;
        tts.stop();
    }
}

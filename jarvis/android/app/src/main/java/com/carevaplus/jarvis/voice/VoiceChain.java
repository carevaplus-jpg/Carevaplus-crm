package com.carevaplus.jarvis.voice;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import com.carevaplus.jarvis.BrainFactory;
import com.carevaplus.jarvis.Phrases;
import com.carevaplus.jarvis.Speaker;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The app's voice: ElevenLabs while its free credits last, the offline voice otherwise. Network and
 * audio run on one worker thread; say() and stop() return at once and a newer say() replaces the old.
 */
public final class VoiceChain implements Speaker {
    public static final String K_KEY = "eleven_key";
    public static final String K_VOICE = "eleven_voice";
    public static final String K_USED = "dev_eleven_used";
    public static final String K_LIMIT = "dev_eleven_limit";
    public static final String K_RESET = "dev_eleven_reset";
    public static final String K_ANNOUNCED = "dev_voice_offline_announced";

    private static final String TAG = "VoiceChain";
    private static final long REFRESH_EVERY_SEC = 600;
    private static final long EXHAUSTED_RETRY_SEC = 3600;

    private final SharedPreferences prefs;
    private final OfflineVoice offline;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "jarvis-voice");
        t.setDaemon(true);
        return t;
    });

    private final Object gate = new Object();
    private int generation;                  // bumped by every say() and stop(); older jobs give up
    private ElevenLabsTts activeEleven;
    private PcmPlayer activePlayer;

    // Only touched on the worker thread.
    private long lastRefreshSec;
    private long lastRefreshDay = -1;
    private long exhaustedUntilSec;

    public VoiceChain(Context c) {
        Context app = c.getApplicationContext();
        prefs = BrainFactory.prefs(app);
        offline = new OfflineVoice(app);
    }

    @Override
    public void say(String text, String lang) {
        String t = VoicePolicy.speakable(text);
        if (t.isEmpty()) return;
        final int mine = interruptCurrent();
        worker.execute(() -> {
            try {
                speak(t, lang, mine);
            } catch (Throwable e) {          // a voice problem must never take the app down
                Log.w(TAG, "speech failed", e);
            }
        });
    }

    @Override
    public void stop() { interruptCurrent(); }

    /** Silences whatever is playing and returns the new generation number. */
    private int interruptCurrent() {
        ElevenLabsTts e;
        PcmPlayer p;
        int g;
        synchronized (gate) {
            g = ++generation;
            e = activeEleven;
            p = activePlayer;
        }
        if (e != null) e.cancel();
        if (p != null) p.stop();
        offline.stop();
        return g;
    }

    private boolean current(int g) { synchronized (gate) { return g == generation; } }

    private void speak(String text, String lang, int g) {
        String key = prefs.getString(K_KEY, "").trim();
        String voice = prefs.getString(K_VOICE, "").trim();
        boolean hasKey = !key.isEmpty() && !voice.isEmpty();
        long now = System.currentTimeMillis() / 1000;

        boolean announced = prefs.getBoolean(K_ANNOUNCED, false);
        long resetBeforeRefresh = prefs.getLong(K_RESET, 0);
        if (hasKey) refreshUsage(key, voice, now, false);
        if (!current(g)) return;

        long limit = prefs.getLong(K_LIMIT, 0);
        long used = prefs.getLong(K_USED, 0);
        long reset = prefs.getLong(K_RESET, 0);
        boolean known = limit > 0;                       // unknown credits: try ElevenLabs and learn from its answer
        String choice = VoicePolicy.choose(hasKey, now, used, known ? limit : Long.MAX_VALUE, reset, text.length());
        if (hasKey && now < exhaustedUntilSec) choice = VoicePolicy.OFFLINE;

        if (VoicePolicy.ELEVEN.equals(choice)) {
            String spoken = text;
            boolean back = VoicePolicy.shouldAnnounceBack(announced, now, resetBeforeRefresh);
            if (back) spoken = Phrases.get("voice_back", lang) + " " + text;
            switch (tryEleven(key, voice, spoken, g)) {
                case DONE:
                    if (back) prefs.edit().putBoolean(K_ANNOUNCED, false).apply();
                    prefs.edit().putLong(K_USED, used + spoken.length()).apply();
                    return;
                case INTERRUPTED:
                    return;
                case QUOTA:
                    markExhausted(now);
                    speakOffline(text, lang, g, true);
                    return;
                case FAILED:
                    speakOffline(text, lang, g, false);   // this reply only
                    return;
            }
        } else {
            speakOffline(text, lang, g, hasKey);          // without a key there is nothing to announce
        }
    }

    private void speakOffline(String text, String lang, int g, boolean announceIfNeeded) {
        if (!current(g)) return;
        String spoken = text;
        if (announceIfNeeded && VoicePolicy.shouldAnnounceOffline(prefs.getBoolean(K_ANNOUNCED, false))) {
            prefs.edit().putBoolean(K_ANNOUNCED, true).apply();
            spoken = Phrases.get("voice_offline", lang) + " " + text;
        }
        offline.say(spoken, lang);
    }

    private enum Outcome { DONE, INTERRUPTED, QUOTA, FAILED }

    private Outcome tryEleven(String key, String voice, String text, int g) {
        ElevenLabsTts tts = new ElevenLabsTts(key, voice);
        PcmPlayer player = new PcmPlayer(ElevenLabsTts.SAMPLE_RATE);
        synchronized (gate) {
            if (g != generation) return Outcome.INTERRUPTED;
            activeEleven = tts;
            activePlayer = player;
        }
        try {
            tts.speak(text, player);
            if (!current(g)) return Outcome.INTERRUPTED;
            player.finish();
            return Outcome.DONE;
        } catch (ElevenLabsTts.ElevenException e) {
            Log.w(TAG, "ElevenLabs: " + e.getMessage());
            if (!current(g)) return Outcome.INTERRUPTED;
            if (player.hasAudio()) { player.finish(); return Outcome.DONE; }   // spoke part of it; do not repeat
            return VoicePolicy.isExhaustion(e) ? Outcome.QUOTA : Outcome.FAILED;
        } finally {
            player.stop();
            synchronized (gate) {
                if (activeEleven == tts) { activeEleven = null; activePlayer = null; }
            }
        }
    }

    /** After a quota error the stored counts may be stale: pin them to "used up" until the reset. */
    private void markExhausted(long now) {
        refreshUsage(prefs.getString(K_KEY, "").trim(), prefs.getString(K_VOICE, "").trim(), now, true);
        long limit = prefs.getLong(K_LIMIT, 0);
        long reset = prefs.getLong(K_RESET, 0);
        if (limit > 0) prefs.edit().putLong(K_USED, Math.max(prefs.getLong(K_USED, 0), limit)).apply();
        exhaustedUntilSec = Math.max(reset, now + EXHAUSTED_RETRY_SEC);
    }

    /** Reads the credits at most every 10 minutes, and always for the first reply of a new day. */
    private void refreshUsage(String key, String voice, long now, boolean force) {
        long day = now / 86400;
        if (!force && lastRefreshSec != 0 && now - lastRefreshSec < REFRESH_EVERY_SEC && day == lastRefreshDay) return;
        lastRefreshSec = now;
        lastRefreshDay = day;
        try {
            ElevenLabsTts.Usage u = new ElevenLabsTts(key, voice).usage();
            prefs.edit().putLong(K_USED, u.used).putLong(K_LIMIT, u.limit).putLong(K_RESET, u.resetSec).apply();
        } catch (ElevenLabsTts.ElevenException e) {
            Log.w(TAG, "usage unavailable: " + e.getMessage());   // keep the last known numbers
        }
    }
}

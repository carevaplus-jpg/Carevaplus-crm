package com.carevaplus.jarvis.voice;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.util.Log;

import com.carevaplus.jarvis.BrainFactory;
import com.carevaplus.jarvis.Phrases;
import com.carevaplus.jarvis.Speaker;
import com.carevaplus.jarvis.AndroidSpeaker;
import com.carevaplus.jarvis.VoiceStatus;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The app's voice: ElevenLabs while its free credits last, the offline voice otherwise. Network and
 * audio run on one worker thread; say() and stop() return at once and a newer say() replaces the old.
 */
public final class VoiceChain implements Speaker {
    public static final String K_KEY = "eleven_key";
    public static final String K_VOICE = "eleven_voice";
    /** "Jarvis Careva": used until the owner types another voice ID (an emptied field stays empty). */
    public static final String DEFAULT_VOICE = "GFuMVg9WzHPrWW0O4uDg";
    public static final String K_USED = "dev_eleven_used";
    public static final String K_LIMIT = "dev_eleven_limit";
    public static final String K_RESET = "dev_eleven_reset";
    public static final String K_ANNOUNCED = "dev_voice_offline_announced";
    public static final String K_ANNOUNCED_FOR = "dev_voice_offline_for_reset";

    private static final String TAG = "VoiceChain";
    private static final long REFRESH_EVERY_SEC = 600;
    private static final long EXHAUSTED_RETRY_SEC = 3600;

    private final SharedPreferences prefs;
    private final OfflineVoice offline;
    private final Context app;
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
    private String lastCredentials = "";
    private long networkFailedAtSec;

    public VoiceChain(Context c) {
        app = c.getApplicationContext();
        prefs = BrainFactory.prefs(app);
        offline = new OfflineVoice(app);
        offline.setOnSpoke(this::spoke);
    }

    private final Object voiceLock = new Object();
    private String lastVoice;
    private int spokeCount;
    private volatile String elevenNote;

    private void spoke(String kind) {
        synchronized (voiceLock) { lastVoice = kind; spokeCount++; }
    }

    /** How many replies have started playing (any voice). Compare before and after say() to see that one did. */
    public int spokeCount() { synchronized (voiceLock) { return spokeCount; } }

    /** "elevenlabs", "offline" or "phone": the voice that last actually played, or null. */
    public String lastVoice() { synchronized (voiceLock) { return lastVoice; } }

    /** Why the last reply did not use ElevenLabs (plain words), or null when it did or was not asked to. */
    public String elevenNote() { return elevenNote; }

    @Override
    public void say(String text, String lang) {
        String t = VoicePolicy.speakable(text);
        if (t.isEmpty()) return;
        final int mine = interruptCurrent();
        worker.execute(() -> {
            try {
                speak(t, lang, mine);
                VoiceStatus.get().clear(VoiceStatus.VOICE_ERROR);
            } catch (Throwable e) {          // a voice problem must never take the app down
                Log.w(TAG, "speech failed", e);
                VoiceStatus.get().report(VoiceStatus.VOICE_ERROR);
            }
        });
    }

    @Override
    public void stop() { interruptCurrent(); }

    /** The phone's own speaker (rebuilt if it had failed), for the Voice check test. */
    public AndroidSpeaker phoneSpeaker() { return offline.phoneSpeaker(); }

    /** Drops the phone speaker so the next use starts a fresh engine. */
    public void resetPhoneSpeaker() { offline.resetPhoneSpeaker(); }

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
        String voice = prefs.getString(K_VOICE, DEFAULT_VOICE).trim();
        boolean hasKey = !key.isEmpty() && !voice.isEmpty();
        long now = System.currentTimeMillis() / 1000;
        elevenNote = null;
        if (!hasKey) elevenNote = "no ElevenLabs key or voice ID is set";

        String credentials = key + "|" + voice;
        if (!credentials.equals(lastCredentials)) {      // a different key or voice: forget the old exhaustion window
            lastCredentials = credentials;
            exhaustedUntilSec = 0;
            lastRefreshSec = 0;
        }
        // Private brain, offline, or a recent network failure: the reply is spoken by the offline voice and never sent out.
        if (!VoicePolicy.mayUseEleven(BrainFactory.chosen(prefs), hasKey, isOnline(), now, networkFailedAtSec)) {
            if (hasKey) elevenNote = "ElevenLabs was skipped (private brain, or no internet)";
            speakOffline(text, lang, g, false, now);
            return;
        }
        if (hasKey) refreshUsage(key, voice, now, false);
        if (!current(g)) return;

        long limit = prefs.getLong(K_LIMIT, 0);
        VoicePolicy.Plan plan = VoicePolicy.plan(hasKey, now, prefs.getLong(K_USED, 0),
                limit > 0 ? limit : Long.MAX_VALUE,    // unknown credits: try ElevenLabs and learn from its answer
                prefs.getLong(K_RESET, 0), text.length(),
                prefs.getBoolean(K_ANNOUNCED, false), prefs.getLong(K_ANNOUNCED_FOR, 0),
                now < exhaustedUntilSec);

        if (VoicePolicy.ELEVEN.equals(plan.choice)) {
            String spoken = plan.announceBack ? Phrases.get("voice_back", lang) + " " + text : text;
            boolean[] played = new boolean[1];
            Outcome o = tryEleven(key, voice, spoken, g, played);
            if (plan.announceBack && played[0]) prefs.edit().putBoolean(K_ANNOUNCED, false).apply();
            switch (o) {
                case DONE:
                    prefs.edit().putLong(K_USED, prefs.getLong(K_USED, 0) + spoken.length()).apply();
                    return;
                case INTERRUPTED:
                    return;
                case QUOTA:
                    elevenNote = "ElevenLabs credits are used up";
                    markExhausted(now);
                    speakOffline(text, lang, g, hasKey, now);
                    return;
                case FAILED:
                    elevenNote = "ElevenLabs could not be reached or refused the voice (check the key and voice ID)";
                    networkFailedAtSec = now;
                    speakOffline(text, lang, g, false, now);   // this reply only: no announcement, no flag change
                    return;
            }
        } else {
            if (hasKey) elevenNote = "ElevenLabs credits are used up until they reset";
            speakOffline(text, lang, g, hasKey, now);          // without a key there is nothing to announce
        }
    }

    /** True when the active network has a validated internet connection (or when that cannot be told). */
    private boolean isOnline() {
        try {
            ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            Network n = cm.getActiveNetwork();                       // API 23+
            if (n == null) return false;
            NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (RuntimeException e) {
            return true;
        }
    }

    private void speakOffline(String text, String lang, int g, boolean announceIfNeeded, long now) {
        if (!current(g)) return;
        String spoken = text;
        if (announceIfNeeded) {
            long limit = prefs.getLong(K_LIMIT, 0);
            VoicePolicy.Plan p = VoicePolicy.plan(true, now, prefs.getLong(K_USED, 0), limit > 0 ? limit : Long.MAX_VALUE,
                    prefs.getLong(K_RESET, 0), text.length(), prefs.getBoolean(K_ANNOUNCED, false),
                    prefs.getLong(K_ANNOUNCED_FOR, 0), true);
            if (p.announceOffline) {
                prefs.edit().putBoolean(K_ANNOUNCED, true).putLong(K_ANNOUNCED_FOR, Math.max(p.forReset, exhaustedUntilSec)).apply();
                spoken = Phrases.get("voice_offline", lang) + " " + text;
            }
        }
        offline.say(spoken, lang, () -> !current(g));
    }

    private enum Outcome { DONE, INTERRUPTED, QUOTA, FAILED }

    private Outcome tryEleven(String key, String voice, String text, int g, boolean[] played) {
        ElevenLabsTts tts = new ElevenLabsTts(key, voice);
        PcmPlayer player = new PcmPlayer(ElevenLabsTts.SAMPLE_RATE);
        player.setOnFirstAudio(() -> spoke("elevenlabs"));   // counted when the audio starts, not when it ends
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
            played[0] = player.hasAudio();
            player.stop();
            synchronized (gate) {
                if (activeEleven == tts) { activeEleven = null; activePlayer = null; }
            }
        }
    }

    /** After a quota error the stored counts may be stale: pin them to "used up" until the reset. */
    private void markExhausted(long now) {
        refreshUsage(prefs.getString(K_KEY, "").trim(), prefs.getString(K_VOICE, DEFAULT_VOICE).trim(), now, true);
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

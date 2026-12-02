package com.carevaplus.jarvis;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Where the voice code says "I could not speak, and why", so a screen can show it. Each distinct reason
 * is delivered once per process; a reason reported while no screen is listening is held for the next one.
 */
public final class VoiceStatus {
    public static final String NO_TTS_ENGINE = "no_tts_engine";
    public static final String TTS_INIT_FAILED = "tts_init_failed";
    public static final String TTS_SPEAK_FAILED = "tts_speak_failed";
    public static final String VOICE_ERROR = "voice_error";

    private static final VoiceStatus INSTANCE = new VoiceStatus();

    public static VoiceStatus get() { return INSTANCE; }

    private final Set<String> seen = new HashSet<>();
    private final Set<String> unresolved = new LinkedHashSet<>();
    private final Set<String> held = new LinkedHashSet<>();
    private final Set<Consumer<String>> listeners = new LinkedHashSet<>();

    /** For tests: a fresh, separate instance. */
    VoiceStatus() { }

    public void report(String reason) {
        if (reason == null || reason.isEmpty()) return;
        Set<Consumer<String>> now;
        synchronized (this) {
            unresolved.remove(reason);
            unresolved.add(reason);            // newest last
            if (!seen.add(reason)) return;
            if (listeners.isEmpty()) { held.add(reason); return; }
            now = new LinkedHashSet<>(listeners);
        }
        for (Consumer<String> l : now) l.accept(reason);
    }

    /** The latest reason not yet cleared, or null. Any screen can show it on resume. */
    public synchronized String current() {
        String last = null;
        for (String r : unresolved) last = r;
        return last;
    }

    /** The problem is gone (for example the speaker started fine): forget it so a later failure reports again. */
    public synchronized void clear(String reason) {
        if (reason == null) return;
        seen.remove(reason);
        held.remove(reason);
        unresolved.remove(reason);
    }

    /** Registers a listener (called on the reporting thread) and hands it anything reported while nobody listened. */
    public void listen(Consumer<String> l) {
        Set<String> pending;
        synchronized (this) {
            listeners.add(l);
            pending = new LinkedHashSet<>(held);
            held.clear();
        }
        for (String r : pending) l.accept(r);
    }

    public synchronized void unlisten(Consumer<String> l) { listeners.remove(l); }

    /** The reason in words for the person using the phone. */
    public static String plain(String reason) {
        if (NO_TTS_ENGINE.equals(reason)) return "this phone has no text-to-speech engine";
        if (TTS_INIT_FAILED.equals(reason)) return "the phone's speech engine did not start";
        if (TTS_SPEAK_FAILED.equals(reason)) return "the phone's speech engine refused to speak";
        return "the voice hit an error";
    }
}

package com.carevaplus.jarvis.voice;

/** Small timing and lock decisions for a headless turn. Pure Java. */
public final class TurnPolicy {
    private TurnPolicy() {}

    static final long MIN_COOLDOWN_MS = 1500;
    static final long MS_PER_CHAR = 70;
    static final long MAX_COOLDOWN_MS = 20_000;

    /** Treated as locked when the keyguard is up or the screen is off (nobody is looking at the phone). */
    public static boolean isLocked(boolean keyguardLocked, boolean interactive) {
        return keyguardLocked || !interactive;
    }

    /** How long to keep the wake word off after a spoken reply, so the reply cannot trigger it. 0 when nothing was spoken. */
    public static long cooldownMs(int replyChars) {
        if (replyChars <= 0) return 0;
        long ms = replyChars * MS_PER_CHAR;
        return Math.min(MAX_COOLDOWN_MS, Math.max(MIN_COOLDOWN_MS, ms));
    }
}

package com.carevaplus.jarvis.voice;

/** Which voice speaks, and when to announce a change of voice. Pure Java. */
public final class VoicePolicy {
    private VoicePolicy() {}

    public static final String ELEVEN = "eleven";
    public static final String OFFLINE = "offline";
    static final int MAX_CHARS = 3900;

    /** Offline when there is no key, or when this reply would exceed the credits before they reset. */
    public static String choose(boolean hasKey, long nowSec, long used, long limit, long resetSec, int textLen) {
        if (!hasKey) return OFFLINE;
        if (used + textLen > limit && nowSec < resetSec) return OFFLINE;
        return ELEVEN;
    }

    /** After a network failure ElevenLabs is skipped for this long, so an offline phone is not made to wait. */
    public static final long NETWORK_COOLDOWN_SEC = 60;

    /**
     * Whether reply text may be sent to ElevenLabs at all. Never when the owner chose a private brain
     * ("local" on the phone, "computer" their own PC); never without a key; not when the phone is offline
     * or a network failure was seen less than a minute ago.
     * @param failedAtSec when the last network failure happened (0 = none)
     */
    public static boolean mayUseEleven(String brainId, boolean hasKey, boolean online, long nowSec, long failedAtSec) {
        if (!hasKey || isPrivateBrain(brainId) || !online) return false;
        return !(failedAtSec > 0 && nowSec - failedAtSec < NETWORK_COOLDOWN_SEC);
    }

    public static boolean isPrivateBrain(String brainId) {
        return "local".equals(brainId) || "computer".equals(brainId);
    }

    public static boolean shouldAnnounceOffline(boolean announced) { return !announced; }

    public static boolean shouldAnnounceBack(boolean announced, long nowSec, long resetSec) {
        return announced && nowSec >= resetSec;
    }

    /** Only running out of credits switches voices for a while; a network error is just this reply. */
    public static boolean isExhaustion(ElevenLabsTts.ElevenException e) { return e.quota; }

    /** Text with list bullets and markdown marks removed, spaces collapsed, and capped for speech. */
    public static String speakable(String text) {
        if (text == null) return "";
        String t = text.replace("•", " ").replace("☐", " ").replace("☑", " ")
                .replace("*", "").replace("#", "").replaceAll("\\s+", " ").trim();
        return t.length() > MAX_CHARS ? t.substring(0, MAX_CHARS) : t;
    }

    /** The decision for one reply. The caller applies the flag changes (see VoiceChain). */
    public static final class Plan {
        public final String choice;
        public final boolean announceOffline;
        public final boolean announceBack;
        /** The reset time the offline announcement belongs to; store it with the announced flag. */
        public final long forReset;
        Plan(String choice, boolean announceOffline, boolean announceBack, long forReset) {
            this.choice = choice; this.announceOffline = announceOffline;
            this.announceBack = announceBack; this.forReset = forReset;
        }
    }

    /**
     * @param announced        dev_voice_offline_announced
     * @param announcedForReset the reset time stored when the offline line was announced
     * @param exhausted        a quota error was seen and its window has not passed
     * Offline is announced once per cycle (only when a key exists). "Back" is announced once the stored
     * reset time has passed and ElevenLabs is chosen again; it stays due until the caller clears the flag
     * after it has actually started playing, so an interrupted or failed reply cannot lose it.
     * The current (mutable) reset value never decides "back".
     */
    public static Plan plan(boolean hasKey, long nowSec, long used, long limit, long resetSec, int textLen,
                            boolean announced, long announcedForReset, boolean exhausted) {
        String choice = exhausted && hasKey ? OFFLINE : choose(hasKey, nowSec, used, limit, resetSec, textLen);
        boolean off = hasKey && OFFLINE.equals(choice) && shouldAnnounceOffline(announced);
        boolean back = ELEVEN.equals(choice) && shouldAnnounceBack(announced, nowSec, announcedForReset);
        return new Plan(choice, off, back, Math.max(resetSec, nowSec + 3600));
    }
}

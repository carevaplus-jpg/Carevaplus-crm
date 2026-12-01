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
}

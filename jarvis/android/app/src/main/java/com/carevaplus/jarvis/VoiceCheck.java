package com.carevaplus.jarvis;

import java.util.ArrayList;
import java.util.List;

/** Pure rules for the Voice check screen: from what the phone reports, which parts of speaking and listening work. */
public final class VoiceCheck {
    private VoiceCheck() { }

    public static final String FIX_TTS_SETTINGS = "tts_settings";
    public static final String FIX_INSTALL_TTS = "install_tts";
    public static final String FIX_INSTALL_GOOGLE = "install_google";
    public static final String FIX_GRANT_MIC = "grant_mic";
    public static final String FIX_GRANT_NOTIFICATIONS = "grant_notifications";
    public static final String FIX_ENABLE_WAKE = "enable_wake";
    public static final String FIX_OPPO_GUIDE = "oppo_guide";
    public static final String FIX_DOWNLOAD_VOICE = "download_voice";
    public static final String FIX_OPEN_VOICE_CARD = "open_voice_card";
    public static final String FIX_RESET_STT_EXTRAS = "reset_stt_extras";

    /** One line of the screen. {@code fixAction} is one of the FIX_ ids, or null when there is nothing to tap. */
    public static final class Item {
        public final String id;
        public final String title;
        public final boolean ok;
        public final String detail;
        public final String fixAction;
        /** Informational: never counted as "needs fixing" and never shown in red. */
        public final boolean optional;

        Item(String id, String title, boolean ok, String detail, String fixAction) {
            this(id, title, ok, detail, fixAction, false);
        }

        Item(String id, String title, boolean ok, String detail, String fixAction, boolean optional) {
            this.optional = optional;
            this.id = id;
            this.title = title;
            this.ok = ok;
            this.detail = detail;
            this.fixAction = ok ? null : fixAction;
        }
    }

    /** What the probes found. Strings are empty when not set. */
    public static final class Facts {
        public List<String> ttsEngines = new ArrayList<>();
        public boolean ttsInitOk;
        public boolean ukAvailable;
        public boolean taAvailable;
        public boolean sttAvailable;
        public boolean sttExtrasOff;      // the phone's speech screen did not accept the language extras
        public boolean micGranted;
        public boolean notifGranted;      // true below Android 13
        public boolean wakeEnabled;
        public boolean wakeRunning;
        public boolean wakeEngineOk;
        public boolean offlineVoiceReady;
        public String elevenKey = "";
        public String elevenVoice = "";
    }

    public static List<Item> evaluate(Facts f) {
        List<Item> out = new ArrayList<>();
        boolean engines = f.ttsEngines != null && !f.ttsEngines.isEmpty();

        if (!engines) {
            out.add(new Item("tts_engine", "Phone speaker engine", false,
                    "No text-to-speech engine is installed, so the phone cannot speak.", FIX_INSTALL_TTS));
        } else if (!f.ttsInitOk) {
            out.add(new Item("tts_engine", "Phone speaker engine", false,
                    "The engine (" + f.ttsEngines.get(0) + ") did not start. Pick another in the phone's text-to-speech settings.",
                    FIX_TTS_SETTINGS));
        } else {
            out.add(new Item("tts_engine", "Phone speaker engine", true, f.ttsEngines.get(0) + " is working.", null));
        }

        out.add(f.ukAvailable
                ? new Item("tts_english", "English voice", true, "British English is available.", null)
                : new Item("tts_english", "English voice", false,
                        f.ttsInitOk ? "British English voice data is missing." : "Not checked because the engine did not start.",
                        FIX_TTS_SETTINGS));
        out.add(f.taAvailable
                ? new Item("tts_tamil", "Tamil voice", true, "Tamil is available.", null)
                : new Item("tts_tamil", "Tamil voice", false,
                        f.ttsInitOk ? "Tamil voice data is missing, so Tamil replies use the default voice." : "Not checked because the engine did not start.",
                        FIX_TTS_SETTINGS));

        out.add(f.sttAvailable
                ? new Item("stt", "Speech recognition", true, "The phone has a speech recogniser.", null)
                : new Item("stt", "Speech recognition", false,
                        "No speech recogniser was found, so Jarvis cannot hear you. Install or enable Google speech services.",
                        FIX_INSTALL_GOOGLE));

        out.add(f.micGranted
                ? new Item("mic", "Microphone permission", true, "Allowed.", null)
                : new Item("mic", "Microphone permission", false, "Jarvis may not use the microphone.", FIX_GRANT_MIC));
        out.add(f.notifGranted
                ? new Item("notif", "Notification permission", true, "Allowed.", null)
                : new Item("notif", "Notification permission", false,
                        "Needed to show the listening notification for Hey Jarvis.", FIX_GRANT_NOTIFICATIONS));

        if (!f.wakeEnabled) {
            out.add(new Item("wake", "Hey Jarvis", false, "Switched off.", FIX_ENABLE_WAKE));
        } else if (!f.wakeEngineOk) {
            out.add(new Item("wake", "Hey Jarvis", false, "The wake-word engine could not load on this phone.", null));
        } else if (!f.wakeRunning) {
            out.add(new Item("wake", "Hey Jarvis", false,
                    "On, but not listening right now. The phone may be stopping Jarvis in the background.", FIX_OPPO_GUIDE));
        } else {
            out.add(new Item("wake", "Hey Jarvis", true, "Listening.", null));
        }

        out.add(f.offlineVoiceReady
                ? new Item("offline_voice", "Offline English voice", true, "Downloaded.", null)
                : new Item("offline_voice", "Offline English voice", false,
                        "Not downloaded. English uses the phone's own voice instead.", FIX_DOWNLOAD_VOICE));

        boolean eleven = !blank(f.elevenKey) && !blank(f.elevenVoice);
        out.add(eleven
                ? new Item("eleven", "ElevenLabs voice", true, "Key and voice ID are set.", null)
                : new Item("eleven", "ElevenLabs voice", false, "Optional. No key or voice ID is set.", FIX_OPEN_VOICE_CARD, true));
        if (f.sttExtrasOff) {
            out.add(new Item("stt_extras", "Voice language extras", false,
                    "off (phone didn't accept them), so the Tamil/English setting is not sent to the speech screen.",
                    FIX_RESET_STT_EXTRAS, true));
        }
        return out;
    }

    private static boolean blank(String s) { return s == null || s.trim().isEmpty(); }

    /** Plain text to paste into a message. Never includes the key. */
    public static String report(List<Item> items) {
        StringBuilder b = new StringBuilder("Jarvis voice check\n");
        int bad = 0;
        for (Item i : items) {
            if (!i.ok && !i.optional) bad++;
            b.append(i.ok ? "OK: " : i.optional ? "Optional: " : "Needs fixing: ").append(i.title).append(" - ").append(i.detail).append('\n');
        }
        b.append(bad == 0 ? "Everything checked is fine." : bad + " item(s) need fixing.");
        return b.toString();
    }
}

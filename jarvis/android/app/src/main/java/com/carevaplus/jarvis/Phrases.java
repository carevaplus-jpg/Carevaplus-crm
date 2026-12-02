package com.carevaplus.jarvis;

/** Fixed spoken replies in English and Tamil. Pure Java. */
public final class Phrases {
    private Phrases() {}

    /** {key, English, Tamil} */
    private static final String[][] TABLE = {
            {"unlock", "Please unlock the phone first.", "முதலில் போனை அன்லாக் செய்யுங்கள்."},
            {"done", "Done.", "சரி, முடிந்தது."},
            {"tv_on_already", "The TV is already on.", "டிவி ஏற்கனவே ஆன் ஆக உள்ளது."},
            {"tv_off_already", "The TV is already off.", "டிவி ஏற்கனவே ஆஃப் ஆக உள்ளது."},
            {"tv_cant", "Sorry, I can't do that on the TV.", "மன்னிக்கவும், டிவியில் அதைச் செய்ய முடியவில்லை."},
            {"tv_unreachable", "I can't reach the TV. Is it switched on and on the same Wi-Fi?",
                    "டிவியை அணுக முடியவில்லை. அது ஆன் ஆகி, அதே Wi-Fi-யில் இருக்கிறதா?"},
            {"tv_not_paired", "The TV isn't paired yet. Open Jarvis and tap TV to pair it.",
                    "டிவி இன்னும் இணைக்கப்படவில்லை. Jarvis-ஐத் திறந்து TV-ஐத் தட்டி இணைக்கவும்."},
            {"open_for_camera", "Open Jarvis to use the camera.", "கேமராவைப் பயன்படுத்த Jarvis-ஐத் திறக்கவும்."},
            {"voice_offline", "I've switched to my offline voice until next month's credits.",
                    "அடுத்த மாத கிரெடிட் வரும் வரை என் ஆஃப்லைன் குரலுக்கு மாறிவிட்டேன்."},
            {"voice_back", "My usual voice is back.", "என் வழக்கமான குரல் மீண்டும் வந்துவிட்டது."},
            {"send_photo_q", "This needs an online vision model. Send the photo?",
                    "இதற்கு ஆன்லைன் மாடல் தேவை. புகைப்படத்தை அனுப்பலாமா?"},
            {"needs_setup", "Open Jarvis and set up its brain first.", "முதலில் Jarvis-ஐத் திறந்து அதை அமைக்கவும்."},
            {"memory_soon", "Memory is coming in the next update.", "நினைவகம் அடுத்த அப்டேட்டில் வரும்."},
    };

    /** The phrase for a key in the given language (Lang.EN or Lang.TA); unknown keys return the key itself. */
    public static String get(String key, String lang) {
        for (String[] row : TABLE) {
            if (row[0].equals(key)) return Lang.TA.equals(lang) ? row[2] : row[1];
        }
        return key;
    }
}

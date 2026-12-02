package com.carevaplus.jarvis;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Understands spoken TV commands in English, Tamil and Tanglish ("tv on pannu").
 * One pattern list per action; the first action whose list matches wins. Pure Java.
 */
final class TvCommands {
    private TvCommands() {}

    private static Pattern[] list(String... regexes) {
        Pattern[] out = new Pattern[regexes.length];
        for (int i = 0; i < regexes.length; i++) out[i] = Lang.pattern(regexes[i]);
        return out;
    }

    private static boolean any(Pattern[] patterns, String text) {
        for (Pattern p : patterns) if (p.matcher(text).find()) return true;
        return false;
    }

    private static final Pattern PREFIX = Lang.pattern("^(?:(?:hey|hi|ok|okay)\\s+)?jarvis[,:!.]?\\s*");
    private static final Pattern TV_WORD = Lang.pattern("\\b(?:tv|telly|television)\\b|டிவி|டீவி");

    // Words around volume / channel, shared by English, Tamil and Tanglish lists.
    private static final String VOL_NOUN = "(?:volume|sound|வால்யூம்|சத்த\\S*|சவுண்ட்\\S*|ஒலி\\S*|sattham|saththam)";
    private static final String CH_NOUN = "(?:channel|சேனல்\\S*|சானல்\\S*)";
    private static final String UP_TA = "(?:கூட்டு|கூட்ட\\S*|ஏத்து|ஏற்று|அதிகம்|அதிகரி\\S*|kootu|kooti|koottu|athigam|ethu|eththu)";
    private static final String DOWN_TA = "(?:குறை\\S*|கம்மி|கொறை\\S*|kammi|kurai\\S*|korai\\S*|kuraiyu)";

    private static final Pattern[] OPEN_YOUTUBE = list("youtube|you tube|யூ\\S{0,5}ப்");
    private static final Pattern[] OPEN_NETFLIX = list("netflix|நெட்ஃ?\\S{0,6}க்ஸ்");
    private static final Pattern[] OPEN_PRIME = list("\\bprime\\b|amazon|பிரைம்|அமேசான்");
    private static final Pattern[] OPEN_HOTSTAR = list("hotstar|disney|ஹாட்\\s?ஸ்டார்");
    private static final Pattern[] OPEN_SPOTIFY = list("spotify|ஸ்பா\\S{0,5}பை");

    private static final Pattern[] VOL_DOWN = list(
            "\\bvolume\\s+(?:down|lower|less|decrease)\\b",
            "\\b(?:lower|reduce|decrease|drop)\\s+(?:the\\s+)?(?:volume|sound)\\b",
            "\\b(?:turn|bring|take)\\s+(?:the\\s+)?(?:volume|sound|tv|it)\\s+down\\b",
            "\\bturn\\s+down\\s+(?:the\\s+)?(?:volume|sound|tv|it)\\b",
            "\\b(?:quieter|softer)\\b",
            VOL_NOUN + ".*" + DOWN_TA, DOWN_TA + ".*" + VOL_NOUN);
    private static final Pattern[] VOL_UP = list(
            "\\bvolume\\s+(?:up|higher|more|increase)\\b",
            "\\b(?:raise|increase|boost|pump|turn)\\s+(?:up\\s+)?(?:the\\s+)?(?:volume|sound)\\b",
            "\\b(?:turn|bring|take)\\s+(?:the\\s+)?(?:tv|it)\\s+up\\b",
            "\\blouder\\b",
            VOL_NOUN + ".*" + UP_TA, UP_TA + ".*" + VOL_NOUN);
    private static final Pattern[] MUTE = list("\\b(?:un)?mute\\b", "ம்யூட்|மியூட்|ம்யுட்");
    private static final Pattern[] CH_UP = list(
            "\\bnext\\s+channel\\b", "\\bchannel\\s+(?:up|next|forward)\\b", "\\bchannel\\s+(?:ah\\s+)?(?:maathu|mathu)\\b",
            CH_NOUN + ".*(?:அடுத்த\\S*|மேலே|மேல்|" + UP_TA + ")", "அடுத்த\\s+" + CH_NOUN);
    private static final Pattern[] CH_DOWN = list(
            "\\b(?:previous|prev|last)\\s+channel\\b", "\\bchannel\\s+(?:down|previous|prev|back)\\b",
            "(?:முந்தைய|முன்\\s?சேனல்)\\S*\\s*" + CH_NOUN + "?", CH_NOUN + ".*(?:முந்தைய|கீழே|கீழ்|" + DOWN_TA + ")");

    private static final Pattern[] PLAY_PAUSE = list("\\b(?:pause|resume|unpause)\\b", "\\bplay\\s*/\\s*pause\\b", "பாஸ்|இடைநிறுத்து|ரெஸ்யூம்");
    private static final Pattern[] POWER_OFF = list(
            "\\b(?:off|shut\\s?(?:down|off)|power\\s+down)\\b", "ஆ[ஃ]?ப்|அணை\\S*|\\baff\\b|\\banai\\b");
    private static final Pattern[] POWER_ON = list(
            "\\b(?:turn|switch|power|start|put|boot)\\b.*\\bon\\b", "\\bpower\\s+up\\b", "\\b(?:tv|telly|television)\\s+on\\b",
            "ஆன்|ஓன்", "(?:டிவி|டீவி)\\S*\\s+(?:போடு|போட்டு)\\s*$", "\\b(?:tv|telly)\\s+(?:podu|potu)\\b");
    private static final Pattern[] HOME = list("\\b(?:go|take me|press|open|show)\\s+(?:to\\s+)?(?:the\\s+)?home\\b", "ஹோம்");
    private static final Pattern[] BACK = list("\\b(?:go|press|step)\\s+back\\b", "\\bback\\s+(?:button|key)\\b", "பேக்");

    // D-pad words need no TV word, but must be the whole command ("up") or an explicit press/move.
    private static final Pattern[] UP = list("^(?:(?:press|move|go|navigate)\\s+(?:the\\s+)?)?up$", "^(?:press|move|go|navigate)\\s+(?:the\\s+)?up\\b");
    private static final Pattern[] DOWN = list("^(?:(?:press|move|go|navigate)\\s+(?:the\\s+)?)?down$", "^(?:press|move|go|navigate)\\s+(?:the\\s+)?down\\b");
    private static final Pattern[] LEFT = list("^(?:(?:press|move|go|navigate)\\s+(?:the\\s+)?)?left$", "^(?:press|move|go|navigate)\\s+(?:the\\s+)?left\\b");
    private static final Pattern[] RIGHT = list("^(?:(?:press|move|go|navigate)\\s+(?:the\\s+)?)?right$", "^(?:press|move|go|navigate)\\s+(?:the\\s+)?right\\b");
    private static final Pattern[] OK = list("^(?:press|click|hit)\\s+(?:the\\s+)?(?:ok|okay|select|enter)\\b");

    // Without a TV word, volume/mute/channel/D-pad words are ignored when another device is named.
    private static final Pattern OTHER_DEVICE = Lang.pattern("\\b(?:phone|mobile|call|mic|microphone|laptop|computer)\\b|போன|மொபைல்");

    // Words that also turn up in ordinary writing ("make the reply softer", "the last channel we used"). Without a TV
    // word they only count when they are essentially the whole utterance (a few filler words are allowed).
    private static final Pattern AMBIGUOUS = Lang.pattern("\\b(?:softer|quieter|louder|mute|unmute)\\b|\\b(?:next|last|previous|prev)\\s+channel\\b");
    private static final Pattern AMBIGUOUS_WHOLE = Lang.pattern(
            "^(?:(?:make it|go|be|a bit|a little|little|bit)\\s+)*(?:softer|quieter|louder|(?:un)?mute|(?:next|last|previous|prev)\\s+channel)"
                    + "(?:\\s+(?:a bit|a little))?$");
    private static final Pattern FILLER = Lang.pattern("\\b(?:please|jarvis|now|hey|the|it)\\b");
    // "turn up the volume of our Instagram posts": a volume word about something else.
    private static final Pattern ABOUT_SOMETHING = Lang.pattern("\\b(?:of|for|about)\\s+(?:our|my|your|his|her|their|the|this|that)\\b");

    private static final Pattern NUMBER = Pattern.compile("\\b(\\d{1,3})\\b");
    private static final Pattern NUMBER_WORD = Pattern.compile("\\b(one|two|three|four|five|six|seven|eight|nine|ten)\\b");
    private static final String NUMBER_WORDS = "one two three four five six seven eight nine ten";

    /** Returns a TV command, or null if the text is not one. */
    static TvCommand parse(String raw) {
        if (raw == null) return null;
        String text = PREFIX.matcher(Lang.clean(raw)).replaceFirst("");
        text = text.toLowerCase(Locale.ROOT).replaceAll("[?!.,]+$", "").trim();
        if (text.isEmpty()) return null;
        boolean tv = TV_WORD.matcher(text).find();

        if (tv) {
            String app = app(text);
            if (app != null) return new TvCommand(TvCommand.Action.OPEN_APP, app);
        }
        if (!tv && OTHER_DEVICE.matcher(text).find()) return null;
        if (!tv && ABOUT_SOMETHING.matcher(text).find()) return null;
        if (!tv && AMBIGUOUS.matcher(text).find()) {
            String bare = FILLER.matcher(text).replaceAll(" ").replaceAll("[\\s,]+", " ").trim();
            if (!AMBIGUOUS_WHOLE.matcher(bare).find()) return null;
        }
        if (any(VOL_DOWN, text)) return new TvCommand(TvCommand.Action.VOL_DOWN, steps(text));
        if (any(VOL_UP, text)) return new TvCommand(TvCommand.Action.VOL_UP, steps(text));
        if (any(MUTE, text)) return new TvCommand(TvCommand.Action.MUTE, null);
        if (any(CH_DOWN, text)) return new TvCommand(TvCommand.Action.CH_DOWN, steps(text));
        if (any(CH_UP, text)) return new TvCommand(TvCommand.Action.CH_UP, steps(text));
        if (tv) {
            if (any(PLAY_PAUSE, text)) return new TvCommand(TvCommand.Action.PLAY_PAUSE, null);
            if (any(POWER_OFF, text)) return new TvCommand(TvCommand.Action.POWER_OFF, null);
            if (any(POWER_ON, text)) return new TvCommand(TvCommand.Action.POWER_ON, null);
            if (any(HOME, text)) return new TvCommand(TvCommand.Action.HOME, null);
            if (any(BACK, text)) return new TvCommand(TvCommand.Action.BACK, null);
        }
        if (any(UP, text)) return new TvCommand(TvCommand.Action.UP, null);
        if (any(DOWN, text)) return new TvCommand(TvCommand.Action.DOWN, null);
        if (any(LEFT, text)) return new TvCommand(TvCommand.Action.LEFT, null);
        if (any(RIGHT, text)) return new TvCommand(TvCommand.Action.RIGHT, null);
        if (any(OK, text)) return new TvCommand(TvCommand.Action.OK, null);
        return null;
    }

    private static String app(String text) {
        if (any(OPEN_YOUTUBE, text)) return "youtube";
        if (any(OPEN_NETFLIX, text)) return "netflix";
        if (any(OPEN_PRIME, text)) return "prime";
        if (any(OPEN_HOTSTAR, text)) return "hotstar";
        if (any(OPEN_SPOTIFY, text)) return "spotify";
        return null;
    }

    /** Step count for volume/channel: a digit or small number word in the text, default 1, clamped to 1..20. */
    private static String steps(String text) {
        int n = 1;
        Matcher m = NUMBER.matcher(text);
        if (m.find()) {
            n = Integer.parseInt(m.group(1));
        } else {
            Matcher w = NUMBER_WORD.matcher(text);
            if (w.find()) n = wordValue(w.group(1));
        }
        return String.valueOf(Math.max(1, Math.min(20, n)));
    }

    private static int wordValue(String word) {
        String[] words = NUMBER_WORDS.split(" ");
        for (int i = 0; i < words.length; i++) if (words[i].equals(word)) return i + 1;
        return 1;
    }
}

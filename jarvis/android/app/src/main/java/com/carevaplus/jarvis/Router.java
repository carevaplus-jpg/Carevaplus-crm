package com.carevaplus.jarvis;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Decides where a spoken or typed message goes (Tamil or English). Pure Java.
 * Order: strip "hey jarvis" -> TV -> brain/status -> hand mode -> live camera -> vision -> history -> chat.
 */
final class Router {
    private Router() {}

    private static Pattern[] list(String... regexes) {
        Pattern[] out = new Pattern[regexes.length];
        for (int i = 0; i < regexes.length; i++) out[i] = Lang.pattern(regexes[i]);
        return out;
    }

    private static boolean any(Pattern[] patterns, String text) {
        for (Pattern p : patterns) if (p.matcher(text).find()) return true;
        return false;
    }

    private static final Pattern PREFIX = Lang.pattern("^(?:(?:hey|hi|ok|okay)\\s+)?(?:jarvis|ஜார்விஸ்)[,:!.]?\\s*");

    private static final Pattern[] HAND_MODE = list(
            "\\bhand\\s+(?:mode|control|gestures?)\\b", "கை\\s+(?:முறை|கட்டுப்பாடு|சைகை)", "ஹேண்ட்\\s+மோட்");
    private static final Pattern[] LIVE_CAMERA = list(
            "^(?:please\\s+)?(?:open|start|show|turn on|switch on)\\s+(?:the\\s+)?(?:live\\s+)?camera(?:\\s+(?:view|please))?$",
            "\\blive\\s+(?:camera|view)\\b", "கேமரா\\S*\\s*(?:திற\\S*|ஓபன்|ஆன்)");

    // Vision: questions about what the camera sees.
    private static final Pattern[] VISION = list(
            "\\bwhat(?:'s| is| are)?\\s+(?:in front of me|around me)\\b",
            "^what(?:'s| is)?\\s+(?:this|that)(?:\\s+\\w+)?\\s*(?:,?\\s*please)?(?:,?\\s*(?:(?:use|using|with|on|from)\\s+)?(?:the\\s+)?(?:front|back|rear)\\s+camera)?$",
            "\\bwhat\\s+(?:am i|i am)\\s+(?:holding|wearing)\\b",
            "\\bwhat\\s+(?:do|can)\\s+you\\s+see\\b",
            "\\bhow\\s+do\\s+i\\s+look\\b",
            "\\b(?:look at|read|describe|identify|scan)\\s+(?:this|that|the\\s+(?:label|text|sign|page|bottle|box|medicine|tablet))(?:\\s+(?:for me|please|out loud|aloud|to me|now))*$",
            "முன்னா\\S*.*என்ன|முன்னே.*என்ன|முன்னால்.*என்ன",
            "(?:இது|அது)\\s+என்ன",
            "நான்\\s+எப்படி\\s+(?:இருக்கேன்|இருக்கிறேன்)",
            "என்ன\\s+(?:வச்சிருக்கேன்|வைத்திருக்கிறேன்|பிடிச்சிருக்கேன்|பிடித்திருக்கிறேன்)",
            "என்ன\\s+(?:தெரியுது|தெரிகிறது)",
            "(?:இதை|இத)\\s*(?:படி|பாரு|பார்)");
    // Questions about the user themself, or what they hold up: use the selfie camera by default.
    private static final Pattern[] VISION_FRONT = list(
            "\\bwhat\\s+(?:am i|i am)\\s+(?:holding|wearing)\\b", "\\bhow\\s+do\\s+i\\s+look\\b",
            "நான்\\s+எப்படி\\s+(?:இருக்கேன்|இருக்கிறேன்)",
            "என்ன\\s+(?:வச்சிருக்கேன்|வைத்திருக்கிறேன்|பிடிச்சிருக்கேன்|பிடித்திருக்கிறேன்)");
    private static final Pattern FRONT_CAMERA = Lang.pattern("\\bfront\\s+camera\\b|முன்\\s*கேமரா");
    private static final Pattern BACK_CAMERA = Lang.pattern("\\b(?:back|rear)\\s+camera\\b|பின்\\s*கேமரா");
    // The camera-override phrase, with the verb that usually goes with it, removed from the question.
    private static final Pattern CAMERA_PHRASE = Lang.pattern(
            "[,;]?\\s*\\b(?:(?:use|using|with|on|from)\\s+)?(?:the\\s+)?(?:front|back|rear)\\s+camera\\b"
                    + "|[,;]?\\s*(?:முன்|பின்)\\s*கேமரா\\S*(?:\\s+(?:பயன்படுத்து\\S*|வைத்து))?");

    private static final Pattern[] HISTORY = list(
            "\\b(?:read|show|open)\\s+(?:me\\s+)?(?:my\\s+)?(?:old\\s+|previous\\s+)?(?:chats?|chat history|conversations?|messages)\\b",
            "\\bwhat\\s+did\\s+i\\s+(?:say|ask|tell|talk)\\b",
            "\\b(?:chat|conversation)\\s+history\\b",
            "\\b(?:previous|earlier|past)\\s+(?:chats?|conversations?)\\b",
            "(?:சாட்|உரையாடல்)\\S*\\s*(?:படி|காட்டு)\\S*", "நேற்று\\s+(?:நான்|என்ன)");

    static Route route(String raw, boolean locked) {
        String text = PREFIX.matcher(Lang.clean(raw)).replaceFirst("").trim();
        String lower = text.toLowerCase(Locale.ROOT).replaceAll("[\\s?!.]+$", "");

        // A TV command is a short utterance; a long or multi-line message is ordinary chat.
        TvCommand tv = isShort(text) ? TvCommands.parse(text) : null;
        if (tv != null) return new Route(Route.Kind.TV, null, tv, null, text);

        BrainCommands.Command brain = BrainCommands.parse(text);
        if (brain != null) {
            String kind = BrainCommands.Kind.STATUS.equals(brain.kind) ? Route.Kind.STATUS : Route.Kind.BRAIN;
            return gate(kind, locked, brain, null, text);
        }

        // Camera and hand-mode phrases are short utterances; a long or multi-line message is ordinary chat.
        boolean shortUtterance = isShort(text);
        if (shortUtterance && any(HAND_MODE, lower)) return gate(Route.Kind.HAND_MODE, locked, null, null, text);
        if (shortUtterance && any(LIVE_CAMERA, lower)) return gate(Route.Kind.LIVE_CAMERA, locked, null, null, text);

        if (shortUtterance && any(VISION, lower)) {
            String camera = FRONT_CAMERA.matcher(lower).find() ? "front"
                    : BACK_CAMERA.matcher(lower).find() ? "back"
                    : any(VISION_FRONT, lower) ? "front" : "back";
            String question = CAMERA_PHRASE.matcher(text).replaceAll("").replaceAll("[\\s,;.]+$", "").trim();
            return gate(Route.Kind.VISION, locked, null, camera, question.isEmpty() ? text : question);
        }

        // A history request is answered by the normal chat path once the phone is unlocked.
        if (locked && any(HISTORY, lower)) return new Route(Route.Kind.NEEDS_UNLOCK, null, null, null, text);
        return new Route(Route.Kind.CHAT, null, null, null, text);
    }

    private static final int MAX_COMMAND_WORDS = 12;

    /** At most 12 words, one line, no colon. */
    private static boolean isShort(String text) {
        if (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0 || text.indexOf(':') >= 0) return false;
        String t = text.trim();
        return t.isEmpty() || t.split("\\s+").length <= MAX_COMMAND_WORDS;
    }

    /** STATUS passes through when locked; everything else that touches private data is blocked. */
    private static Route gate(String kind, boolean locked, BrainCommands.Command brain, String camera, String question) {
        if (locked && !Route.Kind.STATUS.equals(kind)) {
            return new Route(Route.Kind.NEEDS_UNLOCK, null, null, null, question);
        }
        return new Route(kind, brain, null, camera, question);
    }
}

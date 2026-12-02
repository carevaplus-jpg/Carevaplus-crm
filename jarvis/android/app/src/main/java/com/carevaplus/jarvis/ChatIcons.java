package com.carevaplus.jarvis;

/**
 * Chat messages are stored as plain text. A question asked through the camera starts with "[Photo] " so the
 * chat can show a camera icon instead of an emoji; older chats saved the camera emoji instead and still work.
 */
final class ChatIcons {
    private ChatIcons() {}

    static final String KIND_PHOTO = "photo";
    static final String PHOTO_PREFIX = "[Photo] ";
    private static final String LEGACY_PHOTO_PREFIX = "\uD83D\uDCF7 "; // legacy-prefix: older chats saved a camera emoji

    static final class Parsed {
        /** "photo" or null. */
        final String kind;
        final String text;
        Parsed(String kind, String text) { this.kind = kind; this.text = text; }
    }

    /** What to store for a question asked about a photo. */
    static String photoNote(String question) { return PHOTO_PREFIX + question; }

    static Parsed parse(String s) {
        if (s == null) return new Parsed(null, "");
        if (s.startsWith(PHOTO_PREFIX)) return new Parsed(KIND_PHOTO, s.substring(PHOTO_PREFIX.length()));
        if (s.startsWith(LEGACY_PHOTO_PREFIX)) return new Parsed(KIND_PHOTO, s.substring(LEGACY_PHOTO_PREFIX.length()));
        return new Parsed(null, s);
    }
}

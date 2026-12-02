package com.carevaplus.jarvis;

import java.text.Normalizer;
import java.util.regex.Pattern;

/** Tamil / English detection plus the small text helpers the command parsers share. Pure Java. */
public final class Lang {
    private Lang() {}

    public static final String EN = "en";
    public static final String TA = "ta";

    /** "ta" when Tamil-block letters (U+0B80-U+0BFF) are at least 30% of all letters, otherwise "en". */
    public static String detect(String text) {
        if (text == null || text.isEmpty()) return EN;
        int letters = 0, tamil = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (!Character.isLetter(cp)) continue;
            letters++;
            if (cp >= 0x0B80 && cp <= 0x0BFF) tamil++;
        }
        return letters > 0 && tamil * 10 >= letters * 3 ? TA : EN;
    }

    /** NFC-normalises and turns curly apostrophes straight, so spoken Tamil and "what's" match one spelling. */
    static String clean(String text) {
        if (text == null) return "";
        return Normalizer.normalize(text, Normalizer.Form.NFC).replace('’', '\'').trim();
    }

    /** Case-insensitive regex whose source is NFC-normalised, so Tamil patterns match NFC input. */
    static Pattern pattern(String regex) {
        return Pattern.compile(Normalizer.normalize(regex, Normalizer.Form.NFC),
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }
}

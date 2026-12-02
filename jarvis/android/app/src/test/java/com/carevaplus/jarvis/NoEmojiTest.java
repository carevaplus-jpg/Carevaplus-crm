package com.carevaplus.jarvis;

import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.Test;

/** No emoji or pictographic symbol may be left in the app's code or resources: icons are vector drawables. */
public class NoEmojiTest {
    /** Matches a Java unicode escape of a banned code point, e.g. a surrogate pair for U+1F4F7. */
    private static final Pattern ESCAPE = Pattern.compile("\\\\u(?i:d83[c-f]|2[67][0-9a-f]{2}|2[1-3][0-9a-f]{2}|2b[0-9a-f]{2}|ff0b|fe0f)");

    static boolean banned(int cp) {
        return (cp >= 0x1F300 && cp <= 0x1FAFF)
                || (cp >= 0x2600 && cp <= 0x27BF)
                || (cp >= 0x2190 && cp <= 0x21FF)
                || (cp >= 0x25A0 && cp <= 0x25FF)
                || (cp >= 0x2300 && cp <= 0x23FF)
                || (cp >= 0x2B00 && cp <= 0x2BFF)     // includes U+2B50 and the arrow pictographs
                || cp == 0xFF0B || cp == 0xFE0F || cp == 0x200D;
    }

    private static File root(String rel) {
        // Gradle runs unit tests from the module directory; fall back to the project root.
        File f = new File(rel);
        return f.exists() ? f : new File("app/" + rel);
    }

    private static void scan(File f, List<String> hits) throws IOException {
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids == null) return;
            for (File k : kids) scan(k, hits);
            return;
        }
        String n = f.getName();
        if (!(n.endsWith(".java") || n.endsWith(".kt") || n.endsWith(".xml"))) return;
        if (f.getPath().replace('\\', '/').contains("/com/k2fsa/")) return;   // third-party sources, copied unmodified
        List<String> lines = Files.readAllLines(f.toPath(), StandardCharsets.UTF_8);
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            boolean hit = ESCAPE.matcher(l).find() && !l.contains("// legacy-prefix");
            for (int j = 0; j < l.length() && !hit; ) {
                int cp = l.codePointAt(j);
                if (banned(cp)) hit = true;
                j += Character.charCount(cp);
            }
            if (hit) hits.add(f.getPath() + ":" + (i + 1) + ": " + l.trim());
        }
    }

    @Test public void noEmojiInCodeOrResources() throws IOException {
        List<String> hits = new ArrayList<>();
        scan(root("src/main/java"), hits);
        scan(root("src/main/res"), hits);
        assertTrue("Emoji or pictographic symbols found (use a vector icon):\n" + String.join("\n", hits), hits.isEmpty());
    }

    @Test public void scanActuallyFindsSymbols() {
        assertTrue(banned(0x1F4F7));
        assertTrue(banned(0x2713));
        assertTrue(banned(0x2192));
        assertTrue(banned(0x25CF));
        assertTrue(!banned('•'));
        assertTrue(ESCAPE.matcher("\\uD83D\\uDCF7").find());
    }
}

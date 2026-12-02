package com.carevaplus.jarvis;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class ChatIconsTest {
    @Test public void legacyPhotoPrefix() {
        ChatIcons.Parsed p = ChatIcons.parse("\uD83D\uDCF7 what is this");
        assertEquals("photo", p.kind);
        assertEquals("what is this", p.text);
    }

    @Test public void newPhotoPrefix() {
        ChatIcons.Parsed p = ChatIcons.parse("[Photo] what is this");
        assertEquals("photo", p.kind);
        assertEquals("what is this", p.text);
    }

    @Test public void plainText() {
        ChatIcons.Parsed p = ChatIcons.parse("hello [Photo] there");
        assertNull(p.kind);
        assertEquals("hello [Photo] there", p.text);
    }

    @Test public void nullAndEmpty() {
        assertEquals("", ChatIcons.parse(null).text);
        assertNull(ChatIcons.parse("").kind);
    }

    @Test public void notePrefixRoundTrips() {
        assertEquals("photo", ChatIcons.parse(ChatIcons.photoNote("is this safe?")).kind);
        assertEquals("is this safe?", ChatIcons.parse(ChatIcons.photoNote("is this safe?")).text);
    }
}

package com.carevaplus.jarvis;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import org.junit.Test;

public class RouterTest {
    private static Route r(String text, boolean locked, String kind) {
        Route route = Router.route(text, locked);
        assertEquals(text, kind, route.kind);
        return route;
    }

    private static void vision(String text, String camera) {
        assertEquals(text, camera, r(text, false, Route.Kind.VISION).camera);
    }

    @Test public void visionDefaultsAndOverrides() {
        vision("Hey Jarvis, what's in front of me?", "back");
        vision("what am I holding", "front");
        vision("how do I look?", "front");
        vision("what is this, use the front camera", "front");
        vision("என் முன்னாடி என்ன இருக்கு", "back");
        vision("நான் எப்படி இருக்கேன்", "front");
        vision("what am I holding, use the back camera", "back");
    }

    @Test public void visionQuestionIsCleaned() {
        assertEquals("what's in front of me?", r("Hey Jarvis, what's in front of me?", false, Route.Kind.VISION).question);
        assertEquals("what is this", r("what is this, use the front camera", false, Route.Kind.VISION).question);
    }

    @Test public void otherKindsUnlocked() {
        r("open the camera", false, Route.Kind.LIVE_CAMERA);
        r("hand mode", false, Route.Kind.HAND_MODE);
        assertNotNull(r("turn on the TV", false, Route.Kind.TV).tv);
        assertNotNull(r("use groq", false, Route.Kind.BRAIN).brain);
        r("which brain are you using", false, Route.Kind.STATUS);
        Route chat = r("Hey Jarvis, tell me a joke", false, Route.Kind.CHAT);
        assertEquals("tell me a joke", chat.question);
        r("read my chats", false, Route.Kind.CHAT);
    }

    @Test public void locked() {
        r("what's in front of me", true, Route.Kind.NEEDS_UNLOCK);
        r("use groq", true, Route.Kind.NEEDS_UNLOCK);
        r("read my chats", true, Route.Kind.NEEDS_UNLOCK);
        r("what did I say yesterday", true, Route.Kind.NEEDS_UNLOCK);
        r("open the camera", true, Route.Kind.NEEDS_UNLOCK);
        r("hand mode", true, Route.Kind.NEEDS_UNLOCK);
        r("turn on the TV", true, Route.Kind.TV);
        r("tell me a joke", true, Route.Kind.CHAT);
        r("which brain are you using", true, Route.Kind.STATUS);
    }

    @Test public void trailingPunctuation() {
        vision("what is this?", "back");
        vision("what's this?", "back");
        r("open the camera.", false, Route.Kind.LIVE_CAMERA);
        r("open the camera?", false, Route.Kind.LIVE_CAMERA);
    }

    @Test public void longOrStructuredTextIsChat() {
        r("Read this enquiry and draft a reply: Mrs Devi needs a nurse from Monday", false, Route.Kind.CHAT);
        r("Describe this service for our brochure", false, Route.Kind.CHAT);
        r("what is this, can you explain home ICU care?", false, Route.Kind.CHAT);
        r("what is this\nplease explain", false, Route.Kind.CHAT);
        r("read this enquiry and draft a reply: Mrs Devi needs a nurse", true, Route.Kind.CHAT);
    }

    @Test public void draftingAndMarketingTalkIsNotTv() {
        r("Make the reply to the family softer", false, Route.Kind.CHAT);
        r("Draft a quieter, calmer message to the family", false, Route.Kind.CHAT);
        r("Turn up the volume of our Instagram posts", false, Route.Kind.CHAT);
        r("Which is the next channel we should post on for marketing", false, Route.Kind.CHAT);
        r("what is the last channel we used", false, Route.Kind.CHAT);
    }

    @Test public void bareTvWordsStillWork() {
        r("louder", false, Route.Kind.TV);
        r("please mute", false, Route.Kind.TV);
        r("Jarvis, next channel now", false, Route.Kind.TV);
        r("make the TV softer", false, Route.Kind.TV);
    }
}

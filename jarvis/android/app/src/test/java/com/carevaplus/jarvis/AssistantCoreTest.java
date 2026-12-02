package com.carevaplus.jarvis;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

public class AssistantCoreTest {
    private static final Executor DIRECT = Runnable::run;

    private static final class FakeLog implements AssistantCore.ChatLog {
        List<ChatStore.Msg> saved = new ArrayList<>();
        @Override public List<ChatStore.Msg> load() { return new ArrayList<>(saved); }
        @Override public void save(List<ChatStore.Msg> msgs) { saved = new ArrayList<>(msgs); }
        String dump() {
            StringBuilder sb = new StringBuilder();
            for (ChatStore.Msg m : saved) sb.append(m.role).append(':').append(m.text).append('|');
            return sb.toString();
        }
    }

    private static class FakeBrain implements Brain {
        String reply = "hello";
        JarvisClient.JarvisException fail;
        int calls;
        List<String[]> lastHistory;
        Listener listener;
        @Override public String reply(List<String[]> history) throws JarvisClient.JarvisException {
            calls++;
            lastHistory = history;
            if (listener != null) listener.onPartial("hel");
            if (fail != null) throw fail;
            return reply;
        }
        @Override public String label() { return "Fake"; }
        @Override public void setListener(Listener l) { listener = l; }
    }

    private static class FakeBrains implements AssistantCore.BrainSource {
        final FakeBrain brain = new FakeBrain();
        boolean ready = true;
        BrainCommands.Command switched;
        boolean lastLocked;
        @Override public Brain create(boolean locked) { lastLocked = locked; return brain; }
        @Override public String switchTo(BrainCommands.Command c) { switched = c; return "Switched to " + c.label + "."; }
        @Override public String status() { return "I'm using Fake."; }
        @Override public boolean ready() { return ready; }
    }

    private static final class FakeActions implements AssistantCore.Actions {
        TvCommand tv;
        String tvLang;
        String tvResult = "Done.";
        int vision, live, hand;
        String visionCamera, visionQuestion;
        @Override public void tv(TvCommand c, String lang, Consumer<String> spokenResult) {
            tv = c; tvLang = lang; spokenResult.accept(tvResult);
        }
        @Override public void vision(String camera, String question, String lang) {
            vision++; visionCamera = camera; visionQuestion = question;
        }
        @Override public void liveCamera() { live++; }
        @Override public void handMode() { hand++; }
    }

    private static final class FakeView implements AssistantCore.View {
        final List<ChatStore.Msg> shown = new ArrayList<>();
        final List<String> partials = new ArrayList<>();
        final List<Boolean> busy = new ArrayList<>();
        final List<String> spoken = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        int needsSetup;
        @Override public void onMessage(ChatStore.Msg m) { shown.add(m); }
        @Override public void onPartial(String s) { partials.add(s); }
        @Override public void onBusy(boolean b) { busy.add(b); }
        @Override public void onSpeak(String text, String lang) { spoken.add(text + "@" + lang); }
        @Override public void onBrainLabel(String label) { labels.add(label); }
        @Override public void onNeedsSetup() { needsSetup++; }
    }

    private FakeLog log;
    private FakeBrains brains;
    private FakeActions actions;
    private FakeView view;
    private AssistantCore core;

    @Before public void setUp() {
        log = new FakeLog();
        brains = new FakeBrains();
        actions = new FakeActions();
        view = new FakeView();
        core = new AssistantCore(log, brains, actions, view, DIRECT, DIRECT);
    }

    @Test public void chatReplyIsSavedAndSpoken() {
        core.submit("hi", false);
        assertEquals("user:hi|assistant:hello|", log.dump());
        assertEquals(1, view.spoken.size());
        assertEquals("hello@en", view.spoken.get(0));
        assertEquals("[true, false]", view.busy.toString());
        assertEquals("[hel]", view.partials.toString());
        assertEquals("Fake", view.labels.get(view.labels.size() - 1));
    }

    @Test public void chatSendsEarlierTurnsToTheBrain() {
        core.submit("hi", false);
        core.submit("and again", false);
        assertEquals(3, brains.brain.lastHistory.size());
        assertEquals("and again", brains.brain.lastHistory.get(2)[1]);
    }

    @Test public void lockedChatSendsOnlyTheCurrentMessage() {
        core.submit("hi", false);
        core.submit("What did we discuss yesterday", true);
        assertEquals(1, brains.brain.lastHistory.size());
        assertEquals("user", brains.brain.lastHistory.get(0)[0]);
        assertEquals("What did we discuss yesterday", brains.brain.lastHistory.get(0)[1]);
        assertTrue("locked brain must be built without the profile", brains.lastLocked);
        // the turn is still saved to the chat log
        assertEquals("user:hi|assistant:hello|user:What did we discuss yesterday|assistant:hello|", log.dump());
    }

    @Test public void unlockedChatKeepsHistoryAndProfile() {
        core.submit("hi", false);
        core.submit("remind me what the patient's address was", false);
        assertEquals(3, brains.brain.lastHistory.size());
        assertFalse(brains.lastLocked);
    }

    @Test public void lockedVisionAsksToUnlock() {
        core.submit("what's in front of me", true);
        assertEquals("[Please unlock the phone first.@en]", view.spoken.toString());
        assertEquals(0, actions.vision);
        assertEquals(0, brains.brain.calls);
        assertEquals("Please unlock the phone first.", view.shown.get(0).text);
    }

    @Test public void tamilUnlockPhrase() {
        core.submit("என் முன்னாடி என்ன இருக்கு", true);
        assertEquals(1, view.spoken.size());
        assertEquals(Phrases.get("unlock", "ta") + "@ta", view.spoken.get(0));
        assertEquals(0, brains.brain.calls);
    }

    @Test public void tvRouteCallsAction() {
        core.submit("turn on the TV", true);
        assertEquals(TvCommand.Action.POWER_ON, actions.tv.action);
        assertEquals("en", actions.tvLang);
        assertEquals("[Done.@en]", view.spoken.toString());
        assertEquals("Done.", view.shown.get(view.shown.size() - 1).text);
        assertEquals(0, brains.brain.calls);
    }

    @Test public void visionRouteCallsActionWhenUnlocked() {
        core.submit("what's in front of me", false);
        assertEquals(1, actions.vision);
        assertEquals("back", actions.visionCamera);
        assertEquals(0, brains.brain.calls);
        assertEquals("", log.dump());      // the Look screen records the Q&A, not the core
    }

    @Test public void cameraAndHandRoutesCallTheirActions() {
        core.submit("open the camera", false);
        core.submit("hand mode", false);
        assertEquals(1, actions.live);
        assertEquals(1, actions.hand);
        assertFalse(log.dump().contains("open the camera"));
    }

    @Test public void brainErrorShowsError() {
        brains.brain.fail = new JarvisClient.JarvisException("down");
        core.submit("hi", false);
        ChatStore.Msg last = log.saved.get(log.saved.size() - 1);
        assertEquals("error", last.role);
        assertTrue(last.text.contains("down"));
        assertTrue(view.spoken.isEmpty());
        assertEquals("[true, false]", view.busy.toString());
    }

    @Test public void stoppedReplyIsANoteNotAnError() {
        brains.brain.fail = new JarvisClient.JarvisException("Stopped.");
        core.submit("hi", false);
        assertEquals("note", log.saved.get(log.saved.size() - 1).role);
    }

    @Test public void unexpectedExceptionBecomesError() {
        AssistantCore c = new AssistantCore(log, new FakeBrains() {
            @Override public Brain create(boolean locked) { throw new IllegalStateException("boom"); }
        }, actions, view, DIRECT, DIRECT);
        c.submit("hi", false);
        ChatStore.Msg last = log.saved.get(log.saved.size() - 1);
        assertEquals("error", last.role);
        assertTrue(last.text.contains("boom"));
        assertTrue(view.busy.isEmpty());
        assertFalse(c.isBusy());
    }

    @Test public void tamilReplyIsSpokenInTamil() {
        brains.brain.reply = "வணக்கம்";
        core.submit("hi", false);
        assertEquals("வணக்கம்@ta", view.spoken.get(0));
    }

    @Test public void replySpeechIsPlainText() {
        brains.brain.reply = "**Bold** move";
        core.submit("hi", false);
        assertEquals("Bold move@en", view.spoken.get(0));
        assertEquals("**Bold** move", log.saved.get(1).text);
    }

    @Test public void notReadyAsksForSetupAndSendsNothing() {
        brains.ready = false;
        core.submit("hi", false);
        assertEquals(1, view.needsSetup);
        assertTrue(log.saved.isEmpty());
        assertEquals(0, brains.brain.calls);
    }

    @Test public void switchCommandConfirmsWithANote() {
        core.submit("use groq", false);
        assertEquals("groq", brains.switched.providerId);
        assertTrue(log.dump().matches("user:use groq\\|note:Switched to .+\\.\\|"));
        assertEquals(0, brains.brain.calls);
    }

    @Test public void switchToUnreadyBrainShowsError() {
        brains.ready = false;
        core.submit("use groq", false);
        assertEquals("error", log.saved.get(1).role);
        assertEquals(0, view.needsSetup);
    }

    @Test public void switchWithRemainderThenAsks() {
        core.submit("use groq and tell me a joke", false);
        assertEquals(1, brains.brain.calls);
        assertTrue(log.dump().startsWith("user:use groq and tell me a joke|note:"));
        assertTrue(log.dump().endsWith("assistant:hello|"));
    }

    @Test public void statusCommandAnswersWithNote() {
        core.submit("which brain are you using?", false);
        assertEquals("user:which brain are you using?|note:I'm using Fake.|", log.dump());
        assertEquals(0, brains.brain.calls);
    }

    @Test public void statusWorksWhenLocked() {
        core.submit("which brain are you using?", true);
        assertEquals("I'm using Fake.", log.saved.get(log.saved.size() - 1).text);
    }

    @Test public void retryAsksAgainOnlyAfterAUserMessage() {
        core.retry();
        assertEquals(0, brains.brain.calls);
        brains.brain.fail = new JarvisClient.JarvisException("down");
        core.submit("hi", false);
        brains.brain.fail = null;
        core.retry();
        assertEquals(2, brains.brain.calls);
        assertEquals("assistant", log.saved.get(log.saved.size() - 1).role);
    }

    @Test public void addNoteAddsAndSavesAMessage() {
        core.addNote("assistant", "A red mug.");
        assertEquals("assistant:A red mug.|", log.dump());
        assertEquals("A red mug.", view.shown.get(0).text);
    }

    @Test public void submitWhileBusyIsIgnoredAndStopStopsTheBrain() {
        final List<Runnable> queue = new ArrayList<>();
        final boolean[] stopped = {false};
        AssistantCore c = new AssistantCore(log, new FakeBrains() {
            @Override public Brain create(boolean locked) {
                return new FakeBrain() { @Override public void stop() { stopped[0] = true; } };
            }
        }, actions, view, queue::add, DIRECT);
        c.submit("hi", false);
        assertTrue(c.isBusy());
        c.submit("second", false);
        assertEquals("user:hi|", log.dump());
        c.stop();
        assertTrue(stopped[0]);
    }

    @Test public void clearAndReload() {
        core.submit("hi", false);
        core.clear();
        assertTrue(core.messages().isEmpty());
        assertTrue(log.saved.isEmpty());
        log.saved.add(new ChatStore.Msg("user", "from another phone", 1));
        assertEquals(1, core.reload().size());
        assertFalse(core.isBusy());
    }

    @Test public void longTypedMessageWithCameraWordsGoesToTheBrain() {
        core.submit("Read this enquiry and draft a reply: Mrs Devi needs a nurse from Monday", false);
        assertEquals(1, brains.brain.calls);
        assertEquals(0, actions.vision);
        assertEquals("assistant", log.saved.get(log.saved.size() - 1).role);
    }

    @Test public void userBubbleShowsRawTextButBrainGetsStrippedText() {
        core.submit("Hey Jarvis, tell me a joke", false);
        assertEquals("Hey Jarvis, tell me a joke", log.saved.get(0).text);
        assertEquals("tell me a joke", brains.brain.lastHistory.get(0)[1]);
    }

    @Test public void messagesListCannotBeModified() {
        try { core.messages().add(new ChatStore.Msg("user", "x", 1)); org.junit.Assert.fail(); }
        catch (UnsupportedOperationException expected) { }
    }
}

package com.carevaplus.jarvis;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * The chat pipeline: routes what the user said, runs commands, streams the brain's reply, keeps the chat log
 * and asks the view to speak. Pure Java (no Android classes) so it can be tested on the JVM.
 * Every method that changes state must be called on the "main" executor's thread; the brain runs on "background".
 */
public final class AssistantCore {
    private static final int MAX_HISTORY = 20;

    interface ChatLog {
        List<ChatStore.Msg> load();
        void save(List<ChatStore.Msg> msgs);
    }

    interface BrainSource {
        /** @param locked true on a locked phone: build the brain with the persona only, no About-you profile */
        Brain create(boolean locked);
        /** Applies a brain-switch command and returns the confirmation (or problem) text. */
        String switchTo(BrainCommands.Command c);
        String status();
        /** True when the chosen brain is set up (has its key, model or address). */
        default boolean ready() { return true; }
        /** Frees heavy resources (the on-phone model) when the screen goes away. Runs on the background executor. */
        default void release() { }
    }

    public interface Actions {
        void tv(TvCommand c, String lang, Consumer<String> spokenResult);
        void vision(String camera, String question, String lang);
        void liveCamera();
        void handMode();
    }

    public interface View {
        void onMessage(ChatStore.Msg m);
        /** The reply so far; an empty string means a backup brain is starting over. */
        void onPartial(String soFar);
        void onBusy(boolean busy);
        void onSpeak(String text, String lang);
        /** The brain that answered (label), or null when the chip should just refresh. */
        default void onBrainLabel(String labelOrNull) { }
        /** The chosen brain is not set up; the message was not sent. */
        default void onNeedsSetup() { }
    }

    private final ChatLog log;
    private final BrainSource brains;
    private final Actions actions;
    private final View view;
    private final Executor background;
    private final Executor main;
    private final List<ChatStore.Msg> msgs = new ArrayList<>();

    private boolean busy;
    private Brain activeBrain;

    AssistantCore(ChatLog log, BrainSource brains, Actions actions, View view, Executor background, Executor main) {
        this.log = log;
        this.brains = brains;
        this.actions = actions;
        this.view = view;
        this.background = background;
        this.main = main;
        msgs.addAll(log.load());
    }

    // ------------------------------------------------------------------ state

    List<ChatStore.Msg> messages() { return Collections.unmodifiableList(msgs); }

    public boolean isBusy() { return busy; }

    /** Replaces the in-memory chat with what is stored (another phone may have changed it). */
    List<ChatStore.Msg> reload() {
        msgs.clear();
        msgs.addAll(log.load());
        return messages();
    }

    /** Starts a new conversation. */
    void clear() {
        msgs.clear();
        log.save(msgs);
    }

    /** Adds a message (role user, assistant, note or error) to the chat, e.g. a vision answer. */
    void addNote(String role, String text) {
        ChatStore.Msg m = new ChatStore.Msg(role, text, System.currentTimeMillis());
        msgs.add(m);
        log.save(msgs);
        view.onMessage(m);
    }

    /** Asks a reply in progress to stop as soon as possible. */
    public void stop() {
        if (activeBrain != null) activeBrain.stop();
    }

    /** The screen is going away: stop any reply and free the brain's resources. */
    public void close() {
        stop();
        background.execute(brains::release);
    }

    // ------------------------------------------------------------------ talking

    public void submit(String text, boolean locked) {
        if (busy || text == null) return;
        String raw = text.trim();
        if (raw.isEmpty()) return;
        Route route = Router.route(raw, locked);
        String said = route.question == null || route.question.isEmpty() ? raw : route.question;
        String lang = Lang.detect(raw);

        switch (route.kind) {
            case Route.Kind.NEEDS_UNLOCK: {
                String phrase = Phrases.get("unlock", lang);
                addNote("note", phrase);
                view.onSpeak(phrase, lang);
                break;
            }
            case Route.Kind.TV:
                addNote("user", raw);
                actions.tv(route.tv, lang, result -> main.execute(() -> {
                    addNote("assistant", result);
                    view.onSpeak(result, lang);
                }));
                break;
            case Route.Kind.STATUS:
                addNote("user", raw);
                addNote("note", brains.status());
                break;
            case Route.Kind.BRAIN:
                runSwitch(raw, route.brain);
                break;
            case Route.Kind.VISION:
                // the Look screen records the Q&A itself ("[Photo] question" + answer)
                actions.vision(route.camera, said, lang);
                break;
            case Route.Kind.LIVE_CAMERA:
                actions.liveCamera();
                break;
            case Route.Kind.HAND_MODE:
                addNote("user", raw);
                actions.handMode();
                break;
            default:
                if (!brains.ready()) { view.onNeedsSetup(); return; }
                addNote("user", raw);
                ask(said, locked);
        }
    }

    void retry() {
        if (busy) return;
        List<String[]> h = ChatStore.history(msgs, MAX_HISTORY);
        if (h.isEmpty() || !"user".equals(h.get(h.size() - 1)[0])) return;
        ask(null, false);
    }

    /** "use the heavy model", "switch to Groq", "go offline" ... then whatever was asked after it. */
    private void runSwitch(String original, BrainCommands.Command cmd) {
        addNote("user", original);
        String result = brains.switchTo(cmd);
        view.onBrainLabel(null);
        if (!brains.ready()) {
            addNote("error", result);
            return;
        }
        addNote("note", result);
        if (!cmd.remainder.isEmpty()) {
            addNote("user", cmd.remainder);
            ask(null, false);
        }
    }

    /** @param brainText what the brain should see as the last user turn instead of the shown text, or null */
    private void ask(String brainText, boolean locked) {
        final List<String[]> history;
        if (locked) {
            // Locked phone: the hosted brain sees only what was just said, never earlier conversation.
            history = new ArrayList<>();
            history.add(new String[]{"user", brainText != null ? brainText : lastUserText()});
        } else {
            history = ChatStore.history(msgs, MAX_HISTORY);
        }
        if (!locked && brainText != null && !history.isEmpty() && "user".equals(history.get(history.size() - 1)[0])) {
            history.get(history.size() - 1)[1] = brainText;
        }
        final Brain brain;
        try {
            brain = brains.create(locked);
        } catch (RuntimeException e) {
            addNote("error", "Something went wrong: " + e.getMessage());
            view.onBrainLabel(null);
            return;
        }
        activeBrain = brain;
        busy = true;
        view.onBusy(true);
        brain.setListener(partial -> main.execute(() -> {
            if (busy && activeBrain == brain) view.onPartial(partial);
        }));
        background.execute(() -> {
            try {
                String reply = brain.reply(history);
                String note = brain instanceof FallbackBrain ? ((FallbackBrain) brain).note() : "";
                main.execute(() -> {
                    finish(brain);
                    addNote("assistant", reply);
                    if (!note.isEmpty()) addNote("note", note);
                    view.onBrainLabel(brain.label());
                    String spoken = JarvisClient.plainText(reply);
                    view.onSpeak(spoken, Lang.detect(spoken));
                });
            } catch (JarvisClient.JarvisException e) {
                main.execute(() -> {
                    finish(brain);
                    if ("Stopped.".equals(e.getMessage())) addNote("note", "Stopped.");
                    else addNote("error", e.getMessage());
                    view.onBrainLabel(null);
                });
            } catch (RuntimeException e) {
                main.execute(() -> {
                    finish(brain);
                    addNote("error", "Something went wrong: " + e.getMessage());
                    view.onBrainLabel(null);
                });
            }
        });
    }

    private String lastUserText() {
        for (int i = msgs.size() - 1; i >= 0; i--) if ("user".equals(msgs.get(i).role)) return msgs.get(i).text;
        return "";
    }

    private void finish(Brain brain) {
        if (activeBrain == brain) activeBrain = null;
        busy = false;
        view.onBusy(false);
    }
}

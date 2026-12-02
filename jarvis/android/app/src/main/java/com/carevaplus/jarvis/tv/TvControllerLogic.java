package com.carevaplus.jarvis.tv;

import com.carevaplus.jarvis.TvCommand;
import java.util.ArrayList;
import java.util.List;

/** What to press for a spoken or tapped TV command, and how a failure becomes a phrase. Pure Java. */
public final class TvControllerLogic {
    private TvControllerLogic() {}

    /** Pause between repeated key presses, so the TV does not drop them. */
    static final int KEY_GAP_MS = 60;
    /** How long to look for the TV by name when its saved address stops answering. */
    static final int REDISCOVER_MS = 3000;
    private static final int MAX_REPEAT = 20;

    /** One thing to do: press a key, open an app link, or say a phrase (by Phrases key). */
    public static final class Step {
        public final String kind; // key | launch | say
        public final int key;
        public final String text;

        private Step(String kind, int key, String text) {
            this.kind = kind;
            this.key = key;
            this.text = text;
        }

        static Step key(int code) { return new Step("key", code, null); }
        static Step launch(String link) { return new Step("launch", 0, link); }
        static Step say(String phraseKey) { return new Step("say", 0, phraseKey); }
    }

    /** An open connection to the TV. */
    public interface Link {
        boolean isOn();
        void key(int code) throws TvException;
        void launch(String appLink) throws TvException;
    }

    /** Opens (or reuses) a connection to the TV at an IP address. */
    public interface Connector {
        Link connect(String host) throws TvException;

        /** Forgets a cached connection that may have died, so the next connect() opens a fresh one. */
        default void drop() {}
    }

    /** Looks for a TV on the network by its name. */
    public interface Discovery {
        /** The TV's IP address, or null if it was not found within timeoutMs. */
        String findHost(String name, int timeoutMs);
    }

    /** The paired TV, as saved on this phone. */
    public interface Settings {
        String name();
        String host();
        void saveHost(String host);
    }

    /** The steps for a command; isOn is the TV's power state when we connected. */
    public static List<Step> plan(TvCommand c, boolean isOn) {
        List<Step> steps = new ArrayList<>();
        if (TvCommand.Action.POWER_ON.equals(c.action) && isOn) {
            steps.add(Step.say("tv_on_already"));
            return steps;
        }
        if (TvCommand.Action.POWER_OFF.equals(c.action) && !isOn) {
            steps.add(Step.say("tv_off_already")); // the power key toggles: it would wake a standby TV
            return steps;
        }
        if (TvCommand.Action.OPEN_APP.equals(c.action)) {
            String link = TvKeys.appLink(c.arg);
            if (link != null) {
                steps.add(Step.launch(link));
                steps.add(Step.say("done"));
            }
            return steps;
        }
        int key = TvKeys.forAction(c.action);
        if (key == TvKeys.NONE) return steps;
        int times = repeats(c);
        for (int i = 0; i < times; i++) steps.add(Step.key(key));
        steps.add(Step.say("done"));
        return steps;
    }

    private static int repeats(TvCommand c) {
        String a = c.action;
        boolean counted = TvCommand.Action.VOL_UP.equals(a) || TvCommand.Action.VOL_DOWN.equals(a)
                || TvCommand.Action.CH_UP.equals(a) || TvCommand.Action.CH_DOWN.equals(a);
        if (!counted || c.arg == null) return 1;
        try {
            return Math.max(1, Math.min(MAX_REPEAT, Integer.parseInt(c.arg.trim())));
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    /** The Phrases key that tells the user about a TvException reason. */
    public static String reasonToPhrase(String reason) {
        if (TvException.UNREACHABLE.equals(reason)) return "tv_unreachable";
        // not_paired, identity_changed, and anything unexpected: pairing again is the way out
        return "tv_not_paired";
    }

    /**
     * Runs a command against the saved TV and returns the Phrases key to answer with. Connects (once
     * more by a rediscovered address if the saved one does not answer), then carries out the plan.
     * Blocks; never call it on the main thread.
     */
    public static String runWith(Connector connector, Discovery discovery, Settings settings, TvCommand c) {
        String host = settings.host();
        if (host == null || host.isEmpty()) return "tv_not_paired";
        Link link;
        try {
            link = connector.connect(host);
        } catch (TvException e) {
            if (!TvException.UNREACHABLE.equals(e.reason)) return reasonToPhrase(e.reason);
            String name = settings.name();
            String found = name == null || name.isEmpty() ? null : discovery.findHost(name, REDISCOVER_MS);
            if (found == null || found.equals(host)) return reasonToPhrase(e.reason);
            try {
                link = connector.connect(found);
            } catch (TvException again) {
                return reasonToPhrase(again.reason);
            }
            settings.saveHost(found);
        }
        List<Step> steps = plan(c, link.isOn());
        if (steps.isEmpty()) return "tv_cant";
        String answer = "done";
        boolean pressedKey = false;
        boolean retried = false;
        String current = settings.host();
        for (int i = 0; i < steps.size(); i++) {
            Step s = steps.get(i);
            try {
                if ("key".equals(s.kind)) {
                    if (pressedKey) pause();
                    link.key(s.key);
                    pressedKey = true;
                } else if ("launch".equals(s.kind)) {
                    link.launch(s.text);
                } else {
                    answer = s.text;
                }
            } catch (TvException e) {
                if (retried || !TvException.UNREACHABLE.equals(e.reason)) return reasonToPhrase(e.reason);
                // A reused connection may have died since the last command: reconnect once and retry.
                retried = true;
                connector.drop();
                try {
                    link = connector.connect(current);
                } catch (TvException again) {
                    return reasonToPhrase(again.reason);
                }
                i--;
            }
        }
        return answer;
    }

    private static void pause() {
        try {
            Thread.sleep(KEY_GAP_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

}

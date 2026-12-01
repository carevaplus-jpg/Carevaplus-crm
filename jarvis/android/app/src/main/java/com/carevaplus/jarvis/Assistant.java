package com.carevaplus.jarvis;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Android wiring for AssistantCore, and the one shared Speaker for the whole app. */
public final class Assistant {
    private Assistant() {}

    private static Speaker speaker;

    /** The app-wide voice. Every screen speaks through this so replies never talk over each other. */
    public static synchronized Speaker speaker(Context c) {
        if (speaker == null) speaker = new com.carevaplus.jarvis.voice.VoiceChain(c.getApplicationContext());
        return speaker;
    }

    public static AssistantCore create(Context c, AssistantCore.View v, AssistantCore.Actions a) {
        final Context app = c.getApplicationContext();
        final SharedPreferences prefs = BrainFactory.prefs(app);

        AssistantCore.ChatLog log = new AssistantCore.ChatLog() {
            @Override public List<ChatStore.Msg> load() { return ChatStore.load(prefs); }
            @Override public void save(List<ChatStore.Msg> msgs) {
                ChatStore.save(prefs, msgs);
                SyncManager.markDirty(prefs);
            }
        };

        AssistantCore.BrainSource brains = new AssistantCore.BrainSource() {
            @Override public Brain create(boolean locked) { return BrainFactory.createWithBackups(app, locked); }
            @Override public boolean ready() { return BrainFactory.isReady(app, BrainFactory.chosen(prefs)); }
            @Override public void release() { LocalBrain.unload(); }

            @Override public String status() {
                String id = BrainFactory.chosen(prefs);
                String model = prefs.getString(BrainFactory.modelPref(id), "");
                return "I'm using " + Providers.byId(id).name
                        + (model.isEmpty() ? " (Auto model)" : " · " + OpenAICompatBrain.shortName(model))
                        + (BrainFactory.isReady(app, id) ? "." : " — it still needs setting up in ⚙ Settings.");
            }

            @Override public String switchTo(BrainCommands.Command cmd) {
                String target = cmd.providerId != null ? cmd.providerId : BrainFactory.chosen(prefs);
                SharedPreferences.Editor e = prefs.edit().putString(BrainFactory.K_BRAIN, target);
                if (cmd.model != null) e.putString(BrainFactory.modelPref(target), cmd.model);
                e.apply();
                if (!BrainFactory.isReady(app, target)) {
                    Providers.Provider p = Providers.byId(target);
                    return "Switched to " + cmd.label + ", but " + p.name + " isn't set up yet. "
                            + (p.needsKey() ? "Add its free key in Settings." : "Finish setting it up in Settings.");
                }
                return "Switched to " + cmd.label + ".";
            }
        };

        ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS, new LinkedBlockingQueue<>(),
                r -> { Thread t = new Thread(r, "jarvis-brain"); t.setDaemon(true); return t; });
        worker.allowCoreThreadTimeOut(true);
        Handler handler = new Handler(Looper.getMainLooper());
        Executor main = handler::post;
        return new AssistantCore(log, brains, a, v, worker, main);
    }
}

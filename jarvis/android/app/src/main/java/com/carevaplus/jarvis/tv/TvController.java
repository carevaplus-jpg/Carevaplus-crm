package com.carevaplus.jarvis.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import com.carevaplus.jarvis.BrainFactory;
import com.carevaplus.jarvis.Phrases;
import com.carevaplus.jarvis.TvCommand;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Runs TV commands for the whole app: one shared connection to the paired TV, used off the main
 * thread and closed after 120 s of no use. Every command is answered with a Phrases text.
 */
public final class TvController {
    static final long IDLE_MS = 120_000;
    private static final int CONNECT_TIMEOUT_MS = 4000;

    private static TvController instance;

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** One thread: commands run in order, and the idle close cannot overlap a command. */
    private final ScheduledExecutorService worker = new ScheduledThreadPoolExecutor(1, r -> {
        Thread t = new Thread(r, "jarvis-tv");
        t.setDaemon(true);
        return t;
    });
    private ScheduledFuture<?> idleClose;
    private TvRemote remote;      // worker thread only
    private String remoteHost;    // worker thread only

    private TvController(Context c) { app = c.getApplicationContext(); }

    public static synchronized TvController get(Context c) {
        if (instance == null) instance = new TvController(c);
        return instance;
    }

    /** Runs the command in the background; {@code spoken} gets the phrase (in lang) on the main thread. */
    public void run(TvCommand c, String lang, Consumer<String> spoken) {
        worker.execute(() -> {
            String key;
            try {
                key = TvControllerLogic.runWith(connector(), discovery(), settings(), c);
            } catch (RuntimeException e) {
                key = "tv_unreachable";
            }
            scheduleIdleClose();
            String text = Phrases.get(key, lang);
            main.post(() -> spoken.accept(text));
        });
    }

    /** Drops the connection (after forgetting or re-pairing the TV). */
    public void disconnect() {
        worker.execute(this::closeRemote);
    }

    private void scheduleIdleClose() {
        if (idleClose != null) idleClose.cancel(false);
        idleClose = worker.schedule(this::closeRemote, IDLE_MS, TimeUnit.MILLISECONDS);
    }

    private void closeRemote() {
        if (remote != null) remote.close();
        remote = null;
        remoteHost = null;
    }

    private TvControllerLogic.Connector connector() {
        return new TvControllerLogic.Connector() {
            @Override public TvControllerLogic.Link connect(String host) throws TvException {
                if (remote == null || !remote.isConnected() || !host.equals(remoteHost)) {
                    closeRemote();
                    TvRemote r = new TvRemote(TvIdentity.sslFactory(app), host, CONNECT_TIMEOUT_MS);
                    r.connect();
                    remote = r;
                    remoteHost = host;
                }
                TvRemote r = remote;
                return new TvControllerLogic.Link() {
                    @Override public boolean isOn() { return r.isOn(); }
                    @Override public void key(int code) throws TvException { r.key(code); }
                    @Override public void launch(String appLink) throws TvException { r.launch(appLink); }
                };
            }

            @Override public void drop() { closeRemote(); }
        };
    }

    private TvControllerLogic.Discovery discovery() {
        return (name, timeoutMs) -> TvDiscovery.findHost(app, name, timeoutMs);
    }

    private TvControllerLogic.Settings settings() {
        return new TvControllerLogic.Settings() {
        private SharedPreferences p() { return BrainFactory.prefs(app); }
        @Override public String name() { return p().getString(TvIdentity.PREF_NAME, ""); }
        @Override public String host() { return p().getString(TvIdentity.PREF_HOST, ""); }
        @Override public void saveHost(String host) { p().edit().putString(TvIdentity.PREF_HOST, host).apply(); }
        };
    }
}

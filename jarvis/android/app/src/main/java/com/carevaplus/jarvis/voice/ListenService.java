package com.carevaplus.jarvis.voice;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import com.carevaplus.jarvis.AppVisibility;
import com.carevaplus.jarvis.BrainFactory;
import com.carevaplus.jarvis.MainActivity;
import com.carevaplus.jarvis.R;
import com.carevaplus.jarvis.voice.ListenStateMachine.State;

/**
 * Listens for "Hey Jarvis" while the screen is off or the phone is locked, as a microphone foreground
 * service with a notification that is always visible. On the wake word it chimes, lets go of the mic,
 * and either hands over to the Jarvis screen on display or answers by voice (HeadlessTurn), then
 * listens again. Android only lets it start while a Jarvis screen is open. Main thread only.
 */
public final class ListenService extends Service {
    /** Synced setting: listen for "Hey Jarvis". */
    public static final String K_ENABLED = "wake_enabled";

    private static final String TAG = "ListenService";
    static final String CHANNEL = "listening";
    private static final int NOTE_ID = 4201;
    private static final int NOTICE_ID = 4202;               // "tap to start" and "not available"
    private static final String ACTION_STOP = "com.carevaplus.jarvis.action.STOP_LISTENING";
    private static final long CHIME_MS = 350;
    private static final long HANDOFF_TIMEOUT_MS = 60_000;
    // backstop for a headless turn: recognition watchdog + answer timeout + margin
    private static final long HEADLESS_TIMEOUT_MS = HeadlessTurn.TURN_TIMEOUT_MS + HeadlessTurn.ANSWER_TIMEOUT_MS + 10_000;

    private static ListenService instance;
    private static boolean toldUnavailable;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ListenStateMachine machine = new ListenStateMachine();
    private final Runnable retry = () -> { machine.retryTick(); listen(); };
    private final Runnable handOffTimeout = this::turnTimeout;
    private final Runnable resume = this::resumeListening;
    private final SharedPreferences.OnSharedPreferenceChangeListener prefWatch = (p, key) -> {
        if (K_ENABLED.equals(key) && !p.getBoolean(K_ENABLED, false)) stopSelf();   // switched off here or by sync
    };

    private SharedPreferences prefs;
    private WakeWord wake;
    private HeadlessTurn turn;
    private boolean cooling;
    private PowerManager.WakeLock cpu;
    private ToneGenerator tone;

    // ------------------------------------------------------------------ for screens

    public static boolean enabled(Context c) { return BrainFactory.prefs(c).getBoolean(K_ENABLED, false); }

    /** The runtime permissions listening needs: the microphone, and on Android 13+ showing its notification. */
    public static String[] permissions() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS}
                : new String[]{Manifest.permission.RECORD_AUDIO};
    }

    public static boolean hasPermissions(Context c) {
        for (String p : permissions()) {
            if (c.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    /**
     * Starts listening when it is switched on and allowed. Call it only from a visible Jarvis screen:
     * Android does not let an app open the microphone from the background.
     */
    public static void start(Context c) {
        if (!enabled(c) || !hasPermissions(c) || WakeWord.unavailable()) return;
        try {
            c.startForegroundService(new Intent(c, ListenService.class));
        } catch (RuntimeException e) {      // e.g. ForegroundServiceStartNotAllowedException
            Log.w(TAG, "could not start listening", e);
        }
    }

    public static void stop(Context c) { c.stopService(new Intent(c, ListenService.class)); }

    /** A Jarvis screen is about to use the microphone for speech input: let go of it until handOffDone(). */
    public static void pauseForVoice() {
        if (instance != null) instance.beginHandOff();
    }

    /** The screen's speech input is over: listen for the wake word again. */
    public static void handOffDone() {
        if (instance != null) instance.turnDone();
    }

    /** True while the wake-word listener is running (not switched off or stopped by the phone). */
    public static boolean isListening() {
        ListenService i = instance;
        return i != null && i.machine.state() != State.OFF;
    }

    /** One line for Settings: what listening is doing now. */
    public static String statusText(Context c) {
        if (WakeWord.unavailable()) return "The wake-word engine couldn't load on this phone, so 'Hey Jarvis' can't listen.";
        if (instance != null && instance.machine.state() != State.OFF) return instance.machine.notificationText();
        return enabled(c) ? "Not listening right now. Open Jarvis to start it again." : "Off.";
    }

    /** After a reboot (or if Android stopped the service) listening must be restarted from the app: ask with a notification. */
    public static void postTapToStart(Context c) {
        ensureChannel(c);
        Intent open = new Intent(c, MainActivity.class)
                .putExtra(MainActivity.EXTRA_START_LISTENING, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_listen)
                .setContentTitle("Hey Jarvis")
                .setContentText("Tap to start listening for 'Hey Jarvis'")
                .setContentIntent(PendingIntent.getActivity(c, 2, open,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .setAutoCancel(true)
                .build();
        notify(c, NOTICE_ID, n);
    }

    static void ensureChannel(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null || nm.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Hey Jarvis listening", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("Shown whenever Jarvis is listening for 'Hey Jarvis'.");
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    private static void notify(Context c, int id, Notification n) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        try {
            if (nm != null) nm.notify(id, n);
        } catch (RuntimeException e) {        // notifications not allowed
            Log.w(TAG, "notification not shown", e);
        }
    }

    // ------------------------------------------------------------------ service

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        AppVisibility.init(this);
        prefs = BrainFactory.prefs(this);
        prefs.registerOnSharedPreferenceChangeListener(prefWatch);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            // Android restarted us after stopping the app; the mic can't be opened from the background.
            if (enabled(this)) postTapToStart(this);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_STOP.equals(intent.getAction())) {
            prefs.edit().putBoolean(K_ENABLED, false).apply();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!goForeground()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!enabled(this) || !hasPermissions(this) || notificationHidden(this)) {
            stopSelf();                      // wake_enabled stays on: listening resumes when notifications are allowed again
            return START_NOT_STICKY;
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(NOTICE_ID);
        holdCpu();
        if (machine.state() == State.OFF) {
            machine.enable();
            listen();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        instance = null;
        machine.disable();
        main.removeCallbacksAndMessages(null);
        if (wake != null) wake.stop();
        if (turn != null) { HeadlessTurn t = turn; turn = null; t.cancel(); }
        prefs.unregisterOnSharedPreferenceChangeListener(prefWatch);
        if (tone != null) { tone.release(); tone = null; }
        if (cpu != null && cpu.isHeld()) cpu.release();
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    private boolean goForeground() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTE_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(NOTE_ID, notification());
            }
            return true;
        } catch (RuntimeException e) {       // Android 14 refuses a microphone service started from the background
            Log.w(TAG, "microphone service not allowed now", e);
            postTapToStart(this);
            return false;
        }
    }

    /** Keeps the CPU running with the screen off so the wake word and the answer are not frozen mid-way. */
    private void holdCpu() {
        if (cpu == null) {
            PowerManager pm = getSystemService(PowerManager.class);
            if (pm == null) return;
            cpu = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:listen");
            cpu.setReferenceCounted(false);
        }
        if (!cpu.isHeld()) cpu.acquire();
    }

    // ------------------------------------------------------------------ listening

    private void listen() {
        main.removeCallbacks(retry);
        if (machine.state() == State.LISTENING) {
            try {
                if (wake == null) wake = new WakeWord(this, this::onWake, this::onMicLost);
                wake.start();
            } catch (IllegalStateException e) {
                if ("wake_unavailable".equals(e.getMessage())) {
                    tellUnavailable();
                    stopSelf();
                    return;
                }
                if ("no_permission".equals(e.getMessage())) {
                    stopSelf();
                    return;
                }
                machine.micFailed();
                main.postDelayed(retry, machine.retryDelayMs());
            }
        }
        updateNotification();
    }

    private void onMicLost() {
        if (machine.state() != State.LISTENING) return;
        wake.stop();
        machine.micFailed();
        main.postDelayed(retry, machine.retryDelayMs());
        updateNotification();
    }

    private void onWake() {
        if (machine.state() != State.LISTENING) return;
        machine.wake();
        wake.stop();                         // the mic must be free before speech recognition starts
        updateNotification();
        chime();
        main.postDelayed(this::runTurn, CHIME_MS);
    }

    private void runTurn() {
        if (machine.state() != State.HANDOFF) return;
        if (AppVisibility.foreground()) {
            try {
                startActivity(new Intent(this, MainActivity.class)
                        .putExtra(MainActivity.EXTRA_WAKE, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                main.postDelayed(handOffTimeout, HANDOFF_TIMEOUT_MS);
                return;
            } catch (RuntimeException e) {
                Log.w(TAG, "hand-off to the screen failed; answering by voice", e);
            }
        }
        turn = new HeadlessTurn(this, this::turnDone);
        main.postDelayed(handOffTimeout, HEADLESS_TIMEOUT_MS);
        turn.start();
    }

    private void beginHandOff() {
        if (machine.state() != State.LISTENING) return;
        machine.wake();
        wake.stop();
        main.postDelayed(handOffTimeout, HANDOFF_TIMEOUT_MS);
        updateNotification();
    }

    private void turnDone() {
        if (cooling) return;
        main.removeCallbacks(handOffTimeout);
        int chars = 0;
        if (turn != null) { HeadlessTurn t = turn; turn = null; chars = t.spokenChars(); t.cancel(); }
        if (machine.state() != State.HANDOFF) return;
        long cool = TurnPolicy.cooldownMs(chars);
        if (cool > 0) {                       // let the spoken reply finish before the wake word listens
            cooling = true;
            main.postDelayed(resume, cool);
        } else {
            resumeListening();
        }
    }

    /** The turn hung: end it and listen again. */
    private void turnTimeout() {
        Log.w(TAG, "turn timed out");
        cooling = false;
        main.removeCallbacks(resume);
        if (turn != null) { HeadlessTurn t = turn; turn = null; t.cancel(); }
        if (machine.state() != State.HANDOFF) return;
        machine.turnTimeout();
        listen();
    }

    private void resumeListening() {
        cooling = false;
        if (machine.state() != State.HANDOFF) return;
        machine.turnDone();
        listen();
    }

    private void chime() {
        try {
            if (tone == null) tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 70);
            final ToneGenerator t = tone;
            t.startTone(ToneGenerator.TONE_DTMF_1, 90);                    // 697 + 1209 Hz
            main.postDelayed(() -> {
                if (tone == t) t.startTone(ToneGenerator.TONE_DTMF_D, 120);  // 941 + 1633 Hz: rising
            }, 110);
        } catch (RuntimeException e) {
            Log.w(TAG, "chime failed", e);
        }
    }

    private void tellUnavailable() {
        if (toldUnavailable) return;
        toldUnavailable = true;
        ensureChannel(this);
        notify(this, NOTICE_ID, new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_listen)
                .setContentTitle("'Hey Jarvis' isn't available")
                .setContentText("The wake-word engine couldn't load on this phone. The rest of Jarvis works as usual.")
                .setAutoCancel(true)
                .build());
    }

    /** True when the user has switched notifications off for the app or for the listening channel. */
    static boolean notificationHidden(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return false;
        if (!nm.areNotificationsEnabled()) return true;
        ensureChannel(c);
        NotificationChannel ch = nm.getNotificationChannel(CHANNEL);
        return ch != null && ch.getImportance() == NotificationManager.IMPORTANCE_NONE;
    }

    private void updateNotification() {
        if (notificationHidden(this)) {      // never listen without a visible notification
            Log.w(TAG, "notification is hidden; stopping");
            stopSelf();
            return;
        }
        if (machine.state() != State.OFF) notify(this, NOTE_ID, notification());
    }

    private Notification notification() {
        ensureChannel(this);
        String text = machine.notificationText();
        if (text.isEmpty()) text = ListenStateMachine.LISTENING_TEXT;     // just starting
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, ListenService.class).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_listen)
                .setContentTitle("Hey Jarvis")
                .setContentText(text)
                .setOngoing(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_listen), "Stop", stop).build());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return b.build();
    }
}

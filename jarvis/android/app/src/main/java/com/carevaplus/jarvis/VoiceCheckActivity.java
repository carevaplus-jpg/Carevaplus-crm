package com.carevaplus.jarvis;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.carevaplus.jarvis.voice.HeadlessTurn;
import com.carevaplus.jarvis.voice.ListenService;
import com.carevaplus.jarvis.voice.OfflineVoice;
import com.carevaplus.jarvis.voice.VoiceChain;
import com.carevaplus.jarvis.voice.VoiceFiles;
import com.carevaplus.jarvis.voice.WakeWord;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Checks every link in "Jarvis speaks and listens" and shows which one is broken, with a button to fix it.
 * The speaker probe creates its own TextToSpeech on the main thread, so it is not fooled by the app's own state.
 */
public class VoiceCheckActivity extends Activity {
    private static final int REQ_PERM = 61;
    private static final int REQ_LISTEN_TEST = 62;
    private static final long TTS_TIMEOUT_MS = 5000;
    private static final String TTS_PACKAGE = "com.google.android.tts";
    private static final String GOOGLE_PACKAGE = "com.google.android.googlequicksearchbox";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout rows;
    private TextView testResult;
    private List<VoiceCheck.Item> items = new ArrayList<>();
    private int probeId;
    private TextToSpeech probe;
    private long listenStartedAt;
    private boolean listenUsedExtras;
    private boolean listenRetried;
    private boolean fixLaunched;
    private long listenFirstElapsed;
    private int listenFirstCode;
    private boolean listenFirstExtras;

    private int dp(float v) { return Ui.dp(this, v); }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Ui.BG_TOP);
        getWindow().setNavigationBarColor(Ui.BG_BOTTOM);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.gradient(Ui.BG_TOP, Ui.BG_BOTTOM));
        root.setFitsSystemWindows(true);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(4), dp(6), dp(16), dp(6));
        Button back = new Button(this);
        back.setText("Back");
        back.setAllCaps(false);
        back.setTextColor(Ui.ACCENT);
        back.setTextSize(15);
        back.setBackground(null);
        back.setContentDescription("Back");
        back.setOnClickListener(v -> finish());
        bar.addView(back);
        TextView title = new TextView(this);
        title.setText("Voice check");
        title.setTextColor(Ui.TEXT);
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(title);
        root.addView(bar);

        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(4), dp(14), dp(28));
        sv.addView(box);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        box.addView(text("Checks whether this phone can speak and hear Jarvis. Fix anything marked Needs fixing, "
                + "then use the tests below.", Ui.MUTED, 14));

        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        box.addView(rows);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);
        actions.setPadding(dp(14), dp(10), dp(14), dp(12));
        actions.setBackground(Ui.card(this, Ui.CARD, Ui.CARD_STROKE, 16));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
        alp.topMargin = dp(10);
        Button speak = button("Test speaking");
        speak.setOnClickListener(v -> testSpeaking());
        Button listen = button("Test listening");
        listen.setOnClickListener(v -> testListening(false));
        Button copy = button("Copy report");
        copy.setOnClickListener(v -> copyReport());
        LinearLayout line = new LinearLayout(this);
        line.addView(speak);
        line.addView(listen);
        line.addView(copy);
        actions.addView(line);
        testResult = text("", Ui.MUTED, 13);
        actions.addView(testResult);
        box.addView(actions, alp);

        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (fixLaunched) {                      // back from a Fix: an engine may have been installed or enabled
            fixLaunched = false;
            Speaker sp = Assistant.speaker(this);
            if (sp instanceof VoiceChain) ((VoiceChain) sp).resetPhoneSpeaker();
        }
        runProbe();
    }

    @Override
    protected void onPause() {
        probeId++;                              // ignore a probe that is still running
        shutdownProbe();
        super.onPause();
    }

    // ------------------------------------------------------------------ probes

    private void runProbe() {
        final int mine = ++probeId;
        shutdownProbe();
        final VoiceCheck.Facts f = new VoiceCheck.Facts();
        SharedPreferences prefs = BrainFactory.prefs(this);
        f.sttAvailable = SpeechRecognizer.isRecognitionAvailable(this);
        f.sttExtrasOff = HeadlessTurn.plainSpeech(this);
        f.micGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        f.notifGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        f.wakeEnabled = ListenService.enabled(this);
        f.wakeRunning = ListenService.isListening();
        f.wakeEngineOk = !WakeWord.unavailable();
        f.elevenKey = prefs.getString(VoiceChain.K_KEY, "");
        f.elevenVoice = prefs.getString(VoiceChain.K_VOICE, VoiceChain.DEFAULT_VOICE);

        // Two probes run side by side and finish on the main thread: the files (many stats) and the speaker engine.
        final int[] left = {2};
        final Runnable finished = () -> {
            if (--left[0] > 0 || mine != probeId) return;
            items = VoiceCheck.evaluate(f);
            showItems();
        };
        new Thread(() -> {
            boolean ready = VoiceFiles.isReady(OfflineVoice.voiceDir(this));
            ui.post(() -> { f.offlineVoiceReady = ready; finished.run(); });
        }, "voice-check-files").start();
        probeSpeaker(mine, f, finished);
    }

    /** Creates a TextToSpeech on the main thread; no onInit within 5 seconds counts as "did not start". */
    private void probeSpeaker(final int mine, final VoiceCheck.Facts f, final Runnable finished) {
        final boolean[] done = {false};
        final TextToSpeech[] holder = new TextToSpeech[1];
        final Runnable complete = () -> {
            if (done[0]) return;
            done[0] = true;
            TextToSpeech t = holder[0];
            if (t != null && mine == probeId) {
                try {
                    f.ttsEngines = engineNames(t);
                    if (f.ttsInitOk) {
                        f.ukAvailable = t.isLanguageAvailable(Locale.UK) >= TextToSpeech.LANG_AVAILABLE;
                        f.taAvailable = t.isLanguageAvailable(new Locale("ta", "IN")) >= TextToSpeech.LANG_AVAILABLE;
                    }
                } catch (RuntimeException ignored) { }
            }
            if (t != null) { try { t.shutdown(); } catch (RuntimeException ignored) { } }
            if (probe == t) probe = null;
            finished.run();
        };
        try {
            holder[0] = new TextToSpeech(getApplicationContext(), status -> {
                f.ttsInitOk = status == TextToSpeech.SUCCESS;
                ui.post(complete);
            });
            probe = holder[0];
        } catch (RuntimeException e) {
            done[0] = false;
            ui.post(complete);
            return;
        }
        ui.postDelayed(() -> {
            if (!done[0]) { f.ttsInitOk = false; complete.run(); }
        }, TTS_TIMEOUT_MS);
    }

    private static List<String> engineNames(TextToSpeech t) {
        List<String> out = new ArrayList<>();
        String def = t.getDefaultEngine();
        if (def != null && !def.isEmpty()) out.add(def);
        List<TextToSpeech.EngineInfo> all = t.getEngines();
        if (all != null) for (TextToSpeech.EngineInfo e : all) if (!out.contains(e.name)) out.add(e.name);
        return out;
    }

    private void shutdownProbe() {
        TextToSpeech t = probe;
        probe = null;
        if (t != null) { try { t.shutdown(); } catch (RuntimeException ignored) { } }
    }

    // ------------------------------------------------------------------ rows

    private void showItems() {
        rows.removeAllViews();
        for (VoiceCheck.Item i : items) rows.addView(row(i));
    }

    private View row(VoiceCheck.Item item) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(10), dp(14), dp(10));
        boolean flag = !item.ok && !item.optional;       // optional rows are information, never red
        card.setBackground(Ui.card(this, Ui.CARD, flag ? 0x66FF8A80 : Ui.CARD_STROKE, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(6), 0, dp(2));
        card.setLayoutParams(lp);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        dot.setBackground(Ui.rounded(this, item.ok ? Ui.OK : flag ? Ui.ERROR : Ui.MUTED, 6));
        head.addView(dot, new LinearLayout.LayoutParams(dp(12), dp(12)));
        TextView t = text(item.title, Ui.TEXT, 16);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(10), 0, 0, 0);
        head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView mark = text(item.ok ? "OK" : flag ? "Needs fixing" : "Optional", item.ok ? Ui.OK : flag ? Ui.ERROR : Ui.MUTED, 13);
        mark.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(mark);
        card.addView(head);
        card.addView(text(item.detail, Ui.MUTED, 13));
        if (item.fixAction != null) {
            Button fix = button(fixLabel(item.fixAction));
            fix.setOnClickListener(v -> fix(item.fixAction));
            card.addView(fix);
        }
        return card;
    }

    private static String fixLabel(String action) {
        switch (action) {
            case VoiceCheck.FIX_TTS_SETTINGS: return "Open speech settings";
            case VoiceCheck.FIX_INSTALL_TTS: return "Install speech engine";
            case VoiceCheck.FIX_INSTALL_GOOGLE: return "Install Google speech";
            case VoiceCheck.FIX_GRANT_MIC: return "Allow microphone";
            case VoiceCheck.FIX_GRANT_NOTIFICATIONS: return "Allow notifications";
            case VoiceCheck.FIX_ENABLE_WAKE: return "Turn on Hey Jarvis";
            case VoiceCheck.FIX_OPPO_GUIDE: return "Keep Jarvis listening";
            case VoiceCheck.FIX_DOWNLOAD_VOICE: return "Open voice download";
            case VoiceCheck.FIX_RESET_STT_EXTRAS: return "Reset";
            default: return "Open voice settings";
        }
    }

    // ------------------------------------------------------------------ fixes

    private void fix(String action) {
        if (!VoiceCheck.FIX_RESET_STT_EXTRAS.equals(action)) fixLaunched = true;
        switch (action) {
            case VoiceCheck.FIX_TTS_SETTINGS:
                open(new Intent("com.android.settings.TTS_SETTINGS"), new Intent(Settings.ACTION_SETTINGS));
                break;
            case VoiceCheck.FIX_INSTALL_TTS:
                openStore(TTS_PACKAGE);
                break;
            case VoiceCheck.FIX_INSTALL_GOOGLE:
                openStore(GOOGLE_PACKAGE);
                break;
            case VoiceCheck.FIX_GRANT_MIC:
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_PERM);
                break;
            case VoiceCheck.FIX_GRANT_NOTIFICATIONS:
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_PERM);
                }
                break;
            case VoiceCheck.FIX_ENABLE_WAKE:
                enableWake();
                break;
            case VoiceCheck.FIX_OPPO_GUIDE:
                startActivity(new Intent(this, OppoGuideActivity.class));
                break;
            case VoiceCheck.FIX_RESET_STT_EXTRAS:
                BrainFactory.prefs(this).edit().remove(SttFallback.K_PLAIN).apply();
                runProbe();
                break;
            default:                            // download_voice, open_voice_card
                startActivity(new Intent(this, SettingsActivity.class));
        }
    }

    private void enableWake() {
        if (!ListenService.hasPermissions(this)) {
            requestPermissions(ListenService.permissions(), REQ_PERM + 100);
            return;
        }
        BrainFactory.prefs(this).edit().putBoolean(ListenService.K_ENABLED, true).apply();
        ListenService.start(this);
        ui.postDelayed(this::runProbe, 800);     // the service starts a moment later
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        boolean granted = results.length > 0;
        for (int r : results) if (r != PackageManager.PERMISSION_GRANTED) granted = false;
        if (code == REQ_PERM + 100) {
            if (granted) enableWake();
            else deniedHelp();
        } else if (code == REQ_PERM) {
            if (!granted) deniedHelp();
        }
        runProbe();
    }

    /** Android stops showing the permission question after it was refused twice: only phone settings can allow it. */
    private void deniedHelp() {
        Toast.makeText(this, "Not allowed. Open Jarvis app info, then Permissions, to allow it.", Toast.LENGTH_LONG).show();
        open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
    }

    private void openStore(String pkg) {
        open(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg)),
                new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + pkg)));
    }

    /** Opens the first page this phone can show. */
    private void open(Intent... choices) {
        for (Intent i : choices) {
            try {
                startActivity(i);
                return;
            } catch (ActivityNotFoundException | SecurityException ignored) { }
        }
        Toast.makeText(this, "This phone doesn't have that page.", Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------------ tests

    private static final long VOICE_START_SLOW_MS = 8_000;
    private static final long VOICE_START_GIVE_UP_MS = 20_000;

    private void testSpeaking() {
        testResult.setText("Starting the phone's speech engine...");
        testResult.setTextColor(Ui.MUTED);
        final Speaker sp = Assistant.speaker(this);
        if (!(sp instanceof VoiceChain)) return;
        final VoiceChain chain = (VoiceChain) sp;
        new Thread(() -> {
            // Pre-check: the phone speaker (rebuilt if it had failed) must start, or the fallback voice is dead.
            AndroidSpeaker phone = chain.phoneSpeaker();
            boolean ok = phone.awaitReady(TTS_TIMEOUT_MS);
            final String reason = phone.failReason();
            if (!ok) {
                ui.post(() -> {
                    if (isFinishing()) return;
                    if (reason != null) {
                        testResult.setText("I can't speak: " + VoiceStatus.plain(reason) + ". Use the fix above, then test again.");
                        testResult.setTextColor(Ui.ERROR);
                    } else {
                        testResult.setText("The phone's speech engine is still starting. Try again in a moment.");
                        testResult.setTextColor(Ui.WARN);
                    }
                });
                return;
            }
            final int before = chain.spokeCount();
            chain.say("Good evening. Jarvis voice check.", Lang.EN);     // the shared speaker, as every reply uses it
            // A slow network can take a while before the first audio: say so after 8 s and give up only after 20 s.
            long startedAt = System.currentTimeMillis();
            boolean slowShown = false;
            while (chain.spokeCount() == before && System.currentTimeMillis() - startedAt < VOICE_START_GIVE_UP_MS) {
                if (!slowShown && System.currentTimeMillis() - startedAt >= VOICE_START_SLOW_MS) {
                    slowShown = true;
                    ui.post(() -> {
                        if (isFinishing()) return;
                        testResult.setText("Still waiting for the voice to start…");
                        testResult.setTextColor(Ui.MUTED);
                    });
                }
                try { Thread.sleep(150); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
            }
            final boolean started = chain.spokeCount() != before;
            final String used = chain.lastVoice();
            final String note = chain.elevenNote();
            ui.post(() -> {
                if (isFinishing()) return;
                if (started) {
                    testResult.setText("Spoke with: " + voiceName(used)
                            + (note != null && !"elevenlabs".equals(used) ? "\nNot ElevenLabs because " + note + "." : "")
                            + "\nIf you heard nothing, check the volume.");
                    testResult.setTextColor(Ui.OK);
                } else {
                    testResult.setText("No voice started within 20 seconds."
                            + (note != null ? "\nElevenLabs: " + note + "." : "") + "\nCheck the rows above, then test again.");
                    testResult.setTextColor(Ui.WARN);
                }
            });
        }, "voice-check-speak").start();
    }

    private static String voiceName(String kind) {
        if ("elevenlabs".equals(kind)) return "ElevenLabs Jarvis voice";
        if ("offline".equals(kind)) return "offline English voice";
        return "the phone's own voice";
    }

    private void testListening(boolean plain) {
        Intent i = HeadlessTurn.recognizerIntent(this, plain);
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Say anything");
        listenUsedExtras = !(plain || HeadlessTurn.plainSpeech(this));
        listenRetried = plain;
        if (!plain) { listenFirstExtras = listenUsedExtras; listenFirstCode = 0; listenFirstElapsed = 0; }
        listenStartedAt = System.currentTimeMillis();
        ListenService.pauseForVoice();
        try {
            startActivityForResult(i, REQ_LISTEN_TEST);
        } catch (ActivityNotFoundException e) {
            ListenService.handOffDone();
            testResult.setText("No speech input screen was found on this phone. Use Install Google speech above.");
            testResult.setTextColor(Ui.ERROR);
        }
    }

    @Override
    protected void onActivityResult(int code, int resultCode, Intent data) {
        super.onActivityResult(code, resultCode, data);
        if (code != REQ_LISTEN_TEST) return;
        ListenService.handOffDone();
        ArrayList<String> res = data == null ? null : data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        boolean has = resultCode == RESULT_OK && res != null && !res.isEmpty();
        String next = SttFallback.decide(listenUsedExtras, resultCode, has, System.currentTimeMillis() - listenStartedAt);
        if (SttFallback.RETRY_PLAIN.equals(next)) {
            listenFirstCode = resultCode;
            listenFirstElapsed = System.currentTimeMillis() - listenStartedAt;
            testListening(true);
            return;
        }
        if (has) {
            boolean remember = SttFallback.shouldRememberPlain(listenFirstExtras, listenFirstCode, listenFirstElapsed, listenRetried, true);
            if (remember) BrainFactory.prefs(this).edit().putBoolean(SttFallback.K_PLAIN, true).apply();
            testResult.setText("Heard: " + res.get(0)
                    + (remember ? "\nThis phone needed the simple request, so Jarvis will use it from now on." : ""));
            testResult.setTextColor(Ui.OK);
        } else if (SttFallback.GIVE_UP.equals(next)) {
            testResult.setText("The phone's speech screen closed straight away. Check Speech recognition and Microphone above.");
            testResult.setTextColor(Ui.ERROR);
        } else {
            testResult.setText("Nothing heard. Try again and speak after the sound.");
            testResult.setTextColor(Ui.WARN);
        }
    }

    private void copyReport() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) return;
        cm.setPrimaryClip(ClipData.newPlainText("Jarvis voice check", VoiceCheck.report(items)));
        Toast.makeText(this, "Report copied", Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------------ views

    private TextView text(String s, int color, float size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(size);
        t.setLineSpacing(0, 1.15f);
        t.setPadding(0, dp(4), 0, dp(2));
        return t;
    }

    private Button button(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Ui.ACCENT);
        b.setTextSize(14);
        b.setBackground(Ui.pill(this, 0x2229C5F6, 0x8829C5F6));
        b.setPadding(dp(14), 0, dp(14), 0);
        b.setMinHeight(dp(40));
        b.setMinimumHeight(dp(40));
        b.setMinWidth(dp(48));
        b.setMinimumWidth(dp(48));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        lp.setMargins(0, dp(8), dp(8), dp(2));
        b.setLayoutParams(lp);
        return b;
    }

    // ------------------------------------------------------------------ banner for other screens

    /**
     * A bar for the top of Jarvis's screens: "I can't speak right now: reason. Open Voice check."
     * Call attach() in onResume and detach() in onPause.
     */
    static final class Notice implements Consumer<String> {
        private final Context a;
        private final Handler main = new Handler(Looper.getMainLooper());
        private final LinearLayout bar;
        private final TextView message;

        Notice(Context a) {
            this.a = a;
            bar = new LinearLayout(a);
            bar.setOrientation(LinearLayout.VERTICAL);
            bar.setPadding(Ui.dp(a, 14), Ui.dp(a, 8), Ui.dp(a, 14), Ui.dp(a, 8));
            bar.setBackground(Ui.card(a, 0x22FF8A80, 0x66FF8A80, 12));
            bar.setVisibility(View.GONE);
            message = new TextView(a);
            message.setTextColor(Ui.ERROR);
            message.setTextSize(13);
            bar.addView(message);
            LinearLayout buttons = new LinearLayout(a);
            Button open = barButton("Open Voice check");
            open.setOnClickListener(v -> a.startActivity(new Intent(a, VoiceCheckActivity.class)));
            Button hide = barButton("Dismiss");
            hide.setOnClickListener(v -> bar.setVisibility(View.GONE));
            buttons.addView(open);
            buttons.addView(hide);
            bar.addView(buttons);
        }

        private Button barButton(String label) {
            Button b = new Button(a);
            b.setText(label);
            b.setAllCaps(false);
            b.setTextColor(Ui.ACCENT);
            b.setTextSize(13);
            b.setBackground(Ui.pill(a, 0x2229C5F6, 0x8829C5F6));
            b.setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), 0);
            b.setMinHeight(Ui.dp(a, 36));
            b.setMinimumHeight(Ui.dp(a, 36));
            b.setMinWidth(Ui.dp(a, 48));
            b.setMinimumWidth(Ui.dp(a, 48));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(a, 36));
            lp.setMargins(0, Ui.dp(a, 6), Ui.dp(a, 8), 0);
            b.setLayoutParams(lp);
            return b;
        }

        /** The bar, to add near the top of the screen (hidden until there is something to say). */
        View view() { return bar; }

        void attach() {
            VoiceStatus.get().listen(this);
            String c = VoiceStatus.get().current();          // a reason another screen already consumed
            if (c != null) accept(c);
            else main.post(() -> bar.setVisibility(View.GONE));
        }

        void detach() { VoiceStatus.get().unlisten(this); }

        @Override
        public void accept(String reason) {
            main.post(() -> {
                message.setText("I can't speak right now: " + VoiceStatus.plain(reason) + ". Open Voice check.");
                bar.setVisibility(View.VISIBLE);
            });
        }
    }
}

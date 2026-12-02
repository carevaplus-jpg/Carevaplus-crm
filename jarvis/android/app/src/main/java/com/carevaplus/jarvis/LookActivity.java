package com.carevaplus.jarvis;

import android.Manifest;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewAnimationUtils;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.carevaplus.jarvis.voice.HeadlessTurn;
import com.carevaplus.jarvis.voice.ListenService;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;

import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Live camera screen. Shows the preview with a HUD, and answers questions about ONE fresh photo per question.
 * The photo lives only in memory; it is sent to a free online vision model and then dropped.
 */
public class LookActivity extends ComponentActivity {

    private static final long FIRST_PHOTO_DELAY_MS = 800;
    private static final long REVEAL_MS = 300;

    private SharedPreferences prefs;
    private VoiceCheckActivity.Notice voiceNotice;
    private long voiceStartedAt;
    private boolean voiceUsedExtras;
    private boolean voiceRetried;
    private boolean firstUsedExtras;
    private int firstResultCode;
    private long firstElapsed;
    private AssistantCore core;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "jarvis-look"); t.setDaemon(true); return t;
    });
    private PhotoTaker photoTaker;

    private FrameLayout root;
    private PreviewView previewView;
    private TextView answerView;
    private EditText input;
    private Button sendBtn;

    private ProcessCameraProvider provider;
    private androidx.camera.core.UseCase[] bound;   // only these are unbound; the provider is process-wide
    private boolean front;
    private boolean streaming;           // the preview is live on the current binding
    private Runnable askRunnable;        // the delayed ask, so onStop removes only this
    private AlertDialog consent;
    private boolean busy;
    private boolean closing;
    private String pendingQuestion;       // asked once the preview is streaming
    private String pendingLang;

    private ActivityResultLauncher<String> permissionLauncher;
    private ActivityResultLauncher<Intent> voiceLauncher;

    private final AssistantCore.View noView = new AssistantCore.View() {
        @Override public void onMessage(ChatStore.Msg m) { }
        @Override public void onPartial(String soFar) { }
        @Override public void onBusy(boolean b) { }
        @Override public void onSpeak(String text, String lang) { }
    };
    private final AssistantCore.Actions noActions = new AssistantCore.Actions() {
        @Override public void tv(TvCommand c, String lang, java.util.function.Consumer<String> r) { }
        @Override public void vision(String camera, String question, String lang) { }
        @Override public void liveCamera() { }
        @Override public void handMode() { }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        overridePendingTransition(0, 0);
        prefs = BrainFactory.prefs(this);
        core = Assistant.create(this, noView, noActions);
        photoTaker = new PhotoTaker(this);
        photoTaker.setDestroyedCheck(() -> isDestroyed() || isFinishing());

        Intent in = getIntent();
        front = "front".equals(in.getStringExtra("camera"));
        pendingQuestion = in.getStringExtra("question");
        if (pendingQuestion != null && pendingQuestion.trim().isEmpty()) pendingQuestion = null;
        pendingLang = in.getStringExtra("lang");

        permissionLauncher = registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            if (granted) bindCamera();
            else showAnswer("I need camera permission to see. Allow it in the phone's Settings for Jarvis.", true);
        });
        voiceLauncher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
            ListenService.handOffDone();
            Intent d = r.getData();
            ArrayList<String> res = d == null ? null : d.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            boolean has = r.getResultCode() == RESULT_OK && res != null && !res.isEmpty();
            String next = SttFallback.decide(voiceUsedExtras, r.getResultCode(), has, System.currentTimeMillis() - voiceStartedAt);
            if (SttFallback.RETRY_PLAIN.equals(next)) {
                        firstResultCode = r.getResultCode();
                        firstElapsed = System.currentTimeMillis() - voiceStartedAt;
                startVoice(true);
            } else if (has) {
                if (SttFallback.shouldRememberPlain(firstUsedExtras, firstResultCode, firstElapsed, voiceRetried, true)) prefs.edit().putBoolean(SttFallback.K_PLAIN, true).apply();   // the plain request works on this phone
                input.setText(res.get(0));
                onSendTapped();
            } else if (SttFallback.GIVE_UP.equals(next)) {
                Toast.makeText(this, "The speech screen closed straight away. Open Voice check in Settings.", Toast.LENGTH_LONG).show();
            }
        });
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { closeScreen(); }
        });

        buildUi();
        setContentView(root);
        root.post(this::revealIn);

        previewView.getPreviewStreamState().observe(this, state -> {
            streaming = state == PreviewView.StreamState.STREAMING;
            if (streaming && pendingQuestion != null) {
                final String q = pendingQuestion;
                final String l = pendingLang != null ? pendingLang : Lang.detect(q);
                pendingQuestion = null;
                pendingLang = null;
                askRunnable = () -> ask(q, l);
                handler.postDelayed(askRunnable, FIRST_PHOTO_DELAY_MS);
            }
        });
        if (pendingQuestion != null) showAnswer("Looking…", false);
    }

    @Override
    protected void onStart() {
        super.onStart();
        voiceNotice.attach();
        setBusy(false);                      // a capture cut short by onStop never reports back
        if (hasCameraPermission()) bindCamera();
        else if (!permissionAsked) { permissionAsked = true; permissionLauncher.launch(Manifest.permission.CAMERA); }
    }

    private boolean permissionAsked;

    @Override
    protected void onStop() {
        voiceNotice.detach();
        unbindCamera();
        if (askRunnable != null) { handler.removeCallbacks(askRunnable); askRunnable = null; }
        if (consent != null) { consent.dismiss(); consent = null; }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (consent != null) { consent.dismiss(); consent = null; }
        worker.shutdownNow();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ camera

    private boolean hasCameraPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    private void bindCamera() {
        final ListenableFuture<ProcessCameraProvider> f = ProcessCameraProvider.getInstance(this);
        f.addListener(() -> {
            try {
                provider = f.get();
                bindUseCases();
            } catch (Exception e) {
                showAnswer("The camera couldn't start.", true);
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void bindUseCases() {
        if (provider == null || isDestroyed()) return;
        unbindOwn();
        streaming = false;
        Preview preview = new Preview.Builder().build();
        preview.setSurfaceProvider(previewView.getSurfaceProvider());
        CameraSelector sel = front ? CameraSelector.DEFAULT_FRONT_CAMERA : CameraSelector.DEFAULT_BACK_CAMERA;
        try {
            androidx.camera.core.UseCase[] use = {preview, photoTaker.newUseCase(rotation())};
            provider.bindToLifecycle(this, sel, use);
            bound = use;
        } catch (Exception e) {
            streaming = false;
            showAnswer(front ? "This phone has no front camera I can use." : "The camera couldn't start.", true);
        }
    }

    private int rotation() {
        return previewView.getDisplay() != null ? previewView.getDisplay().getRotation() : android.view.Surface.ROTATION_0;
    }

    private void unbindCamera() {
        streaming = false;
        unbindOwn();
    }

    private void unbindOwn() {
        if (provider != null && bound != null) {
            try { provider.unbind(bound); } catch (RuntimeException ignored) { }
        }
        bound = null;
    }

    private void flip() {
        front = !front;
        if (hasCameraPermission()) bindUseCases();
    }

    // ------------------------------------------------------------------ questions

    private void onSendTapped() {
        String q = input.getText().toString().trim();
        if (q.isEmpty() || busy) return;
        input.setText("");
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
        ask(q, Lang.detect(q));
    }

    private void ask(String question, String lang) {
        if (busy || closing) return;
        if (!streaming) {                     // camera still (re)starting: ask as soon as it streams
            pendingQuestion = question;
            pendingLang = lang;
            showAnswer("Looking…", false);
            return;
        }
        final VisionBrain vision = BrainFactory.createVision(this);
        if (vision == null) {
            String msg = "Add a free Gemini, NVIDIA or OpenRouter key in Settings to use the camera.";
            showAnswer(msg, true);
            core.reload();
            core.addNote("assistant", msg);
            if (prefs.getBoolean(BrainFactory.K_SPEAK, true)) Assistant.speaker(this).say(msg, "en");
            return;
        }
        String brain = BrainFactory.chosen(prefs);
        if ("local".equals(brain) || "computer".equals(brain)) {
            consent = new AlertDialog.Builder(this)
                    .setMessage(Phrases.get("send_photo_q", lang))
                    .setPositiveButton(Lang.TA.equals(lang) ? "ஆம்" : "Yes", (d, w) -> capture(vision, question, lang))
                    .setNegativeButton(Lang.TA.equals(lang) ? "இல்லை" : "No", (d, w) -> showAnswer("OK, I didn't send the photo.", false))
                    .show();
        } else {
            capture(vision, question, lang);
        }
    }

    private void capture(VisionBrain vision, String question, String lang) {
        if (busy) return;
        setBusy(true);
        showAnswer("Looking…", false);
        photoTaker.take(rotation(), shot -> { if (isDestroyed() || isFinishing()) return; try { worker.execute(() -> {
            String answer = null, error = null;
            try { answer = vision.see(question, shot.shrunk(), lang); }
            catch (JarvisClient.JarvisException e) { error = e.getMessage(); }
            catch (RuntimeException e) { error = "Something went wrong: " + e.getMessage(); }
            final String a = answer, err = error;
            handler.post(() -> done(question, lang, a, err));
        }); } catch (java.util.concurrent.RejectedExecutionException ignored) { } }, err -> handler.post(() -> done(question, lang, null, err)));
    }

    private void done(String question, String lang, String answer, String error) {
        if (isDestroyed()) return;
        setBusy(false);
        core.reload();                                   // the chat may have changed elsewhere (e.g. synced)
        core.addNote("user", "📷 " + question);
        if (answer != null && !answer.trim().isEmpty()) {
            showAnswer(answer.trim(), false);
            core.addNote("assistant", answer.trim());
            if (prefs.getBoolean(BrainFactory.K_SPEAK, true)) Assistant.speaker(this).say(answer.trim(), lang);
        } else {
            String msg = error != null ? error : "I couldn't tell what I'm looking at.";
            showAnswer(msg, true);
            core.addNote("error", msg);
            if (prefs.getBoolean(BrainFactory.K_SPEAK, true) && msg.length() <= 120) Assistant.speaker(this).say(msg, lang);
        }
    }

    private void setBusy(boolean b) {
        busy = b;
        sendBtn.setAlpha(b ? 0.4f : 1f);
    }

    private void showAnswer(String text, boolean error) {
        answerView.setText(text);
        answerView.setTextColor(error ? Ui.ERROR : Ui.TEXT);
    }

    // ------------------------------------------------------------------ voice

    private void startVoice() { startVoice(false); }

    private void startVoice(boolean plain) {
        Intent i = HeadlessTurn.recognizerIntent(this, plain);   // the same language setting as the main screen
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Ask about what you see");
        voiceUsedExtras = !(plain || HeadlessTurn.plainSpeech(this));
        voiceRetried = plain;
        if (!plain) { firstUsedExtras = voiceUsedExtras; firstResultCode = 0; firstElapsed = 0; }
        voiceStartedAt = System.currentTimeMillis();
        ListenService.pauseForVoice();                            // the wake word lets go of the mic meanwhile
        try { voiceLauncher.launch(i); }
        catch (ActivityNotFoundException e) {
            ListenService.handOffDone();
            Toast.makeText(this, "Voice input is not available on this phone", Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------------ enter / exit animation

    private void revealIn() {
        if (!root.isAttachedToWindow()) return;
        int cx = root.getWidth() / 2, cy = root.getHeight() / 2;
        float r = (float) Math.hypot(cx, cy);
        Animator a = ViewAnimationUtils.createCircularReveal(root, cx, cy, 0f, r);
        a.setDuration(REVEAL_MS);
        a.start();
    }

    private void closeScreen() {
        if (closing) return;
        closing = true;
        Assistant.speaker(this).stop();
        if (!root.isAttachedToWindow()) { finish(); return; }
        int cx = root.getWidth() / 2, cy = root.getHeight() / 2;
        float r = (float) Math.hypot(cx, cy);
        Animator a = ViewAnimationUtils.createCircularReveal(root, cx, cy, r, 0f);
        a.setDuration(REVEAL_MS);
        a.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                root.setVisibility(View.INVISIBLE);
                finish();
                overridePendingTransition(0, 0);
            }
        });
        a.start();
    }

    // ------------------------------------------------------------------ UI

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG_TOP);

        previewView = new PreviewView(this);
        previewView.setScaleType(PreviewView.ScaleType.FILL_CENTER);
        root.addView(previewView, new FrameLayout.LayoutParams(-1, -1));
        root.addView(new HudOverlay(this), new FrameLayout.LayoutParams(-1, -1));

        Button back = roundButton("←", "Back");
        back.setOnClickListener(v -> closeScreen());
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44), Gravity.TOP | Gravity.START);
        bp.setMargins(Ui.dp(this, 12), Ui.dp(this, 36), 0, 0);
        root.addView(back, bp);

        Button flip = roundButton("⟲", "Flip camera");
        flip.setOnClickListener(v -> flip());
        FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44), Gravity.TOP | Gravity.END);
        fp.setMargins(0, Ui.dp(this, 36), Ui.dp(this, 12), 0);
        root.addView(flip, fp);

        voiceNotice = new VoiceCheckActivity.Notice(this);
        FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        np.setMargins(Ui.dp(this, 64), Ui.dp(this, 36), Ui.dp(this, 64), 0);
        root.addView(voiceNotice.view(), np);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 12);
        bottom.setPadding(pad, pad, pad, pad);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(Ui.card(this, 0xE6121E2B, Ui.CARD_STROKE, 16));
        answerView = new TextView(this);
        answerView.setTextColor(Ui.TEXT);
        answerView.setTextSize(16);
        answerView.setLineSpacing(0, 1.15f);
        answerView.setPadding(pad + 4, pad, pad + 4, pad);
        answerView.setText("Ask me about what the camera sees.");
        scroll.addView(answerView);
        bottom.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        scroll.post(() -> {   // cap the card height at 40% of the screen
            int max = (int) (root.getHeight() * 0.4f);
            if (max > 0 && scroll.getHeight() > max) scroll.getLayoutParams().height = max;
        });

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams barP = new LinearLayout.LayoutParams(-1, -2);
        barP.topMargin = Ui.dp(this, 8);

        Button mic = roundButton("🎤", "Speak");
        mic.setOnClickListener(v -> startVoice());
        bar.addView(mic, new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46)));

        input = new EditText(this);
        input.setHint("Ask a follow-up…");
        input.setHintTextColor(Ui.MUTED);
        input.setTextColor(Ui.TEXT);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setBackground(Ui.card(this, 0xE60E1823, Ui.CARD_STROKE, 23));
        input.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
        input.setOnEditorActionListener((v, id, e) -> { onSendTapped(); return true; });
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(0, Ui.dp(this, 46), 1f);
        ip.setMargins(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        bar.addView(input, ip);

        sendBtn = roundButton("➤", "Send");
        sendBtn.setOnClickListener(v -> onSendTapped());
        bar.addView(sendBtn, new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46)));
        bottom.addView(bar, barP);

        root.addView(bottom, new FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
    }

    private Button roundButton(String label, String description) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(18);
        b.setTextColor(Ui.ACCENT);
        b.setAllCaps(false);
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0);
        b.setMinHeight(0);
        b.setContentDescription(description);
        b.setBackground(Ui.rounded(this, 0xCC0E1823, 23));
        return b;
    }
}

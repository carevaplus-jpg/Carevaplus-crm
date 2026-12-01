package com.carevaplus.jarvis;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.ContextCompat;

import com.carevaplus.jarvis.hand.CoreRenderer;
import com.carevaplus.jarvis.hand.CursorView;
import com.carevaplus.jarvis.hand.GestureEngine;
import com.carevaplus.jarvis.hand.GestureEvent;
import com.carevaplus.jarvis.hand.HandFrame;
import com.carevaplus.jarvis.hand.HandTracker;
import com.carevaplus.jarvis.hand.HoloButton;

import java.util.ArrayList;
import java.util.List;

/**
 * Hand mode: a 3D hologram core with floating buttons, driven by mid-air hand gestures from the front camera.
 * Touch keeps working as a fallback, and the screen still works when hand tracking cannot load.
 * The camera runs only while this screen is visible (onStart to onStop).
 */
public class HandModeActivity extends ComponentActivity {
    private static final String TAG = "HandModeActivity";
    private static final long ANIM_MS = 400;

    private final GestureEngine engine = new GestureEngine();
    private HandTracker tracker;
    private boolean trackerUnavailable;
    private boolean permissionAsked;
    private boolean closing;

    private FrameLayout root;
    private GLSurfaceView glView;
    private CoreRenderer renderer;
    private CursorView cursor;
    private TextView indicator, message;
    private final List<HoloButton> buttons = new ArrayList<>();
    private FrameLayout panelHost;
    private TvPanelView tvPanel;
    private TextView tvStatus;
    private boolean panelOpen;
    private View hovered;
    private boolean far;

    private ActivityResultLauncher<String> permissionLauncher;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        overridePendingTransition(0, 0);
        permissionLauncher = registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            if (granted) startTracking();
            else showMessage("Hand mode needs the camera", true);
        });
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { back(); }
        });
        buildUi();
        setContentView(root);
        root.setAlpha(0f);
        root.setScaleX(0.3f);
        root.setScaleY(0.3f);
        root.post(() -> root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(ANIM_MS).start());
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (glView != null) glView.onResume();
        if (hasCameraPermission()) startTracking();
        else if (!permissionAsked) { permissionAsked = true; permissionLauncher.launch(Manifest.permission.CAMERA); }
        else showMessage("Hand mode needs the camera", true);
    }

    @Override
    protected void onStop() {
        if (tracker != null) tracker.stop();
        indicator.setVisibility(View.INVISIBLE);
        if (glView != null) glView.onPause();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (tracker != null) { tracker.close(); tracker = null; }
        super.onDestroy();
    }

    // ------------------------------------------------------------------ camera / tracking

    private boolean hasCameraPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    private void startTracking() {
        if (trackerUnavailable) return;
        try {
            if (tracker == null) {
                tracker = new HandTracker(this, this::onFrame);
                tracker.onUnavailable = this::onTrackingUnavailable;
            }
            tracker.start();
            indicator.setVisibility(View.VISIBLE);
        } catch (Throwable t) {                                  // e.g. UnsatisfiedLinkError for the phone's ABI
            Log.e(TAG, "hand tracking failed to start", t);
            onTrackingUnavailable();
        }
    }

    private void onTrackingUnavailable() {
        if (trackerUnavailable) return;
        trackerUnavailable = true;
        if (tracker != null) { try { tracker.stop(); } catch (Throwable ignored) { } }
        indicator.setVisibility(View.INVISIBLE);
        cursor.setVisibility(View.INVISIBLE);
        showMessage("Hand tracking isn't available on this phone. You can still tap the buttons.", true);
    }

    /** Main thread. */
    private void onFrame(HandFrame f) {
        if (closing) return;
        List<GestureEvent> events = engine.update(f);
        boolean nowFar = engine.farMode();
        if (nowFar != far) { far = nowFar; applyFar(); }
        for (GestureEvent e : events) handle(e);
    }

    private void handle(GestureEvent e) {
        switch (e.type) {
            case GestureEvent.CURSOR:
                cursor.setAlpha(1f);
                cursor.moveTo(e.x * root.getWidth(), e.y * root.getHeight());
                updateHover();
                break;
            case GestureEvent.PRESS:
                cursor.setPressed2(true);
                break;
            case GestureEvent.RELEASE:
                cursor.setPressed2(false);
                break;
            case GestureEvent.CLICK:
                cursor.setPressed2(false);
                if (hovered != null) activate(hovered);
                else renderer.pulse();
                break;
            case GestureEvent.DRAG:
                if (hovered == null) renderer.rotateBy(e.dx * 300f, e.dy * 300f);
                break;
            case GestureEvent.SWIPE_BACK:
                back();
                break;
            case GestureEvent.HAND_LOST:
                cursor.setPressed2(false);
                cursor.setAlpha(0.3f);
                break;
            default:
                break;
        }
    }

    private void applyFar() {
        for (HoloButton hb : buttons) hb.setBaseScale(far ? 1.4f : 1f);
        cursor.setScale(far ? 1.5f : 1f);
        layoutButtons();
    }

    // ------------------------------------------------------------------ hover / activate

    private void updateHover() {
        View hit = null;
        int[] rootLoc = new int[2];
        root.getLocationOnScreen(rootLoc);
        float sx = rootLoc[0] + cursor.x(), sy = rootLoc[1] + cursor.y();
        if (panelOpen && tvPanel != null) {
            for (View v : tvPanel.hitTargets()) if (contains(v, sx, sy)) { hit = v; break; }
        }
        if (hit == null) {
            for (HoloButton hb : buttons) if (contains(hb, sx, sy)) { hit = hb; break; }
        }
        if (hit != hovered) {
            setHover(hovered, false);
            hovered = hit;
            setHover(hit, true);
        }
        for (HoloButton hb : buttons) {
            if (hb == hovered) hb.tiltToward(sx, centreX(hb), hb.getWidth() * hb.getScaleX() / 2f);
            else hb.clearTilt();
        }
    }

    private float centreX(View v) {
        int[] l = new int[2];
        v.getLocationOnScreen(l);
        return l[0] + v.getWidth() * v.getScaleX() / 2f;
    }

    private static boolean contains(View v, float sx, float sy) {
        if (v.getVisibility() != View.VISIBLE || !v.isShown()) return false;
        int[] l = new int[2];
        v.getLocationOnScreen(l);
        float w = v.getWidth() * v.getScaleX(), h = v.getHeight() * v.getScaleY();
        float pad = 6 * v.getResources().getDisplayMetrics().density;
        float cx = l[0] + v.getWidth() / 2f, cy = l[1] + v.getHeight() / 2f;
        return Math.abs(sx - cx) <= w / 2f + pad && Math.abs(sy - cy) <= h / 2f + pad;
    }

    private void setHover(View v, boolean on) {
        if (v == null) return;
        if (v instanceof HoloButton) { ((HoloButton) v).setHovered(on); return; }
        v.setScaleX(on ? 1.12f : 1f);
        v.setScaleY(on ? 1.12f : 1f);
        v.setAlpha(on ? 1f : 0.92f);
    }

    private void activate(View v) {
        v.performClick();
    }

    // ------------------------------------------------------------------ buttons

    private void onCamera() { startActivity(new Intent(this, LookActivity.class).putExtra("camera", "back")); }

    private void onSettings() { startActivity(new Intent(this, SettingsActivity.class)); }

    private void onMemory() {
        String text = Phrases.get("memory_soon", Lang.EN);
        showMessage(text, false);
        Assistant.speaker(this).say(text, Lang.EN);
    }

    private void toggleTv() {
        if (panelOpen) closePanel(); else openPanel();
    }

    private void openPanel() {
        panelOpen = true;
        glView.setVisibility(View.INVISIBLE);          // the core is a surface drawn above everything else
        panelHost.setVisibility(View.VISIBLE);
        panelHost.setTranslationX(root.getWidth());
        panelHost.animate().translationX(0f).setDuration(250).start();
    }

    private void closePanel() {
        panelOpen = false;
        setHover(hovered, false);
        hovered = null;
        panelHost.animate().translationX(root.getWidth()).setDuration(200)
                .withEndAction(() -> {
                    if (!panelOpen) { panelHost.setVisibility(View.GONE); glView.setVisibility(View.VISIBLE); }
                }).start();
    }

    private void back() {
        if (panelOpen) closePanel();
        else closeScreen();
    }

    private void closeScreen() {
        if (closing) return;
        closing = true;
        if (tracker != null) tracker.stop();
        root.animate().alpha(0f).scaleX(0.3f).scaleY(0.3f).setDuration(ANIM_MS)
                .withEndAction(() -> { finish(); overridePendingTransition(0, 0); }).start();
    }

    private void showMessage(String text, boolean error) {
        message.setText(text);
        message.setTextColor(error ? Ui.WARN : Ui.TEXT);
        message.setVisibility(View.VISIBLE);
    }

    // ------------------------------------------------------------------ UI

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackground(Ui.gradient(Ui.BG_TOP, Ui.BG_BOTTOM));

        glView = new GLSurfaceView(this);
        glView.setEGLContextClientVersion(2);
        glView.setEGLConfigChooser(8, 8, 8, 8, 16, 0);
        glView.getHolder().setFormat(PixelFormat.TRANSLUCENT);
        glView.setZOrderOnTop(true);                   // a transparent surface only shows the gradient this way
        renderer = new CoreRenderer();
        glView.setRenderer(renderer);
        glView.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
        root.addView(glView, new FrameLayout.LayoutParams(-1, -1));

        addButton("◉", "Camera", this::onCamera);
        addButton("📺", "TV", this::toggleTv);
        addButton("🧠", "Memory", this::onMemory);
        addButton("⚙", "Settings", this::onSettings);

        message = new TextView(this);
        message.setTextSize(15);
        message.setGravity(Gravity.CENTER);
        message.setPadding(Ui.dp(this, 24), 0, Ui.dp(this, 24), 0);
        message.setVisibility(View.GONE);
        root.addView(message, new FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        ((FrameLayout.LayoutParams) message.getLayoutParams()).bottomMargin = Ui.dp(this, 36);

        indicator = new TextView(this);
        indicator.setText("● CAMERA ON");
        indicator.setTextColor(Ui.OK);
        indicator.setTextSize(12);
        indicator.setVisibility(View.INVISIBLE);
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        ip.setMargins(Ui.dp(this, 16), Ui.dp(this, 36), 0, 0);
        root.addView(indicator, ip);

        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextColor(Ui.TEXT);
        close.setTextSize(20);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription("Close hand mode");
        close.setOnClickListener(v -> closeScreen());
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44), Gravity.TOP | Gravity.END);
        cp.setMargins(0, Ui.dp(this, 28), Ui.dp(this, 12), 0);
        root.addView(close, cp);

        buildPanel();

        cursor = new CursorView(this);
        root.addView(cursor, new FrameLayout.LayoutParams(-1, -1));

        root.addOnLayoutChangeListener((v, l, t, r, bt, ol, ot, or, ob) -> {
            if (r - l != or - ol || bt - t != ob - ot) { layoutButtons(); layoutCore(); }
        });
    }

    private void addButton(String glyph, String label, Runnable action) {
        HoloButton hb = new HoloButton(this, glyph, label);
        hb.setOnClickListener(v -> action.run());
        int s = Ui.dp(this, 84);
        root.addView(hb, new FrameLayout.LayoutParams(s, s, Gravity.TOP | Gravity.START));
        buttons.add(hb);
    }

    private void buildPanel() {
        panelHost = new FrameLayout(this);
        panelHost.setBackgroundColor(0xF00A1622);
        panelHost.setVisibility(View.GONE);
        panelHost.setClickable(true);
        tvStatus = new TextView(this);
        tvStatus.setTextColor(Ui.MUTED);
        tvStatus.setTextSize(13);
        tvStatus.setGravity(Gravity.CENTER);
        tvPanel = new TvPanelView(this, Lang.EN, r -> tvStatus.setText(r));
        android.widget.LinearLayout col = new android.widget.LinearLayout(this);
        col.setOrientation(android.widget.LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(0, Ui.dp(this, 72), 0, Ui.dp(this, 24));
        col.addView(tvPanel);
        col.addView(tvStatus);
        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        panelHost.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        root.addView(panelHost, new FrameLayout.LayoutParams(-1, -1));
    }

    /** The core sits in the upper middle of the screen. */
    private void layoutCore() {
        int w = root.getWidth(), h = root.getHeight();
        if (w == 0 || h == 0) return;
        int s = Math.round(Math.min(w * 0.95f, h * 0.5f));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(s, s, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.topMargin = Math.round(h * 0.33f - s / 2f);
        glView.setLayoutParams(lp);
    }

    /** The four buttons on a gentle arc below the core; wider spacing in far mode (the buttons are bigger). */
    private void layoutButtons() {
        int w = root.getWidth(), h = root.getHeight();
        if (w == 0 || h == 0) return;
        int s = Ui.dp(this, 84);
        float span = (far ? 0.88f : 0.76f) * w;
        for (int i = 0; i < buttons.size(); i++) {
            float t = (i - (buttons.size() - 1) / 2f) / ((buttons.size() - 1) / 2f);   // -1 .. 1
            float cx = w / 2f + t * span / 2f;
            float cy = h * 0.64f + h * 0.07f * t * t;
            HoloButton hb = buttons.get(i);
            hb.setTranslationX(cx - s / 2f);
            hb.setRestTranslationY(cy - s / 2f);
            hb.setTranslationY(cy - s / 2f);
        }
    }
}

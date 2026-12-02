package com.carevaplus.jarvis;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Step-by-step help so ColorOS (Oppo) doesn't stop Jarvis listening in the background. */
public class OppoGuideActivity extends Activity {

    private TextView batteryState;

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
        ImageButton back = Ui.iconButton(this, R.drawable.ic_arrow_back, Ui.ACCENT, 24, "Back");
        back.setOnClickListener(v -> finish());
        bar.addView(back);
        TextView title = new TextView(this);
        title.setText("Keep Jarvis listening");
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

        TextView intro = text("Oppo phones close apps in the background to save battery. Do these four steps once "
                + "so 'Hey Jarvis' keeps working with the screen off.", Ui.MUTED);
        intro.setPadding(dp(4), dp(8), dp(4), dp(6));
        box.addView(intro);

        LinearLayout s1 = step(box, "1", "Allow Jarvis to run in the background",
                "Choose “Allow” so Android doesn't put Jarvis to sleep.");
        batteryState = text("", Ui.MUTED);
        s1.addView(batteryState);
        s1.addView(button("Allow in background", () -> {
            open(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())),
                    new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }));

        LinearLayout s2 = step(box, "2", "Open Jarvis app info",
                "Turn on Auto-launch, and under Battery usage turn on Allow background activity.");
        s2.addView(button("Open app info", () -> open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName())))));

        step(box, "3", "Lock Jarvis in Recents",
                "Open Recents (swipe up from the bottom and hold), then pull Jarvis's card down to lock it. "
                        + "A lock icon shows on the card.");

        LinearLayout s4 = step(box, "4", "Download offline speech for English and Tamil",
                "So Jarvis understands you without internet: choose the speech-recognition settings, open "
                        + "offline speech recognition and download English (India) and தமிழ் (Tamil).");
        s4.addView(button("Open voice input settings", () ->
                open(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS), new Intent(Settings.ACTION_SETTINGS))));

        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        PowerManager pm = getSystemService(PowerManager.class);
        boolean allowed = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        batteryState.setText(allowed ? "Allowed" : "Not allowed yet");
        batteryState.setTextColor(allowed ? Ui.OK : Ui.WARN);
        if (allowed) Ui.iconText(batteryState, R.drawable.ic_check_circle, Ui.OK, 16);
        else batteryState.setCompoundDrawablesRelative(null, null, null, null);
    }

    private LinearLayout step(LinearLayout parent, String number, String heading, String body) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackground(Ui.card(this, Ui.CARD, Ui.CARD_STROKE, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), 0, dp(6));
        TextView h = text(number + ".  " + heading, Ui.ACCENT);
        h.setTextSize(16);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(h);
        card.addView(text(body, Ui.TEXT));
        parent.addView(card, lp);
        return card;
    }

    private TextView text(String s, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(14);
        t.setLineSpacing(0, 1.15f);
        t.setPadding(0, dp(4), 0, dp(2));
        return t;
    }

    private Button button(String label, Runnable onTap) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Ui.ACCENT);
        b.setTextSize(14);
        b.setBackground(Ui.pill(this, 0x2229C5F6, 0x8829C5F6));
        b.setPadding(dp(16), 0, dp(16), 0);
        b.setMinHeight(dp(40));
        b.setMinimumHeight(dp(40));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        lp.setMargins(0, dp(8), 0, dp(2));
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> onTap.run());
        return b;
    }

    /** Opens the first settings page this phone has. */
    private void open(Intent... choices) {
        for (Intent i : choices) {
            try {
                startActivity(i);
                return;
            } catch (ActivityNotFoundException | SecurityException ignored) { }
        }
        Toast.makeText(this, "This phone doesn't have that settings page.", Toast.LENGTH_SHORT).show();
    }
}

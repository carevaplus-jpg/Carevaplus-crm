package com.carevaplus.jarvis.tv;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.carevaplus.jarvis.TvCommand;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** The on-screen TV remote: big round HUD buttons. Every press goes through {@link TvController}. */
public final class TvPanelView extends LinearLayout {
    private static final int CYAN = Color.parseColor("#29C5F6");
    private static final int TEXT = Color.parseColor("#E8F4FA");
    private static final int FILL = Color.parseColor("#121E2B");
    private static final int STROKE = Color.parseColor("#1F3547");
    private static final int RED = Color.parseColor("#FF8A80");

    private final String lang;
    private final Consumer<String> onResult;
    private final List<View> targets = new ArrayList<>();

    /**
     * @param lang the language of the replies, "en" or "ta"
     * @param onResult told the phrase after every press (main thread), so the screen can show it
     */
    public TvPanelView(Context context, String lang, Consumer<String> onResult) {
        super(context);
        this.lang = lang;
        this.onResult = onResult;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);

        addRow(round("⏻", TvCommand.Action.POWER_OFF, null, true, 64),
                round("🔇", TvCommand.Action.MUTE, null, false, 56));
        addRow(round("−", TvCommand.Action.VOL_DOWN, null, false, 56), label("VOL"),
                round("+", TvCommand.Action.VOL_UP, null, false, 56));
        addRow(round("▼", TvCommand.Action.CH_DOWN, null, false, 56), label("CH"),
                round("▲", TvCommand.Action.CH_UP, null, false, 56));
        addRow(spacer(), round("▲", TvCommand.Action.UP, null, false, 56), spacer());
        addRow(round("◀", TvCommand.Action.LEFT, null, false, 56),
                round("OK", TvCommand.Action.OK, null, true, 64),
                round("▶", TvCommand.Action.RIGHT, null, false, 56));
        addRow(spacer(), round("▼", TvCommand.Action.DOWN, null, false, 56), spacer());
        addRow(round("←", TvCommand.Action.BACK, null, false, 56),
                round("⌂", TvCommand.Action.HOME, null, false, 56),
                round("⏯", TvCommand.Action.PLAY_PAUSE, null, false, 56));
        addRow(tile("YouTube", "youtube"), tile("Netflix", "netflix"));
        addRow(tile("Prime Video", "prime"), tile("Hotstar", "hotstar"));
    }

    /** Every pressable button, for hand mode to hit-test. */
    public List<View> hitTargets() {
        return new ArrayList<>(targets);
    }

    private void addRow(View... views) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER);
        for (View v : views) {
            LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(dp(8), dp(6), dp(8), dp(6));
            row.addView(v, lp);
        }
        addView(row, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private View spacer() {
        View v = new View(getContext());
        v.setLayoutParams(new LayoutParams(dp(56), dp(56)));
        return v;
    }

    private TextView label(String text) {
        TextView t = new TextView(getContext());
        t.setText(text);
        t.setTextColor(CYAN);
        t.setTextSize(12);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(dp(56));
        return t;
    }

    private TextView round(String text, String action, String arg, boolean accent, int sizeDp) {
        TextView b = new TextView(getContext());
        b.setText(text);
        b.setTextColor(accent ? CYAN : TEXT);
        b.setTextSize(accent ? 20 : 22);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(FILL);
        d.setStroke(dp(accent ? 2 : 1), accent ? CYAN : STROKE);
        b.setBackground(d);
        b.setLayoutParams(new LayoutParams(dp(sizeDp), dp(sizeDp)));
        b.setContentDescription(describe(action, arg));
        press(b, action, arg);
        if (TvCommand.Action.POWER_OFF.equals(action)) b.setTextColor(RED); // the power key toggles standby
        targets.add(b);
        return b;
    }

    private TextView tile(String name, String appId) {
        TextView b = new TextView(getContext());
        b.setText(name);
        b.setTextColor(TEXT);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setBackground(outline());
        b.setLayoutParams(new LayoutParams(dp(136), dp(48)));
        b.setContentDescription("Open " + name);
        press(b, TvCommand.Action.OPEN_APP, appId);
        targets.add(b);
        return b;
    }

    private GradientDrawable outline() {
        GradientDrawable d = new GradientDrawable();
        d.setColor(FILL);
        d.setCornerRadius(dp(24));
        d.setStroke(dp(1), CYAN);
        return d;
    }

    private void press(View v, String action, String arg) {
        v.setOnClickListener(x -> TvController.get(getContext())
                .run(new TvCommand(action, arg), lang, onResult));
    }

    private static String describe(String action, String arg) {
        return action.toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}

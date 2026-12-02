package com.carevaplus.jarvis;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.carevaplus.jarvis.tv.TvController;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** The on-screen TV remote: big round HUD buttons. Every press goes through {@link TvController}. */
public final class TvPanelView extends LinearLayout {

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

        addRow(round(R.drawable.ic_power_settings_new, TvCommand.Action.POWER_TOGGLE, true, 64),
                round(R.drawable.ic_volume_off, TvCommand.Action.MUTE, false, 56));
        addRow(round(R.drawable.ic_volume_down, TvCommand.Action.VOL_DOWN, false, 56), label("VOL"),
                round(R.drawable.ic_volume_up, TvCommand.Action.VOL_UP, false, 56));
        addRow(round(R.drawable.ic_keyboard_double_arrow_down, TvCommand.Action.CH_DOWN, false, 56), label("CH"),
                round(R.drawable.ic_keyboard_double_arrow_up, TvCommand.Action.CH_UP, false, 56));
        addRow(spacer(), round(R.drawable.ic_keyboard_arrow_up, TvCommand.Action.UP, false, 56), spacer());
        addRow(round(R.drawable.ic_keyboard_arrow_left, TvCommand.Action.LEFT, false, 56),
                roundText("OK", TvCommand.Action.OK, true, 64),
                round(R.drawable.ic_keyboard_arrow_right, TvCommand.Action.RIGHT, false, 56));
        addRow(spacer(), round(R.drawable.ic_keyboard_arrow_down, TvCommand.Action.DOWN, false, 56), spacer());
        addRow(round(R.drawable.ic_arrow_back, TvCommand.Action.BACK, false, 56),
                round(R.drawable.ic_home, TvCommand.Action.HOME, false, 56),
                round(R.drawable.ic_play_pause, TvCommand.Action.PLAY_PAUSE, false, 56));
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
        t.setTextColor(Ui.ACCENT);
        t.setTextSize(12);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(dp(56));
        return t;
    }

    private GradientDrawable roundBackground(boolean accent) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(Ui.CARD);
        d.setStroke(dp(accent ? 2 : 1), accent ? Ui.ACCENT : Ui.CARD_STROKE);
        return d;
    }

    /** A round remote button showing a line icon. The power key is red because it toggles standby. */
    private ImageButton round(int iconRes, String action, boolean accent, int sizeDp) {
        boolean power = TvCommand.Action.POWER_TOGGLE.equals(action);
        int colour = power ? Ui.ERROR : accent ? Ui.ACCENT : Ui.TEXT;
        ImageButton b = new ImageButton(getContext());
        b.setImageDrawable(Ui.icon(getContext(), iconRes, colour, accent ? 28 : 26));
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setBackground(roundBackground(accent));
        b.setLayoutParams(new LayoutParams(dp(sizeDp), dp(sizeDp)));
        b.setContentDescription(describe(action, null));
        press(b, action, null);
        targets.add(b);
        return b;
    }

    /** A round remote button with a word on it (OK). */
    private TextView roundText(String text, String action, boolean accent, int sizeDp) {
        TextView b = new TextView(getContext());
        b.setText(text);
        b.setTextColor(accent ? Ui.ACCENT : Ui.TEXT);
        b.setTextSize(20);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setBackground(roundBackground(accent));
        b.setLayoutParams(new LayoutParams(dp(sizeDp), dp(sizeDp)));
        b.setContentDescription(describe(action, null));
        press(b, action, null);
        targets.add(b);
        return b;
    }

    private TextView tile(String name, String appId) {
        TextView b = new TextView(getContext());
        b.setText(name);
        b.setTextColor(Ui.TEXT);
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
        d.setColor(Ui.CARD);
        d.setCornerRadius(dp(24));
        d.setStroke(dp(1), Ui.ACCENT);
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

package com.carevaplus.jarvis;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.carevaplus.jarvis.tv.TvController;
import com.carevaplus.jarvis.tv.TvDiscovery;
import com.carevaplus.jarvis.tv.TvException;
import com.carevaplus.jarvis.tv.TvIdentity;
import com.carevaplus.jarvis.tv.TvPairing;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Pairs the phone with the Sony Google TV, then shows the remote panel. */
public class TvActivity extends Activity {
    /** Intent extra: true to pair a TV even if one is already paired. */
    public static final String EXTRA_PAIR = "pair";
    private static final int SEARCH_MS = 5000;
    static final String HELP = "On your Sony TV: Settings → Network & Internet → Remote start → On, "
            + "so Jarvis can turn it on from standby.";

    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private LinearLayout body;
    private boolean destroyed;
    /** Bumped by every search, so the answer to an older search is ignored. */
    private int searchId;

    private TvPairing pairing;
    private TvIdentity.Pairing identity;
    private TvDiscovery.FoundTv chosen;

    private int dp(float v) { return Ui.dp(this, v); }

    @Override public void finish() {
        super.finish();
        overridePendingTransition(R.anim.hold, R.anim.slide_out_right);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        overridePendingTransition(R.anim.slide_in_right, R.anim.hold);       // the TV screen slides in from the right
        prefs = BrainFactory.prefs(this);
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
        back.setText("←");
        back.setTextSize(22);
        back.setTextColor(Ui.ACCENT);
        back.setBackground(null);
        back.setContentDescription("Back");
        back.setOnClickListener(v -> finish());
        bar.addView(back);
        TextView title = new TextView(this);
        title.setText("TV");
        title.setTextColor(Ui.TEXT);
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(title);
        root.addView(bar);

        ScrollView sv = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(8), dp(16), dp(28));
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);

        boolean paired = !prefs.getString(TvIdentity.PREF_HOST, "").isEmpty();
        if (paired && !getIntent().getBooleanExtra(EXTRA_PAIR, false)) showPanel();
        else startSearch();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        if (pairing != null) pairing.close();
        bg.shutdownNow();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ step 1: find the TV

    private void startSearch() {
        body.removeAllViews();
        body.addView(heading("Looking for your TV…"));
        body.addView(text(HELP, Ui.MUTED, 13));
        int mine = ++searchId;
        TvDiscovery.find(this, SEARCH_MS, list -> { if (!destroyed && mine == searchId) showFound(list); });
    }

    private void showFound(List<TvDiscovery.FoundTv> list) {
        body.removeAllViews();
        if (list.isEmpty()) {
            body.addView(heading("No TV found."));
            body.addView(text("No TV found. Make sure the phone and TV are on the same Wi-Fi.", Ui.TEXT, 15));
            body.addView(button("Search again", v -> startSearch()));
            body.addView(text(HELP, Ui.MUTED, 13));
            return;
        }
        body.addView(heading("Choose your TV"));
        for (TvDiscovery.FoundTv t : list) {
            TextView row = text(t.name + "\n" + t.host, Ui.TEXT, 16);
            row.setPadding(dp(16), dp(14), dp(16), dp(14));
            row.setBackground(Ui.card(this, Ui.CARD, Ui.CARD_STROKE, 16));
            row.setOnClickListener(v -> beginPairing(t));
            body.addView(row);
        }
        body.addView(button("Search again", v -> startSearch()));
        body.addView(text(HELP, Ui.MUTED, 13));
    }

    // ------------------------------------------------------------------ step 2: the code

    private void beginPairing(TvDiscovery.FoundTv tv) {
        chosen = tv;
        body.removeAllViews();
        body.addView(heading("Connecting to " + tv.name + "…"));
        bg.execute(() -> {
            try {
                if (pairing != null) pairing.close();
                identity = TvIdentity.forPairing(this);
                pairing = new TvPairing(identity.factory, tv.host);
                pairing.start();
                runOnUiThread(() -> { if (!destroyed) showCodeStep(null); });
            } catch (TvException e) {
                runOnUiThread(() -> { if (!destroyed) showPairError(e); });
            }
        });
    }

    private void showCodeStep(String problem) {
        body.removeAllViews();
        body.addView(heading("Enter the code shown on your TV"));
        if (problem != null) body.addView(text(problem, Ui.ERROR, 14));
        EditText code = new EditText(this);
        code.setHint("6-character code");
        code.setHintTextColor(Ui.MUTED);
        code.setTextColor(Ui.TEXT);
        code.setTextSize(28);
        code.setGravity(Gravity.CENTER);
        code.setSingleLine(true);
        code.setLetterSpacing(0.3f);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        code.setFilters(new InputFilter[]{new InputFilter.AllCaps(), new InputFilter.LengthFilter(6)});
        code.setBackground(Ui.card(this, Ui.PANEL, Ui.CARD_STROKE, 12));
        code.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(12), 0, dp(8));
        body.addView(code, lp);
        body.addView(button("Pair", v -> finishPairing(code.getText().toString().trim())));
    }

    private void finishPairing(String code) {
        TvPairing p = pairing;
        TvIdentity.Pairing id = identity;
        TvDiscovery.FoundTv tv = chosen;
        body.removeAllViews();
        body.addView(heading("Pairing…"));
        bg.execute(() -> {
            try {
                p.finish(code);
                prefs.edit()
                        .putString(TvIdentity.PREF_NAME, tv.name)
                        .putString(TvIdentity.PREF_HOST, tv.host)
                        .putString(TvIdentity.PREF_CERT, id.certHash())
                        .putBoolean(TvIdentity.PREF_REPIN, true)
                        .apply();
                TvController.get(this).disconnect();
                runOnUiThread(() -> { if (!destroyed) showPanel(); });
            } catch (TvException e) {
                if (TvException.WRONG_CODE.equals(e.reason) && p.isStarted()) {
                    // not sent (typo): the TV still shows the same code, so let the user retype it
                    runOnUiThread(() -> { if (!destroyed) showCodeStep("That code didn't match. Check it and try again."); });
                    return;
                }
                if (TvException.WRONG_CODE.equals(e.reason)) {
                    try {
                        p.start(); // the TV drops the attempt after a wrong code; ask it for a new one
                        runOnUiThread(() -> { if (!destroyed) showCodeStep("That code didn't match. Enter the new code on your TV."); });
                        return;
                    } catch (TvException again) {
                        e = again;
                    }
                }
                TvException failure = e;
                runOnUiThread(() -> { if (!destroyed) showPairError(failure); });
            }
        });
    }

    private void showPairError(TvException e) {
        body.removeAllViews();
        body.addView(heading("Couldn't pair"));
        String msg = TvException.UNREACHABLE.equals(e.reason)
                ? Phrases.get("tv_unreachable", Lang.EN)
                : "Pairing didn't work (" + e.reason + "). Try again.";
        body.addView(text(msg, Ui.ERROR, 15));
        body.addView(button("Search again", v -> startSearch()));
    }

    // ------------------------------------------------------------------ done: the remote

    private void showPanel() {
        body.removeAllViews();
        String name = prefs.getString(TvIdentity.PREF_NAME, "your TV");
        body.addView(heading(name));
        TextView status = text("Tap a button, or tell Jarvis: “turn on the TV”.", Ui.MUTED, 13);
        TvPanelView panel = new TvPanelView(this, Lang.EN, result -> { if (!destroyed) status.setText(result); });
        body.addView(panel);
        body.addView(status);
        body.addView(text(HELP, Ui.MUTED, 13));
    }

    // ------------------------------------------------------------------ small helpers

    private TextView heading(String s) {
        TextView t = text(s, Ui.TEXT, 20);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(8), 0, dp(10));
        return t;
    }

    private TextView text(String s, int color, int sizeSp) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(sizeSp);
        t.setPadding(0, dp(6), 0, dp(6));
        return t;
    }

    private Button button(String label, android.view.View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Ui.ACCENT);
        b.setTextSize(15);
        b.setBackground(Ui.pill(this, 0x2229C5F6, 0x8829C5F6));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        lp.setMargins(0, dp(10), 0, dp(10));
        b.setLayoutParams(lp);
        return b;
    }
}

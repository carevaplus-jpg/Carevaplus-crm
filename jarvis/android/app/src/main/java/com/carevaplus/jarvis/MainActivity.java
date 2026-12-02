package com.carevaplus.jarvis;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.text.InputType;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.carevaplus.jarvis.voice.HeadlessTurn;
import com.carevaplus.jarvis.voice.ListenService;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

public class MainActivity extends Activity
        implements ModelDownloads.Watcher, SyncManager.Watcher, AssistantCore.View, AssistantCore.Actions {

    private static final int REQ_VOICE = 42;
    private static final int REQ_LISTEN = 43;

    /** Extra from the listening service: "Hey Jarvis" was heard while this screen was open, so take the question. */
    public static final String EXTRA_WAKE = "wake";
    /** Extra from the after-reboot notification: start listening for "Hey Jarvis" again. */
    public static final String EXTRA_START_LISTENING = "start_listening";

    /** Asked once per run, so refusing the permission never brings the dialog straight back. */
    private static boolean askedListenPermission;

    /** Quick actions for everyday Careva+ work: {chip label, text put in the message box}. */
    private static final String[][] QUICK = {
            {"Reply to enquiry", "Draft a warm WhatsApp reply to this new enquiry and list the details I should collect: "},
            {"Follow-up", "Write a short, polite follow-up message to a family who enquired 2 days ago about "},
            {"Shift plan", "Make a clear shift plan for these nurses/caretakers and patients: "},
            {"Quotation", "Prepare a simple quotation for: "},
            {"Invoice", "Write an invoice message for: "},
            {"Social post", "Write an Instagram post (with hashtags) about our "},
            {"Staff notice", "Write a short notice to all nurses and caretakers about "},
    };
    /** One icon per QUICK entry, same order. */
    private static final int[] QUICK_ICONS = {
            R.drawable.ic_mail, R.drawable.ic_notifications, R.drawable.ic_calendar_month, R.drawable.ic_payments,
            R.drawable.ic_receipt_long, R.drawable.ic_campaign, R.drawable.ic_assignment,
    };

    private final Handler ui = new Handler(Looper.getMainLooper());

    private SharedPreferences prefs;
    private VoiceCheckActivity.Notice voiceNotice;
    private long voiceStartedAt;
    private boolean voiceUsedExtras;
    private boolean voiceRetried;
    private boolean firstUsedExtras;
    private int firstResultCode;
    private long firstElapsed;
    private LinearLayout chat;
    private ScrollView scroll;
    private EditText input;
    private ImageButton sendBtn;
    private TextView chip;
    private ArcView arc;
    private View welcome;
    private View typing;
    private TextView liveBubble;
    private ValueAnimator typingAnim;
    private AssistantCore core;
    private String sentText;
    private String lastShownDownload = "";

    private int dp(float v) { return Ui.dp(this, v); }

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        AppVisibility.init(this);
        prefs = BrainFactory.prefs(this);
        BrainFactory.migrate(prefs);
        getWindow().setStatusBarColor(Ui.BG_TOP);
        getWindow().setNavigationBarColor(Ui.PANEL);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        setContentView(buildUi());
        core = Assistant.create(this, this, this);

        List<ChatStore.Msg> msgs = core.messages();
        if (msgs.isEmpty()) showWelcome();
        else for (ChatStore.Msg m : msgs) addView(m);
        scrollToBottom();

        if (!prefs.contains(BrainFactory.K_BRAIN)) {
            ui.postDelayed(() -> startActivity(new Intent(this, SettingsActivity.class)), 600);
        }
        if (state == null) handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent i) {
        if (i == null) return;
        if (i.getBooleanExtra(EXTRA_START_LISTENING, false)) {
            i.removeExtra(EXTRA_START_LISTENING);
            askedListenPermission = false;           // the user asked: onResume may ask for the permissions again
        }
        if (i.getBooleanExtra(EXTRA_WAKE, false)) {
            i.removeExtra(EXTRA_WAKE);
            startVoice();
        }
    }

    /** "Hey Jarvis" is switched on: (re)start listening. Android only allows this while a screen is open. */
    private void maybeListen() {
        if (!ListenService.enabled(this)) return;
        if (ListenService.hasPermissions(this)) {
            ListenService.start(this);
        } else if (!askedListenPermission) {
            askedListenPermission = true;
            requestPermissions(ListenService.permissions(), REQ_LISTEN);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQ_LISTEN) return;
        if (ListenService.hasPermissions(this)) ListenService.start(this);
        else Toast.makeText(this, "'Hey Jarvis' needs the microphone and notifications. You can switch it off in Settings.",
                Toast.LENGTH_LONG).show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ModelDownloads.watch(this);
        SyncManager.watch(this);
        onChange();
        onSyncChange();                                  // show Q&A that the Look screen added to the chat
        if (SyncManager.signedIn(prefs)) SyncManager.syncNow(prefs, null);   // fetch changes made on another phone
        maybeListen();
        voiceNotice.attach();
    }

    @Override
    protected void onPause() {
        voiceNotice.detach();
        ModelDownloads.unwatch(this);
        SyncManager.unwatch(this);
        SyncManager.markDirty(prefs);
        super.onPause();
    }

    /** A sync finished: if another phone changed the chat, show the new version. */
    @Override
    public void onSyncChange() {
        refreshChip(null);
        if (core.isBusy()) return;
        List<ChatStore.Msg> stored = ChatStore.load(prefs);
        List<ChatStore.Msg> msgs = core.messages();
        boolean same = stored.size() == msgs.size()
                && (stored.isEmpty() || stored.get(stored.size() - 1).time == msgs.get(msgs.size() - 1).time);
        if (same) return;
        msgs = core.reload();
        chat.removeAllViews();
        welcome = null;
        if (msgs.isEmpty()) showWelcome();
        else for (ChatStore.Msg m : msgs) addView(m);
        scrollToBottom();
    }

    @Override
    protected void onDestroy() {
        core.close();
        if (typingAnim != null) typingAnim.cancel();
        super.onDestroy();          // speech keeps going: a reply started by "Hey Jarvis" must not be cut off
    }

    /** Download progress / result, and the status chip. */
    @Override
    public void onChange() {
        if (!ModelDownloads.running && !ModelDownloads.lastResult.isEmpty()
                && !ModelDownloads.lastResult.equals(lastShownDownload)) {
            lastShownDownload = ModelDownloads.lastResult;
            core.addNote(ModelDownloads.lastOk ? "note" : "error", ModelDownloads.lastResult);
        }
        if (ModelDownloads.running) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        refreshChip(null);
    }

    // ------------------------------------------------------------------ layout

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.gradient(Ui.BG_TOP, Ui.BG_BOTTOM));
        root.setFitsSystemWindows(true);

        // Header: animated core, title, brain chip, actions
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(14), dp(10), dp(6), dp(10));
        arc = new ArcView(this);
        header.addView(arc, new LinearLayout.LayoutParams(dp(46), dp(46)));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(12), 0, 0, 0);
        TextView title = new TextView(this);
        title.setText("J.A.R.V.I.S.");
        title.setTextColor(Ui.ACCENT);
        title.setTextSize(19);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setLetterSpacing(0.14f);
        titles.addView(title);
        chip = new TextView(this);
        chip.setTextSize(12);
        chip.setPadding(dp(10), dp(3), dp(10), dp(3));
        chip.setBackground(Ui.pill(this, Ui.CARD, Ui.CARD_STROKE));
        chip.setContentDescription("Switch brain");
        chip.setOnClickListener(v -> showBrainSwitcher());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(3);
        titles.addView(chip, clp);
        header.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        ImageButton newChat = Ui.iconButton(this, R.drawable.ic_add, Ui.ACCENT, 24, "New conversation");
        newChat.setOnClickListener(v -> newConversation());
        header.addView(newChat);
        ImageButton settings = Ui.iconButton(this, R.drawable.ic_settings, Ui.ACCENT, 24, "Settings");
        settings.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        header.addView(settings);
        root.addView(header);

        View line = new View(this);
        line.setBackgroundColor(Ui.CARD_STROKE);
        root.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));

        voiceNotice = new VoiceCheckActivity.Notice(this);
        LinearLayout.LayoutParams noticeLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        noticeLp.setMargins(dp(10), dp(6), dp(10), 0);
        root.addView(voiceNotice.view(), noticeLp);

        // Conversation
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        chat = new LinearLayout(this);
        chat.setOrientation(LinearLayout.VERTICAL);
        chat.setPadding(dp(12), dp(10), dp(12), dp(14));
        scroll.addView(chat);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        // Quick actions
        HorizontalScrollView chipsScroll = new HorizontalScrollView(this);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chips.setPadding(dp(10), dp(6), dp(10), dp(4));
        for (int qi = 0; qi < QUICK.length; qi++) {
            String[] q = QUICK[qi];
            TextView c = new TextView(this);
            c.setText(q[0]);
            Ui.iconText(c, QUICK_ICONS[qi], Ui.MUTED, 16);
            c.setTextColor(Ui.TEXT);
            c.setTextSize(13);
            c.setPadding(dp(14), dp(7), dp(14), dp(7));
            c.setBackground(Ui.pill(this, Ui.CARD, Ui.CARD_STROKE));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(dp(3), 0, dp(3), 0);
            c.setOnClickListener(v -> {
                input.setText(q[1]);
                input.setSelection(input.getText().length());
                input.requestFocus();
                InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
            });
            chips.addView(c, lp);
        }
        // Jarvis's own screens come first: Look · TV · Hand · Voice.
        chips.addView(actionChip("Look", R.drawable.ic_visibility, "Look through the camera", v -> liveCamera()), 0, chipLp());
        chips.addView(actionChip("TV", R.drawable.ic_tv, "TV remote", v -> startActivity(new Intent(this, TvActivity.class))), 1, chipLp());
        chips.addView(actionChip("Hand", R.drawable.ic_back_hand, "Hand mode", v -> handMode()), 2, chipLp());
        chips.addView(actionChip("Voice", R.drawable.ic_mic, "Speak to Jarvis", v -> startVoice()), 3, chipLp());
        chipsScroll.addView(chips);
        chipsScroll.setBackgroundColor(Ui.PANEL);
        root.addView(chipsScroll);

        // Input bar
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.BOTTOM);
        bar.setPadding(dp(10), dp(6), dp(10), dp(10));
        bar.setBackgroundColor(Ui.PANEL);
        ImageButton mic = Ui.roundIconButton(this, R.drawable.ic_mic, Ui.TEXT, Ui.CARD, 46, 22, "Speak to Jarvis");
        mic.setOnClickListener(v -> startVoice());
        bar.addView(mic);
        input = new EditText(this);
        input.setHint("Ask Jarvis anything…");
        input.setHintTextColor(Ui.MUTED);
        input.setTextColor(Ui.TEXT);
        input.setTextSize(16);
        input.setMaxLines(6);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setBackground(Ui.card(this, Ui.CARD, Ui.CARD_STROKE, 23));
        input.setPadding(dp(16), dp(11), dp(16), dp(11));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        ip.setMargins(dp(8), 0, dp(8), 0);
        bar.addView(input, ip);
        sendBtn = Ui.roundIconButton(this, R.drawable.ic_send, Ui.BG_TOP, Ui.ACCENT, 46, 22, "Send");
        sendBtn.setOnClickListener(v -> onSendTapped());
        bar.addView(sendBtn);
        root.addView(bar);
        return root;
    }

    // ------------------------------------------------------------------ status chip & brain switcher

    private void refreshChip(String override) {
        String id = BrainFactory.chosen(prefs);
        Providers.Provider p = Providers.byId(id);
        if (ModelDownloads.running) {
            setChip(ModelDownloads.status, Ui.ACCENT, R.drawable.ic_download, false);
        } else if (override != null) {
            setChip(override, Ui.OK, statusIcon(), true);
        } else if (!BrainFactory.isReady(this, id)) {
            setChip(p.name + " · tap to set up", Ui.WARN, statusIcon(), true);
        } else {
            String model = prefs.getString(BrainFactory.modelPref(id), "");
            String label = p.name + (model.isEmpty() ? "" : " · " + OpenAICompatBrain.shortName(model));
            setChip(label, Ui.MUTED, statusIcon(), true);
        }
    }

    /** A cloud when signed in to the Jarvis cloud, otherwise a plain status dot. */
    private int statusIcon() { return SyncManager.signedIn(prefs) ? R.drawable.ic_cloud : R.drawable.ic_circle; }

    private void setChip(String text, int color, int startIcon, boolean caret) {
        chip.setText(text);
        chip.setTextColor(color);
        chip.setCompoundDrawablesRelative(Ui.icon(this, startIcon, color, 14),
                null, caret ? Ui.icon(this, R.drawable.ic_expand_more, color, 16) : null, null);
        chip.setCompoundDrawablePadding(dp(6));
        chip.setGravity(Gravity.CENTER_VERTICAL);
    }

    private void showBrainSwitcher() {
        List<Providers.Provider> list = Providers.ALL;
        String chosen = BrainFactory.chosen(prefs);
        String[] items = new String[list.size()];
        int checked = -1;
        for (int i = 0; i < list.size(); i++) {
            Providers.Provider p = list.get(i);
            boolean ready = BrainFactory.isReady(this, p.id);
            if (p.id.equals(chosen)) checked = i;
            items[i] = p.name + "  ·  " + String.join(" ", p.badges) + (ready ? "" : "   (set up)");
        }
        new AlertDialog.Builder(this)
                .setTitle("Jarvis's brain")
                .setNeutralButton("Open settings", (d, w) -> startActivity(new Intent(this, SettingsActivity.class)))
                .setSingleChoiceItems(items, checked, (d, which) -> {
                    d.dismiss();
                    Providers.Provider p = list.get(which);
                    prefs.edit().putString(BrainFactory.K_BRAIN, p.id).apply();
                    if (!BrainFactory.isReady(this, p.id)) startActivity(new Intent(this, SettingsActivity.class));
                    refreshChip(null);
                })
                .show();
    }

    private LinearLayout.LayoutParams chipLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(3), 0, dp(3), 0);
        return lp;
    }

    /** A cyan-outlined chip that opens one of Jarvis's own screens. */
    private TextView actionChip(String label, int iconRes, String description, View.OnClickListener onClick) {
        TextView c = new TextView(this);
        c.setText(label);
        c.setTextColor(Ui.ACCENT);
        c.setTextSize(13);
        Ui.iconText(c, iconRes, Ui.ACCENT, 16);
        c.setPadding(dp(14), dp(7), dp(14), dp(7));
        c.setBackground(Ui.pill(this, Ui.CARD, Ui.ACCENT));
        c.setContentDescription(description);
        c.setOnClickListener(onClick);
        return c;
    }

    private TextView welcomeLine(String text, int iconRes) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Ui.MUTED);
        t.setTextSize(14);
        t.setGravity(Gravity.CENTER);
        t.setLineSpacing(0, 1.2f);
        if (iconRes != 0) Ui.iconText(t, iconRes, Ui.ACCENT, 18);
        return t;
    }

    // ------------------------------------------------------------------ messages

    private void showWelcome() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(20), dp(36), dp(20), dp(20));
        ArcView big = new ArcView(this);
        card.addView(big, new LinearLayout.LayoutParams(dp(110), dp(110)));
        TextView hello = new TextView(this);
        hello.setText(greeting());
        hello.setTextColor(Ui.TEXT);
        hello.setTextSize(22);
        hello.setTypeface(Typeface.DEFAULT_BOLD);
        hello.setGravity(Gravity.CENTER);
        hello.setPadding(0, dp(18), 0, dp(6));
        card.addView(hello);
        TextView sub = welcomeLine("I'm Jarvis, the Careva+ assistant. I can reply to enquiries, plan shifts and write quotations, "
                + "follow-ups and posts. I can also:", 0);
        sub.setPadding(0, 0, 0, dp(6));
        card.addView(sub);
        card.addView(welcomeLine("Look through the camera: \"what's in front of me?\"", R.drawable.ic_visibility));
        card.addView(welcomeLine("Listen for \"Hey Jarvis\" (switch it on in Settings)", R.drawable.ic_mic));
        card.addView(welcomeLine("Control your Sony TV", R.drawable.ic_tv));
        card.addView(welcomeLine("Be controlled by your hand in the air", R.drawable.ic_back_hand));
        TextView tail = welcomeLine("Type, tap a chip below, or just speak.\n"
                + "தமிழிலும் பேசலாம் - Jarvis தமிழில் பதில் சொல்லும்.", 0);
        tail.setPadding(0, dp(6), 0, 0);
        card.addView(tail);
        welcome = card;
        chat.addView(card);
    }

    private String greeting() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        String g = h < 12 ? "Good morning" : h < 17 ? "Good afternoon" : "Good evening";
        String profile = prefs.getString(BrainFactory.K_PROFILE, "");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)call me\\s+([^.,\\n]+)").matcher(profile);
        if (m.find()) return g + ", " + m.group(1).trim() + ".";
        return g + ".";
    }

    private void addView(ChatStore.Msg m) {
        if (welcome != null) { chat.removeView(welcome); welcome = null; }
        switch (m.role) {
            case "user": chat.addView(userBubble(m)); break;
            case "assistant": chat.addView(jarvisBubble(m.text, m.time, false)); break;
            case "note": chat.addView(noteView(m.text)); break;
            default: chat.addView(errorView(m.text)); break;
        }
    }

    private String time(long t) { return DateFormat.getTimeFormat(this).format(new Date(t)); }

    private View userBubble(ChatStore.Msg m) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.END);
        TextView tv = new TextView(this);
        ChatIcons.Parsed parsed = ChatIcons.parse(m.text);
        tv.setText(parsed.text);
        tv.setTextColor(0xFFFFFFFF);
        tv.setTextSize(16);
        tv.setLineSpacing(0, 1.15f);
        tv.setPadding(dp(14), dp(10), dp(14), dp(10));
        if (ChatIcons.KIND_PHOTO.equals(parsed.kind)) {
            Ui.iconText(tv, R.drawable.ic_photo_camera, 0xFFFFFFFF, 20);
            tv.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        }
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR, new int[]{Ui.ACCENT_2, 0xFF1479A3});
        float r = dp(18), s = dp(5);
        g.setCornerRadii(new float[]{r, r, r, r, s, s, r, r});
        tv.setBackground(g);
        tv.setOnLongClickListener(v -> { showActions(parsed.text); return true; });
        col.addView(tv);
        col.addView(meta(time(m.time), Gravity.END));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(48), dp(6), 0, dp(4));
        col.setLayoutParams(lp);
        return col;
    }

    /** Jarvis bubble with avatar, formatted text and Copy / Share / Read actions. */
    private View jarvisBubble(String text, long at, boolean live) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.TOP);
        TextView avatar = new TextView(this);
        avatar.setText("J");
        avatar.setGravity(Gravity.CENTER);
        avatar.setTextColor(Ui.BG_TOP);
        avatar.setTypeface(Typeface.DEFAULT_BOLD);
        avatar.setTextSize(13);
        android.graphics.drawable.GradientDrawable av = new android.graphics.drawable.GradientDrawable();
        av.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        av.setColor(Ui.ACCENT);
        avatar.setBackground(av);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(28), dp(28));
        alp.setMargins(0, dp(2), dp(8), 0);
        row.addView(avatar, alp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView tv = new TextView(this);
        tv.setText(Markdown.render(text));
        tv.setTextColor(Ui.TEXT);
        tv.setTextSize(16);
        tv.setLineSpacing(0, 1.18f);
        tv.setPadding(dp(14), dp(10), dp(14), dp(10));
        android.graphics.drawable.GradientDrawable g = Ui.corners(this, Ui.CARD, 5, 18, 18, 18);
        g.setStroke(1, Ui.CARD_STROKE);
        tv.setBackground(g);
        tv.setOnLongClickListener(v -> { showActions(JarvisClient.plainText(text)); return true; });
        col.addView(tv);
        if (live) {
            liveBubble = tv;
        } else {
            LinearLayout actions = new LinearLayout(this);
            actions.setGravity(Gravity.CENTER_VERTICAL);
            actions.setPadding(dp(4), dp(2), 0, 0);
            String plain = JarvisClient.plainText(text);
            actions.addView(action("Copy", v -> copy(plain)));
            actions.addView(action("Share", v -> share(plain)));
            actions.addView(action("Read", v -> speak(plain)));
            actions.addView(meta(time(at), Gravity.START));
            col.addView(actions);
        }
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), dp(24), dp(4));
        row.setLayoutParams(lp);
        return row;
    }

    private TextView action(String label, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(Ui.ACCENT);
        t.setTextSize(12);
        t.setPadding(dp(6), dp(6), dp(10), dp(6));
        t.setOnClickListener(l);
        return t;
    }

    private TextView meta(String text, int gravity) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Ui.MUTED);
        t.setTextSize(11);
        t.setGravity(gravity);
        t.setPadding(dp(6), dp(2), dp(6), 0);
        return t;
    }

    private View noteView(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Ui.MUTED);
        t.setTextSize(12);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(24), dp(6), dp(24), dp(6));
        return t;
    }

    private View errorView(String text) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(10), dp(14), dp(8));
        box.setBackground(Ui.card(this, 0x22FF8A80, 0x66FF8A80, 14));
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Ui.ERROR);
        t.setTextSize(14);
        Ui.iconText(t, R.drawable.ic_warning, Ui.ERROR, 18);
        box.addView(t);
        LinearLayout acts = new LinearLayout(this);
        acts.addView(action("Retry", v -> retry()));
        acts.addView(action("Settings", v -> startActivity(new Intent(this, SettingsActivity.class))));
        box.addView(acts);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(36), dp(6), dp(24), dp(4));
        box.setLayoutParams(lp);
        return box;
    }

    /** Animated "…" bubble shown until the first words arrive. */
    private View typingView() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(36), dp(8), 0, dp(8));
        LinearLayout dots = new LinearLayout(this);
        dots.setPadding(dp(14), dp(12), dp(14), dp(12));
        dots.setBackground(Ui.corners(this, Ui.CARD, 5, 18, 18, 18));
        final View[] d = new View[3];
        for (int i = 0; i < 3; i++) {
            View v = new View(this);
            android.graphics.drawable.GradientDrawable c = new android.graphics.drawable.GradientDrawable();
            c.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            c.setColor(Ui.ACCENT);
            v.setBackground(c);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(8), dp(8));
            lp.setMargins(dp(3), 0, dp(3), 0);
            dots.addView(v, lp);
            d[i] = v;
        }
        row.addView(dots);
        TextView label = new TextView(this);
        label.setText("  Jarvis is thinking…");
        label.setTextColor(Ui.MUTED);
        label.setTextSize(12);
        row.addView(label);
        typingAnim = ValueAnimator.ofFloat(0f, 3f);
        typingAnim.setDuration(1100);
        typingAnim.setRepeatCount(ValueAnimator.INFINITE);
        typingAnim.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            for (int i = 0; i < 3; i++) {
                float k = Math.max(0f, 1f - Math.abs(t - i - 0.5f));
                d[i].setAlpha(0.3f + 0.7f * k);
                d[i].setTranslationY(-dp(3) * k);
            }
        });
        typingAnim.start();
        return row;
    }

    private void scrollToBottom() { scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN)); }

    private void showActions(String text) {
        new AlertDialog.Builder(this)
                .setItems(new String[]{"Copy", "Share (WhatsApp, SMS, email…)", "Read aloud"}, (d, which) -> {
                    if (which == 0) copy(text);
                    else if (which == 1) share(text);
                    else speak(text);
                })
                .show();
    }

    private void copy(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("Jarvis", text));
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
    }

    private void share(String text) {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(send, "Share with"));
    }

    private void newConversation() {
        if (core.isBusy()) { Toast.makeText(this, "Please wait for Jarvis to finish", Toast.LENGTH_SHORT).show(); return; }
        if (core.messages().isEmpty()) return;
        new AlertDialog.Builder(this)
                .setMessage("Start a new conversation? This clears the current chat.")
                .setPositiveButton("New conversation", (d, w) -> {
                    core.clear();
                    chat.removeAllViews();
                    Assistant.speaker(this).stop();
                    showWelcome();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ------------------------------------------------------------------ talking to Jarvis

    private void onSendTapped() {
        if (core.isBusy()) {
            core.stop();
            return;
        }
        String text = input.getText().toString().trim();
        if (text.isEmpty()) return;
        input.setText("");
        sentText = text;
        core.submit(text, false);
    }

    private void retry() {
        if (core.isBusy()) return;
        List<String[]> h = ChatStore.history(core.messages(), 20);
        if (h.isEmpty() || !"user".equals(h.get(h.size() - 1)[0])) {
            Toast.makeText(this, "Nothing to retry", Toast.LENGTH_SHORT).show();
            return;
        }
        core.retry();
    }

    // ------------------------------------------------------------------ AssistantCore.View

    @Override
    public void onMessage(ChatStore.Msg m) {
        addView(m);
        scrollToBottom();
    }

    @Override
    public void onPartial(String partial) {
        if (partial.isEmpty()) {                 // a backup brain is starting over
            if (liveBubble != null) { chat.removeView((View) liveBubble.getParent().getParent()); liveBubble = null; }
            if (typing == null) { typing = typingView(); chat.addView(typing); }
            return;
        }
        if (liveBubble == null) {
            removeTyping();
            chat.addView(jarvisBubble(partial, System.currentTimeMillis(), true));
        } else {
            liveBubble.setText(Markdown.render(partial));
        }
        scrollToBottom();
    }

    @Override
    public void onBusy(boolean b) {
        if (!b) finishLive();
        arc.setBusy(b);
        Ui.setIcon(sendBtn, b ? R.drawable.ic_stop : R.drawable.ic_send, Ui.BG_TOP, 22);
        sendBtn.setContentDescription(b ? "Stop" : "Send");
        if (b) {
            typing = typingView();
            chat.addView(typing);
            scrollToBottom();
        }
    }

    @Override
    public void onSpeak(String text, String lang) {
        if (prefs.getBoolean(BrainFactory.K_SPEAK, true)) Assistant.speaker(this).say(text, lang);
    }

    @Override
    public void onBrainLabel(String label) { refreshChip(label); }

    @Override
    public void onNeedsSetup() {
        if (sentText != null) input.setText(sentText);      // keep the draft
        Toast.makeText(this, "Set up Jarvis's brain first", Toast.LENGTH_SHORT).show();
        startActivity(new Intent(this, SettingsActivity.class));
    }

    // ------------------------------------------------------------------ AssistantCore.Actions (coming in later updates)

    @Override
    public void tv(TvCommand c, String lang, java.util.function.Consumer<String> spokenResult) {
        com.carevaplus.jarvis.tv.TvController.get(this).run(c, lang, spokenResult); // delivered on the main thread
    }

    @Override
    public void vision(String camera, String question, String lang) {
        startActivity(new Intent(this, LookActivity.class)
                .putExtra("camera", camera).putExtra("question", question).putExtra("lang", lang));
    }

    @Override
    public void liveCamera() { startActivity(new Intent(this, LookActivity.class).putExtra("camera", "back")); }

    @Override
    public void handMode() { startActivity(new Intent(this, HandModeActivity.class)); }

    private void finishLive() {
        removeTyping();
        if (liveBubble != null) {
            chat.removeView((View) liveBubble.getParent().getParent());
            liveBubble = null;
        }
    }

    private void removeTyping() {
        if (typing != null) {
            chat.removeView(typing);
            typing = null;
        }
        if (typingAnim != null) { typingAnim.cancel(); typingAnim = null; }
    }

    // ------------------------------------------------------------------ voice

    private void startVoice() { startVoice(false); }

    /** @param plain true: ask without the language extras (some phones' speech screen closes at once with them). */
    private void startVoice(boolean plain) {
        Intent i = HeadlessTurn.recognizerIntent(this, plain);   // voice language setting (Auto / English / Tamil)
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to Jarvis");
        voiceUsedExtras = !(plain || HeadlessTurn.plainSpeech(this));
        voiceRetried = plain;
        if (!plain) { firstUsedExtras = voiceUsedExtras; firstResultCode = 0; firstElapsed = 0; }
        voiceStartedAt = System.currentTimeMillis();
        ListenService.pauseForVoice();                            // the wake word lets go of the mic meanwhile
        try {
            startActivityForResult(i, REQ_VOICE);
        } catch (ActivityNotFoundException e) {
            ListenService.handOffDone();
            Toast.makeText(this, "Voice input is not available on this phone. Open Voice check in Settings.", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_VOICE) return;
        ListenService.handOffDone();
        ArrayList<String> results = data == null ? null : data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        boolean has = resultCode == RESULT_OK && results != null && !results.isEmpty();
        String next = SttFallback.decide(voiceUsedExtras, resultCode, has, System.currentTimeMillis() - voiceStartedAt);
        if (SttFallback.RETRY_PLAIN.equals(next)) {
            firstResultCode = resultCode;
            firstElapsed = System.currentTimeMillis() - voiceStartedAt;
            startVoice(true);
            return;
        }
        if (has) {
            if (SttFallback.shouldRememberPlain(firstUsedExtras, firstResultCode, firstElapsed, voiceRetried, true)) prefs.edit().putBoolean(SttFallback.K_PLAIN, true).apply();   // the plain request works on this phone
            HeadlessTurn.rememberLanguage(this, results.get(0));
            input.setText(results.get(0));
            onSendTapped();
        } else if (SttFallback.GIVE_UP.equals(next)) {
            Toast.makeText(this, "The speech screen closed straight away. Open Voice check in Settings.", Toast.LENGTH_LONG).show();
        }
    }

    /** "Read aloud" works even when automatic speaking is switched off. */
    private void speak(String text) {
        Assistant.speaker(this).say(text, Lang.detect(text));
    }
}

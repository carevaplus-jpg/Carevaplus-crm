package com.carevaplus.jarvis;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shared colours and drawable helpers for the Jarvis look. */
final class Ui {
    private Ui() {}

    static final int BG_TOP = Color.parseColor("#04080E");
    static final int BG_BOTTOM = Color.parseColor("#0A1622");
    static final int PANEL = Color.parseColor("#0E1823");
    static final int CARD = Color.parseColor("#121E2B");
    static final int CARD_STROKE = Color.parseColor("#1F3547");
    static final int ACCENT = Color.parseColor("#29C5F6");
    static final int ACCENT_2 = Color.parseColor("#1B8FD8");
    static final int TEXT = Color.parseColor("#E8F4FA");
    static final int MUTED = Color.parseColor("#7F93A3");
    static final int OK = Color.parseColor("#3DDC97");
    static final int WARN = Color.parseColor("#FFC857");
    static final int ERROR = Color.parseColor("#FF8A80");

    static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    static GradientDrawable rounded(Context c, int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    static GradientDrawable card(Context c, int color, int stroke, float radiusDp) {
        GradientDrawable d = rounded(c, color, radiusDp);
        d.setStroke(dp(c, 1), stroke);
        return d;
    }

    /** Rounded rectangle with individual corner radii (tl, tr, br, bl) in dp. */
    static GradientDrawable corners(Context c, int color, float tl, float tr, float br, float bl) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        float a = dp(c, tl), b = dp(c, tr), e = dp(c, br), f = dp(c, bl);
        d.setCornerRadii(new float[]{a, a, b, b, e, e, f, f});
        return d;
    }

    static GradientDrawable gradient(int top, int bottom) {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, bottom});
    }

    static GradientDrawable pill(Context c, int fill, int stroke) {
        GradientDrawable d = rounded(c, fill, 100);
        if (stroke != 0) d.setStroke(dp(c, 1), stroke);
        return d;
    }

    static int badgeColor(String badge) {
        switch (badge) {
            case "FREE": return OK;
            case "FAST": return WARN;
            case "HEAVY": return Color.parseColor("#B794F6");
            case "PRIVATE": case "OFFLINE": return Color.parseColor("#63B3ED");
            case "BEST": return ACCENT;
            default: return MUTED;
        }
    }

    // ------------------------------------------------------------------ icons (Material Symbols Outlined, tinted)

    /** A thin-line vector icon tinted {@code colour}, {@code sizeDp} square. */
    static Drawable icon(Context c, int drawableRes, int colour, int sizeDp) {
        Drawable d = c.getDrawable(drawableRes).mutate();
        d.setTint(colour);
        int px = dp(c, sizeDp);
        d.setBounds(0, 0, px, px);
        return d;
    }

    /** Puts an icon before the text of {@code tv}, in the colour and roughly the size of its text. */
    static void iconText(TextView tv, int drawableRes) {
        iconText(tv, drawableRes, tv.getCurrentTextColor(), Math.round(tv.getTextSize() / tv.getResources().getDisplayMetrics().density * 1.25f));
    }

    static void iconText(TextView tv, int drawableRes, int colour, int sizeDp) {
        Context c = tv.getContext();
        tv.setCompoundDrawablesRelative(icon(c, drawableRes, colour, sizeDp), null, null, null);
        tv.setCompoundDrawablePadding(dp(c, 8));
        tv.setGravity(tv.getGravity() | Gravity.CENTER_VERTICAL);
    }

    /** Puts an icon after the text of {@code tv} (a drop-down arrow, an external-link mark). */
    static void iconTextEnd(TextView tv, int drawableRes, int colour, int sizeDp) {
        Context c = tv.getContext();
        tv.setCompoundDrawablesRelative(null, null, icon(c, drawableRes, colour, sizeDp), null);
        tv.setCompoundDrawablePadding(dp(c, 6));
        tv.setGravity(tv.getGravity() | Gravity.CENTER_VERTICAL);
    }

    /** A flat icon-only button. The description is what TalkBack reads. */
    static ImageButton iconButton(Context c, int drawableRes, int colour, int sizeDp, String description) {
        ImageButton b = new ImageButton(c);
        b.setImageDrawable(icon(c, drawableRes, colour, sizeDp));
        b.setBackground(null);
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setMinimumWidth(dp(c, 46));
        b.setMinimumHeight(dp(c, 46));
        b.setContentDescription(description);
        return b;
    }

    /** A filled circular icon-only button of {@code diameterDp}. */
    static ImageButton roundIconButton(Context c, int drawableRes, int iconColour, int fill, int diameterDp, int iconDp, String description) {
        ImageButton b = new ImageButton(c);
        b.setImageDrawable(icon(c, drawableRes, iconColour, iconDp));
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(fill);
        b.setBackground(bg);
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setContentDescription(description);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(c, diameterDp), dp(c, diameterDp)));
        return b;
    }

    /** Swaps the picture of an icon button while keeping its colour and size. */
    static void setIcon(ImageButton b, int drawableRes, int colour, int sizeDp) {
        b.setImageDrawable(icon(b.getContext(), drawableRes, colour, sizeDp));
    }
}

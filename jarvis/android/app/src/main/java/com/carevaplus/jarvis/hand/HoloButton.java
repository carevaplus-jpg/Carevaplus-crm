package com.carevaplus.jarvis.hand;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.Typeface;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** A floating hologram-style button: line icon and label in a cyan rim, floating gently, tilting toward the cursor. */
public final class HoloButton extends View {
    private static final int CYAN = 0xFF2FE6FF;
    private final float dp;
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Drawable icon;
    private final String label;
    private final ValueAnimator floatAnim = ValueAnimator.ofFloat(0f, (float) (2 * Math.PI));
    private float baseScale = 1f;
    private boolean hovered;

    /** @param iconRes a vector drawable; it is tinted cyan here */
    public HoloButton(Context c, int iconRes, String label) {
        super(c);
        this.icon = c.getDrawable(iconRes).mutate();
        icon.setTint(CYAN);
        this.label = label;
        dp = c.getResources().getDisplayMetrics().density;
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(2f * dp);
        body.setStyle(Paint.Style.FILL);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setTextSize(13 * dp);
        labelPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        setTranslationZ(8 * dp);
        setContentDescription(label);
        setCameraDistance(8000 * dp);
        // Idle float +-4 dp over 3 s.
        floatAnim.setDuration(3000);
        floatAnim.setInterpolator(new LinearInterpolator());
        floatAnim.setRepeatCount(ValueAnimator.INFINITE);
        floatAnim.addUpdateListener(a -> setTranslationY(4 * dp * (float) Math.sin((float) a.getAnimatedValue()) + restY));
        applyHover();
    }

    private float restY;

    /** Where the button rests (the float is added to this). */
    public void setRestTranslationY(float y) { restY = y; }

    /** Far mode makes the buttons bigger. */
    public void setBaseScale(float s) { baseScale = s; applyHover(); }

    public void setHovered(boolean h) {
        if (hovered == h) return;
        hovered = h;
        applyHover();
    }

    public boolean isHovered() { return hovered; }

    private void applyHover() {
        float s = baseScale * (hovered ? 1.12f : 1f);
        setScaleX(s);
        setScaleY(s);
        invalidate();
    }

    /** Tilt toward the cursor: cursorX/centreX in screen px; max 12 degrees. */
    public void tiltToward(float cursorX, float centreX, float halfWidth) {
        float t = Math.max(-1f, Math.min(1f, (cursorX - centreX) / Math.max(1f, halfWidth * 2)));
        setRotationY(12f * t);
    }

    public void clearTilt() { setRotationY(0f); }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); if (!floatAnim.isStarted()) floatAnim.start(); }
    @Override protected void onDetachedFromWindow() { floatAnim.cancel(); super.onDetachedFromWindow(); }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), pad = 3 * dp;
        rect.set(pad, pad, w - pad, h - pad);
        float r = 18 * dp;
        body.setColor(hovered ? 0xAA0B3A4A : 0x880A1E2B);
        c.drawRoundRect(rect, r, r, body);
        rim.setColor(CYAN);
        rim.setAlpha(hovered ? 255 : 170);
        c.drawRoundRect(rect, r, r, rim);
        int half = Math.round(15 * dp), cx = Math.round(w / 2f), cy = Math.round(h * 0.38f);
        icon.setBounds(cx - half, cy - half, cx + half, cy + half);
        icon.setAlpha(hovered ? 255 : 210);
        icon.draw(c);
        labelPaint.setColor(hovered ? 0xFFFFFFFF : 0xFFBFEFF8);
        c.drawText(label, w / 2f, h * 0.82f, labelPaint);
    }
}

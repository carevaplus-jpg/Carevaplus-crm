package com.carevaplus.jarvis.hand;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** The hand cursor: a cyan ring that gets a filled centre while pinched. Never takes touches. */
public final class CursorView extends View {
    private static final int CYAN = 0xFF2FE6FF;
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float baseRadius;
    private float scale = 1f;
    private boolean pressed;
    private float cx = -1000, cy = -1000;

    public CursorView(Context c) {
        super(c);
        baseRadius = 14 * c.getResources().getDisplayMetrics().density;
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(2.5f * c.getResources().getDisplayMetrics().density);
        ring.setColor(CYAN);
        fill.setColor(CYAN);
        setClickable(false);
        setFocusable(false);
    }

    /** Far mode draws the cursor 1.5x. */
    public void setScale(float s) { scale = s; invalidate(); }

    public void setPressed2(boolean p) { pressed = p; invalidate(); }

    /** Centre in this view's pixels. */
    public void moveTo(float x, float y) { cx = x; cy = y; invalidate(); }

    public float x() { return cx; }
    public float y() { return cy; }

    @Override
    public boolean onTouchEvent(android.view.MotionEvent e) { return false; }

    @Override
    protected void onDraw(Canvas c) {
        float r = baseRadius * scale;
        fill.setAlpha(pressed ? 200 : 40);
        c.drawCircle(cx, cy, r, fill);
        ring.setAlpha(255);
        c.drawCircle(cx, cy, r, ring);
        fill.setAlpha(255);
        c.drawCircle(cx, cy, r * 0.18f, fill);
    }
}

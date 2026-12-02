package com.carevaplus.jarvis;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** Camera HUD: corner brackets, a slow scan line and a pulsing "CAMERA ON" dot. */
final class HudOverlay extends View {
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scan = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ValueAnimator anim;
    private float t;   // 0..1, repeats

    HudOverlay(Context c) {
        super(c);
        line.setColor(Ui.ACCENT);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(Ui.dp(c, 3));
        line.setStrokeCap(Paint.Cap.ROUND);
        scan.setColor(Ui.ACCENT);
        scan.setStrokeWidth(Ui.dp(c, 2));
        dot.setColor(Ui.ERROR);
        label.setColor(Ui.TEXT);
        label.setTextSize(Ui.dp(c, 12));
        label.setLetterSpacing(0.15f);
        label.setFakeBoldText(true);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(4000);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(a -> { t = (float) a.getAnimatedValue(); invalidate(); });
        anim.start();
    }

    @Override public void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (anim == null) return;
        if (visibility == VISIBLE) { if (!anim.isStarted()) anim.start(); else anim.resume(); }
        else anim.pause();
    }

    @Override protected void onDetachedFromWindow() {
        if (anim != null) anim.cancel();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float m = Ui.dp(getContext(), 24), len = Ui.dp(getContext(), 36);
        float top = m + Ui.dp(getContext(), 48), bottom = h * 0.62f;
        c.drawLine(m, top, m + len, top, line);          c.drawLine(m, top, m, top + len, line);
        c.drawLine(w - m, top, w - m - len, top, line);  c.drawLine(w - m, top, w - m, top + len, line);
        c.drawLine(m, bottom, m + len, bottom, line);    c.drawLine(m, bottom, m, bottom - len, line);
        c.drawLine(w - m, bottom, w - m - len, bottom, line); c.drawLine(w - m, bottom, w - m, bottom - len, line);

        // slow scan line, fading at the turn-around
        float tri = t < 0.5f ? t * 2 : (1 - t) * 2;
        float y = top + (bottom - top) * tri;
        scan.setAlpha((int) (40 + 90 * Math.sin(Math.PI * tri)));
        c.drawLine(m + len, y, w - m - len, y, scan);

        // pulsing recording-style dot
        float pulse = (float) (0.5 + 0.5 * Math.sin(t * 2 * Math.PI * 4));
        dot.setAlpha((int) (110 + 145 * pulse));
        float tx = w / 2 + Ui.dp(getContext(), 6);
        float ty = top - Ui.dp(getContext(), 12);
        c.drawCircle(tx - Ui.dp(getContext(), 66), ty - Ui.dp(getContext(), 4), Ui.dp(getContext(), 5), dot);
        c.drawText("CAMERA ON", tx - Ui.dp(getContext(), 54), ty, label);
    }
}

package com.carevaplus.jarvis.hand;

/**
 * Pure layout maths for hand mode: where the core and the four buttons go. Buttons are placed using their
 * size with the far-mode scale and the 1.12 hover scale already applied, so they stay fully on screen and never
 * overlap. A single row is used when it fits, otherwise a 2x2 grid. Units are whatever the caller uses (px).
 */
public final class HandLayout {
    public static final float HOVER_SCALE = 1.12f;
    public static final float FAR_SCALE = 1.4f;

    /** Button centres [i][0]=x, [i][1]=y. */
    public final float[][] centres;
    /** The scaled-and-hovered button size (square) the placement allows for. */
    public final float effectiveSize;
    public final float coreCx, coreCy, coreSize;

    private HandLayout(float[][] c, float e, float cx, float cy, float s) {
        centres = c; effectiveSize = e; coreCx = cx; coreCy = cy; coreSize = s;
    }

    /**
     * @param w,h the screen size; @param size the button's unscaled size; @param margin the gap to the screen
     * edge and between buttons.
     */
    public static HandLayout compute(float w, float h, float size, boolean far, float margin, int n) {
        float e = size * (far ? FAR_SCALE : 1f) * HOVER_SCALE;
        float[][] c = new float[n][2];
        float coreCx, coreCy, coreSize;
        float rx0, rx1, ry0, ry1;                       // the region the buttons live in
        if (h >= w) {
            coreSize = Math.min(w * 0.95f, h * 0.42f);
            coreCx = w / 2f;
            coreCy = h * 0.28f;
            rx0 = margin; rx1 = w - margin;
            ry0 = Math.max(h * 0.5f, coreCy + coreSize / 2f + margin); ry1 = h - margin;
        } else {
            coreSize = Math.min(w * 0.45f, h * 0.8f);
            coreCx = w * 0.27f;
            coreCy = h / 2f;
            rx0 = Math.max(w * 0.54f, coreCx + coreSize / 2f + margin); rx1 = w - margin;
            ry0 = margin; ry1 = h - margin;
        }
        float rw = rx1 - rx0, rh = ry1 - ry0;
        boolean row = h >= w && n * e + (n - 1) * margin <= rw;
        if (row) {
            float total = n * e + (n - 1) * margin;
            float start = rx0 + (rw - total) / 2f + e / 2f;
            for (int i = 0; i < n; i++) { c[i][0] = start + i * (e + margin); c[i][1] = ry0 + rh / 2f; }
        } else {
            int cols = 2, rows = (n + 1) / 2;
            float gw = cols * e + (cols - 1) * margin, gh = rows * e + (rows - 1) * margin;
            float x0 = rx0 + (rw - gw) / 2f + e / 2f, y0 = ry0 + (rh - gh) / 2f + e / 2f;
            for (int i = 0; i < n; i++) {
                c[i][0] = x0 + (i % cols) * (e + margin);
                c[i][1] = y0 + (i / cols) * (e + margin);
            }
        }
        return new HandLayout(c, e, coreCx, coreCy, coreSize);
    }
}

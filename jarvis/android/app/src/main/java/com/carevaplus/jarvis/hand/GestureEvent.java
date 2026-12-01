package com.carevaplus.jarvis.hand;

/** A gesture result. x/y are the cursor (0..1); dx/dy are the cursor's per-frame movement. */
public final class GestureEvent {
    public static final String CURSOR = "CURSOR";
    public static final String PRESS = "PRESS";
    public static final String RELEASE = "RELEASE";
    public static final String CLICK = "CLICK";
    public static final String DRAG = "DRAG";
    public static final String SWIPE_BACK = "SWIPE_BACK";
    public static final String HAND_LOST = "HAND_LOST";

    public final String type;
    public final float x, y, dx, dy;

    public GestureEvent(String type, float x, float y, float dx, float dy) {
        this.type = type;
        this.x = x;
        this.y = y;
        this.dx = dx;
        this.dy = dy;
    }

    @Override
    public String toString() {
        return type + "(" + x + "," + y + " d=" + dx + "," + dy + ")";
    }
}

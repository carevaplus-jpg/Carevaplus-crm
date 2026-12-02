package com.carevaplus.jarvis;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;

/** Whether one of Jarvis's screens is on screen right now (resumed). Main thread only. */
public final class AppVisibility {
    private AppVisibility() {}

    private static boolean registered;
    private static int resumed;

    /** Starts tracking. Safe to call many times; call it early (activity onCreate, service onCreate). */
    public static void init(Context c) {
        if (registered) return;
        registered = true;
        ((Application) c.getApplicationContext()).registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityResumed(Activity a) { resumed++; }
            @Override public void onActivityPaused(Activity a) { resumed = Math.max(0, resumed - 1); }
            @Override public void onActivityCreated(Activity a, Bundle b) { }
            @Override public void onActivityStarted(Activity a) { }
            @Override public void onActivityStopped(Activity a) { }
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
            @Override public void onActivityDestroyed(Activity a) { }
        });
    }

    /** True while a Jarvis screen is visible and in front (not when the screen is off or another app is on top). */
    public static boolean foreground() { return resumed > 0; }
}

package com.carevaplus.jarvis;

import android.app.Application;

/** Starts tracking which Jarvis screen is in front, so every activity counts (not just the chat and settings). */
public final class JarvisApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        AppVisibility.init(this);
    }
}

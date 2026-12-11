package com.tj.linkmeter;

import android.app.Application;

/** Only here so that the crash note is in place before anything else runs, in every process of the app. */
public final class LinkMeterApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        CrashNote.install(this);
    }

    /** The tablet has 2 GB and an app heap of 128 MB: when Android asks apps to give memory back, the picture cache is the first thing to give. */
    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        Thumbs.trim(level);
    }
}

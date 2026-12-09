package com.tj.linkmeter;

import android.app.Application;

/** Only here so that the crash note is in place before anything else runs, in every process of the app. */
public final class LinkMeterApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        CrashNote.install(this);
    }
}

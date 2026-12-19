package com.tj.linkmeter;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Phone only (round 54, docs/TIKLIVE_WAKE.md): the action "tiklive_wake". Asks the user's TikLive app, on this same phone, to start its
 * helper (TikLive's WakeReceiver) and returns TikLive's answer as a sentence. One explicit broadcast, sent only when the tablet asks
 * (TikLive opened there and could not reach its helper): nothing runs here otherwise, so it costs the phone nothing.
 */
final class TikLiveWake {
    private TikLiveWake() {}

    /**
     * How long to wait for TikLive's answer: its receiver only starts a service (well under a second), but a cold start of a stopped
     * TikLive on a dozing phone takes longer, and Android's foreground broadcast queue allows 10 s.
     */
    private static final long ANSWER_MS = 9000L;

    /** On a worker thread (the request's): the answer arrives on the main thread and is waited for here. */
    static String ask(Context c) throws IOException {
        Context app = c.getApplicationContext();
        try {
            app.getPackageManager().getPackageInfo(TikLiveWakeRules.PACKAGE, 0);
        } catch (PackageManager.NameNotFoundException e) {
            throw new Actions.NotDone("TikLive is not installed on the phone.");
        }
        Intent i = new Intent(TikLiveWakeRules.ACTION)
                .setComponent(new ComponentName(TikLiveWakeRules.PACKAGE, TikLiveWakeRules.RECEIVER))
                // TikLive may be in the "stopped" state (never opened since it was installed or force-stopped): reach it anyway, at once.
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES | Intent.FLAG_RECEIVER_FOREGROUND);
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<String> answer = new AtomicReference<>(TikLiveWakeRules.NO_ANSWER);
        try {
            app.sendOrderedBroadcast(i, null, new BroadcastReceiver() {
                @Override
                public void onReceive(Context ctx, Intent in) {
                    String d = getResultData();
                    answer.set(d == null ? TikLiveWakeRules.NO_ANSWER : d);
                    done.countDown();
                }
            }, null, 0, TikLiveWakeRules.NO_ANSWER, null);
        } catch (RuntimeException e) {
            throw new Actions.NotDone("LinkMeter could not reach TikLive on the phone (" + e + ").");
        }
        boolean answered = false;
        try {
            answered = done.await(ANSWER_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        // No answer at all in time is "slow", not "missing": a missing receiver still answers, with the initial data.
        TikLiveWakeRules.Said s = TikLiveWakeRules.said(answered ? answer.get() : TikLiveWakeRules.TIMEOUT);
        if (!s.ok) {
            throw new Actions.NotDone(s.text);
        }
        return s.text;
    }
}

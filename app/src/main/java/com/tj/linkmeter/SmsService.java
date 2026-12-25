package com.tj.linkmeter;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;

/** Phone only: the one set of Texts objects in this process (the tablet's record of what it sent, the staging area, the API) and the entry point for /sms/* requests. */
final class SmsService {
    private SmsService() {}

    private static SmsOutbox outbox;
    private static SmsApi api;
    private static SmsBackend backend;
    /** Round 56: is the tablet using Texts? Everything of Texts on the phone sleeps 90 s after its last request (see TextsIdle). */
    private static final TextsIdle IDLE = new TextsIdle();
    private static Handler idleHandler;
    private static final Runnable LOOK = SmsService::idleLook;
    /**
     * Round 58 (audit P1): the look is ALSO a non-waking alarm. A Handler delay counts only the time the phone is awake, so after the tablet
     * left, a phone that suspends kept the observers and the chats' listener (every notification of every app) for "90 s of awake time",
     * which can be hours. A non-waking ELAPSED_REALTIME alarm wakes nothing: it goes off when the phone is next awake after the 90 s and
     * Android delivers it (in Doze, at a maintenance window). Setting it again replaces the earlier one (the same listener).
     */
    private static Context alarmCtx;
    private static final android.app.AlarmManager.OnAlarmListener LOOK_ALARM = SmsService::idleLook;

    /** The one reader of the phone's texts and contacts: Texts and Calls both use it (one set of observers, one list of contact names). */
    static synchronized SmsBackend backend(Context c) {
        if (backend == null) {
            backend = new SmsBackend(c.getApplicationContext());
        }
        return backend;
    }

    /** The phone's service was stopped: the observers of the texts and contacts go (the next request brings them back). Starts nothing. */
    static synchronized void sleep() {
        if (backend != null) {
            backend.sleep();
        }
    }

    /** The record of the texts the tablet sent (in the app's private files). */
    static synchronized SmsOutbox outbox(Context c) throws IOException {
        if (outbox == null) {
            outbox = new SmsOutbox(new File(c.getApplicationContext().getFilesDir(), "sms"), System::currentTimeMillis);
        }
        return outbox;
    }

    private static synchronized SmsApi api(Context c) throws IOException {
        if (api == null) {
            Context app = c.getApplicationContext();
            ChatHub chats = ChatHub.get(app);
            api = new SmsApi(backend(app), chats, outbox(app), new SmsStaging(new File(app.getCacheDir(), "sms-staging"), System::currentTimeMillis),
                    System::currentTimeMillis);
            final SmsApi a = api;
            chats.setChangeListener(a::bumpNews);
        }
        return api;
    }

    /** Answers every /sms/* request (see SmsApi). The caller has already checked that the other device is paired. */
    static void serve(Context c, Http.Req r, OutputStream out) throws IOException {
        // review R4: the tablet's background look ("bg=1", the number on its Texts button) is not use: it wakes nothing of Texts.
        // review R13: a picture or file being downloaded is not counted either (a tablet that vanished mid-answer would hold Texts
        // awake until the connection timed out); the Texts tab that asked for it keeps Texts awake by its own requests.
        boolean quiet = r.query != null && "1".equals(r.query.get("bg"));
        boolean counted = !quiet && !"/sms/part".equals(r.path);
        boolean woke = counted && IDLE.begin(android.os.SystemClock.elapsedRealtime());
        if (quiet) {
            SmsStore.QUIET.set(Boolean.TRUE);
        }
        try {
            if (counted && alarmCtx == null) {
                alarmCtx = c.getApplicationContext();
            }
            if (woke) {
                OtpSms.visit(c); // round 68: the code texts Android 17 hides (one look, on its own thread; mostly it is a field that says "done")
            }
            SmsHttp.serve(api(c), r, out);
        } finally {
            if (quiet) {
                SmsStore.QUIET.remove();
            }
            if (counted) {
                IDLE.end(android.os.SystemClock.elapsedRealtime());
                scheduleIdleLook();
            }
        }
    }

    /** Is the tablet using Texts now (a request in the last 90 s)? The chats' listener asks when Android binds it. */
    static boolean textsAwake() {
        return IDLE.awake();
    }

    /** Review R5: every request's end moves the one pending look to IDLE_MS from now (no flag that a look in progress could leave stale). */
    private static synchronized void scheduleIdleLook() {
        if (idleHandler == null) {
            idleHandler = new Handler(Looper.getMainLooper());
        }
        idleHandler.removeCallbacks(LOOK);
        idleHandler.postDelayed(LOOK, TextsIdle.IDLE_MS);
        lookAlarm(TextsIdle.IDLE_MS);
    }

    private static synchronized void cancelLooks() {
        if (idleHandler != null) {
            idleHandler.removeCallbacks(LOOK);
        }
        Context c = alarmCtx;
        if (c != null) {
            try {
                c.getSystemService(android.app.AlarmManager.class).cancel(LOOK_ALARM);
            } catch (RuntimeException ignored) {
                // nothing set
            }
        }
    }

    /** Round 58 (P1): the same look as a non-waking alarm (the Handler stays: it is the one that runs on a phone that does not sleep). */
    private static void lookAlarm(long inMs) {
        Context c = alarmCtx;
        if (c == null) {
            return;
        }
        try {
            android.app.AlarmManager am = c.getSystemService(android.app.AlarmManager.class);
            am.set(android.app.AlarmManager.ELAPSED_REALTIME, android.os.SystemClock.elapsedRealtime() + inMs, "linkmeter:texts-idle", LOOK_ALARM,
                    idleHandler);
        } catch (RuntimeException ignored) {
            // the Handler's look still comes
        }
    }

    /** One look: still in use (look again later), or idle (the observers, their thread and the chats' listener go to sleep). */
    private static void idleLook() {
        long next;
        synchronized (IDLE) {
            next = IDLE.look(android.os.SystemClock.elapsedRealtime());
            if (next < 0) {
                cancelLooks(); // round 58 (P1): the Handler's or the alarm's look, whichever did not run this one
                sleep(); // the observers of the texts and contacts and their thread
                ChatHub h = ChatHub.peek();
                if (h != null) {
                    h.rest(); // the chats' memory goes; the listener stays (round 71: a message is only in its notification)
                }
            }
        }
        if (next > 0) {
            synchronized (SmsService.class) {
                idleHandler.removeCallbacks(LOOK);
                idleHandler.postDelayed(LOOK, next); // still in use: look again then (a newer request's end may move it)
                lookAlarm(next);
            }
        }
    }
}

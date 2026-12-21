package com.tj.linkmeter;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * Tablet (round 58, audit T1): keeps LinkMeter's process up while a job another app asked for runs (the Launcher's pocket return, TikLive's
 * phone wake; up to about five minutes). Those jobs run on a thread after the provider call has returned, so with the Launcher or TikLive in
 * front LinkMeter's process was "cached", the first one Android 10 Go's low-memory killer ends, and a job could stop half way. A short
 * foreground service raises the process while a job runs, and only then; it ends with the last job. No new behaviour: the jobs are the same.
 * Where Android refuses a foreground service from the background (Android 12 and later, i.e. never on the tablet), the job runs as before.
 */
public final class JobKeeper extends Service {
    private static final String CHANNEL = "jobs";
    private static final int NOTE_ID = 58; // its own number: no other notification of the app uses it
    private static final Object LOCK = new Object();
    private static int holds;
    private static JobKeeper live;
    /** Review R6: the newest start of this service; {@link #release} stops only that one, so a job that started meanwhile keeps it. */
    private volatile int lastStart;

    /** A job starts: the process is held up until {@link #release} has been called as often. Any thread. */
    static void hold(Context c) {
        Context app = c.getApplicationContext();
        synchronized (LOCK) {
            holds++;
            if (holds > 1) {
                return; // already held up
            }
        }
        try {
            Intent i = new Intent(app, JobKeeper.class);
            if (Build.VERSION.SDK_INT >= 26) {
                app.startForegroundService(i);
            } else {
                app.startService(i);
            }
        } catch (RuntimeException e) {
            // refused (a background start on a newer Android): the job runs as it always did
        }
    }

    /** A job ended (call once per {@link #hold}, in a finally). Any thread. */
    static void release() {
        JobKeeper s;
        synchronized (LOCK) {
            if (holds > 0) {
                holds--;
            }
            if (holds > 0) {
                return;
            }
            s = live;
        }
        if (s != null) {
            // a service not created yet stops itself in onStartCommand, after its startForeground (Android requires that call); review R6: a
            // start asked for since (a new job) makes this id old, so the service stays for it
            s.stopSelfResult(s.lastStart);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Short tasks", NotificationManager.IMPORTANCE_MIN));
            Notification n = new Notification.Builder(this, CHANNEL)
                    .setSmallIcon(R.drawable.ic_launcher)
                    .setContentTitle("LinkMeter is finishing a task")
                    .setContentText("For another app (the Launcher or TikLive). It ends by itself.")
                    .setOngoing(true)
                    .build();
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTE_ID, n);
            }
        } catch (RuntimeException e) {
            // Android said no: the job goes on without it
        }
        lastStart = startId;
        boolean stop;
        synchronized (LOCK) {
            live = this;
            stop = holds <= 0;
        }
        if (stop) {
            stopSelfResult(startId); // every job ended before this service came up
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        synchronized (LOCK) {
            if (live == this) {
                live = null;
            }
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }
}

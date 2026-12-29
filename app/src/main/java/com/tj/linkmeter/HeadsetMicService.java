package com.tj.linkmeter;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import java.util.List;

/**
 * Tablet only (Settings > This tablet > "Keep the headset mic on"). Keeps the Bluetooth headset in its call mode (SCO), the mode that
 * has the microphone. Apps that record on their own (Gboard's voice typing, WhatsApp voice messages) take the tablet's built-in mic
 * unless that mode is already up; with it up, Android 10 sends every app's recording to the headset. Costs: the headset sounds like a
 * phone call while it is on (A2DP music quality is gone), and some headsets do not allow it without a call. Not every tablet obeys
 * (the status says what Android answered). It is a foreground service so the route holds while another app is in front.
 * Android 12 and later: setCommunicationDevice(headset) instead of startBluetoothSco.
 *
 * <p>Round 55 (docs/POWER_REVIEW_R55_TABLET.md, T2): the call mode RESTS while the tablet's screen is off: two minutes after the screen went off,
 * if no app is recording, it is let go (the headset and both radios are no longer busy with a voice link all night), and it is asked for again
 * the moment the screen comes on. An app that records with the screen off keeps it. The decisions are {@link HeadsetMicRules}.
 */
public final class HeadsetMicService extends Service {
    private static final String CHANNEL = "headset_mic";
    private static final int NOTE_ID = 10; // not 9 (round 35, audit G1): ActivityVpn has 9, and one replaced the other's notification when both ran
    private static final String ACTION_OFF = "com.tj.linkmeter.HEADSET_MIC_OFF";

    private static volatile boolean running;
    private static volatile String status = "off";

    static boolean running() {
        return running;
    }

    /** What the Settings card shows. */
    static String status() {
        return status;
    }

    /** Starts or stops the service to match the setting (call after the setting changes, at boot and after an update). */
    static void sync(Context c) {
        Context app = c.getApplicationContext();
        try {
            if (Cfg.headsetMic(app)) {
                app.startForegroundService(new Intent(app, HeadsetMicService.class));
            } else if (running) {
                app.stopService(new Intent(app, HeadsetMicService.class));
            }
        } catch (RuntimeException e) {
            status = "Android would not start it: " + e.getMessage();
        }
    }

    private final Handler h = new Handler(Looper.getMainLooper());
    private AudioManager am;
    private int tries;
    /**
     * Pre-release review R1 (round 55): Android 10 counts our {@code startBluetoothSco()} calls and keeps the call mode until each has its stop
     * ({@link HeadsetMicRules#stopsBeforeStart}). Starts not yet stopped (at most one), and whether Android last said the call mode is up.
     * Main thread only.
     */
    private int scoStarts;
    private boolean scoConnected;
    /** Round 55 (T2): the call mode was let go because the tablet's screen is off ({@link HeadsetMicRules}); main thread only. */
    private boolean resting;
    private AlarmManager alarms;
    private boolean lookSet;
    /** Looks of this dark period that found something recording (HeadsetMicRules.nextLookMs): the wait between looks grows with it. */
    private int looksSoFar;
    /**
     * The look while the screen is off. An alarm, not a Handler: with the screen off the processor sleeps and a Handler's wait does not count
     * that time, so the two minutes could become hours; this alarm wakes the tablet once to let go of the call mode.
     */
    private final AlarmManager.OnAlarmListener restLook = this::restLook;

    private final Runnable engage = this::engage;

    /** Six seconds after the ask: if the headset has not switched to its call mode by then, wait for it (cancelled when the service ends or asks again). */
    private final Runnable scoCheck = () -> {
        // Round 75 (F23): Android 10's isBluetoothScoOn() only repeats the setBluetoothScoOn(true) of our own ask, so it was always "on" here
        if (!running || !HeadsetMicRules.mayAsk(Cfg.headsetMic(this), resting)) {
            return;
        }
        if (callModeUp()) {
            status = "on: the headset mic is the tablet's mic";
        } else {
            waitForHeadset("the headset did not switch to its call mode");
        }
    };

    /** Is the call mode really up: what Android last announced to us, or its last announcement of all (kept for whoever asks: it was up before our ask). */
    private boolean callModeUp() {
        if (scoConnected) {
            return true;
        }
        try {
            Intent last = registerReceiver(null, new IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED));
            return last != null && last.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, -1) == AudioManager.SCO_AUDIO_STATE_CONNECTED;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private final BroadcastReceiver watch = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                screenOff();
                return;
            }
            if (Intent.ACTION_SCREEN_ON.equals(a)) {
                screenOn();
                return;
            }
            if (AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED.equals(a)) {
                int st = i.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, -1);
                if (st == AudioManager.SCO_AUDIO_STATE_CONNECTED) {
                    scoConnected = true;
                } else if (st == AudioManager.SCO_AUDIO_STATE_DISCONNECTED) {
                    scoConnected = false;
                }
            }
            if (!HeadsetMicRules.headsetEventCounts(resting)) {
                return; // round 55 (T2): resting; the call mode that just dropped is the rest itself, and a headset coming in waits for the screen
            }
            if (AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED.equals(a)) {
                int s = i.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, -1);
                if (s == AudioManager.SCO_AUDIO_STATE_CONNECTED) {
                    tries = 0;
                    status = "on: the headset mic is the tablet's mic";
                } else if (s == AudioManager.SCO_AUDIO_STATE_DISCONNECTED && Cfg.headsetMic(HeadsetMicService.this)) {
                    if (i.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_PREVIOUS_STATE, -1) == AudioManager.SCO_AUDIO_STATE_CONNECTED) {
                        status = "the headset let go of the call mode; trying again";
                        again(3000);
                    } else {
                        // The ask for the call mode itself got nothing (no headset connected, or it refused): Android says "disconnected" at once, and
                        // asking again every 3 seconds for ever would keep the tablet's Bluetooth busy for nothing. The slow wait instead (5 s, 10 s ...
                        // up to a minute); a headset that is switched on later comes in through ACL_CONNECTED below, at once.
                        waitForHeadset("no Bluetooth headset is in its call mode");
                    }
                }
            } else if (android.bluetooth.BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED.equals(a)) {
                if (i.getIntExtra(android.bluetooth.BluetoothProfile.EXTRA_STATE, -1) == android.bluetooth.BluetoothProfile.STATE_CONNECTED) {
                    tries = 0;
                    again(1500);
                }
            } else if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(a)) {
                tries = 0;
                again(2500); // the headset has just come in range or been switched on
            }
        }
    };

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        IntentFilter f = new IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED);
        f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        f.addAction(android.bluetooth.BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED); // the headset's call profile came up (round 36)
        f.addAction(Intent.ACTION_SCREEN_OFF); // round 55 (T2): the rest while the screen is off
        f.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(watch, f);
        alarms = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
    }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        startInForeground();
        if (i != null && ACTION_OFF.equals(i.getAction())) {
            Cfg.setHeadsetMic(this, false);
            stopSelf();
            return START_NOT_STICKY;
        }
        status = "starting…";
        tries = 0;
        resting = false; // a (re)start asks for the call mode at once; with the screen off the rest comes again after its two minutes
        cancelLook();
        looksSoFar = 0;
        again(0);
        if (!interactive()) {
            setLook(HeadsetMicRules.REST_AFTER_MS);
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        h.removeCallbacks(engage);
        h.removeCallbacks(scoCheck);
        cancelLook();
        try {
            unregisterReceiver(watch);
        } catch (RuntimeException ignored) {
            // not registered
        }
        release();
        status = "off";
        super.onDestroy();
    }

    private void again(long ms) {
        h.removeCallbacks(engage);
        h.removeCallbacks(scoCheck);
        h.postDelayed(engage, ms);
    }

    private void engage() {
        if (!HeadsetMicRules.mayAsk(Cfg.headsetMic(this), resting)) {
            return; // switched off, or resting while the tablet's screen is off (round 55, T2)
        }
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                AudioDeviceInfo found = null;
                for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) {
                    if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || d.getType() == AudioDeviceInfo.TYPE_BLE_HEADSET) {
                        found = d;
                        break;
                    }
                }
                if (found == null) {
                    waitForHeadset("no Bluetooth headset is connected to this tablet");
                    return;
                }
                boolean ok = am.setCommunicationDevice(found);
                status = ok ? "on: the headset mic is the tablet's mic" : "Android refused the headset (" + found.getProductName() + ")";
                return;
            }
            if (!am.isBluetoothScoAvailableOffCall()) {
                status = "this tablet does not allow the headset's call mode outside a call";
                return;
            }
            int stops = HeadsetMicRules.stopsBeforeStart(scoStarts, scoConnected);
            if (stops == HeadsetMicRules.SKIP_START) {
                am.setBluetoothScoOn(true);
                status = "on: the headset mic is the tablet's mic";
                return; // review R1: the call mode is up from our own start; a second start would need a second stop on Android 10
            }
            for (int k = 0; k < stops; k++) {
                am.stopBluetoothSco(); // review R1: our earlier start got nothing; balance it before asking again
            }
            scoStarts = 0;
            am.setBluetoothScoOn(true);
            am.startBluetoothSco();
            scoStarts = 1;
            status = "asking the headset…";
            h.removeCallbacks(scoCheck);
            h.postDelayed(scoCheck, 6000);
        } catch (RuntimeException e) {
            status = "failed: " + e;
        }
    }

    /** Not connected or not answering: try again now and then (a headset switched on later is also seen through ACL_CONNECTED). */
    private void waitForHeadset(String why) {
        tries++;
        if (tries > 3 && !headsetConnected()) {
            // no headset is connected at all (round 36, audit R3-B4): asking every minute all day woke the tablet's Bluetooth for nothing.
            // A headset that connects later comes in through ACL_CONNECTED or the headset profile's own "connected", at once.
            h.removeCallbacks(engage);
            status = why + "; waiting for a headset to connect";
            return;
        }
        status = why + "; will keep trying";
        again(Math.min(60000, 5000L * tries));
    }

    /** True when a headset's call profile is connected, or when it cannot be told (then the slow retries go on as before). */
    private static boolean headsetConnected() {
        try {
            android.bluetooth.BluetoothAdapter ad = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            if (ad == null) {
                return false;
            }
            return ad.getProfileConnectionState(android.bluetooth.BluetoothProfile.HEADSET) == android.bluetooth.BluetoothProfile.STATE_CONNECTED;
        } catch (RuntimeException e) {
            return true;
        }
    }

    // ------------------------------------------------------------------ round 55 (T2): resting while the tablet's screen is off

    private void screenOff() {
        if (!running || !Cfg.headsetMic(this)) {
            return;
        }
        looksSoFar = 0;
        setLook(HeadsetMicRules.REST_AFTER_MS);
    }

    private void screenOn() {
        cancelLook();
        looksSoFar = 0;
        if (HeadsetMicRules.askOnScreenOn(Cfg.headsetMic(this), resting)) {
            resting = false;
            tries = 0;
            status = "the screen is on: asking the headset again…";
            again(0);
        }
    }

    /** The look while the screen is off: let go of the call mode when nothing records, else look again in a minute. */
    private void restLook() {
        lookSet = false;
        if (!running || resting || !Cfg.headsetMic(this)) {
            return;
        }
        boolean on = interactive();
        boolean rest = HeadsetMicRules.restNow(on, recording());
        if (rest) {
            resting = true;
            h.removeCallbacks(engage);
            h.removeCallbacks(scoCheck);
            release();
            status = HeadsetMicRules.RESTING_WORDS;
        }
        long next = HeadsetMicRules.nextLookMs(on, rest, looksSoFar);
        if (next > 0) {
            looksSoFar++;
            setLook(next);
        }
    }

    private void setLook(long ms) {
        cancelLook();
        try {
            if (alarms != null) {
                alarms.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + ms, "linkmeter:headset-rest", restLook, h);
                lookSet = true;
            }
        } catch (RuntimeException e) {
            lookSet = false; // no alarm: the call mode simply stays up, as before round 55
        }
    }

    private void cancelLook() {
        if (!lookSet) {
            return;
        }
        lookSet = false;
        try {
            alarms.cancel(restLook);
        } catch (RuntimeException ignored) {
            // it had gone off
        }
    }

    /** Does an app record now? null when Android will not say (then the call mode stays: {@link HeadsetMicRules#restNow}). */
    private Boolean recording() {
        try {
            List<AudioRecordingConfiguration> l = am.getActiveRecordingConfigurations();
            if (l == null) {
                return false;
            }
            for (AudioRecordingConfiguration r : l) {
                // round 58 (audit T3): a recorder Android has silenced (an app left it open in the background) hears nothing: it does not keep
                // the headset's call mode up all night
                if (Build.VERSION.SDK_INT < 29 || !r.isClientSilenced()) {
                    return true;
                }
            }
            return false;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Is the tablet's screen on? Unknown counts as on (no rest). */
    private boolean interactive() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (RuntimeException e) {
            return true;
        }
    }

    private void release() {
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                am.clearCommunicationDevice();
            } else {
                int stops = HeadsetMicRules.stopsOnRelease(scoStarts);
                scoStarts = 0;
                scoConnected = false;
                for (int k = 0; k < stops; k++) {
                    am.stopBluetoothSco(); // review R1: one stop for every start, or Android 10 keeps the call mode up
                }
                am.setBluetoothScoOn(false);
            }
        } catch (RuntimeException ignored) {
            // nothing to let go
        }
    }

    private void startInForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Headset mic", NotificationManager.IMPORTANCE_MIN));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent off = PendingIntent.getService(this, 3, new Intent(this, HeadsetMicService.class).setAction(ACTION_OFF),
                PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("Headset mic is on")
                .setContentText("Apps record from the Bluetooth headset. Music sounds like a call meanwhile.")
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_launcher),
                        "Turn off", off).build())
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTE_ID, n);
            }
        } catch (RuntimeException e) {
            // Android 12+ may refuse a foreground start from the background: end quietly instead of crashing the app (round 36, audit
            // R3-B8, as the two VPN services since round 35). Android 10 (the tablet) never refuses it.
            stopSelf();
        }
    }
}

package com.tj.linkmeter;

import android.Manifest;
import android.app.AppOpsManager;
import android.content.Context;
import android.os.Build;
import android.os.Process;
import java.io.IOException;

/** Phone only, round 68: lets LinkMeter read the code texts that Android 17 keeps from apps for three hours. What is done when: {@link OtpSmsRules}. */
final class OtpSms {
    private static final OtpSmsRules RULES = new OtpSmsRules(Build.VERSION.SDK_INT);

    private OtpSms() {}

    /**
     * The tablet starts using Texts (its first request after a rest). Returns at once: the look runs on a thread of its own, because a
     * command through Shizuku is waited for. When the switch went on, the tablet is told that there is news and reads its list again.
     */
    static void visit(Context c) {
        final Context app = c.getApplicationContext();
        if (RULES.settled() || !Cfg.textsOn(app) || !SmsAccess.has(app, Manifest.permission.READ_SMS) || !RULES.begin()) {
            return;
        }
        try {
            new Thread(() -> {
                if (RULES.look(phone(app))) {
                    SmsService.backend(app).readAgain();
                }
            }, "linkmeter-code-texts").start();
        } catch (OutOfMemoryError noThread) {
            RULES.notLooked(); // the texts are worth more than this look: the request goes on
        }
    }

    /** For a phone that is being set up (see {@link SmsAccess#grant}). Never throws: texts work without it. */
    static void allow(Context c) {
        if (!OtpSmsRules.applies(Build.VERSION.SDK_INT)) {
            return;
        }
        OtpSmsRules.Phone p = phone(c.getApplicationContext());
        if (p.now() == OtpSmsRules.Switch.NOT_ALLOWED) {
            p.allow();
        }
    }

    private static OtpSmsRules.Phone phone(final Context app) {
        return new OtpSmsRules.Phone() {
            @Override
            public OtpSmsRules.Switch now() {
                try {
                    int mode = app.getSystemService(AppOpsManager.class).unsafeCheckOpNoThrow(OtpSmsRules.OP, Process.myUid(), app.getPackageName());
                    return mode == AppOpsManager.MODE_ALLOWED ? OtpSmsRules.Switch.ALLOWED : OtpSmsRules.Switch.NOT_ALLOWED;
                } catch (RuntimeException e) {
                    return OtpSmsRules.Switch.NONE; // Android does not know the name (an older version, or a phone maker took it out)
                }
            }

            @Override
            public boolean shizukuReady() {
                return Priv.ready();
            }

            @Override
            public boolean allow() {
                try {
                    Priv.Result r = Priv.run(OtpSmsRules.command(app.getPackageName()), 15);
                    return !r.timedOut && r.rc >= 0; // without its "[rc=" line it was cut off (Shizuku stopped in the middle): not an answer
                } catch (IOException | RuntimeException e) {
                    return false; // Shizuku went away
                }
            }
        };
    }
}

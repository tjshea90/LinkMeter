package com.tj.linkmeter;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import javax.crypto.SecretKey;

/**
 * The "Activity Log" card: one made by each of {@link PhoneTab} and {@link SettingsTab} (never both in the same
 * process, since a device is either role). A visible master switch, never hidden (the user's own words: "a
 * password I make"; docs/plan/progress/network-activity-log.md records why it was redesigned this way), that can
 * only be turned on once a password has been made for this feature, and a password gate (this feature's own
 * password, never the device's screen lock, see {@link ActivityCrypto}/{@link ActivityLock}) on turning it on OR
 * off, on changing the password, and on erasing it.
 *
 * <p>The master switch always gets the plain domain/app/time rows, from network-level capture ({@link ActivityVpn}),
 * regardless of browser or mode. A second, independent toggle ({@link Cfg#activityTitlesWanted}) opts into also
 * recording a page's own title and full address, best-effort, via a browser-reading Accessibility Service ({@link
 * ActivityTitleAccess}/{@link BrowserPageInfo}) that stays off until the user switches it on in Android's own
 * Accessibility settings too — never silently, same rule as everything else this card gates.
 */
final class ActivityLogCard {
    /** A password shorter than this is refused outright (it is a local vault's own password, not an account's: kept simple). */
    private static final int MIN_LEN = 4;
    /** Shared for the process's lifetime so a glance at another tab does not ask for the password again and again. */
    private static final ActivityLock LOCK = new ActivityLock();

    /** The card (or the whole app) went out of sight: from now on the short while runs in which no password is asked for again. */
    static void screenLeft() {
        LOCK.left(SystemClock.elapsedRealtime());
    }

    /** The card (or an open viewer) is back in sight: true when it was away for too long, and the password is needed again. */
    static boolean expired() {
        return LOCK.needsUnlock(SystemClock.elapsedRealtime());
    }

    private final MainActivity act;
    final LinearLayout view;
    private final Ui.Toggle toggle;
    private final TextView state;
    /** Phone role only (null on the tablet): leave the tablet's Fast Wi-Fi out of this phone's log. */
    private final Ui.Toggle skipToggle;
    private final TextView skipHint;
    private final Ui.Toggle titlesToggle;
    private final TextView titlesHint;
    private final Button changeBtn;
    private final Button resetBtn;
    private final Button resumeBtn;
    private final Button viewBtn;
    private final Button eraseBtn;

    ActivityLogCard(MainActivity act) {
        this.act = act;
        view = Ui.card(act, "Activity Log",
                "Keeps your own log, on this device, of the sites it visits: the domain and which app, not full pages or pictures. "
                        + "Works the same under any browser or mode, including private/incognito, because it watches the network itself "
                        + "rather than any one browser. Off until you make a password here; that password — not this device's screen "
                        + "lock — is needed to turn it on or off, or to see what was logged. Optionally, with a supported browser "
                        + "(Chrome works best) and Android's own Accessibility turned on for it, it can also record the page's title "
                        + "and full address, not just the domain — below, once a password is made.");
        toggle = new Ui.Toggle(act, "Keep an Activity Log on this device", "", Cfg.activityLogOn(act), (b, want) -> onToggle(want));
        view.addView(toggle.view, Ui.lp(act, 6));
        state = Ui.hint(act, "");
        view.addView(state, Ui.lp(act, 4));
        if (Cfg.PHONE.equals(Cfg.mode(act))) {
            skipToggle = new Ui.Toggle(act, "Leave the tablet's Fast Wi-Fi out of this log", "", Cfg.activityLogSkipSelf(act),
                    (b, want) -> onSkipToggle(want));
            view.addView(skipToggle.view, Ui.lp(act, 6));
            skipHint = Ui.hint(act, "");
            view.addView(skipHint, Ui.lp(act, 4));
        } else {
            skipToggle = null;
            skipHint = null;
        }
        titlesToggle = new Ui.Toggle(act, "Also capture page titles and full URLs (Chrome, best effort)", "",
                Cfg.activityTitlesWanted(act), (b, want) -> onTitlesToggle(want));
        view.addView(titlesToggle.view, Ui.lp(act, 6));
        titlesHint = Ui.hint(act, "");
        view.addView(titlesHint, Ui.lp(act, 4));
        resumeBtn = Ui.quiet(act, "Resume with your password", v -> resume());
        view.addView(resumeBtn, Ui.lp(act, 8));
        viewBtn = Ui.quiet(act, "View the log", v -> viewLog());
        view.addView(viewBtn, Ui.lp(act, 8));
        changeBtn = Ui.quiet(act, "Change the password", v -> changePassword());
        view.addView(changeBtn, Ui.lp(act, 8));
        eraseBtn = Ui.quiet(act, "Erase the log (keep it on)", v -> eraseLog());
        view.addView(eraseBtn, Ui.lp(act, 8));
        resetBtn = Ui.danger(act, "Turn off and erase the log", v -> resetAll());
        view.addView(resetBtn, Ui.lp(act, 4));
        paint();
    }

    /** Called when the tab holding this card is shown again: the VPN consent question (if any) is answered on its
     * own screen, and the service may have changed state since this card was last painted. */
    void refresh() {
        paint();
    }

    private void paint() {
        boolean passwordSet = Cfg.activityPasswordSet(act);
        boolean on = Cfg.activityLogOn(act);
        boolean needsResume = on && ActivityVpn.needsKeyAgain(act);
        toggle.show(on, (b, want) -> onToggle(want));
        state.setText(!passwordSet ? "No password yet: make one below to turn this on."
                : needsResume ? "On, but needs your password again (LinkMeter was restarted): nothing is being recorded until then."
                : on ? "On for this device." : "Off. Nothing is recorded, and nothing runs, while it is off.");
        resumeBtn.setVisibility(needsResume ? View.VISIBLE : View.GONE);
        viewBtn.setVisibility(passwordSet ? View.VISIBLE : View.GONE);
        changeBtn.setVisibility(passwordSet ? View.VISIBLE : View.GONE);
        eraseBtn.setVisibility(passwordSet ? View.VISIBLE : View.GONE);
        resetBtn.setVisibility(passwordSet ? View.VISIBLE : View.GONE);

        if (skipToggle != null) {
            boolean skip = Cfg.activityLogSkipSelf(act);
            skipToggle.show(skip, (b, want) -> onSkipToggle(want));
            skipToggle.view.setVisibility(passwordSet ? View.VISIBLE : View.GONE);
            skipHint.setVisibility(passwordSet ? View.VISIBLE : View.GONE);
            skipHint.setText(!skip ? "Off: what the tablet visits over Fast Wi-Fi is recorded here too (under LinkMeter). This phone then "
                    + "handles all of that traffic twice, which costs battery."
                    : ActivityVpn.lockdown ? "Not applied: \u201cBlock connections without VPN\u201d is on for LinkMeter, and leaving its "
                            + "traffic out would cut it off."
                    : "On: only this phone's own apps are recorded. What the tablet visits over Fast Wi-Fi is not recorded anywhere.");
        }

        boolean titlesWanted = Cfg.activityTitlesWanted(act);
        titlesToggle.show(titlesWanted, (b, want) -> onTitlesToggle(want));
        titlesToggle.view.setVisibility(passwordSet ? View.VISIBLE : View.GONE);
        titlesHint.setVisibility(passwordSet ? View.VISIBLE : View.GONE);
        titlesHint.setText(!titlesWanted ? "Off: only the plain domain, app and time are recorded."
                : ActivityTitleAccess.connected()
                        ? "On: also records the page title and full address while a supported browser is open on screen."
                        : "Wanted, but Android's Accessibility service for this is not switched on yet. Press the toggle "
                                + "again, or open Accessibility settings yourself, to finish turning it on.");
    }

    /** Opens the viewer: this device's own rows read locally (a key derived here, never the running service's
     * resident one, so this works even while the switch is off) plus the other device's over the sync route. */
    private void viewLog() {
        if (!LOCK.needsUnlock(SystemClock.elapsedRealtime())) {
            SecretKey key = LOCK.residentKey();
            if (key != null) {
                new ActivityLogView(act, key).show();
                return;
            }
        }
        unlock("to view it", key -> {
            if (key != null) {
                LOCK.unlocked(SystemClock.elapsedRealtime(), key);
                new ActivityLogView(act, key).show();
            }
        });
    }

    /** A moment after dispatching a change that may involve Android's own VPN-consent screen (which answers
     * asynchronously, on its own Activity result, with no callback this card can hook into — the same way
     * FastCard already copes with FastVpn's own consent flow). */
    private void paintSoon() {
        paint();
        act.ui.postDelayed(this::paint, 800);
    }

    private void onToggle(boolean want) {
        if (want && !Cfg.activityPasswordSet(act)) {
            createPassword(null, (ok, key) -> {
                if (ok) {
                    Cfg.setActivityLogOn(act, true);
                    LOCK.unlocked(SystemClock.elapsedRealtime(), key);
                    act.startActivityLog(key);
                }
                paintSoon();
            });
            return;
        }
        if (!LOCK.needsUnlock(SystemClock.elapsedRealtime())) {
            if (want) {
                SecretKey key = LOCK.residentKey();
                if (key == null) {
                    unlock("to turn the Activity Log on", k -> {
                        if (k != null) {
                            LOCK.unlocked(SystemClock.elapsedRealtime(), k);
                            Cfg.setActivityLogOn(act, true);
                            act.startActivityLog(k);
                        }
                        paintSoon();
                    });
                    return;
                }
                Cfg.setActivityLogOn(act, true);
                act.startActivityLog(key);
            } else {
                Cfg.setActivityLogOn(act, false);
                ActivityVpn.stop(act);
            }
            paintSoon();
            return;
        }
        unlock("to turn the Activity Log " + (want ? "on" : "off"), key -> {
            if (key != null) {
                LOCK.unlocked(SystemClock.elapsedRealtime(), key);
                Cfg.setActivityLogOn(act, want);
                if (want) {
                    act.startActivityLog(key);
                } else {
                    ActivityVpn.stop(act);
                }
            }
            paintSoon();
        });
    }

    /** Changes what the log records, so it needs the log password like the main switch. */
    private void onSkipToggle(boolean want) {
        if (!LOCK.needsUnlock(SystemClock.elapsedRealtime())) {
            applySkip(want);
            return;
        }
        unlock("to change what the log records", key -> {
            if (key == null) {
                paint(); // cancelled: the switch goes back
                return;
            }
            LOCK.unlocked(SystemClock.elapsedRealtime(), key);
            applySkip(want);
        });
    }

    private void applySkip(boolean want) {
        Cfg.setActivityLogSkipSelf(act, want);
        ActivityVpn.reconnect(act);
        paintSoon();
    }

    /** The user's own "yes, do this" for the browser-reading round ({@link ActivityTitleAccess}), separate from
     * Android's own "is the service switched on". LinkMeter never switches Android's service ON (the same rule {@link FloatingPhoneAccess}
     * follows). Since round 58 (audit T8) turning this off also switches Android's service OFF ({@code disableSelf}): while it stayed listed,
     * every Compose app on the tablet paid screen-reader costs for a service that read nothing. */
    private void onTitlesToggle(boolean want) {
        if (!LOCK.needsUnlock(SystemClock.elapsedRealtime())) {
            applyTitles(want);
            return;
        }
        unlock("to change what the log records", key -> { // it changes what the log records, like the switch above it
            if (key == null) {
                paint(); // cancelled: the switch goes back
                return;
            }
            LOCK.unlocked(SystemClock.elapsedRealtime(), key);
            applyTitles(want);
        });
    }

    private void applyTitles(boolean want) {
        Cfg.setActivityTitlesWanted(act, want);
        if (want) {
            if (!ActivityTitleAccess.connected()) {
                promptForTitlesAccess();
            }
        } else {
            boolean was = ActivityTitleAccess.connected();
            ActivityTitleAccess.titlesOff(); // round 58 (audit T8): Android's service goes off too, so other apps stop paying for it
            Toast.makeText(act, was ? "Turned off, and LinkMeter's Accessibility service for page titles was switched off too."
                    : "Turned off.", Toast.LENGTH_LONG).show();
        }
        paint();
    }

    private void promptForTitlesAccess() {
        new AlertDialog.Builder(act).setTitle("Page titles and URLs need Accessibility")
                .setMessage("LinkMeter keeps Accessibility off until you switch it on yourself. Once on, it reads only the "
                        + "address bar and the announced page title of a supported browser (Chrome works best) while it is "
                        + "open on screen — never any other app, and nothing is written anywhere unless this toggle is "
                        + "also on and the Activity Log itself is on and unlocked.\n\nPress “Open Accessibility "
                        + "settings”, open “LinkMeter Activity Log (page titles and URLs)”, switch it on and "
                        + "allow it, then come back.")
                .setPositiveButton("Open Accessibility settings", (d, i) -> openAccessibilitySettings())
                .setNegativeButton("Not now", null)
                .show();
    }

    private void openAccessibilitySettings() {
        try {
            act.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (RuntimeException e) {
            Toast.makeText(act, "Open Settings > Accessibility > LinkMeter Activity Log (page titles and URLs).", Toast.LENGTH_LONG).show();
        }
    }

    /** The switch already says on, but the service holds no key (LinkMeter was restarted since it last ran):
     * the one case the master switch alone cannot resume, since nothing about this feature works without the
     * password (see {@link ActivityVpn}'s own class comment for why that is deliberate). */
    private void resume() {
        unlock("to resume the Activity Log", key -> {
            if (key != null) {
                LOCK.unlocked(SystemClock.elapsedRealtime(), key);
                act.startActivityLog(key);
            }
            paintSoon();
        });
    }

    private void changePassword() {
        unlock("to change the password", oldKey -> {
            if (oldKey == null) {
                paint();
                return;
            }
            LOCK.unlocked(SystemClock.elapsedRealtime(), oldKey);
            createPassword(oldKey, (ok, key) -> paint());
        });
    }

    private void resetAll() {
        unlock("to turn off and erase the log", key -> {
            if (key == null) {
                paint();
                return;
            }
            Cfg.clearActivityPassword(act); // also switches the master switch off
            ActivityTitleAccess.titlesOff(); // round 58 review R7: and Android's titles service goes off with it
            ActivityLog live = ActivityVpn.runningLog; // read before the service is told to stop
            ActivityVpn.stop(act);
            if (live != null) {
                live.closeAndWipe(); // stop() only asks the service: a row still on its way must not make the file again
            } else {
                //noinspection ResultOfMethodCallIgnored
                ActivityVpn.file(act).delete();
            }
            LOCK.relock();
            Toast.makeText(act, "The Activity Log password, the key that sealed the log, and the log itself, are erased.",
                    Toast.LENGTH_SHORT).show();
            paint();
        });
    }

    /** Empties the log's own stored history but touches nothing else: the password, the switch and the capture engine (if
     * running) are all left exactly as they were. Goes through the running {@link ActivityVpn}'s own live {@link ActivityLog}
     * object when there is one, rather than deleting the file out from under it — that object caches the file's length
     * ({@code ActivityRecordFile.knownGoodLength}) and a delete behind its back would desync that cache, corrupting the next
     * row appended after this call. */
    private void eraseLog() {
        unlock("to erase it", key -> {
            if (key == null) {
                paint();
                return;
            }
            LOCK.unlocked(SystemClock.elapsedRealtime(), key); // the password was just checked; keep the grace window
            ActivityLog live = ActivityVpn.runningLog;
            if (live != null) {
                live.wipe();
            } else {
                //noinspection ResultOfMethodCallIgnored
                ActivityVpn.file(act).delete();
            }
            Toast.makeText(act, "The Activity Log's stored history is erased. The password and the switch are unchanged.",
                    Toast.LENGTH_SHORT).show();
            paint();
        });
    }

    // ------------------------------------------------------------ the password, checked against ActivityCrypto

    /** The log key if {@code typed} is this device's right password, null if it is wrong or nothing has been made yet. Slow on purpose
     * (PBKDF2): always call off the main thread. */
    private SecretKey tryPassword(char[] typed) {
        String saltB64 = Cfg.activitySalt(act);
        String wrapped = Cfg.activityWrappedKey(act);
        if (saltB64.isEmpty() || wrapped.isEmpty()) {
            return null;
        }
        try {
            byte[] salt = java.util.Base64.getDecoder().decode(saltB64);
            SecretKey passwordKey = ActivityCrypto.deriveKey(typed, salt, Cfg.activityIterations(act));
            return ActivityCrypto.unwrap(wrapped, passwordKey);
        } catch (Exception e) { // wrong password, damaged storage, or a decoder that does not like the stored text: all the same to the user
            return null;
        }
    }

    // ------------------------------------------------------------ dialogs

    private interface Checked {
        /** The log key if the password was right, null if it was wrong or the dialog was cancelled. */
        void done(SecretKey logKey);
    }

    private interface Created {
        /** {@code logKey} is the (possibly freshly made) log key the new password now wraps; null when {@code ok} is false. */
        void done(boolean ok, SecretKey logKey);
    }

    private static EditText passwordField(Context c, String hint) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(Ui.DIM);
        e.setTextColor(Ui.FG);
        e.setTextSize(17);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setBackground(Look.outlined(c, Ui.CARD_HI, Look.EDGE, Ui.dp(c, 10)));
        e.setPadding(Ui.dp(c, 12), Ui.dp(c, 10), Ui.dp(c, 12), Ui.dp(c, 10));
        return e;
    }

    /** The dialog of both password questions; the caller says what its buttons do (they do nothing by themselves). It takes its keyboard along when it closes. */
    private AlertDialog passwordQuestion(LinearLayout col, String ok) {
        AlertDialog d = new TypeDialog(act);
        d.setTitle("Activity Log");
        d.setView(Ui.scroll(act, col));
        d.setButton(AlertDialog.BUTTON_NEGATIVE, "Cancel", (x, w) -> { });
        d.setButton(AlertDialog.BUTTON_POSITIVE, ok, (x, w) -> { });
        return TextsViews.show(d);
    }

    private static char[] chars(EditText e) {
        Editable t = e.getText();
        char[] out = new char[t.length()];
        t.getChars(0, t.length(), out, 0);
        return out;
    }

    private static TextWatcher onChange(Runnable r) {
        return new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void afterTextChanged(Editable s) {
                r.run();
            }
        };
    }

    /** Asks for the existing password; calls back with the recovered log key, or null if wrong or cancelled. The check runs off the
     * main thread (PBKDF2 is deliberately slow) so the dialog never freezes the tablet or phone while it works. */
    private void unlock(String purpose, Checked cb) {
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(act, 20);
        col.setPadding(pad, Ui.dp(act, 8), pad, Ui.dp(act, 4));
        col.addView(Ui.text(act, "Type the Activity Log password " + purpose + ".", 14, Ui.DIM, false), Ui.lp(act, 2));
        EditText box = passwordField(act, "Password");
        col.addView(box, Ui.lp(act, 10));
        TextView err = Ui.hint(act, "");
        col.addView(err, Ui.lp(act, 6));

        AlertDialog d = passwordQuestion(col, "Unlock"); // its buttons are wired below: a wrong password must not close it
        boolean[] cancelled = {false}; // main thread only: a check still running then must not carry the action out after all
        d.setOnCancelListener(dd -> {
            cancelled[0] = true;
            cb.done(null);
        });
        Button cancelBtn = d.getButton(AlertDialog.BUTTON_NEGATIVE);
        cancelBtn.setOnClickListener(v -> {
            cancelled[0] = true;
            d.dismiss();
            cb.done(null);
        });
        Button okBtn = d.getButton(AlertDialog.BUTTON_POSITIVE);
        okBtn.setEnabled(false);
        box.addTextChangedListener(onChange(() -> okBtn.setEnabled(box.getText().length() > 0)));
        okBtn.setOnClickListener(v -> {
            char[] typed = chars(box);
            okBtn.setEnabled(false);
            box.setEnabled(false);
            err.setText("Checking…");
            err.setTextColor(Ui.DIM);
            new Thread(() -> {
                SecretKey key = tryPassword(typed);
                act.ui.post(() -> {
                    if (cancelled[0] || act.isFinishing() || act.isDestroyed()) { // (round 76, F3: no dialog on a screen that is gone)
                        return;
                    }
                    if (key != null) {
                        d.dismiss();
                        cb.done(key);
                    } else {
                        err.setText("Wrong password.");
                        err.setTextColor(Ui.RED);
                        box.setEnabled(true);
                        okBtn.setEnabled(box.getText().length() > 0);
                        box.selectAll();
                        box.requestFocus();
                    }
                });
            }).start();
        });
        box.requestFocus();
    }

    /**
     * Asks for a new password (typed twice). On Save: wraps {@code existingLogKeyOrNull} if changing an existing password, else a
     * freshly made random log key (making this password for the first time), and stores the result with {@link Cfg#setActivityPassword}.
     * The slow part (PBKDF2 + sealing) runs off the main thread.
     */
    private void createPassword(SecretKey existingLogKeyOrNull, Created cb) {
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(act, 20);
        col.setPadding(pad, Ui.dp(act, 8), pad, Ui.dp(act, 4));
        String verb = existingLogKeyOrNull != null ? "new " : "";
        col.addView(Ui.text(act, "Make a " + verb + "password for the Activity Log (at least " + MIN_LEN + " characters). Nobody, "
                + "including you, can see or turn on the log again without it — there is no way to recover a forgotten one.", 14,
                Ui.DIM, false), Ui.lp(act, 2));
        EditText box1 = passwordField(act, "Password");
        col.addView(box1, Ui.lp(act, 10));
        EditText box2 = passwordField(act, "Type it again");
        col.addView(box2, Ui.lp(act, 8));
        TextView err = Ui.hint(act, "");
        col.addView(err, Ui.lp(act, 6));

        AlertDialog d = passwordQuestion(col, "Save");
        boolean[] cancelled = {false}; // main thread only, as in unlock(): a password still being made then is not saved
        d.setOnCancelListener(dd -> {
            cancelled[0] = true;
            cb.done(false, null);
        });
        Button cancelBtn = d.getButton(AlertDialog.BUTTON_NEGATIVE);
        cancelBtn.setOnClickListener(v -> {
            cancelled[0] = true;
            d.dismiss();
            cb.done(false, null);
        });
        Button saveBtn = d.getButton(AlertDialog.BUTTON_POSITIVE);
        Runnable revalidate = () -> {
            int len1 = box1.getText().length();
            boolean match = box1.getText().toString().equals(box2.getText().toString());
            saveBtn.setEnabled(len1 >= MIN_LEN && match);
            err.setText(len1 > 0 && len1 < MIN_LEN ? "At least " + MIN_LEN + " characters."
                    : box2.getText().length() > 0 && !match ? "The two do not match." : "");
            err.setTextColor(Ui.DIM);
        };
        box1.addTextChangedListener(onChange(revalidate));
        box2.addTextChangedListener(onChange(revalidate));
        revalidate.run();
        saveBtn.setOnClickListener(v -> {
            char[] typed = chars(box1);
            saveBtn.setEnabled(false);
            box1.setEnabled(false);
            box2.setEnabled(false);
            err.setText("Saving…");
            err.setTextColor(Ui.DIM);
            new Thread(() -> {
                SecretKey logKey = existingLogKeyOrNull != null ? existingLogKeyOrNull : ActivityCrypto.randomLogKey();
                byte[] salt = ActivityCrypto.randomSalt();
                String made = null;
                try {
                    SecretKey passwordKey = ActivityCrypto.deriveKey(typed, salt, ActivityCrypto.ITERATIONS);
                    made = ActivityCrypto.wrap(logKey, passwordKey);
                } catch (Exception e) {
                    // said below
                }
                String wrapped = made;
                act.ui.post(() -> {
                    if (cancelled[0] || act.isFinishing() || act.isDestroyed()) { // (round 76, F3: no dialog on a screen that is gone)
                        return;
                    }
                    boolean finalOk = wrapped != null;
                    if (finalOk) {
                        Cfg.setActivityPassword(act, salt, ActivityCrypto.ITERATIONS, wrapped);
                    }
                    d.dismiss();
                    if (!finalOk) {
                        Toast.makeText(act, "Could not save the password. Nothing changed.", Toast.LENGTH_LONG).show();
                    }
                    cb.done(finalOk, finalOk ? logKey : null);
                });
            }).start();
        });
        box1.requestFocus();
    }
}

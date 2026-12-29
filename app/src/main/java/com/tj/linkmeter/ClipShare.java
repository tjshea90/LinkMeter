package com.tj.linkmeter;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.net.Uri;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/**
 * Tablet side, round 50: the shared clipboard (docs/CLIPBOARD.md). Tj: "i want to copy a link from the run app feature which is showing
 * me the phone screen, but paste it into the tablet".
 *
 * Phone to tablet: the phone's touch line says "clip" when the phone's clipboard changed (only to a touch line that asked with "c 1");
 * this asks GET /screen/clip and puts the text on the tablet's clipboard, with a short message. Tablet to phone: Android 10 lets the
 * tablet read its own clipboard only while LinkMeter has the focus, so when the Run app or Screen tab window gets it back and the tablet's
 * clipboard holds a copy made since LinkMeter last looked, it goes to the phone with POST /screen/clip. The Clipboard button of Run app
 * does either by hand. Text only; the text is kept in memory only (lastShared, for not sending it back), never logged or saved.
 */
final class ClipShare {
    private ClipShare() {}

    /** The text that last went from one device to the other, either way. UI thread only. */
    private static String lastShared;
    /** A GET is under way; a notice meanwhile gives one more GET after it. UI thread only. */
    private static boolean fetching;
    private static boolean fetchAgain;
    /** A POST is under way: a second focus meanwhile sends nothing more. UI thread only. */
    private static boolean sending;
    /** The text whose automatic send failed last: its failure is said once, not at every focus. UI thread only. */
    private static String failedText;

    /** The phone said its clipboard changed (the "clip" line of a touch line). UI thread. */
    static void phoneChanged(final MainActivity act) {
        if (!new ScreenPrefs(act).clipShare()) {
            return;
        }
        if (fetching) {
            fetchAgain = true;
            return;
        }
        fetching = true;
        Call.runOverHotspot(act, "GET", "/screen/clip", 16000, (ok, text, json) -> {
            fetching = false;
            if (ok && json != null) {
                take(act, json, false);
            }
            if (fetchAgain) {
                fetchAgain = false;
                phoneChanged(act);
            }
        });
    }

    /** The phone's answer to GET /screen/clip: on the tablet's clipboard, unless it is there already. asked: the Clipboard button. */
    private static void take(MainActivity act, JSONObject json, boolean asked) {
        String k = json.optString("k", "n");
        String t = json.optString("t", "");
        ClipRules.Clip pc = new ClipRules.Clip(k.isEmpty() ? ClipRules.KIND_NONE : k.charAt(0), t.isEmpty() ? null : t);
        boolean secret = pc.kind == ClipRules.KIND_SECRET;
        if (secret && !asked) {
            // a copy the phone's app marked sensitive (a password manager, a one-time code): never brought over by itself (the phone
            // sends only its kind for this fetch, pre-release R2)
            Toast.makeText(act, "The phone copied hidden text (like a password). To paste it here, use Copy paste in the Run app's panel.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (!pc.hasText()) {
            if (asked) {
                Toast.makeText(act, pc.kind == ClipRules.KIND_BIG ? "The phone's copy is too long to share (over 100,000 characters)."
                        : "The phone has no copied text (nothing copied, a picture, or the phone is locked).", Toast.LENGTH_LONG).show();
            }
            return;
        }
        ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) {
            return;
        }
        Read mine = read(cm);
        if (!ClipRules.shouldTake(pc, mine.text)) {
            lastShared = pc.text;
            if (asked) {
                Toast.makeText(act, "The tablet has the phone's copy already: " + ClipRules.preview(pc.text, secret), Toast.LENGTH_SHORT).show();
            }
            return;
        }
        try {
            cm.setPrimaryClip(ClipData.newPlainText("From the phone", pc.text));
        } catch (RuntimeException e) {
            Toast.makeText(act, "The tablet would not take the phone's copy: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        lastShared = pc.text;
        // this copy is handled: its own time must not send it back to the phone at the next focus
        Read back = read(cm);
        ScreenPrefs prefs = new ScreenPrefs(act);
        prefs.setClipSeenTs(Math.max(prefs.clipSeenTs(), Math.max(back.ts, System.currentTimeMillis())));
        Toast.makeText(act, "Copied from the phone: " + ClipRules.preview(pc.text, secret) + ". Paste it in any tablet app.",
                Toast.LENGTH_SHORT).show();
    }

    /**
     * The Run app or Screen tab window has the focus again (the only moment Android 10 lets the tablet read its clipboard): send a tablet
     * copy made since LinkMeter last looked. phoneCan: the phone's touch line said it knows the clipboard ("clip" in X-Caps). UI thread.
     */
    static void tabletFocus(MainActivity act, boolean phoneCan) {
        if (!phoneCan || sending) {
            return;
        }
        ScreenPrefs prefs = new ScreenPrefs(act);
        if (!prefs.clipShare()) {
            return;
        }
        ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) {
            return;
        }
        Read mine = read(cm);
        long seen = prefs.clipSeenTs();
        long now = System.currentTimeMillis();
        if (seen > now + 60_000) {
            seen = now; // pre-release R4: the tablet's clock went back (no network time yet): a time from "the future" would block it
            prefs.setClipSeenTs(seen);
        }
        if (!ClipRules.shouldSend(mine.text, mine.ts, seen, lastShared)) {
            if (mine.ts > seen) {
                prefs.setClipSeenTs(mine.ts); // looked at (the phone's own text, or too long): not again
            }
            return;
        }
        if (mine.text.equals(failedText)) {
            return; // its failure was said; the Clipboard button can still send it
        }
        send(act, mine.text, mine.ts, false);
    }

    /** Sends text to the phone's clipboard (POST /screen/clip), on a thread of its own; the answer on the UI thread. */
    private static void send(final MainActivity act, final String text, final long ts, final boolean asked) {
        final String host = Net.phoneHost(act);
        if (host.isEmpty()) {
            if (asked) {
                Toast.makeText(act, "The tablet is not on the phone's hotspot.", Toast.LENGTH_LONG).show();
            }
            return;
        }
        sending = true;
        final String token = Cfg.token(act);
        new Thread(() -> {
            String err = null;
            try {
                byte[] b = text.getBytes(StandardCharsets.UTF_8);
                Client.Resp r = Client.put(host, "/screen/clip", token, new ByteArrayInputStream(b), b.length, null);
                if (r.code != 200) {
                    err = r.code == 404 ? "the phone's LinkMeter is older: update it first" : reason(r.body, r.code);
                }
            } catch (IOException e) {
                // pre-release R9: a phone that refuses before reading the text (an older LinkMeter, or Screen control off) cuts the upload
                err = e.getMessage() + " (the phone's LinkMeter may be older, or its Screen control is off)";
            } catch (RuntimeException e) {
                // round 52 (L2): anything unexpected is a failed send, not a crash of the app with Copy stuck on "sending" for good
                err = "something went wrong (" + e.getClass().getSimpleName() + ")";
            }
            final String fe = err;
            act.ui.post(() -> {
                sending = false;
                if (fe == null) {
                    lastShared = text;
                    failedText = null;
                    ScreenPrefs prefs = new ScreenPrefs(act);
                    if (ts > prefs.clipSeenTs()) {
                        prefs.setClipSeenTs(ts);
                    }
                    Toast.makeText(act, "Copied to the phone: " + ClipRules.preview(text, false) + ". Paste it in the phone app.",
                            Toast.LENGTH_SHORT).show();
                } else {
                    if (!asked) {
                        failedText = text;
                    }
                    Toast.makeText(act, "Could not copy to the phone: " + fe, Toast.LENGTH_LONG).show();
                }
            });
        }, "linkmeter-clip-send").start();
    }

    private static String reason(String body, int code) {
        try {
            String e = new JSONObject(body).optString("err", "");
            if (!e.isEmpty()) {
                return e;
            }
        } catch (org.json.JSONException ignored) {
            // not JSON
        }
        return "error " + code;
    }

    /**
     * Run app's Clipboard button: get the phone's copy, send the tablet's, or switch the automatic sharing. The window that shows the
     * phone has given the focus to this list, so the tablet's clipboard is read here, before the list opens (Android 10 reads it only
     * while LinkMeter has the focus, which a dialog of LinkMeter's own keeps).
     */
    static AlertDialog menu(final MainActivity act, final Context themed) {
        final ScreenPrefs prefs = new ScreenPrefs(act);
        final boolean on = prefs.clipShare();
        String[] items = {
            "Paste the phone's copy here (on the tablet)",
            "Send the tablet's copy to the phone",
            on ? "Stop sharing copy and paste by itself" : "Share copy and paste by itself",
        };
        return new AlertDialog.Builder(themed).setTitle("Copy and paste")
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        Call.runOverHotspot(act, "GET", "/screen/clip?fresh=1", 16000, (ok, text, json) -> {
                            if (ok && json != null) {
                                take(act, json, true);
                            } else {
                                Toast.makeText(act, "Could not read the phone's copy: " + text, Toast.LENGTH_LONG).show();
                            }
                        });
                    } else if (which == 1) {
                        ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
                        Read mine = cm == null ? new Read(null, 0) : read(cm);
                        if (mine.text == null || mine.text.isEmpty()) {
                            Toast.makeText(act, "The tablet has no copied text.", Toast.LENGTH_SHORT).show();
                        } else if (mine.text.length() > ClipRules.MAX_CHARS) {
                            Toast.makeText(act, "The tablet's copy is too long to share (over 100,000 characters).", Toast.LENGTH_LONG).show();
                        } else {
                            send(act, mine.text, mine.ts, true);
                        }
                    } else {
                        prefs.setClipShare(!on);
                        Toast.makeText(act, on ? "Copy and paste is shared only with this button now."
                                : "Copy and paste is shared by itself now.", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** The tablet's clipboard: its text (or a web, mail or phone link) and when it was copied. */
    private static final class Read {
        final String text;
        final long ts;

        Read(String text, long ts) {
            this.text = text;
            this.ts = ts;
        }
    }

    private static Read read(ClipboardManager cm) {
        try {
            ClipData cd = cm.getPrimaryClip(); // null when this app does not have the focus (Android 10)
            if (cd == null || cd.getItemCount() == 0) {
                return new Read(null, 0);
            }
            ClipDescription d = cd.getDescription();
            long ts = d == null ? 0 : d.getTimestamp();
            ClipData.Item it = cd.getItemAt(0);
            CharSequence t = it.getText();
            if (t == null || t.length() == 0) {
                Uri u = it.getUri();
                String s = u == null || u.getScheme() == null ? "" : u.getScheme().toLowerCase(java.util.Locale.US);
                t = s.equals("http") || s.equals("https") || s.equals("mailto") || s.equals("tel") ? u.toString() : null;
            }
            return new Read(t == null ? null : t.toString(), ts);
        } catch (RuntimeException e) {
            return new Read(null, 0);
        }
    }
}

package com.tj.linkmeter;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Phone only, ONE-TIME clean-up. Versions 0.2.231 to 0.2.24x could move the phone's hotspot to 5 GHz while the tablet's Screen tab was open
 * ("Use 5 GHz while this tab is open") and wrote the original band down first. That feature is gone (it restarted the hotspot, which cut the
 * tablet's Wi-Fi, and nobody wanted it). If an older version left the hotspot on 5 GHz, this puts the band it wrote down back, once, and forgets
 * the note, so a phone that was updated in the middle of a swap does not stay on a band nobody asked for. It does nothing at all (no shell
 * command, no thread) when no such note exists, which is every phone that never used the option.
 */
final class BandLeftover {
    private static final Pattern BAND = Pattern.compile("band=(\\d)");
    private static final Pattern STATE = Pattern.compile("state=(\\d+)");

    private BandLeftover() {}

    static void undoOnce(Context c) {
        final Context app = c.getApplicationContext();
        final SharedPreferences p = app.getSharedPreferences("bandswap", Context.MODE_PRIVATE);
        final int orig = p.getInt("orig", 0);
        if (orig == 0) {
            return;
        }
        Thread t = new Thread(() -> {
            // Shizuku may not be connected yet at the start of the app: look again for about five minutes, then leave the note for the next start
            for (int i = 0; i < 20; i++) {
                try {
                    if (Priv.ready()) {
                        String out = Cells.shellMain(app, "hotspot-info").out;
                        Matcher b = BAND.matcher(out);
                        Matcher s = STATE.matcher(out);
                        int band = b.find() ? Integer.parseInt(b.group(1)) : -1;
                        boolean on = s.find() && Integer.parseInt(s.group(1)) == 13;
                        if (band == orig) {
                            p.edit().remove("orig").commit(); // somebody put it back already
                            return;
                        }
                        String arg = orig == 2 ? "5" : orig == 3 ? "auto" : "2";
                        String r = SwitchWords.resultLine(Cells.shellMain(app, "hotspot-band " + arg).out);
                        if (SwitchWords.ok(r)) {
                            p.edit().remove("orig").commit();
                            if (on) {
                                Cells.shellMain(app, "hotspot-restart", 55); // the band only takes effect when the hotspot starts again
                            }
                            return;
                        }
                    }
                } catch (IOException | RuntimeException ignored) {
                    // not now: try again
                }
                try {
                    Thread.sleep(15000);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "linkmeter-band-leftover");
        t.setDaemon(true);
        t.start();
    }
}

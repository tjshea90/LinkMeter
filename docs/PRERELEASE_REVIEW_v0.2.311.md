# Pre-release review, v0.2.311 (round 48: Android's own Battery saver off while the hotspot is on)

The user's ask (2026-12-14): "Make linkmeter turn the phone Android Samsung battery saver off when the hotspot is in use".
Reviewer: one fresh-context reviewer (Agent tool) that did not write the code, given only the diff (3de6aa6..a5ad03b), the repo
and the ask. The user's rule "Do not assume correctness": every finding below was checked in the code before anything was changed.

Reviewer's overall verdict: no High finding; no deadlock (HotspotSaverOff never holds its LOCK while taking Eco.class); the main
thread is never blocked; every switch-on path (SystemSaver.apply / keep through Eco) is gated by mayGoOn; version mixes fall back
to the old line; the shell line holds fixed words only. Pure tests compiled and passed for the reviewer (987/987).

| # | Severity | Finding | Checked in the code | Done |
|---|---|---|---|---|
| 1 | Medium | `HotspotSaverOff.start()` dropped an event that came while a check ran (Battery saver switched back on during a long Eco lock wait stayed on until the next status poll) | Confirmed: `if (running) return;` | Fixed: a `pending` flag; the check thread runs one more check after it when an event came meanwhile |
| 2 | Medium | The "stop trying" was a latch until the hotspot went off and on (could last hours on this phone), and Shizuku failures counted as tries | Confirmed: `gaveUp` stayed set until AP state 11; the try was counted before the IOException | Fixed: no latch; the stop ends by itself once the oldest of the 3 tries is 10 minutes old (`recentOffs` window). A line that could not run (Shizuku gone) is not counted; tries the phone did not take still count, so a phone that will not let go is asked at most 3 times per 10 minutes. Screen and docs words changed to "waits 10 minutes" |
| 3 | Low-Medium | Pocket return: a `HELD_OFF` answer was taken as ok, then asked 2 more times and told the user to switch the saver on by hand (which LinkMeter would undo) | Confirmed in PocketRules step 7 | Fixed: a HELD_OFF answer skips the retries and says "stays off because the phone's hotspot is still on"; new PocketRulesTest case |
| 4 | Low | The switch-off did not re-read the hotspot and saver under Eco's lock (a late switch-off could undo the pocket return's switch-on) | Confirmed | Fixed: `Eco.switchOffForHotspot` re-reads both under the lock and does nothing (null) unless both are on |
| 5 | Low | The option's hint said "only counts while the hotspot is off", but the option runs only when LinkMeter's saver starts | Confirmed | Fixed words: "only counts when LinkMeter's saver starts while the hotspot is off". The extra "stays off while the hotspot is on" sentence in later saver answers is left: it is true and harmless |
| 6 | Low | After the stop, the screens could read "LinkMeter keeps it off" | Partly: that line shows only while Android says the saver IS off, which is true; with the stop no longer a latch the rule acts again within 10 minutes | Left as is (true statement); STOP's own line now says it waits 10 minutes |
| 7 | Low | An older tablet app reading a newer phone shows "off (it did not switch on)" as a warning when the option is on | Confirmed; cannot be fixed on the phone side | Left: the release note asks to update both devices |
| 8 | Low | The HotspotSaverOff state machine (counter, word, pending) has no offline test | Confirmed | Left with a reason: it is thin Android glue around the tested pure parts (`offStep`, `recentOffs`, `switchOff`, `fact`); the Shizuku-starts-late case is covered by the status/phone-screen poll (Priv has no ready listener) |

Not verifiable here (needs the phone): whether One UI on the A15 follows `cmd power set-mode 0` / `low_power 0` for the
switch-off (the switch-on through `low_power 1` was believed only when Android said so, and the same check is used here).

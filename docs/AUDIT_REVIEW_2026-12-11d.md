# Review of the FOURTH pair of audits (Gemini follow-up on v0.2.260, Muse "audit 4" D1-D3), 2026-12-11 (round 32)

The user uploaded two more audits of round 31 (`1b9e76e`, v0.2.260) and said: "Do not assume anything is correct. Implement any good findings
into a new build." Every finding was checked against the cited code before any change. TRUE means the code does what the report says; WRONG
means it does not. Nothing here was run on a device. Checks run: `tools/test.sh` (new `PowerOrderTest`, 34 checks, 3 mutants caught; more
`FastRulesTest` checks) and `./gradlew assembleRelease`. `tools/fast_e2e.sh` was not run: no Fast Wi-Fi relay or engine code changed, only the
card's text.

Both audits say round 31 landed correctly, and on reading it did. Neither found a HIGH or MEDIUM issue.

| # | Finding | Verdict | What was done |
|---|---|---|---|
| Gemini 1 (LOW) | `Screen.power` waits for `POWER` and then calls `powerNow`, which waits again: when the first wait times out, a request waits 40 s, not 20 s | TRUE | `power` now calls `powerLocked` directly. `powerNow` (no request: Standby, the Control tab's Screen off, the wake before an app opens) still takes the lock itself. |
| Gemini 2 (NIT) | `FastRelay.exempt` is cached for 30 s, but device check 3 says the card turns amber "within a few seconds" | TRUE (the wording) | The cache stays: the status is asked for every few seconds, and 30 s is plenty. Check 3 now says "within about half a minute", in this file and in `AUDIT_REVIEW_2026-12-11c.md`. |
| Muse D1a (LOW) | A Sleep that overtakes a Wake still on its way runs first, then the Wake runs and the phone stays awake after a Cancel. Muse suggested a sequence number | TRUE (narrow: the two leave the tablet on separate connections, milliseconds apart) | `PowerOrder` (pure, tested). Run app's Wake and Sleep carry `o` (a token the tablet app picks once per run) and `g` (`AppStream.PICK_GEN`, which already moves on before every Sleep). The phone drops a Wake whose `g` is lower than a Sleep from the same run that has already been carried out. Requests without both words are neither compared nor remembered: the Screen tab, Home and older tablet apps work as before, and an older phone app ignores the words. A wrongly dropped Wake would cost little, because the app's launch wakes and unlocks the phone by itself. The simulation in `PowerOrderTest` delivers Wake and Cancel in both orders and checks that the phone always ends asleep. It also covers the next pick, the Apps button and the away-Sleep. |
| Muse D1b (LOW) | After 20 s of waiting for `POWER`, `tryLock` goes ahead without the lock, which reopens the race at 20 s instead of 0. Say so, or wait for ever | TRUE | The 20 s limit stays, because waiting for ever is unsafe: the phone's request pool has at most 16 threads (`SynchronousQueue`), so a stuck Shizuku call would hold one more thread per press until the phone stopped answering anything. By then the tablet has given up on the request anyway (15 s Sleep, 30 s Wake). The fallback is now visible: the answer's `how` says "went ahead after waiting 20 s for another Wake or Sleep". A new Probe block, "the last Wakes and Sleeps, oldest first" (`Screen.powerLog`, last 8), shows each one's arrival time, source (Run app pick number, tablet, or an action on the phone), wait, and outcome, so device check 1 can be read from the Probe. |
| Muse D2a (LOW) | The battery-limits sentence appears only while Fast Wi-Fi is ON; when the limits are why it is WAITING, the card says nothing | TRUE | The plain WAITING card adds the same advice, after the wait's own words, when the phone says `exempt:false`. It is left out when a more specific reason is shown (hotspot off, not allowed, an error, an old phone app), when PAUSED (on purpose), on Android's VPN question, and when nothing has been heard from the phone. Tested. |
| Muse D2b (LOW) | `exempt` is only the Doze allow-list; the standby bucket and `RUN_ANY_IN_BACKGROUND` could restrict an allow-listed phone that still shows green | MOSTLY WRONG for stock Android: in AOSP, allow-listed apps skip both the standby bucket and the background restriction (`AppStateTracker` checks the power-save allow-list first), and Android 12+'s Unrestricted / Optimized / Restricted choice maps onto the allow-list. Samsung's own lists are a device question | Left. The Probe already prints all three. If a device ever shows an allow-listed phone being slow, the flag can combine them. |
| Muse D3 (NIT) | `ActivityVpn`'s `sinkWorker` is the last long-lived `newSingleThreadExecutor` and is never shut down | TRUE, and slightly worse than reported: it is a field of the service object, so each new service object made one more thread that lived for the whole process | `Pools.single`: the same queue and order, and the thread ends after 30 idle seconds. |

Not changed (as both audits say): A1-1, A6-1, A2-4 / B4, A2-3 and A4-3 need device measurements or the owner's decision.

## To check on the devices (after installing on BOTH)

1. Run app, sleeping phone: open the picker, wait 1-2 seconds, press Cancel; repeat 5 times. The phone should end asleep every time. Then run
   Control > More > "Probe phone": its second block lists the last Wakes and Sleeps in the order the phone carried them out, with any wait or skip.
2. Press "Run app" twice quickly: there should be one picker, not two.
3. Home > Fast Wi-Fi on, after "Prepare phone": the card should be green. Turn battery limits on again (phone Settings > Apps > LinkMeter > Battery): within about half a minute
   the card should turn amber and say so. That also happens while Fast Wi-Fi is waiting.
4. Still open from rounds 28-30: the Android 17 battery message after a day (Settings > Battery > LinkMeter background time). Does the phone sleep after Run app, Cancel, and 30 s away?
   Also: the Fast Wi-Fi page feel, and the hotspot channel 1 / 6 / 11 Speed numbers.

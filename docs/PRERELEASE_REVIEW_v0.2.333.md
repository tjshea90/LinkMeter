# LinkMeter round 61: fresh-context pre-release review (finished 2026-12-22)

Reviewed: the whole difference since v0.2.331 (17 files, `/home/user/review/change.diff`, checked to be equal to the copy in
`/home/user/review/repo`). The reviewer did not write the change. NOTHING HERE HAS RUN ON A DEVICE.
Line numbers are those of the copy; paths are under `/home/user/review/repo/app/src/main/java/com/tj/linkmeter/`.

## VERDICT: READY TO RELEASE

No High, no Medium. Two Low findings. Neither loses anything, neither touches Fast Wi-Fi, texts, calls or the ordinary Screen tab, and the
release does not have to wait for them. Both have a fix of a few lines (type-checked in a scratch copy, not applied).

## HOW IT WAS CHECKED

- Whole diff read twice, and the code around every changed line (Run app start, switch, pause and end; Screen tab; the phone's Wake/Sleep;
  the video helper and its readers; screen locks; settings given back after an app; the held-off panel; docs).
- Whole app type-checks (`check.sh`: javac exit 0). Whole `tools/test.sh` in the copy: exit 0, nothing failed.
- The new tests were tested: 8 deliberate breaks of `DisplayAwakeRules` and 3 of `PhonePower.sleepAfterApp`, one at a time: all 11 caught.
- The cause and every hidden call were checked in Android itself: the Android 17 framework taken apart, Android 14, 15 and 16 sources,
  hidden-call lists, and scrcpy.
- Release build: the reflection on a hidden field in `DisplayAwake` was suspected of stopping the release's lint step. Ruled out: that field is
  on the list for which lint reports an Error, and the release step stops only on Fatal.

## FINDINGS

### R1 - Low - After Close app the phone's own settings can go back late
Where: `AppSession.java:180` (file not changed in this round) together with the new always-sent Sleep, `AppStream.java:2150-2164`.
Sequence:
1. The phone is awake. Run app shows an app on a display of its own. By default LinkMeter then changes the phone's text size, keyboard and
   animations for as long as the app is shown (and the location for Kalshi).
2. Close app. The video ends, the phone lets go of its hold on the processor (`Screen.java:1401`), and only then starts a 5 second wait before
   it puts those settings back. In the same moment the new Sleep switches the phone off.
3. That wait (`Handler.postDelayed`) counts only time the processor is awake. With only the hotspot on, nothing of LinkMeter's keeps it awake
   (searched: the only holds are for Fast Wi-Fi traffic, Bluetooth requests, radio actions and the short guard look). If the processor stops
   after a second or two, the settings stay changed until the phone has been awake a few seconds more.
4. Whoever picks the phone up then sees the text size change, and has LinkMeter's keyboard (which shows nothing on the phone), for up to
   about 5 seconds. Then it is right again by itself.
Evidence: the code above; the project's own comment at `AppSession.java:316-318` says that this delayed restore "would come 5 s after the last
video, in the middle of the sleep", which is why "put the phone to rest" restores at once. Before this round it could only happen for a phone
the tablet had woken; now it can after every Close app. NOT PROVEN: whether this phone's processor really stops with the hotspot on (device only).
Smallest safe fix: hold the processor for that wait with the helper that exists. In `AppSession.end`, where `users` becomes 0:
`Awake.work(c, HOLD, RESTORE_DELAY_MS + 15000);` before the `postDelayed`, and in `RESTORE`'s thread `try { restore(app, true); } finally {
Awake.workDone(HOLD); }` (`private static final Object HOLD = new Object();`). It ends by itself after 20 s at most and costs about 6 s of
processor time per closed app. Leaving it as it is and noting it is also fine.

### R2 - Low - A Wake from before the app that never got its answer can still undo Close app
Where: `ScreenTab.java:1724-1729` (the one automatic repeat) and `ScreenTab.java:1740-1742` (leaves without repainting the button).
Sequence (a):
1. Screen tab: press Wake; a Wi-Fi hiccup swallows the answer, so the tablet waits up to 30 s for it.
2. Within those 30 s: Run app, open an app, Close app. The phone sleeps, the tab says "Screen sharing is off".
3. The old wait runs out. Line 1724 sees "no answer at all" and sends Wake once more half a second later. The phone's screen comes on and
   unlocks with the saved PIN although nobody asked, while the tab still says sharing is off. It stays on until the phone's own timeout.
The new lines 1736-1738 say that Close app "has the last word", but the repeat above them is not covered. This Wake carries no order number
(`PhonePower.WAKE`), so the phone cannot tell that it is old.
Sequence (b), same situation, only looks wrong: press Wake again while the old one is still unanswered. The press is not accepted
(`PhonePower.press`), the button turns to "Sleep", and when the old answer comes line 1740 returns before `paintBars()`: the button says
"Sleep" while the text says "Tap Wake". Pressing it still wakes the phone.
Evidence: code read; `PhonePower.forceOff()` (line 127) does nothing while a press is unanswered. Rare: one press has to stay unanswered for
longer than a whole open-and-close of an app.
Smallest safe fix: line 1724: add `&& !(sharingOff && wantOn)` to the condition. Lines 1740-1743: `if (!shown) { return; } paintBars();
if (sharingOff) { return; }`.

### Seen, not worth holding the release for
- `ScreenTab.java:764` says "App closed. Screen sharing is off." also when the phone answered that it could NOT close the app (the message next
  to it says the truth). "Screen sharing is off." alone is always true.
- Close app's Sleep is sent once; the Sleep button repeats once when there was no answer at all. A message says so and the phone's own timeout
  ends it.
- Close app pressed in the first seconds of a start, while the phone is itself still waking or typing the PIN (`Screen.java:1123-1126`), can
  leave the phone lit until its own timeout. The same was true in v0.2.331 for a phone the tablet had woken.
- Follows from the request, worth one sentence to the user: the phone now sleeps after every Close app, so the next Run app wakes and unlocks
  it again (while the list is being chosen). Without a PIN saved in LinkMeter it has to be unlocked by hand.

## CHECKED AND FOUND RIGHT

1. The black screen (`DisplayAwake`, `DisplayAwakeRules`, `ScreenEncoder`).
   - The cause is real on Android 17: a lock made the ordinary way holds only the phone's own screen there; the app's display has its own timeout,
     and touches on a sleeping display are dropped. The new lock names exactly that display and works for the shell user.
   - The calls it uses exist in exactly these forms on Android 14 to 17, except the wake call, which 14 and 15 do not have: it fails quietly
     there, and on those versions the old lock holds that display anyway. A missing or refused call never stops the picture.
   - The lock ends with the helper, also when it is killed; it cannot outlive the display. On a phone that refuses a separate display group it
     does no more than the lock that is there already.
   - A phone put to sleep on purpose is not woken. Something that keeps putting the display to sleep wins after 20 wakes.
   - Cost: one short question every 4 s on a still picture, nothing on a moving one; no new thread, no shell command.
   - The new packet length -2 and the 7th field never leave the phone: only `BuiltInVideo` and `Screen.pumpBuiltIn` read them, from the same
     installed app as the helper. No mix of old and new versions can meet them.
2. `AppStream.end()` every way: Close app (also paused, also for an app on the phone's own screen), Home / Recents / Last app, an app of the other
   kind, the tablet away, the list cancelled or not coming, the main screen destroyed, end() called twice. Sleep goes out exactly once and only
   when it should; the tab is told `done` only for Close app. A Wake still on its way is dropped by the phone (its number is lower).
   `turningOff` is always taken back: both routes (hotspot, Bluetooth) end in bounded time.
   Android 17 judges "is the phone asleep" by its own screen only, so Sleep is judged right while the helper is still ending.
   A panel held off during the app comes back on with the phone's power button or any Wake.
3. `ScreenTab.sharingOff`: video, pictures, sharp still, state questions, retry timers, Options, mode and quality chips, picture surface made
   again, PIN pad, typing keys, tap on the black picture (1.5 s guard), Wake, another app, tab left and opened again, tablet screen off and on,
   more than 30 minutes of rest. No way found to get stuck; the text is always above the black cover; the tablet is no longer held awake;
   opening the tab never wakes the phone; "end" and "begin" of the phone's screen settings stay in order.
4. Tests: they test the real rule classes, not copies, and catch deliberate breaks. Not covered by any test: the window code itself
   (`end()`, `sharingOff`), as everywhere in this project; it was walked by hand.
5. Words: the option's note, the guide, the reference and the notes on the screen are plain, short and match the code (but for the "App closed."
   line above). No older line contradicts them.
- Mixes: new tablet with an older phone and the other way round both work. Each half needs its own device updated: the black screen is fixed on
  the phone, Close app on the tablet.
- Fast Wi-Fi, texts, calls: the Sleep is the same order the Sleep button has always sent; none of that code is touched. The Texts tab goes on as
  before after its "Messages app". The points marked "do not touch" are untouched.

## ONLY THE DEVICES CAN PROVE

- That an idle app stays visible for more than the screen timeout (5 minutes with Claude Duet), and its first touch works. If it still goes black:
  Probe, "Last videos": does a line say "display woken"?
- That the phone's screen goes dark after Close app and stays dark, with the phone awake before as well as asleep before.
- That the tablet shows the black "Screen sharing is off" and Wake brings the picture back.
- That a page still loads over Fast Wi-Fi and a text still arrives after Close app.
- R1: after Close app wait a few minutes, wake the phone by hand: is the text size right at once?

---

# What was done about it (by the session that wrote the change)

This file guards the next release after v0.2.331 (expected v0.2.333). The reviewer was a separate session with a fresh context. It got the diff, the
repo and Tj's words; the writer's own story (`docs/RUN_APP_IDLE_R61.md`) was in the repo, and it was told not to take that as proof.

- **R1 (Low) FIXED** as proposed: `AppSession.end` keeps the phone's processor awake (`Awake.work`, 20 s at most) until the text size, keyboard,
  animations and location are back, and lets go right after.
- **R2 (Low) FIXED** as proposed: a Wake from before the app is not sent a second time once Close app was pressed (`ScreenTab.sendPower`), and the
  Sleep/Wake button is repainted before the early return.
- "App closed. Screen sharing is off." is now "Screen sharing is off.": true also when the phone could not close the app.
- Left as they are: Close app's Sleep is sent once (over the hotspot, then Bluetooth) and a failure is said; Close app in the first seconds of a
  start behaves as in v0.2.331.
- After the fixes: the whole app type-checks (javac exit 0) and `tools/test.sh` ended with exit 0. No test covers the lines of these two fixes
  (window and Android code): they were checked by reading. NOT RUN ON A DEVICE.

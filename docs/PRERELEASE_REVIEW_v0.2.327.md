# Pre-release review for v0.2.327 (round 57: round 55's late tablet fixes on v0.2.326, plus the review's fixes and audit T2)

Guards the closing checkpoint of branch `claude/power-r55b` (expected CI run 327 = v0.2.327). Diff reviewed: `fd19e8c` (v0.2.326) to `5aebff5`
(T6 Run app pauses after the tablet's screen goes off, T3b Screen tab off picture, T4 Texts tab poll on `WifiBack`). The reviewer was ONE separate
fresh-context session (Opus 5.5, maximum effort) given only the diff, the repo and Tj's words. Its report is reproduced word for word below.

## What was done about each finding (tj outlook session, 2026-12-20)

| Id | Sev | Done |
| :- | :- | :- |
| R1 | Medium | FIXED. `AppStream.keepScreenOn(false)` in `autoPause`, back on at "tap to continue": a paused window no longer holds the tablet's screen on. |
| R2 | Medium | FIXED. `TextsTab.stateFailed`: when the tab's first look (`loadState`) failed, the Wi-Fi news asks again while the tab is shown and unlocked. |
| R3 | Medium | FIXED. `AppStream.activityGone(MainActivity)` from `MainActivity.onDestroy`: a Run app window left open ends with the activity (sound, touch line, the woken phone). `end()` runs twice at most; its second run is a no-op for the phone (no sleep, hook or close without `wasOpen`). |
| R4 | Low | FIXED. `schedulePause()` keeps a pause that is already due; focus coming back cancels it only with the screen on. |
| R5 | Low | FIXED (also audit C1/T4). The pause is an `AlarmManager` ELAPSED_REALTIME_WAKEUP listener (`pauseAlarm`), cancelled in `end()` and on return; a Handler delay only if the alarm cannot be set. |
| R6 | Low | FIXED. T3b sets `waitingForScreen` only when `!phoneOn`. |
| R7 | Low | FIXED. The poll calls `kick.heard(pollKicks)` at its start; `pollFailures` is written only by the current generation. |
| R8 | Low | FIXED. `TextsTab.endPoll()` (bump + notify) in `resetScreen` and `showMessage`; `startPolling` notifies too. |
| R9 | Low | NOT BUILT in this release (outside the round's diff): listed for Tj in `docs/AUDIT_2026-12-20.md` with the audit's findings. |

Also in this release, as a clear bug from the audit: T2, `CallWatch.wake()` starts the listening loop only while somebody holds the watch.

After the fixes: whole-app javac type-check exit 0, `tools/test.sh` 30 cases 0 failed. CI is the real build. No High or Medium finding is open.

---

## The reviewer's report (word for word)

# Pre-release review, round 57 (tablet power fixes T6, T3b, T4 on v0.2.326)

Reviewer: separate session that did not write the code. Scope: `git diff fd19e8c HEAD -- app tools` on branch
`claude/power-r55b` (HEAD 5aebff5), plus the code around every touched method (AppStream show/end/focus/autoPause,
ScreenTab show(Frame)/applyPoll/phoneWokeUp/statePoll/kickPictures, TextsTab onShow/onHide/startPolling/loadState/applyState,
WifiBack, WifiBackRules.Kick, PhonePower, ScreenPace, MainActivity onPause/onResume/onDestroy/render/showTab, the manifest).

Checks run here: `bash /home/claude/lmcheck/check.sh` -> `typecheck exit 0`; `bash tools/test.sh` -> exit 0, every suite
"0 failed" (ScreenPaceTest includes the new runApp() cases). Gradle and devices were not available.

Summary: no High findings. Three Medium (R1 is about the T6 pause itself; R2 is a gap in T4's purpose; R3 is a pre-existing
restore path that also defeats T6). The three diffs themselves are logically correct and race-free as written; the Low
findings are small tidy-ups.

---

## R1 — Medium — Run app's "Paused" screen still holds the tablet's screen on for ever

- Where: `AppStream.java:547` (`w.addFlags(FLAG_KEEP_SCREEN_ON)` once in `show()`), `AppStream.java:1887-1911` (`autoPause`
  and its tap-to-continue listener never touch the flag).
- Scenario (T6's own path): Run app open, tablet has no lock screen. The user presses the tablet's power key; 30 s later T6
  pauses (picture, sound, touch line off, phone put to sleep). Later the screen comes on again (power key pressed by mistake,
  a charger plugged in on a tablet whose OEM wakes the screen on plug-in, or the user looks and puts it down again). The Run
  app window is in front showing "Paused to save the batteries. Tap here to continue", the window still carries
  FLAG_KEEP_SCREEN_ON, the focus is back so nothing pauses or ends anything: the tablet's screen stays on, lit, until the battery
  is flat or someone touches it. Same after a focus-based pause when the user comes back to the window and walks away.
  Combined with R9 the Screen tab underneath also asks the sleeping phone every 15 s all that time.
- Evidence: the only place the flag is set is `show()`; `autoPause`, `focus()`, `maybeStart()` and the tap listener never clear
  or re-add it. The window is the focused, visible window, so the flag applies.
- Fix: in `autoPause.run()` (after `paused = true`) `Window w = dlg.getWindow(); if (w != null) w.clearFlags(FLAG_KEEP_SCREEN_ON);`
  and in the tap listener before `maybeStart()` add it back. Then the tablet's own screen timeout applies to the paused screen,
  and when the screen goes off T6's receiver sees `paused` and does nothing (correct). Optional (design, for the user): a
  no-touch limit while streaming (e.g. drop the flag after the tablet's own timeout or N minutes without a touch, so the
  system turns the screen off and T6 pauses 30 s later); today an open, untouched Run app keeps both devices awake all night
  unless the power key is pressed.

## R2 — Medium (not a regression; a gap in T4's purpose) — Texts never recovers by itself when the first question fails

- Where: `TextsTab.java:729-756` (`loadState` / `applyState(null, err)`), `TextsTab.java:933-941` (`pollWifiBack`).
- Scenario: the tablet's screen comes on (or the user opens the Texts tab) before the tablet has rejoined the phone's hotspot.
  `onShow -> startWork -> loadState` fails once; `applyState(null, ...)` either calls `setProblem(...)` and returns (saved copy
  shown) or shows "Texts / The phone could not be reached / Try again" (`showMessage`, which also bumps `pollGen`). No poll is
  started, nothing retries, and `pollWifiBack` does nothing because `pollFailures` is 0 (or stale). A few seconds later the
  tablet joins the hotspot; WifiBack tells the Texts tab, which ignores it. The tab says "could not be reached" until the
  user taps — exactly the "Not connected while the hotspot is back" symptom T4 was made for, on the path that is probably the
  most common one (coming back to the tablet).
- Evidence: `loadState` callers are only `startWork`, the buttons, `retryNow` (banner tap), the poll's `RemoteSms.Off` branch and
  the list's off check; none is automatic after a failure. `applyState` starts the poll only in its last branch.
- Fix: remember the failure (`stateFailed = true` in `applyState` when `st == null`, false otherwise) and in `pollWifiBack` add:
  `else if (stateFailed && shown && !locked) post(this::loadState);` (a duplicate `loadState` is harmless: each `applyState`
  success calls `startPolling`, which moves `pollGen` on so an earlier poll ends). Do not retry the other message screens
  (switched off, too old, permission): those are not network failures.

## R3 — Medium (pre-existing; restore path; also defeats T6) — MainActivity recreated while Run app is open leaves it running

- Where: `AndroidManifest.xml:92` (`configChanges` lacks `uiMode`, `fontScale`, `density`, `locale`), `MainActivity.java:261-266`
  (`onDestroy` does nothing about AppStream), `AppStream.java:1939-1955` (receiver registered on the activity).
- Scenario: on Android 10 Battery Saver also switches Dark theme on (uiMode night); the app uses `Theme.DeviceDefault`, so the
  activity is relaunched. Battery saver coming on by itself at low battery (or a font-size/language change) while Run app is
  open: the activity is destroyed, its windows are removed (WindowLeaked), but `Dialog.dismiss` is not called, so
  `onDismiss -> end()` never runs. `open` stays true; the SurfaceView's surface is destroyed (video stops), but the sound
  (`PhoneSound`), the touch line (`ctl`) and the phone that was woken stay as they are; `onCloseHook` (the old Screen tab) is
  never told; the phone is not put to sleep. The T6 receiver is unregistered by the system with an "IntentReceiver leaked" log,
  so the screen going off no longer pauses anything, and `autoPause` can no longer be triggered by focus either (the window is
  gone). The sound plays on until the process dies.
- Evidence: code reading; that Battery Saver toggles uiMode on the Go tablet is "not verified" on the device (it is Android 10
  behaviour on Pixel/AOSP).
- Fix: keep a static reference to the shown AppStream (set in `show()`, cleared in `end()`), and in `MainActivity.onDestroy`
  (when `isChangingConfigurations()` or always) call a method that runs `end()` and then `dlg.dismiss()` inside try/catch. Or,
  cheaper, add `uiMode|fontScale|density|locale` to `configChanges` if the tablet UI tolerates not being rebuilt for those
  (then the theme does not follow Dark theme until the next start; check before choosing).

## R4 — Low — T6: the screen going off postpones a pause that was already due

- Where: `AppStream.java:1928-1931`.
- Scenario: the window lost the focus at T0 (tablet Home, another app): pause due at T0+30. The screen goes off at T0+25:
  `RUN_PAUSE_LATER` removes the pending pause and posts a new one at T0+55. Up to 30 s more streaming each time. Harmless but
  not what "half a minute after" means.
- Fix: on `RUN_PAUSE_LATER`, only post when nothing is pending: `if (!act.ui.hasCallbacks(autoPause)) act.ui.postDelayed(...)`
  (`Handler.hasCallbacks(Runnable)` is API 29 = minSdk), or keep the earliest due time.

## R5 — Low (not verified) — T6's 30 s runs on uptime, so a sleeping tablet pauses late

- Where: `AppStream.java:1931` (`Handler.postDelayed`, uptime clock).
- Scenario: screen off with Run app's sound OFF: the video already stopped (surface destroyed), nothing holds the tablet's CPU,
  so it can suspend before 30 s of uptime pass. The pause then runs only after the tablet has been awake 30 s in total, so
  `sleepPhoneWhileAway()` (the Sleep for the phone this tablet woke) and the touch line's close can come minutes or hours late.
  With sound ON the audio path keeps the CPU awake and the timer is on time. The phone has its own few-minute timeout for a
  silent tablet, which limits the harm.
- Fix (if wanted): on `RUN_PAUSE_LATER` take a PARTIAL_WAKE_LOCK with a 35 s timeout (released in `autoPause` and `end()`), or
  close the touch line at once on screen-off when the sound is off and leave only the pause message to the timer.

## R6 — Low — T3b: an "off" picture that PhonePower does not believe leaves `waitingForScreen` true while the phone is on

- Where: `ScreenTab.java:1391-1397`, with `PhonePower.poll` (`PhonePower.java:108-114`) and the R2 cover hide at `ScreenTab.java:1382-1386`.
- Scenario: Wake pressed in pictures mode; the Wake answer arrives first (`phoneWokeUp` clears the flag), then a late "off"
  picture within `SETTLE_MS`: `applyPoll(false)` returns NONE (not believed, `phoneOn` stays true) but T3b sets
  `waitingForScreen = true` and puts the cover up. The next real picture hides the cover (R2) but `applyPoll(true)` is NONE, so
  the flag stays true with the phone on. Effects are minor: if the user then switches to video and the hotspot is missing
  (`video == null`), `statePoll` calls `phoneWokeUp()` -> `hideOff()` + `startVideo()` once more; the cover/note flicker on
  `showOff()` repeats only when the phone is really off. No stuck screen found.
- Fix: set the flag only for a believed-off phone (`if (!phoneOn) waitingForScreen = true;` after `applyPoll(false)`), or clear
  it in the R2 branch together with the cover (`waitingForScreen = false;`).

## R7 — Low — T4: nudge and failure counters are shared across poll generations

- Where: `TextsTab.java:929-935, 944-950, 986-988`.
- Scenario a: `pollKicks` is never reset and each new poll thread starts with `new Kick()` (`seen = 0`); after any earlier nudge,
  the first two failures of a new poll get the 2 s "quick" wait without a fresh nudge (only the 2nd wait differs: 2 s instead
  of 4 s). Scenario b: an older poll thread whose request fails after `startPolling` began a new generation sets
  `pollFailures` to its own count (the success path checks `gen` first, the failure path does not), so a healthy new poll can
  look "failing" and Wi-Fi news only raises `pollKicks` uselessly. Both harmless.
- Fix: `kick.heard(pollKicks);` right after `new Kick()`, and `if (gen == pollGen) pollFailures = failures;`.

## R8 — Low — Other `pollGen++` sites do not wake a resting poll

- Where: `resetScreen()` `TextsTab.java:322-324` (lock, restart), `showMessage()` `:705`, `startPolling()` `:945`.
- Scenario: only `onHide` notifies `pollPause`; after a lock or a message screen or a restart, an old poll thread resting after
  failures finishes its wait (up to 20 s) before it sees its generation is over. No request is made after it wakes (the loop
  test ends it), so this is only a parked thread. Harmless; noted for completeness.
- Fix: a tiny `endPoll()` helper (`pollGen++; synchronized (pollPause) { pollPause.notifyAll(); }`) used at every site.

## R9 — Low (outside the diff, interacts with T6) — Screen tab keeps asking the phone while Run app covers it

- Where: `ScreenTab.java:723-748` (`statePoll` has no `appShown` check), `ScreenTab.java:691-700` (`pauseForApp` stops only the streams),
  `ScreenTab.java:562-578` (`pace` / hold-awake).
- Scenario: Run app opened from the Screen tab: the tab stays "shown", so it asks `/screen/state` over the hotspot every 3 s
  (15 s at rest) for the whole Run app session, and holds the tablet awake (bright wake lock if "keep the tablet awake" is on)
  until it rests. After a T6 pause put the phone to sleep, and with R1 keeping the paused window on screen, it goes on asking the
  sleeping phone every 15 s.
- Fix: in `statePoll.run()`, while `appShown`, reschedule at the resting pace without asking (or not at all; `resumeAfterApp()`
  -> `applyMode()` and the next `onShow` restart it), and treat `appShown` as resting in `pace()`.

---

## Checked and found sound

- T6 receiver lifecycle: registered once per AppStream in `show()` (guarded by `screenWatchOn`, so a second `show()` cannot
  register twice), unregistered in `end()` (dismiss listener; `switchTo`'s dismiss + post of a new AppStream gives each its own
  receiver; a second `end()` is a no-op). An unregister after the activity died throws and is caught. Only protected system
  broadcasts, so the Android 14 exported-flag rule does not apply; delivered on the main thread, where `autoPause`,
  `winFocus` and `paused` live.
- T6 decisions against focus: off -> pause in 30 s whatever the focus; on with focus -> cancel; on without focus (keyguard) ->
  leave it for `focus(true)`. Both arrival orders of SCREEN_ON and the focus callback end correctly; a delayed keyguard
  ("lock after 5 s") also ends correctly. Already paused -> nothing; tap-to-continue unchanged. Surface destroy/create on
  screen off/on restarts the picture only when not paused.
- T3b: `show(Frame)` runs on the UI thread only (posted by the loop), so the flag has no thread issue; for the case it fixes
  (a visit that starts with the phone already thought off, `build()` reset the flag), the next real picture or a statePoll that
  sees the phone on now goes through `phoneWokeUp()` -> `hideOff()` + `kickPictures()`. `kickPictures` keeps one chain
  (`picChain` + `hasCallbacks`, API 29 OK). Video mode is not touched by T3b.
- T4 waits: no lost wake-up. `pollKicks++` happens before `notifyAll` under the monitor, and the poll checks
  `gen == pollGen && kick.mayWait(pollKicks)` under the same monitor before `wait`; `onHide` moves `pollGen` before notifying.
  A spurious wake-up only means an early retry. No main-thread blocking (the monitor is held for a check and a wait only).
  `WifiBack.add/remove` are balanced through `onShow/onHide` (also on every onResume/onPause), idempotent, and the
  CopyOnWriteArrayList + main-thread TELL cannot call a removed listener after `onHide` on the same thread. The poll asks only
  over `PeerLink` (hotspot), so a nudge never wakes the phone over Bluetooth; on a home Wi-Fi the two quick retries fail fast.
- Round 56 interplay: the badge watch (`watchWhileHidden`) and the poll have separate monitors, counters and listeners; `pollGen`
  is still bumped everywhere it was; `onHide` still flushes and pauses the open conversation; the lock flow is unchanged.
- Old/new version mixes: no new request, route or field; nothing depends on the phone's version.
- Tests: `ScreenPaceTest.runApp()` covers all eight inputs of `runScreenStep`; the full offline suite passes.

## Not verified

- Whether the Go tablet keeps the window focus on screen-off with no lock screen (the premise of T6; the receiver works either way).
- R3: that Battery Saver's Dark theme relaunches MainActivity on this tablet.
- R5: how soon the tablet's CPU suspends after screen-off with Run app's sound off, and the phone's own timeout for the touch line.
- Real behaviour on devices; Gradle build (type-check only).

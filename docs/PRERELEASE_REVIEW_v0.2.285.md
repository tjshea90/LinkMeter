# Pre-release review of round 40, guarding v0.2.285 (the release after de7c247; the number is the CI run's) (`git diff v0.2.279..HEAD`, branch `claude/linkmeter-round40`)

Reviewer: a separate session that did not write the code. Read: CLAUDE.md, the top of HANDOFF.md, the three v0.2.279 reviews,
docs/ROUND40_FINDINGS.md and the whole diff (27 files). Every point below was read in the code; nothing was run on a device.
`bash tools/test.sh`: 30 cases, 0 failed (DisplayTopTest 10 checks, PhoneReadingsTest and MotionPlanTest included). Gradle was not run
(it cannot fetch the Android plugin here), so the Android code was checked by reading only; no compile error was found by reading.

## Summary

Most round-40 claims hold in the code: `APP_DISPLAY` is an `AtomicInteger` set only by an app video and cleared only by
`compareAndSet` of its own display; the Shift of "k 66 s" reaches `RemoteKeyboard` and a multi-line field gets a new line; the ctl loop
drops typing too while there is no app display; one shell read (`PhoneReadings.READ_ALL`) feeds `AppSession.begin`; restore steps are
isolated and journaled first; `recover` retries for 5 minutes; Recents are listed once and a closed app leaves them; the switch
generation guard, the A11 "touch line is coming back" path, the edge-hold release and detach clean-up, the SMS cap, the Sound icon and
the L1 post-after-dismiss ordering all do what docs/ROUND40_FINDINGS.md says. No deadlock was found: the new request's wait on the old
one is bounded (5 s), the old one's end takes only the short `LOCK`s, and the latch is counted down in `serve()`'s `finally`.

The H1 fix ("the newest app request wins, the old one is ended and waited for before the new one opens anything") is NOT complete: an
old request that is still STARTING has no `gone` check until after its first picture, so it can go on to open a display and launch the
app beside the new one, and the H.265 path even opens a second display after it was told to end (R1). The normal delayed restore has no
retry, so a shell failure at that moment leaves density, text size and animations changed until the next service start (R2). The
rest are Low.

## Findings

| ID | Severity | file:line | What is wrong | Concrete fix | How sure |
|---|---|---|---|---|---|
| R1 | Medium | Screen.java:859-865, 904, 950-1001, 1022, 1285 | Newest-wins only works for an old request that is already streaming. `endAndWait` sets `gone`, destroys `cur` and closes the socket, but (a) while the old request is in `powerNow`/`unlockIfSaved`, `AppSession.begin` (seconds: 1.2 s density + 0.8 s font waits) or `BuiltInVideo.open` (up to 9 s), `cur` is still null, so nothing is destroyed; the old request then continues: `own()` sets `cur` (nobody destroys it now), `launchOnDisplay` puts the app on the OLD display and `awaitFirst` waits up to 12 s; the first `gone` check is at line 1022, after all that. (b) With H.265 chosen, a destroyed helper makes `awaitFirst` return false, and line 983 (`launchErr != null && hevcUsed`) then opens a NEW H.264 display (line 989) and launches the app on it, after it was told to end. The new request waits only 5 s (`endAndWait(5000)`) and then opens its own display and launches the same app. Two displays and two encoders run at once; whichever `am start` came last holds the app, and the old display is made with `F_DESTROY_CONTENT_ON_REMOVAL` (ScreenEncoder.java:471), so when the old request finally sees `gone` and closes, the app's activity on it is destroyed and the tablet's new display goes empty. Reachable when a reconnect or a re-open arrives during the first seconds of a start (Wi-Fi blip while "Starting…", Close and reopen, a quick pick from the list). | Check `gone` after every blocking start step, and return (closing `built` if any): after `powerNow/unlockIfSaved`, after `AppSession.begin`, after each `BuiltInVideo.open`, before each `launchOnDisplay`, and make the H.265 retry `if (launchErr != null && hevcUsed && !gone.get())`. In `own()`, after `cur.set(built.proc)`, `if (gone.get()) built.close();` (closes the race between `endAndWait` reading `cur` and `own` setting it). Optionally raise the wait in `endAndWait` to about 15 s, since with the checks the old request leaves after at most one blocking step. | Code-confirmed (the paths); the app being destroyed with the old display needs device |
| R2 | Medium | AppSession.java:156-169, 210-220, 255-312 | A failed restore is never tried again outside a service start. The delayed `RESTORE` runs `restore(app, true)` once; `restoreBeforeRealScreen` (before Novig) also once. If Shizuku is busy or restarting at that moment (`Priv.run` throws `IOException` when not READY, Priv.java:124), each step reports "NOT back", the journal keeps `densityOn/fontOn/motionOn`, and nothing retries until LinkMeter's service starts again (often the next reboot). The phone keeps the tablet's density, text size and animations off. (Round 40 added the 15 s retry to `recover` only, which runs only from `SenderService` start.) For Novig without `loc` there is not even a later session end to try again, and Novig then runs with the changed settings RealScreenRules is meant to avoid. | After `restore(...)` in the `RESTORE` thread and in `restoreBeforeRealScreen`/`restoreNow`, call `if (!holding(app).isEmpty()) recover(app);` (its loop already waits for `Priv.ready()`, stops when a session begins, and `restore` is serialised by `WORK`, so a second loop is harmless). | Code-confirmed |
| R3 | Low | AppSession.java:210-215, 142-153 | `restoreBeforeRealScreen` sets `users = 0` for everyone. If an older app request outlived the 5 s wait (the R1 window), its `end()` comes after Novig's `begin()`: it decrements Novig's count to 0 and posts `RESTORE`, which 5 s later runs `restore(app, true)` and switches the location back off while Novig (which asked for it with `loc=1`) is open. | Mostly removed by R1's fix. To make the count robust, give each `begin` a token (or count per request) and let `end` decrement only a session that is still counted after a reset, e.g. a reset generation: `begin` returns the generation, `end` ignores a call whose generation is older than the last reset. | Code-confirmed (needs R1's timing) |
| R4 | Low | Screen.java:893-911; AppDark.java:174-179 | Before Novig opens, only AppSession is put back. AppDark's black screen (BlackoutActivity) and panel-off from the app display before it are put back by AppDark's own 5 s delayed RESTORE, so Novig is started on the phone's own screen with the panel still off and/or the black activity still there for up to 5 s. Not claimed by ROUND40_FINDINGS, but it is the same "the phone as the user left it" rule. | In the `onScreen` branch, before `showOnScreen`, call `AppDark.restore(c)` (it already exists, used by `/screen/appdark?restore=1`) and drop AppDark's pending RESTORE as AppSession does. | Code-confirmed; effect on Novig needs device |
| R5 | Low | DisplayTop.java:44-52; Screen.java:1550-1575 | `resumed()` gives every line containing "ResumedActivity" to the display heading above it. `dumpsys activity activities` ends with global lines (in recent Android `topResumedActivity=...`, the focused display's top), which are printed after the LAST display section and so are counted as that display's. If the tablet's display is listed last and the app came up on display 0 (focused), the app is read as resumed on the tablet's display: `HERE`, the switch is reported as done, and the M3 check misses exactly the case it was built for. Only a false "done" (as before round 40), never a false error. | Count only per-display lines: skip lines that start (after spaces) with `topResumedActivity`, or stop attributing after the last `Display #` section ends (a line that is not indented under it). Add a test with the global line after a `Display #7` section. Confirm the A15's dump shape with the Probe. | Code-confirmed (parser); the A15's dump order needs device |
| R6 | Low | AppStream.java:1252-1266; Screen.java:127-128, 1524-1541 | Two quick switches: the tablet keeps only the newest answer, but the phone handles the two `/screen/launch` requests on two threads with no order between them. If the older request's `am start` runs last on the phone, the display shows that app while the tablet records the newer `pkg`; and when the newer one fails (an error from the new DisplayTop check) after the older one succeeded, the dropped older success leaves `pkg` naming the app that is no longer shown. Close, Recents and a reconnect then act on the wrong app. | Phone: serialise `launchHere` with a lock so requests run in arrival order. Tablet: while a switch is in flight, disable the picker (Mica A1's suggestion) or, when a stale answer is a success and no newer success has come, still record it. | Code-confirmed; ordering needs device |
| R7 | Low | KeyboardWatch.java:114-119; AppStream.java:996-1003 | The B1 fix takes the new baseline at the moment of turning: `fullBottom = r.bottom` and `restingInset = -1` then the current inset. If the tablet's keyboard is open while the tablet turns, that baseline already has the keyboard in it, so the keyboard reads as 0 (and `works()` makes the 0 believed): the picture no longer pans and the field can be covered until the keyboard is closed once. | On a width or orientation change, take the baseline from the window's full height (the decor view's height, or the display height minus the bars) instead of the current frame, or mark the watch as not trusted (`works = false`) until the keyboard has been seen closed in the new orientation. | Code-confirmed; whether Android 10 keeps the keyboard up across the turn needs device |

## Claims in docs/ROUND40_FINDINGS.md checked

- H1: partly. `APP_DISPLAY` and compareAndSet are right, the late end of a STREAMING old request is fixed, and a failing head write
  closes the display. The ending of an old request that is still STARTING is not (R1); the 5 s wait is shorter than the old request's
  start can take.
- Novig after a display app: AppSession is put back first; AppDark is not (R4); a failed restore is not retried (R2).
- M2: yes, for a service start only (R2 covers the other paths).
- M5 / S1: yes. A reconnect costs one read (`READ_ALL`); font, density, keyboard and animations write nothing when already ours.
- Journal order and isolated restore: yes (each step in `step()`, journal before every write; MotionPlan accepts either mode's value).
- M4 Shift+Enter: yes (`TypingMirror.shifted` -> `RemoteKeyboard.key(code, shifted)` -> `RemoteField.enterShifted`).
- Keyboard leftovers: yes (`lastState` reset in `onDestroy`; re-sent when `onStartInputView` sees new field info; no show while no
  session; the ctl loop drops `t` and `k` while `APP_DISPLAY` is 0).
- M3 / switch confirmed: yes in code, with the parser caveat R5 and the ordering caveat R6.
- B1 rotation keyboard: yes, with R7.
- Recents list, app list speed, SMS cap (`rows < 2000` is right: exactly N < 2000 rows leaves `rows == N`), Sound button, touch line
  blip (A11), held taps (A4), edge hold (B5), L1, Q1-Q3: yes.

## Version mixes checked

- Older tablet (v0.2.279) with this phone: nothing new is required from it. `/screen/launch` errors arrive as `{"err":...}`, which the
  older tablet already shows as a toast and keeps its old `pkg`. Its "k 66 s" now gives a new line in multi-line fields (the wanted
  change). Its own L1 order (new view before the old one's end) is now handled by the phone's newest-wins.
- This tablet with an older phone: a phone without `X-Caps: launch` gives `launchCap == FALSE`, so the old restart path is used; a
  v0.2.279 phone answers `/screen/launch` without the DisplayTop check, as before.

## What was done about each finding

All seven were checked in the code and fixed before release (commit de7c247 on claude/linkmeter-round40). Nothing is left open.

| ID | What was done |
|---|---|
| R1 | `Screen.video`: a `gone` check after waking and unlocking, after `AppSession.begin`, before `showOnScreen`; `own(gone, cur, built)` closes an engine opened after the request was ended (it reads `gone` after setting `cur`, and `endAndWait` sets `gone` before reading `cur`); the H.265 retry only `if (... && !gone.get())`; the new request waits up to 10 s (was 5 s). |
| R2 | `AppSession.retryLater`: after the delayed restore and after `restoreBeforeRealScreen`, anything still held is retried every 15 s for 5 minutes (first try 15 s later; one loop at a time; stops while a session is open). |
| R3 | `AppSession` counts its resets (`gen`); `begin` records the count with the user count under the same lock; `end(c, began, gen)` from an older generation counts for nothing. |
| R4 | `AppDark.restore(c)` before an app on the phone's own screen opens. |
| R5 | `DisplayTop` skips `topResumedActivity` lines; test added (DisplayTopTest, 11 checks). The A15's real dump shape is still a device check. |
| R6 | Phone: `/screen/launch` requests run one at a time in arrival order (`LAUNCH_LOCK`). Tablet: the newest switch the phone says it opened sets `pkg`, even if a newer one then failed; only the newest switch's words are shown. |
| R7 | On a turn, the keyboard watch and the window insets are no longer believed for a 0 (`works = false`, `insetsWork = false`) until a keyboard is seen again. |


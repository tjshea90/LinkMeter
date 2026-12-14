# Pre-release review, v0.2.312 (uncommitted diff, independent reviewer)

Scope: the full `git diff` (11 files: ActivityLogView, Cfg, ControlTab, FastCard, HomeTab, Radios, SettingsTab, ShellMain, TabletWifi,
FastPreviewTest, WifiFollowPreviewTest) plus the code around each change. Nothing was built or run; this is a read-only review.

Result: **High: none. Medium: none.** Six Low findings. Items 1, 2, 7, 8, 9, 10 and 11 of the audit list read correct against the
surrounding code; the notes below say why where it was not obvious.

## Low

### L1. TabletWifi.java:143 (`tryWay`) / HomeTab.java:367 (`armPanelPause`): the 3 s window is armed even when no screen opens
`beforeScreen.run()` is called at the top of every `tryWay`, before `openSwitch` is tried. If all three ways return false (no
activity can handle them), `result.shown(false)` follows at once, yet `keepFollowUntil` now says "a panel is coming" for 3 s. Scenario:
hotspot-on follow-up is running, Wi-Fi is off, no Settings panel can start; the user presses Home or switches app within those 3 s.
`onHide` finds `ownPanel == true`, keeps `follow` alive and prints no "stopped looking" line. The follow-up then sits hidden with
`busy == true` until the user comes back (the same behaviour as for a real panel, so nothing is stuck for good: `onShow` restarts polling
and the FollowUp's own time limit ends it). Fix (optional): call `beforeScreen` only after `openSwitch` returned true is not possible
(the pause can come within `startActivity`), so instead clear the window in the `FAILED` callback of both HomeTab call sites
(`if (way == FAILED) keepFollowUntil = 0;`).

### L2. HomeTab.java:178-183 (`pollTask` `bg == h` guard): a poll that ends while Home is hidden is now dropped, including a concluding answer
While a follow-up is kept alive behind Android's Wi-Fi panel (`onHide` with `ownPanel`), `bg` is null; the poll that was in flight when
the pause came used to paint (and so could finish the follow-up with "The hotspot is on" and run `settleWifi`). Now it is thrown away
and the result is only seen by the first poll after `onShow` (about one `FollowUp.EVERY_MS` later). This is the intended trade-off for
guard 5 and is not a bug (nothing is lost, the next poll reads the same status), but the user sees the result a few seconds later when
returning from the panel. Fix only if it matters: let the guard be `polling ? bg == h : true` is wrong (it re-opens the original race);
leave as is.

### L3. ShellMain.java:885-886: wrong wording and total time when the state is not reported
If `apState()` returns -1 (state not reported), `waitAp` returns -1 at once and the reply is "ERR no answer when starting the hotspot
(it is in an unknown state (-1)); check the phone", while the "started" path (line 897) answers `UNSURE ...` for the same -1. The old code
gave a plain ERR here too, so this is not a regression, but the text is now garbled and inconsistent. Fix: after the wait,
`if (st < 0) return "UNSURE the phone did not answer the request to switch the hotspot on" + UNSURE_STATE;`.
Also: the worst case on this path is now 30 s (was 20 s); `FastDirect.off`/`rollback` call `hotspot_on` inside a 45 s tablet request
(`FastCard.sendDirect`), after `end(c)`. If `end(c)` takes more than about 15 s on a phone that never calls back, the tablet's call times
out although the phone finishes. Unlikely; note only.

### L4. SettingsTab.java:395 / 74: the headset timer is still started by `build()` when the tab is built while the app is not resumed
`showTab(i, start)` builds the tab and only calls `onShow` when `start && resumed`. `buildHeadset` calls `refreshHeadsetState()` at build
time, which posts the 2 s tick when the headset mic is on; no `onHide` comes if the app is paused before `onShow` (for example `render()`
during `onCreate`, then straight to `onPause`). The tick then runs until the next `onShow`/`onHide` pair. Narrow; before this change it ran
always. Fix: in `buildHeadset` only set the text and leave the timer to `onShow` (`refreshHeadsetState` starts it there).

### L5. FastCard.java:119-125 / 146-165: `directBusy` is one flag for two possible overlapping requests
`picked()` can call `sendDirect` twice in quick succession (user taps Hotspot / Fast Wi-Fi / Hotspot while the first 45 s request is out);
the first reply clears `directBusy` and re-enables the button while the second is still out, and `note` is overwritten by the first reply.
The old code had the same shape (`button.setEnabled(true)` in the first reply), so not a regression. Fix if wanted: a counter instead of a
boolean, or `Choice.setEnabled(false)` while `directBusy`.

### L6. tools/uipreview WifiFollowPreviewTest.java:407: the new test sets `TabletWifi.assumeShownForTest = false`; check that the `@Before` resets it
The new test relies on the real SHOW_FIRST_MS path; other tests in the class set it to true. Line 57 of the file resets `refusedForTest`
but the diff does not show `assumeShownForTest` being reset in the same place. If it is not, later tests in the same JVM that expect
"shown at once" could change behaviour depending on order. Fix: reset both in `@Before`.

## Checked and found sound (no finding)

- **FastCard/HomeTab (1, 10):** `HomeTab.send` sets `busy` and calls `paintSwitches()` synchronously, so the card's button is disabled
  before the next frame; `setHomeBusy` is idempotent and repaints only on change; every path that clears `busy` (lines 881, 897, 1052,
  1079, `endFollow`) is followed by `paintSwitches()`, so the button cannot stay disabled. `directBusy` is cleared in every `Call.run`
  callback. `choice.selected()` is the stored index, set by the user's own tap too, so a mismatch with `c.pick` still reselects.
- **TabletWifi/HomeTab (2):** the only follow-up-time caller of `TabletWifi.set` is `wifiAtSent` (armed) and the card's
  `switchWifiOn` (armed); `settleWifi` runs after the follow-up has ended, so it needs no window. `keepFollowUntil` is read and written on
  the UI thread only (`beforeScreen` is run from `act.ui.post` / `postDelayed`). Each further screen re-arms, which matters because
  `onHide` zeroes the window on the first pause.
- **ControlTab (4):** `lastPhone` is read on the UI thread before the call; a missing `air` key reads as false; old phones are unaffected
  (key absent).
- **HomeTab pollTask (5):** `bg == h` also covers hide-then-show (new Handler object). The chain re-queue already had the same guard.
- **Cfg.token (7):** `apply()` updates the in-memory map at once, so the second thread inside the lock sees the first token; the fast path
  takes no lock; `resetToken` takes the same lock. No lock is held while calling anything else.
- **ActivityLogView (8):** `seenLen/seenMod` are read before the file is read, so a write during the read changes them and the next poll
  reads again; an IOException leaves them unchanged; `null` rows were already handled by the UI callback. Reopening resets them. Only
  residual: a rewrite that keeps both size and the millisecond mtime (practically impossible with sealed records).
- **Radios.hotspot (9):** `askInterface` equals exactly the case in which `RemoteRoutes.hotspotOn` reaches its third argument
  (`api == null` and `announced` outside 10..14), so the answer is unchanged.
- **SettingsTab (11):** `onHide` runs on tab change, `render()` and `onPause`; `build()` creates a new `headsetState`, and `onHide` is
  always called before it, so the old view's callback is removed.

## What was done about each finding (writer, after the review)

No High or Medium finding. Low findings:
- L1 fixed: `HomeTab.panelOpened` now resets `keepFollowUntil` to 0 when no screen came up (way is not ASKED).
- L2 left: the intended trade-off of the `bg == h` guard (the next poll shows the result).
- L3 left: message wording only; the 30 s worst case equals the existing callback path and fits the 40 s Priv.run budget.
- L4 left: needs the tab built while the app is not resumed and then paused before onShow; a single 2 s timer on a short-lived view, same as before this change.
- L5 left: same behaviour as the old code (one flag for two overlapping requests that the card's own button cannot start).
- L6 checked: the test class resets `assumeShownForTest` in its @Before/@After (lines 52 and 58).

Not run: the Robolectric previews (Maven Central answered 429 three times), so the two new preview tests are unrun.
Skipped items of the order: fix 6 (DiskStore `.lmold`: could delete a user's file with that name, needs a real FS fault), extras 12 and 13.

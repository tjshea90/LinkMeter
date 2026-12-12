# Round 41: the two v0.2.285 reviews, checked one by one

Sources (both in this repo): **G** = `docs/review-inputs/v0.2.285/GEMINI_release_review.md`, **M** =
`docs/review-inputs/v0.2.285/MICA_audit.md`. Tj's instruction with them: "Do not assume correctness." So every finding was traced in
the code at the lines it cites (several citations were a few lines off) before anything was changed, and the verdict below is this
round's own, with the evidence. **Real** = the code does what the review says. **Partly** = the hole is real but the review's mechanism
or size is not. **Wrong** = the code does not do that. "Needs device" = the code change is in, but only the A15 + tablet can show the
effect. Nothing in this round was run on a device.

Order of work, as asked: the Novig untouched-phone rule first, then function and speed, then battery.

## Verdicts and what was done

| Finding | Verdict | Evidence (read in the code) | What round 41 did |
|---|---|---|---|
| G B2, M B4.2: `AppDark.apply()` can black out / switch the panel off over Novig or after Close | **Real** | `AppDark.start` counts the user, then `apply` runs on its own thread and only waits for `WORK`; it never looked at `users`. A Close, or a switch to Novig (`Screen` calls `AppDark.restore` first), could run before `apply` got `WORK`, so the black screen / panel-off landed AFTER the restore, on top of Novig. `restore()` also left the pending `RESTORE` and `PANEL_CHECK` posted. | `apply` does nothing when no video is counted any more, checks again before the panel step, and undoes at once what it switched if the video ended meanwhile. `restore()` cancels `RESTORE` and `PANEL_CHECK` when no video is counted. |
| M B4.1: `kb` and `panel` not gated on `appMode` for `launch=` | **Real** (defence in depth: today's tablet never sends them with `launch=`) | `Screen.video`: `dens/fs/mo` were `appMode`-gated, `kb` and `panel` were not. | `kb` only for an app on a display of its own. `panel` refused for a `launch=` request (still allowed for the Screen tab's mirror, which legitimately uses it). |
| M B4.3: a failed restore-before-Novig retries every 15 s WHILE Novig runs, changing settings under it | **Real** | `restoreBeforeRealScreen` started `retryLater`, whose loop writes font/density/animations/keyboard back whenever Shizuku answers, whether Novig is open or not. | **Behaviour change.** Before opening an app that stays on the phone's own screen, the phone tries once more 1.5 s later; if something is still LinkMeter's, the app is NOT opened and the tablet gets the reason ("…could not be put back yet… LinkMeter keeps trying; try again in a moment"). The retries keep running in the background, so the next try works. Journal line "app on the phone's own screen NOT opened". |
| M B4.4: the phone's own Novig check uses only the default words and no label | **Real** | `launchHereLocked` called `RealScreenRules.stays(pkg, "", DEFAULT_WORDS)`. | The tablet now sends its own words with every switch (`&rw=`); the phone adds them to the defaults and passes the app's real label. An older tablet sends none: the defaults still count. |
| G B5.1: `restoreNow()` does not retry a failed restore | **Real** | `restoreNow` returned `restore(...)` with no `retryLater`, unlike every other restore path. | Retries like the others. |
| G B5.2: Kalshi → Novig with the location kept on starts a 15 s retry thread for nothing | **Real** | `restoreBeforeRealScreen(c, true)` always called `retryLater`; `holding()` counts the location, which this app keeps on on purpose. | `holding(c, withLocation)`; the retry starts only when something other than the kept location is still changed. |
| M B7: a failed or cut-off one-shell read makes density restore RESET a density the user had set | **Real** | `readAll()` returned output even when timed out; `densityLocked` took "no Override density line" as "the user had no override" and journalled `origDensity=reset`. | `readAll` drops a timed-out read. Density believes a read only when it names the physical density (`PhoneReadings.densityReadWhole`, tested); otherwise it reads again, and with no whole answer the density is not changed at all. |
| M B7 "same pattern in motionBack" | **Real** (first judged "not a bug"; the pre-release review showed otherwise) | `Priv.run` does not throw for a slow or empty answer, so motionBack and keyboardBack took an empty read as "the user changed it", cleared their journal and reported "back". | Both now refuse to clear anything without a whole read (pre-release R2). |
| G S3: text size and density each sleep (0.8 s + 1.2 s) | **Real** | `fontLocked` slept 800 ms, `densityLocked` 1200 ms, one after the other, inside `begin`. | Both writes (and the keyboard, location and animation steps) go first; one wait, as long as the longest (1.2 s), before the app's display is made. Saves up to 0.8 s on a cold Run app start. |
| G B1: `confirmOnDisplay` falsely fails slow cold starts | **Partly** | The review's mechanism (old app stays RESUMED on the display through B's whole cold start) does not match Android: the old activity pauses first, the display then shows nothing resumed, which round 40 already took as "done" (UNKNOWN). But a false "did not come up" IS possible when the old app's pause is slow, and certainly when the new app shows another package's screen first (M B1.3: trampolines, sign-in hubs, Chrome custom tabs). | `DisplayTop.where(.., before)`: another package than the old app on the display = HANDED_OFF = success. The old app still shown now gets up to 4 s (was about 2 s) before "not there". Tested in `DisplayTopTest`. |
| G S1, M B1.1-B1.2: fixed 250 ms first wait, up to 5 dumps, no Probe line, the A15's dump shape unknown | **Real** | `Thread.sleep(i == 0 ? 250 : 400)`; a journal line only on failure. | First look after 100 ms, then 150/200/250…700 ms (`DisplayTop.delayBefore`). Every switch writes one line to the journal and the Probe ("Run app switch: … there / not there / taken as done, after N ms, K looks; seen 0: …; 7: …"), and when the dump had no line it could read, the raw dump itself, so one switch on the A15 settles the Android 17 format question. "On the phone's own screen" is believed after 1 s (a task being moved shows there for a moment). |
| M B1.3 / B1(d): other-package screens on the display counted as failure | **Real** | see G B1 | see G B1 (HANDED_OFF). Known residual: if the app from before was itself showing another package's screen, a switch that did not happen reads as HANDED_OFF (taken as done, as before round 40). |
| M B2: newest-wins has a window where an ended request still opens its app and waits 12 s | **Partly** | Real: no `gone` check before either `launchOnDisplay`, and `awaitFirst` ignored `gone` (it relied on the helper's death breaking the read). The worst case (two displays at once) is inferred, not shown. The mirror case is listed under Deferred, and two tablets ping-ponging is outside the one-tablet product. | `gone` checked before each `launchOnDisplay`; `awaitFirst(ms, why, gone)` stops within 0.1 s of a newer request. Not changed: mirror vs live app, two tablets. Needs device (Close + reopen fast, Home → Novig during a slow start). |
| M B8: queued switches all run, even when already replaced | **Real** | `launchHere` ran every waiting switch in order under `LAUNCH_LOCK`. | Phone side newest-wins: a switch still waiting when a newer one arrives is not opened ("A newer switch replaced this one", which the tablet does not show for an older switch), and a running confirmation stops looking once a newer switch waits. |
| G B3, M B3a/b: a failed touch-line connect schedules no retry; the 5 s pause outlives the 2.5 s life of a held tap | **Real** | `connectCtl`'s `fc == null` branch set `ctlFailedAt` and returned; only a later touch tried again, at 5 s, when `HeldLines` (2.5 s) had already dropped the tap. A toast on every failure. | The failure schedules the retry itself when something is held. First pause after a failure 1 s (inside the 2.5 s), then 5 s while it stays down. The "Touch is not available" toast once per outage. |
| G B6, M B3d: Home before the touch line ever connected force-stops the app | **Real** | `launchCap` is null until the first connect; `switchPicker` then fell to `restartWithPicker()`. | While the first connect is under way (`ctlTrying`) Home waits for the line, as it already did after a blip. |
| G B7: two quick taps on Home open two lists | **Real** | `switchPicker(false)` had no guard; each tap fetched the list and showed a dialog. | A second Home while the list is coming or open is ignored. |
| G B4: turning the tablet with the keyboard up ends typing | **Real** | On an orientation change `insetsChanged` sets `insetsWork = false` and a 0 height; `keyboardNow` then called `keyboardClosed()` (typing off) though no source could see the keyboard. | `keyboardClosed()` only when a source that can see the keyboard says it is gone (`measured()`). Residual: a keyboard actually dismissed during the turn may leave typing on until the next field change (the pre-round-39 fallback). Needs device. |
| G S2, G C1, G F1: the first picker lower-cases on every key, is written twice, has no recent apps | **Real** | `showPicker` built lower-case strings per key per app; `switchPicker` had its own copy of the same list. | One `AppList` for both: keys and marks worked out once, the list refilled without a redraw per row, recent apps (still on the phone) at the top of the first pick too. |
| G C2: stacked javadocs in `Screen.java` | **Real** | `mayClose` had two javadocs; `SESSION_GEN` carried `SESSION_BEGUN`'s. | Fixed. |

## Wrong or not taken, with the reason

| Finding | Verdict | Why |
|---|---|---|
| G B1's mechanism (old app stays resumed through a cold start) | **Wrong as written** | Android pauses the old activity before resuming the new one; the display then shows nothing resumed, which was already "done". The real false-failure cases are handled above. |
| M B2 two tablets ping-pong | **Not in scope** | One tablet is the product; a second client is not supported. |

## Deferred, with the reason

| Finding | Why it waits |
|---|---|
| M B5: resident switched-away apps, Flip, close-from-Recents, task cap | GUI round (needs the panel space of the Deck rail first); `RecentApps.previous()` is kept for Flip. Battery cost is real but is a design decision for Tj. |
| M B6: Texts badge arithmetic and the 2,000-row walk | Texts round (badge model redesign, deferred in round 40 too). |
| M B9: keyboard edges (first-open baseline, floating keyboards, partial pan) | Needs the tablet: more code without a device result would be guessing. |
| M B10: panel labels, edge hold 220 ms, Novig `SENSOR_PORTRAIT`, dead code `EdgeSwipe.ended` / `MotionPlan.isOff` | GUI batch; the dead code is tested and harmless. |
| M B3c: taps sent while the phone has no app display yet are dropped phone-side | Needs a protocol change (a "wait" answer or a phone-side queue): Route 1 round. |
| M B2: a Screen tab mirror does not end a running Run app request | Real in code (`Screen.java`, newest-wins covers app and `launch=` requests only). Whether one picture at a time should be enforced phone-side is a product choice; not changed without Tj. |
| M B3d: a stale `launchCap=true` after a phone downgrade | Edge case; corrects itself on the next connect. |
| Probe: held-line drops | Small, next round; the switch and settings lines (the bigger blind spots) are in. |

## Device checks (the binding constraint; nothing here was run on a device)

1. **Switch format on Android 17**: Run app → Home → pick another app. Then Probe phone: the line "Run app switch:" should say "there" with
   a few hundred ms. If it says "taken as done: this phone's dump shape is not known", send the whole line (it carries the raw dump).
2. **Sign-in / custom tab apps**: switch to an app that opens a Google sign-in or a browser tab first: it should open, not say "did not come up".
3. **Novig untouched**: Run app with a normal app, then switch to Novig: text size, density, animations and keyboard should be the user's own
   while Novig is open (Developer options animation scales). If Shizuku is slow, the tablet may now say Novig "was not opened… try again
   in a moment" instead of opening it on a changed phone.
4. **Touch blip**: turn Wi-Fi off/on for a second during Run app, tap once: the tap should land within about a second.
5. **Home right after start**: tap Home within 1-2 s of "Starting…": a short "touch line is coming back" message, not a restart.
6. **Turn the tablet with the keyboard up**: typing should keep working.
7. **Cold Run app start with everything on** (text size, density, keyboard, animations): Probe "Run app settings:" should show all four
   set (pre-release R7).
8. The touch-line retry helps when the phone's helper refuses quickly (restarting); a phone that does not answer at all still loses a
   tap older than 2.5 s (pre-release R4b).

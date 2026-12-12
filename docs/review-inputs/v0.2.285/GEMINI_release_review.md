# LinkMeter Release Review — v0.2.285 (Round 40)

- **Reviewer**: Gemini
- **Date**: 2026-12-12
- **Repo / Release Reviewed**: `https://github.com/tjshea90/LinkMeter`, branch `main`, tag `v0.2.285` (`b2bf874`, 8 commits after `v0.2.279` / `85d1faa`, 28 files changed, +2,084 / -137 lines)
- **Code Access**: Full read-only access to the repository, diffs, tests, and docs (`docs/ROUND40_FINDINGS.md`, `docs/PRERELEASE_REVIEW_v0.2.285.md`, `docs/plan/progress/round40.md`, `HANDOFF.md`). No code was modified, no PRs opened, and nothing pushed.
- **Target Hardware (fixed)**:
  - **Phone (sender, hotspot host)**: Samsung Galaxy A15 5G (`SM-S156V`), MediaTek Dimensity 6100+ (`MT6835`), Mali-G57 MC2, 4 GB RAM, Android 17, One UI, Battery Saver often ON.
  - **Tablet (receiver)**: Android 10 Go edition, MediaTek `MT8168` (quad-core Cortex-A53 @ 2.0 GHz, Mali-G52 MP1), 32-bit ARMv7 (`armeabi-v7a`), 2 GB RAM, `600×1024` (~170 dpi).
  - **Link**: 2.4 GHz phone hotspot.
- **Verification Note**: Every finding below is verified directly against `b2bf874` source lines. Like `v0.2.279`, `v0.2.285` has not yet been run on the physical A15 + MT8168 hardware (`HANDOFF.md:11`). Previously deferred items in `docs/ROUND40_FINDINGS.md` (GUI hub drawer/icon grid/flip, Route 1 persistent session, `M1` screen-share Enter, `P1` PopupWindow removal, `P2` partial wake lock, `A7` badge model) are intentionally not resubmitted.

---

## Executive Summary — Top 5 Highest-Impact Findings

1. **B1 (High — App Switch Desync)**: `Screen.confirmOnDisplay` + `DisplayTop.where` treat any cold-starting app that takes >1.85 s on Battery Saver as `NOT_THERE` (because the previous app is still resumed on the virtual display), showing a false error and leaving `AppStream.pkg`, Recents, reconnect, and Close pointing to the old app while the new app finishes opening on screen.
2. **B2 (Medium — Concurrency Race over Novig / Close)**: `AppDark.apply()` never re-checks `users > 0` under `LOCK` after acquiring `WORK`, so an in-flight blackout/panel-off thread from a just-closed virtual-display app can still black out and shut off the phone's panel right on top of Novig (or after Close); `AppDark.restore()` also skips clearing pending `RESTORE`/`PANEL_CHECK` callbacks.
3. **B3 (Medium — Broken Touch-Line Retry)**: `AppStream.connectCtl()` never schedules `ctlRetry` when `CtlChannel.open` fails (`fc == null`), and its 5,000 ms failure cooldown exceeds `HeldLines.MAX_AGE_MS` (2,500 ms), guaranteeing that any tap held during a connect failure expires before `ctlRetry` runs.
4. **B4 (Medium — Rotation-with-Keyboard Regression from R7)**: Resetting `KeyboardWatch.works` and `AppStream.insetsWork` on rotation emits `0` height into `keyboardNow()`, which triggers `keyboardClosed()` and flips `typingOn = false` while the keyboard is still open—disabling `guessKeyboard()` panning and breaking the Type button toggle.
5. **S3 (Medium — Launch Latency)**: `AppSession.begin()` sleeps 800 ms after `font_scale` and another 1,200 ms after `wm density` sequentially (2.0 s total) even though both trigger the same configuration relayout; batching the two writes before a single 1,200 ms settle cuts 800 ms from every cold Run app launch.

---

## Round 40 & Pre-Release (R1–R7) Verification Scorecard

| Round 40 / Pre-Release Fix | Code Verification in `v0.2.285` (`b2bf874`) |
|---|---|
| **H1 / R1** Newest-wins `LiveApp`, `APP_DISPLAY` `compareAndSet`, `gone` checks, `own()`, H.265 retry guard | **Verified solid.** `APP_DISPLAY` is only set by `appMode` and cleared by `compareAndSet(built.displayId, 0)`. `own()` sets `cur` before checking `gone` (paired with `endAndWait` setting `gone` before reading `cur`), and `gone` is checked after wake/unlock, `AppSession.begin`, `BuiltInVideo.awaitNone`, each `BuiltInVideo.open`, before H.265 retry, and before `Http.headOpen`. |
| **M5 / S1** Single-shell `PhoneReadings.READ_ALL` + one-call `MotionPlan` write/read-back | **Verified solid.** Reconnects now take 1 shell call instead of ~9–13. One small speed win remains when both `font_scale` and `wm density` change on a cold start (see **S3**). |
| **M2 / R2** `AppSession.recover` & `retryLater` 15 s × 20 retries | **Mostly solid, 2 gaps.** Works in `recover()` and delayed `RESTORE`, but `restoreNow()` (`AppSession.java:310`) still omits `retryLater()`, and `restoreBeforeRealScreen(c, true)` spawns an unnecessary 15 s thread when `locSet` is intentionally kept (see **B5**). |
| **R3** `AppSession` generation counter (`gen` / `BEGAN_GEN`) | **Verified solid.** Guarded under `LOCK`, prevents late `end()` from decrementing a post-reset Novig session. (Minor stacked Javadoc left at `Screen.java:1396-1405`; see **C2**.) |
| **B3 / R4** Restore `AppSession` & `AppDark` before Novig opens | **Partial.** `AppSession.restoreBeforeRealScreen` works, but `AppDark.apply()` has a `users == 0` race and `AppDark.restore()` does not cancel `RESTORE`/`PANEL_CHECK` callbacks (see **B2**). |
| **M4 / B2** `Shift+Enter` (`k 66 s`) through `RemoteKeyboard` | **Verified solid.** `TypingMirror.shifted(line)` reaches `RemoteKeyboard.key(code, shifted)` -> `RemoteField.enterShifted()`. Multi-line fields insert `\n`; single-line fields keep their editor action. |
| **B6 / C2** `RemoteKeyboard` `lastState` reset, `onStartInputView` re-emit, `APP_DISPLAY == 0` drop | **Verified solid.** `lastState` clears in `onDestroy()`, changed `EditorInfo` re-emits `showLine`, `onShowInputRequested` leaves immediately when `!AppSession.active()`, and `Screen.ctl` drops all lines (`t` and `k` included) when `APP_DISPLAY == 0`. |
| **M3 / R5 / R6** `DisplayTop` confirmation, `LAUNCH_LOCK`, `okGen` | **Partial.** `topResumedActivity` skip (R5) and `LAUNCH_LOCK`/`okGen` (R6) are clean, but `DisplayTop.where()` misclassifies slow cold starts as `NOT_THERE` when switching from an already-resumed app (see **B1** and **P1**). |
| **B1 / R7** Rotation keyboard reset (`KeyboardWatch`, `insetsChanged`, `stageFullH`) | **Partial.** `stageFullH` resets on width change (`AppStream.java:481`) and `fullBottom`/`restingInset` reset on turn, but resetting `works`/`insetsWork` triggers `keyboardClosed()` while an open keyboard is still visible (see **B4**). |
| **B4 / A9** Recents deduplication & `RECENT.closed(pkg)` | **Verified solid.** Deduplicated in `switchPicker(false)` and removed on Close app. (Initial `pick()` still omits Recents at the top; see **F1**.) |
| **A8 / S2** Phone `/screen/apps` 10-min cache & tablet search keys | **Partial.** Phone cache works cleanly; tablet pre-computed search keys landed in `switchPicker(false)` only, not `showPicker()` (see **S2**). |
| **A4 / A11** Touch-line blip handling & held-tap retry | **Partial.** `A11` works once `launchCap` is known, but not during initial connect (`launchCap == null`, see **B6**); `A4` retry timing conflicts with `HeldLines.MAX_AGE_MS` and misses `fc == null` (see **B3**). |
| **B5, B7, G1, L1, Q1–Q3** Edge hold, SMS 2000 cap, Sound icon, Novig post-after-dismiss, Javadocs | **Verified solid.** All five fixes match their claims in code. |

---

## Findings

### B1 — `confirmOnDisplay` falsely fails slow cold starts on Battery Saver, desyncing `AppStream.pkg`
- **Category**: Bug Fix | **Area**: Feel / App Switching
- **Impact**: High | **Effort**: Small
- **Evidence** (verified in code):
  - `app/src/main/java/com/tj/linkmeter/DisplayTop.java:77-92`
  - `app/src/main/java/com/tj/linkmeter/Screen.java:1595-1623`
  - `app/src/main/java/com/tj/linkmeter/AppStream.java:1260-1279`
- **Problem**: When switching from App A (already resumed on Display `d`) to App B via `/screen/launch`, App A remains the `ResumedActivity` on Display `d` while App B's process spawns and runs `onCreate`/`onResume`. During that window, `DisplayTop.where(out, AppB, d)` finds `here = {AppA}` (non-empty) and returns **`NOT_THERE`** (`DisplayTop.java:88-90`), **not** `UNKNOWN`. The comment at `Screen.java:1613` assumes a slow-starting app produces `UNKNOWN` after 2 s, which only happens if Display `d` has no resumed activity at all. On the Galaxy A15 (`SM-S156V`) with Battery Saver ON, cold-starting Chrome, Reddit, or a trading app routinely takes 2.5–4.5 s—past `confirmOnDisplay`'s 1.85 s loop (`250 + 4×400 ms`). `confirmOnDisplay` then returns an error, the tablet shows `"Could not open <AppB>"` and keeps `pkg = AppA`, and a second later App B finishes starting on Display `d`. From that point on, `AppStream.pkg`, Recents, reconnect, and **Close app** all act on App A while App B is what's on screen.
- **Fix**:
  1. Distinguish a true `ELSEWHERE` hit (Android moves an existing Display-0 task to front within ~300 ms, so 2 consecutive `ELSEWHERE` reads can fail fast—see **P1**) from `NOT_THERE` while the old app is still resumed.
  2. When `last == NOT_THERE`, give cold starts up to ~4.0 s (e.g., sleep schedule `150, 300, 450, 650, 900, 1200 ms` = 3.65 s plus shell latency ~4.5 s).
  3. Optionally pass the previous package (or snapshot `DisplayTop.resumed` once before `am start`—or check `pidof <pkg>` at timeout): if the app's process is alive and not `ELSEWHERE`, treat timeout as `UNKNOWN` (success) rather than desyncing `AppStream.pkg`.
- **How to test on A15 + MT8168**: Turn Battery Saver ON on the A15, force-stop Chrome (or Kalshi), open a lightweight app (e.g., Calculator) in Run app, then use Home -> Chrome. Verify the switch succeeds without a false `"did not come up"` toast, and pressing Close app stops Chrome rather than Calculator.
- **Risks / trade-offs**: Slightly longer wait (~3.5–4 s instead of 2 s) only when an app genuinely crashes on launch; zero extra cost for successful switches (which return on the first `HERE` match) or `ELSEWHERE` failures (which fail faster).

---

### B2 — `AppDark.apply()` can black out / turn off the phone panel over Novig or after Close
- **Category**: Bug Fix | **Area**: Feel / Lifecycle
- **Impact**: Medium | **Effort**: Small
- **Evidence** (verified in code):
  - `app/src/main/java/com/tj/linkmeter/AppDark.java:57-91, 152-180`
  - `app/src/main/java/com/tj/linkmeter/Screen.java:897-907`
- **Problem**: `AppDark.start()` spawns `"linkmeter-appdark"` asynchronously (`AppDark.java:68-74`). Inside `apply()` (`AppDark.java:152-172`), after acquiring `WORK`, it runs `Menus.openBlackout(c)` and `panelOffLocked(c)` (which can block up to 25 s) **without ever checking whether `users > 0`**. If the user closes a virtual-display app or switches to Novig within a second or two—before `"linkmeter-appdark"` finishes—`AppDark.stop()` drops `users` to `0` and `Screen.java:902` calls `AppDark.restore(c)`. If `AppDark.restore(c)` acquires `WORK` first, it sees `panelOff == false` and returns; then `"linkmeter-appdark"` acquires `WORK` and opens `BlackoutActivity` + switches the phone's panel OFF right on top of Novig (or after Close). Additionally, `AppDark.restore(c)` (`AppDark.java:175-180`) does not call `H.removeCallbacks(RESTORE)` / `H.removeCallbacks(PANEL_CHECK)` (noted in Pre-release R4's recommendation but omitted in `de7c247`).
- **Fix**:
  - In `AppDark.apply()`, after `synchronized (WORK)`: check `if (!active()) return;` before `openBlackout`, check again before `panelOffLocked(c)`, and if `!active()` right after `panelOffLocked(c)` succeeds, immediately call `panelOnLocked(c)` and `BlackoutActivity.closeNow()`.
  - In `AppDark.restore(c)`, clear pending callbacks under `LOCK`: `H.removeCallbacks(RESTORE); H.removeCallbacks(PANEL_CHECK);`.
- **How to test on A15 + MT8168**: Enable black screen + panel off, open any virtual-display app, and immediately swipe Home -> Novig (or Close app) as soon as the first frame appears. Confirm the phone's screen stays lit on Novig and does not turn black or blank a moment later.
- **Risks / trade-offs**: None; strictly closes a real background-thread race.

---

### B3 — `AppStream.connectCtl()` misses `ctlRetry` on failure, and its 5 s cooldown outlives `HeldLines.MAX_AGE_MS` (2.5 s)
- **Category**: Bug Fix | **Area**: Input / Reconnect
- **Impact**: Medium | **Effort**: Small
- **Evidence** (verified in code):
  - `app/src/main/java/com/tj/linkmeter/AppStream.java:794-846`
  - `app/src/main/java/com/tj/linkmeter/HeldLines.java:16, 45-73`
- **Problem**: Round 40 (Mica A4) kept `held` lines across a connect failure and added `ctlRetry` at `5000 - since + 50` ms (`AppStream.java:804`). Two issues break this in practice:
  1. When `CtlChannel.open` fails (`fc == null`, `AppStream.java:832-837`), `ctlRetry` is **never scheduled**. If the user tapped once during a Wi-Fi blip and waited, `connectCtl()` is never retried until they tap again.
  2. `ctlFailedAt` enforces a **5,000 ms** cooldown (`AppStream.java:799`), whereas `HeldLines.MAX_AGE_MS` is **2,500 ms** (`HeldLines.java:16`). Any tap held when `fc == null` (or during the first 2.5 s of the cooldown) is >5 s old when `ctlRetry` finally runs and is guaranteed to be dropped by `HeldLines.drain()`.
- **Fix**: Track `ctlFailStreak` (reset to `0` on connect): use a `1000 ms` cooldown on the first failure (`ctlFailStreak == 1`) and `5000 ms` on subsequent failures, and in the `fc == null` branch schedule `ctlRetry` after the cooldown whenever `!held.isEmpty()` (showing the toast only on `ctlFailStreak == 1` or every 5 s so it never spams).
- **How to test on A15 + MT8168**: Toggle hotspot briefly or restart the phone touch helper while tapping a button in Run app; verify the touch line reconnects within ~1–1.5 s and delivers a fresh tap without needing a second tap.
- **Risks / trade-offs**: One extra reconnect attempt after 1 s on a transient blip; backs off to 5 s if the link is genuinely down.

---

### B4 — Rotating the tablet while the keyboard is open flips `typingOn = false`, disabling pan and breaking Type
- **Category**: Bug Fix | **Area**: Input / Display
- **Impact**: Medium | **Effort**: Small
- **Evidence** (verified in code):
  - `app/src/main/java/com/tj/linkmeter/KeyboardWatch.java:114-122, 134-137`
  - `app/src/main/java/com/tj/linkmeter/AppStream.java:997-1001, 1017-1029, 1081-1099`
- **Problem**: Pre-release R7 resets `works = false` (`KeyboardWatch.java:121`) and `insetsWork = false` (`AppStream.java:1000`) on orientation change so a stale baseline isn't trusted. However, on that same layout pass both `KeyboardWatch.look()` and `insetsChanged()` compute `h = 0` and call `keyboardNow()` with `px == 0`. `AppStream.java:1024` checks `if (wasUp && px == 0)` **without checking `measured()`**, so it immediately calls `keyboardClosed()`, which sets `typingOn = false` (`AppStream.java:962`). If Android 10 keeps the soft keyboard up across the rotation, `measured()` is `false` AND `typingOn` is `false`: `repan()` skips `guessKeyboard()` (leaving the text field covered), and pressing the panel's **Type** button calls `openKeyboard()` instead of `closeKeyboard()`.
- **Fix**: Change `AppStream.java:1024` from `if (wasUp && px == 0)` to `if (wasUp && px == 0 && measured())`. When `measured()` just became `false` because of a rotation reset, `typingOn` stays `true` so `repan()` uses `guessKeyboard()` (for the new orientation) and **Type** still toggles cleanly.
- **How to test on A15 + MT8168**: Tap a bottom chat field in portrait so the tablet keyboard opens and pans the view, rotate the tablet to landscape while the keyboard stays open, and confirm the view remains panned above the keyboard and one press of Type closes it.
- **Risks / trade-offs**: If Android 10 *dismisses* the keyboard automatically during rotation, `typingOn` remains `true` until Back or Type is tapped once (matching the pre-R7 fallback behavior whenever a keyboard hasn't been measured yet in the new orientation).

---

### B5 — `AppSession.restoreNow()` still omits retry on failure; `restoreBeforeRealScreen(c, true)` spawns an unnecessary 15 s thread on Kalshi → Novig
- **Category**: Bug Fix | **Area**: Cost / Lifecycle
- **Impact**: Medium | **Effort**: Small
- **Evidence** (verified in code):
  - `app/src/main/java/com/tj/linkmeter/AppSession.java:281-294, 300-311`
  - `app/src/main/java/com/tj/linkmeter/PhoneTidy.java:127`
- **Problem**:
  1. `AppSession.restoreNow(c)` (called by `PhoneTidy`, "Put the phone to rest") returns `restore(appCtx, true)` at line 310 without calling `retryLater(appCtx)`. If Shizuku is busy or restarting at that moment, density, font size, keyboard, and animations remain altered until LinkMeter's service next starts (flagged in Pre-release R2, missed in `de7c247`).
  2. In `restoreBeforeRealScreen(c, keepLocation)` (`AppSession.java:292`), when switching from an app with location ON (e.g., Kalshi) to Novig (`keepLocation = true`), `restore(appCtx, false)` intentionally leaves `locSet = true`. Line 292 then calls `retryLater(appCtx)`, which checks `!holding(c).isEmpty()`—true because of `"location switched"`—and spawns a `linkmeter-appsession-recover` thread that sleeps 15 s and exits on every Kalshi → Novig switch.
- **Fix**:
  - In `restoreNow(c)` (`AppSession.java:310`), call `retryLater(appCtx)` after `restore(appCtx, true)` before returning.
  - Add a package-private `holding(Context c, boolean includeLocation)` helper and call `if (!holding(appCtx, !keepLocation).isEmpty()) recover(appCtx, true);` in `restoreBeforeRealScreen()`.
- **How to test on A15 + MT8168**: Trigger "Put the phone to rest" while Shizuku is temporarily stopped, then restart Shizuku within 2 minutes and verify `AppSession.holding()` clears automatically.
- **Risks / trade-offs**: None.

---

### B6 — Tapping Home during the first 1–2 s before `ctl` connects (`launchCap == null`) force-stops the app
- **Category**: Bug Fix | **Area**: Feel / App Switching
- **Impact**: Low | **Effort**: Small
- **Evidence** (verified in code):
  - `app/src/main/java/com/tj/linkmeter/AppStream.java:792, 812, 1120-1136`
- **Problem**: `launchCap` is `null` until `CtlChannel.open` succeeds (`AppStream.java:840`). If the user opens the side panel and taps Home right as an app starts (while `ctlTrying == true` and `cc == null`), line 1122 (`Boolean.TRUE.equals(launchCap)`) evaluates to `false`, so line 1129 falls through to `restartWithPicker()`—setting `closeOnPhone = true`, force-stopping the app, and tearing down the virtual display.
- **Fix**: Change line 1122 to `if (!real && (cc == null || cc.isDead()) && (Boolean.TRUE.equals(launchCap) || ctlTrying))` so an initial in-flight touch connection waits instead of falling back to the legacy teardown path.
- **How to test on A15 + MT8168**: Open a Run app, immediately swipe the right edge and tap Home before `ctl` connects; confirm it shows `"The touch line is coming back"` instead of closing the app.
- **Risks / trade-offs**: On a pre-Round-39 phone, the user waits ~0.5 s for `ctlTrying` to finish before the legacy picker runs.

---

### B7 — Rapid double-tap on Home in `switchPicker(false)` opens two stacked dialogs
- **Category**: Bug Fix | **Area**: GUI
- **Impact**: Low | **Effort**: Small
- **Evidence** (verified in code):
  - `app/src/main/java/com/tj/linkmeter/AppStream.java:1151-1231` (compare with `PICK_GEN` at `AppStream.java:172, 193`)
- **Problem**: `pick()` uses `PICK_GEN` to drop stale `/screen/apps` callbacks, but `switchPicker(false)` has no generation or in-flight guard. Tapping Home twice before `/screen/apps` returns opens two stacked `AlertDialog`s.
- **Fix**: Add `private int homePickGen;` (UI thread only), increment it before `Call.runOverHotspot(..., "/screen/apps", ...)`, and return early if `!open || g != homePickGen`.
- **How to test on A15 + MT8168**: Tap Home twice quickly while the hotspot is under load; confirm only one dialog appears.
- **Risks / trade-offs**: None.

---

### S1 — Speed up `confirmOnDisplay` warm switches and fail fast on `ELSEWHERE`
- **Category**: Speed & Battery/CPU Improvement | **Area**: Feel / Cost
- **Impact**: Medium | **Effort**: Small
- **Evidence** (verified in code):
  - `app/src/main/java/com/tj/linkmeter/Screen.java:1595-1623`
  - `app/src/main/java/com/tj/linkmeter/DisplayTop.java:24`
- **Problem**: Every in-stream switch waits a fixed `250 ms` before its first `DisplayTop.READ` check, then runs a full `dumpsys activity activities` shell command (~150–400 ms on One UI). Even a warm app that switches in 50 ms sits behind the `"Opening…"` banner for ~450–650 ms. Worse, when an app is already open on Display 0 (`ELSEWHERE`), the loop still runs all 5 `dumpsys activity activities` calls (5 shell spawns + 5 full ActivityManager dumps in 2 s), burning `system_server` CPU on a Battery-Saver-throttled A15.
- **Fix**: Start the first check at `100 ms` (then `250, 400, 600, 850, 1100 ms`), and break early after 2 consecutive `ELSEWHERE` reads (`100 ms` and `350 ms`) instead of running 3 more `dumpsys` calls.
- **How to test on A15 + MT8168**: Switch between two already-open apps (e.g., Chrome and Calculator) via Recents and time how fast `"Opening…"` disappears; also try switching to an app already open on the phone's screen and confirm the error returns in ~0.5 s instead of ~2.5 s.
- **Risks / trade-offs**: None; 2 consecutive `ELSEWHERE` reads ~250–350 ms apart still leave room for an activity reparenting from Display 0.

---

### S2 — Pre-compute search keys in `showPicker()` too (and eliminate per-keystroke allocations on the 2 GB tablet)
- **Category**: Speed & RAM/GC Improvement | **Area**: GUI / Cost
- **Impact**: Low | **Effort**: Small
- **Evidence** (verified in code):
  - `app/src/main/java/com/tj/linkmeter/AppStream.java:218-275` vs `1159-1231`
- **Problem**: Round 40 (Mica A8) pre-computed lowercase search keys and `RealScreenRules.stays()` labels in `switchPicker(false)`, but left the initial Run app picker (`showPicker()`, lines 231–243) lowercasing every app name/package and running `RealScreenRules.stays()` on every single keystroke—allocating hundreds of short-lived strings per key on the 2 GB MT8168 tablet.
- **Fix**: Extract a shared helper (also resolves **C1** and **F1**) so both `showPicker()` and `switchPicker(false)` pre-compute `keys` and `rows` once per dialog open.
- **How to test on A15 + MT8168**: Open Run app from the Screen tab and type quickly into `"Search the phone's apps"`; confirm zero keystroke stutter.
- **Risks / trade-offs**: None.

---

### S3 — Combine `font_scale` + `wm density` writes before a single 1.2 s settle sleep
- **Category**: Speed Improvement | **Area**: Feel
- **Impact**: Medium | **Effort**: Small
- **Evidence** (verified in code):
  - `app/src/main/java/com/tj/linkmeter/AppSession.java:117-122, 469-492, 575-599`
- **Problem**: On a cold Run app launch when both `font_scale` and `wm density` change, `fontLocked()` writes `font_scale` and sleeps **800 ms** (`AppSession.java:484`), then `densityLocked()` writes `wm density` and sleeps another **1,200 ms** (`AppSession.java:591`). Both changes trigger Android's exact same configuration relayout pipeline, so sleeping twice wastes 800 ms on every cold start.
- **Fix**: Return a boolean or delay from `fontLocked()` / `densityLocked()` (or write both settings before sleeping) and run one settle sleep: `1200 ms` if density changed, `800 ms` if only font changed, `0 ms` if neither changed.
- **How to test on A15 + MT8168**: Cold-start an app with both `appMatchDensity` and custom `appTextPct` enabled; verify app launch is ~0.8 s faster and text renders at the expected size without clipping.
- **Risks / trade-offs**: Low; if One UI needs density settled before `font_scale` on Android 17, write `wm density` first, then `font_scale`, then sleep 1,200 ms.

---

### C1 — Unify the duplicated searchable app-picker UI in `AppStream.java`
- **Category**: Code Improvement | **Area**: Other
- **Impact**: Low | **Effort**: Small
- **Evidence** (verified in code): `app/src/main/java/com/tj/linkmeter/AppStream.java:218-275` vs `1159-1231`.
- **Problem**: Two ~55-line copies of the exact same `LinearLayout` + `EditText` + `ListView` + `TextWatcher` picker exist in `AppStream.java`. They have already drifted: `switchPicker(false)` has `RECENT` at the top and pre-computed `keys`/`rows`, while `showPicker()` has neither.
- **Fix**: Extract one static `showSearchPicker(MainActivity act, String title, List<String> names, List<String> pkgs, PickCallback cb, Runnable onCancel)` helper used by both.

---

### C2 — Fix newly introduced stacked Javadocs in `Screen.java`
- **Category**: Code Improvement | **Area**: Other
- **Impact**: Low | **Effort**: Small
- **Evidence** (verified in code):
  - `app/src/main/java/com/tj/linkmeter/Screen.java:1396-1405` (`SESSION_BEGUN`'s Javadoc sits above `SESSION_GEN`'s Javadoc, introduced in `de7c247`)
  - `app/src/main/java/com/tj/linkmeter/Screen.java:1181-1183` (two stacked Javadocs above `mayClose`)
- **Fix**: Move line 1396 directly above `SESSION_BEGUN` (line 1405), and merge lines 1181–1182 into one comment.

---

### F1 — Show `RECENT` apps at the top of the initial Run app picker too
- **Category**: Feature / GUI Improvement | **Area**: GUI / Feel
- **Impact**: Medium | **Effort**: Small
- **Evidence** (verified in code): `app/src/main/java/com/tj/linkmeter/AppStream.java:204-215` vs `1163-1175`.
- **Problem**: `switchPicker(false)` (Home inside Run app) puts `RECENT` apps with a `↺` prefix at the top of the list, but the initial Run app launcher (`pick()`) lists all ~100+ apps alphabetically with no Recents section—forcing you to search or scroll every time you reopen Kalshi, Novig, or Chrome after closing Run app.
- **Fix**: Prepend `RECENT.others("")` (deduplicated with `HashSet`, matching `switchPicker(false)`) in `pick()` before calling `showPicker()`.
- **How to test on A15 + MT8168**: Open and close an app (or leave via pause), tap Run app again, and confirm recent apps appear at the top of the list.
- **Risks / trade-offs**: None; `RECENT` is already in-memory and resets cleanly on Close app (`RECENT.closed(pkg)`).

---

## Suggested 10-Minute On-Device Verification Checklist for `v0.2.285`

Because neither Round 39 (`v0.2.279`) nor Round 40 (`v0.2.285`) has been run on the A15 + MT8168 yet, test these in order before starting the GUI round:

1. **Reconnect & newest-wins (H1/R1)**: Open an app in Run app, toggle the tablet's Wi-Fi off for 3 s during `"Starting…"` and again while streaming; verify touches still land and only one virtual display exists in **Control > More > Probe phone**.
2. **Switch to Novig (B3/R4)**: From a virtual-display app with black screen + panel off + animations off, tap **Home > Novig**; verify the phone screen lights up, font/density/animations restore *before* Novig opens, and Novig accepts location.
3. **Shift+Enter & RemoteKeyboard (M4/B6)**: In a multi-line chat box, press the tablet keyboard's Enter (should insert a newline) vs the bar's Enter (should send); in a single-line search box, press Enter (should search). Close Run app and tap a text box on the phone within 5 s to confirm the phone's own keyboard returns immediately.
4. **App switching & `DisplayTop` on Android 17 (M3/R5/B1)**:
   - Open Chrome on the phone's own screen, then open Calculator in Run app -> **Home > Chrome** -> verify an error toast appears and Calculator stays tracked.
   - Force-stop a heavy app with Battery Saver ON, switch to it via **Home** -> watch whether it triggers **B1** (false `"did not come up"` toast after 2 s while the app still opens).
   - Run **Probe phone** and confirm the exact `dumpsys activity activities` format on Android 17.
5. **Rotation with & without keyboard (B1/R7/B4)**: Rotate portrait ↔ landscape with keyboard closed (no phantom pan), then rotate with keyboard open (check **B4**).
6. **Sound icon & Edge swipe (G1/B5)**: Toggle Sound in the side panel (waves lit vs crossed out) and tap/scroll near the right 22 dp edge (no sudden fling).

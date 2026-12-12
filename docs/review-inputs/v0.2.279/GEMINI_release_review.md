# LinkMeter `v0.2.279` Full Release Review

- **Reviewer:** Gemini
- **Date:** 2026-12-12
- **Repository:** `https://github.com/tjshea90/LinkMeter` (`main` branch)
- **Reviewed Release / Commit:** `v0.2.279` (tag `v0.2.279` at `2cec1c2`; `HEAD` at `85d1faa` including two `[no-release]` note commits)
- **Diff Reviewed:** `6fb43bf` (`v0.2.274`) -> `85d1faa` — **43 files changed, +3,235 / -87 lines** (Rounds 38 & 39: `RemoteKeyboard`, `RemoteField`, `KeyboardWatch`, `EdgeSwipe`, `HeldLines`, `MotionPlan`, `RecentApps`, `/screen/launch`, `X-Caps`, `SmsStore.incomingOnly`, Novig upright lock)
- **Code Access:** Verified directly against the cloned repo (strictly read-only; no files modified). All prior audit verdicts (`docs/AUDIT_REVIEW_2026-12-11*.md` and `docs/RUN_APP_HUB_PLAN.md`) were respected so previously settled/rejected items are not resubmitted.
- **Target Hardware:** Samsung Galaxy A15 5G phone (`SM-S156V`, Dimensity 6100+ / MT6835, Mali-G57 MC2, 4 GB RAM, Android 17 One UI, Battery Saver often ON) -> MediaTek `MT8168` tablet (Mali-G52 MP1, 2 GB RAM, ARMv7, Android 10 Go, `600×1024` ~170 dpi) over 2.4 GHz phone hotspot.

---

## Summary: Top 5 Changes That Will Help Most

1. **Fix `KeyboardWatch` phantom-keyboard bug after tablet rotation (B1):** `KeyboardWatch.fullBottom` never resets when rotating from portrait (`1024 px`) to landscape (`600 px`), permanently reporting a `424 px` phantom keyboard that breaks Back and pans the screen in landscape.
2. **Fix `Shift+Enter` (`k 66 s`) being stripped by `Screen.java:736` when `RemoteKeyboard` is active (B2):** `TypingMirror.keyOf("k 66 s")` discards the `" s"` shift flag and calls `RemoteKeyboard.key(66)`, which still *sends* chat messages instead of inserting a newline.
3. **Cut `AppSession.begin()` from 11–13 sequential Shizuku shell forks down to 2–3 (S1):** `motionLocked()` alone spawns **7** separate `Priv.run` shells on every launch and reconnect; batching reads/writes and caching applied state cuts **~1.0–1.8 seconds** off every start and reconnect.
4. **Fix Novig switching race & duplicate Recent apps in Home picker (B3 + B4):** Switching from a virtual-display app to Novig starts Novig before `AppSession` restores (`5 s` delay), violating *"no phone setting changed for Novig"*; and `switchPicker(false)` duplicates every recent app in the list while re-fetching `/screen/apps` over Wi-Fi on every tap.
5. **Fix `EdgeRoot` replay velocity burst + `MotionEvent` leak + Sound button icon (B5 + G1):** Replaying held edge drags in 0 ms on the phone turns slow right-edge scrolls into giant flings; restricting edge-swipe to the middle 50% removes the 220 ms delay on top-right/bottom-right buttons, and fixing the Sound icon (`Icons.Kind.MUTE` shown even when sound is ON) clears up immediate UI confusion.

---

## 1. Bug Fixes & Edge-Case / Recovery Issues

### B1. `KeyboardWatch.fullBottom` Never Resets on Rotation -> Permanent Phantom Keyboard in Landscape
- **Impact:** High | **Effort:** Small
- **Evidence (verified in code):** `KeyboardWatch.java:36, 111-115`; `AppStream.java:76, 470-475, 974-977`
- **Problem:** In `KeyboardWatch.look()` (`lines 111-115`), `if (r.bottom > fullBottom) { fullBottom = r.bottom; }` is a monotonic high-water mark that is **never reset when the tablet rotates**. If the user starts in portrait (`fullBottom = 1024`) and rotates to landscape (`r.bottom = 600`), `RemoteField.keyboard(1024, 600, minPx)` returns **`424 px`** permanently—even with no keyboard open! That immediately:
  - Poisons `AppStream.measuredKb[1] = 424` (`AppStream.java:994`).
  - Makes `keyboardUp()` return `true` forever (`AppStream.java:887-889`), so pressing tablet Back calls `closeKeyboard()` instead of sending Back (`k 4`) to the remote app!
  - Triggers false panning (`repan()`).
  - Similarly, `AppStream.restingInset` (`line 76`) is never reset to `-1` when `r - l != or - ol` (`line 471`).
- **Fix:** Track `lastWidth` in `KeyboardWatch` (or add `kbWatch.reset()` called from `AppStream.java:471` whenever `r - l != or - ol`): reset `fullBottom = 0; last = -1;` in `KeyboardWatch`, and reset `restingInset = -1; insetKb = 0; watchKb = 0;` in `AppStream.java:471-473`.
- **Test:** Open Run app in portrait, open/close keyboard once, rotate tablet to landscape, and verify Back still sends `k 4` to the phone app and the screen does not pan up without a keyboard.

### B2. `Shift+Enter` (`k 66 s`) Is Stripped by `Screen.java:736` When `RemoteKeyboard` Is Active
- **Impact:** High | **Effort:** Small
- **Evidence (verified in code):** `TypingView.java:139-141`; `AppStream.java:304`; `Screen.java:736-739`; `RemoteKeyboard.java:130-149`
- **Problem:** Round 39 added `TypingMirror.NEW_LINE (-66)` -> `"k 66 s"` so pressing Enter on the tablet keyboard inserts a newline instead of sending a chat message. That works in `ScreenTab` (which goes to `ShellMain`), **but in Run app with `RemoteKeyboard` active (`?kb=1`, default ON)**, `Screen.java:736` runs:
  ```java
  if (appCtl && ch == 'k' && RemoteKeyboard.canType() && RemoteKeyboard.ownsKey(TypingMirror.keyOf(line))) {
      RemoteKeyboard.key(TypingMirror.keyOf(line));
      continue;
  }
  ```
  `TypingMirror.keyOf("k 66 s")` returns `66` and **throws away the `" s"` shift flag**! `RemoteKeyboard.key(66)` (`RemoteKeyboard.java:138-145`) then executes `ic.performEditorAction(IME_ACTION_SEND)`—**still sending the chat message instead of inserting a newline!**
- **Fix:** Pass `TypingMirror.shifted(line)` into `RemoteKeyboard.key(int code, boolean shifted)`: when `code == KeyEvent.KEYCODE_ENTER && shifted`, commit `"\n"` directly (`ic.commitText("\n", 1)`) (or inject Shift+Enter if the field is single-line/WebView). Keep unshifted `k 66` (e.g., Ctrl+Enter or a Send action button) calling `performEditorAction`.
- **Test:** In Run app with auto-keyboard ON, open a chat app (e.g., Messages or Claude Duet), type a word, press Enter on the tablet keyboard, and confirm a newline is added instead of sending.

### B3. Switching From Virtual-Display App to Novig (`RealScreenRules`) Leaves Phone Settings Active for 5 Seconds
- **Impact:** High | **Effort:** Small
- **Evidence (verified in code):** `AppStream.java:1194-1201`; `AppSession.java:27, 98, 130`
- **Problem:** When switching from a virtual-display app to a `RealScreenRules` app (like Novig), `AppStream.switchTo()` (`lines 1197-1199`) calls `dlg.dismiss()` and **immediately** calls `new AppStream(act, newPkg, newLabel).show()`. Because `AppSession.end()` waits `RESTORE_DELAY_MS = 5000 ms` (`AppSession.java:27`) before restoring `RemoteKeyboard`, `MotionPlan` (`mo=2`), `font_scale`, and `density`, Novig launches on the phone's real screen while LinkMeter's keyboard and 0x animations are **still active**—directly violating the project's rule *"no phone setting changed for Novig"* (`docs/RUN_APP_HUB_PLAN.md:98-100`).
- **Fix:** In `Screen.java:799` (when `onScreen` is true, right after `BuiltInVideo.awaitNone(4000)`), call `AppSession.restoreNow(c)` (preserving `loc` if `loc == true`) **before** `showOnScreen(c, launch)` so `RemoteKeyboard`, `MotionPlan`, `font_scale`, and `density` are guaranteed restored before Novig starts!
- **Test:** Open Chrome in Run app (verify `animator_duration_scale = 0.1` and `RemoteKeyboard` active), switch to Novig via Home -> verify Developer Options / `default_input_method` are already back to normal before Novig finishes opening.

### B4. `switchPicker(false)` Duplicates Recent Apps and `RECENT.closed(pkg)` Is Never Called
- **Impact:** Medium | **Effort:** Small
- **Evidence (verified in code):** `AppStream.java:1126-1137, 1434-1441`; `RecentApps.java:50-57`
- **Problem:**
  1. `AppStream.java:1126-1129` prepends `RECENT.others(pkg)` with `"↺ "`, then lines `1131-1137` add every app from `/screen/apps` skipping only `pkg`—**not** skipping packages already added in the recents loop. Every recently used app appears **twice** in the Home list.
  2. `RecentApps.closed(pkg)` (`RecentApps.java:50`) is dead code—`AppStream.end()` (`line 1434`) never calls `RECENT.closed(pkg)` when `closeOnPhone == true`, so force-stopped apps stay listed in Recents.
- **Fix:** Track a `HashSet<String> seen` in `switchPicker(false)` (seeded with `pkg` and `RECENT.others(pkg)`) to deduplicate the full list; call `RECENT.closed(pkg)` in `AppStream.end()` when `closeOnPhone` is true.

### B5. `EdgeRoot.release()` Causes Touch-Velocity Flings & Leaks Obtained `MotionEvent`s on Detach
- **Impact:** Medium | **Effort:** Small
- **Evidence (verified in code):** `AppStream.java:1243-1308`; `ShellMain.java:408-433`
- **Problem:**
  1. When a finger starts inside the right `22 dp` and scrolls vertically (or waits `220 ms`), `EdgeRoot.release()` (`lines 1293-1301`) replays all buffered `MotionEvent`s synchronously in a tight loop. On the phone, `ShellMain.java:408` stamps `now = SystemClock.uptimeMillis()` on receipt, so a `150 ms` drag gets injected in **`0–1 ms`**—producing a massive velocity spike (unintended fast fling) on right-edge vertical drags!
  2. `EdgeRoot` does not override `onDetachedFromWindow()` to call `removeCallbacks(holdOver)` and `drop()`, leaking native `MotionEvent` objects if the dialog closes mid-hold.
- **Fix:**
  - In `EdgeRoot.release()`, only replay the initial `ACTION_DOWN` and the **latest** buffered `ACTION_MOVE` (skipping intermediate held moves) so `VelocityTracker` on the phone never sees a compressed multi-event 0 ms burst; AND restrict `EdgeSwipe.atEdge()` vertically to the middle `55%` of the screen (`y` between `22%` and `78%` of `getHeight()`, centered on the visible `56 dp` handle) so top-right `⋮` menus and bottom-right Send buttons have **zero** `220 ms` hold delay!
  - Override `onDetachedFromWindow()` in `EdgeRoot` to call `removeCallbacks(holdOver); drop();`.

### B6. `RemoteKeyboard` Lifecycle & Stale State Edge Cases
- **Impact:** Medium | **Effort:** Small
- **Evidence (verified in code):** `RemoteKeyboard.java:161-167, 199-216`
- **Problem:**
  1. `onDestroy()` (`lines 161-167`) clears `live` and `inputOn`, but leaves `lastState` holding the last `"ime s ..."` string—if `RemoteKeyboard` restarts, the next `listen()` replays a stale show event.
  2. `onStartInputView()` (`lines 213-216`) updates `fieldType` and `fieldOptions` from `info`, but does **not** re-emit `RemoteField.showLine()` if they changed from `onStartInput()`, so apps/WebViews that finalize `imeOptions` in `onStartInputView` can show the wrong tablet keyboard layout.
  3. During the `5000 ms` `AppSession.RESTORE_DELAY_MS` window after closing Run app, `AppSession.keyboardOn()` is still `true`, so picking up the phone immediately and tapping a field shows a 0-pixel invisible keyboard for up to 5 seconds.
- **Fix:** Reset `lastState = RemoteField.HIDE` in `onDestroy()`; emit updated `showLine` in `onStartInputView()` when `fieldType`/`fieldOptions` changed; and in `onShowInputRequested()` (`line 200`), also call `leave()` if `Screen.openStreams() == 0` so picking up the phone right after closing Run app restores the user's keyboard instantly.

### B7. `SmsStore.incomingOnly()` 2000-Row Cap Can Falsely Clear `unread` on Older Threads
- **Impact:** Low | **Effort:** Small
- **Evidence (verified in code):** `SmsStore.java:634-696`
- **Problem:** `countIncoming()` (`lines 669-690`) queries `read=0 AND type=1 AND thread_id IN (...)` with a hard cap of `2000` rows (`rows++ < 2000`). If the phone has >2000 total unread SMS/MMS across noisy threads (e.g., promo/OTP threads), `countIncoming()` returns `true` after stopping at row 2000, leaving any unread thread beyond row 2000 with `count.get(key) == null` -> `t.unread = false` (silently hiding genuinely unread conversations!). Also, a very large `IN (...)` list can slow down or fail on SQLite.
- **Fix:** If `rows >= 2000` (truncated), return `false` from `countIncoming()` so `incomingOnly()` safely keeps the database's unread flags rather than falsely marking truncated threads read; alternatively, query `GROUP BY` or chunk `IN (...)` to ≤200 IDs.

---

## 2. Speed & Latency Improvements

### S1. Batch `AppSession.begin()` Shell Commands (Cut 11–13 Sequential Shizuku Forks Down to 2–3)
- **Impact:** High | **Effort:** Small
- **Evidence (verified in code):** `AppSession.java:100-120, 260-273, 321-380`
- **Problem:** Even though Round 39 skipped the `800 ms` / `1200 ms` sleeps when font/density already match, `AppSession.begin()` still spawns **11–13 sequential `Priv.run` shell processes** on a cold launch and **8+ on every reconnect**:
  - `readings(c)`: 1 fork (`line 100`)
  - `fontLocked()`: 1–2 forks (`lines 321, 330`)
  - `keyboardLocked()`: 2 forks (`lines 260, 273`)
  - `motionLocked()`: **7 forks** (3 `settings get` + 1 `settings put` + 3 `settings get` read-backs, `lines 353-374`)!
  On the SM-S156V under Battery Saver, each `Priv.run` costs ~80–150 ms -> **~1.0–1.8 seconds of dead black screen** on every start and reconnect.
- **Fix:**
  1. Combine all 3 `settings get` reads in `motionLocked()` into **1** shell call (`printf '%s\n%s\n%s\n' "$(settings get global window_animation_scale)" ...`), and combine the `settings put` + 3 read-backs into **1** shell call (2 forks total instead of 7!).
  2. Cache `appliedMotionMode` in memory (reset in `restore()`): if `motionOn` is already true and `appliedMotionMode == motion`, skip `motionLocked()` completely (**0 ms** on reconnects!).
  3. Move `readings(c)` off the synchronous `begin()` path (run lazily on `/screen/appdark` or `/probe`).
- **Expected gain:** **~1.0–1.8 s faster** cold launch and **~0.8–1.2 s faster** reconnect.

### S2. Cache `/screen/apps` on the Tablet for Instant Home/Picker Opens
- **Impact:** High | **Effort:** Small
- **Evidence (verified in code):** `AppStream.java:188, 1116`
- **Problem:** Both `pick()` (`line 188`) and `switchPicker(false)` (`line 1116`) perform a blocking `GET /screen/apps` HTTP round-trip over 2.4 GHz Wi-Fi every single time you tap **Run app** or **Home**, with no loading spinner in `switchPicker` (making Home feel unresponsive for 300–1500 ms on a busy link).
- **Fix:** Cache the last `/screen/apps` JSON in `SharedPreferences` (`"app_list_cache"`). Show the cached list in **<30 ms**, and fire `GET /screen/apps` in the background to silently refresh the adapter if any app was installed/uninstalled.

### S3. Pre-Warm `Screen.injectorReady()` During `pick()` Wake
- **Impact:** Medium | **Effort:** Small
- **Evidence (verified in code):** `AppStream.java:173`; `Screen.java:573-629`
- **Problem:** `ShellMain inject` (`app_process`, ~300–600 ms startup) is only spawned *after* the user picks an app and `connectCtl()` connects. Triggering `injectorReady(c)` asynchronously when `POST /screen/on` arrives during `pick()` makes the first touch interactive immediately when the first video frame lands.

---

## 3. GUI & UX Improvements

### G1. Sound Button Always Shows `Icons.Kind.MUTE` Even When Sound Is ON
- **Impact:** High | **Effort:** Small
- **Evidence (verified in code):** `AppStream.java:356-366`
- **Problem:** Line `356` creates the Sound button with `Icons.Kind.MUTE` (muted icon) and never updates its icon or `setActive()` state when toggled, so it looks muted even when sound is actively playing.
- **Fix:** Store `soundBtn` as a field (like `locBtn`), use `soundBtn.setActive(!soundMuted)` (matching `locBtn.setActive(locOn)` on `line 385`), and/or swap the icon between `VOL_UP` (unmuted) and `MUTE` (muted).

### G2. Upgrade Home/Recents From Plain `AlertDialog` Lists to a Sleek Dark In-Dialog Hub Drawer
- **Impact:** High | **Effort:** Medium
- **Evidence (verified in code):** `AppStream.java:323-391, 1108-1185`; `Ui.java:33-47`
- **Problem:** Currently, tapping **Home** or **Recents** pops up a stock Android `AlertDialog` with `android.R.layout.simple_list_item_1` (`line 1147`), which looks dated, covers the app in a clunky modal, and steals window focus (triggering `focus(false)` -> `autoPause` timer if left open >30 s!).
- **Fix:** Replace the `AlertDialog` with a sleek dark overlay panel inside `AppStream`'s `root` using `Ui.java` tokens (`Ui.CARD` `0xFF1B1E24`, `Ui.CARD_HI` `0xFF2A2F38`, `Ui.ACCENT` `0xFF4C8DFF`, `16 dp` rounded corners):
  - **Top:** Active app pill + horizontal **Recent Apps** chips (with individual `×` force-stop) + **Pinned Favorites** row (long-press any app to pin/unpin).
  - **Middle:** Compact rounded search bar + scrollable dark-styled list (or optional 4-column grid with lazy `GET /screen/appicon` `64×64` WebP icons in a strict **2 MB `LruCache`**).
  - **Benefit:** Never triggers `onWindowFocusChanged(false)`, stays 100% immersive, and matches LinkMeter's dark aesthetic.

### G3. Wire the Already-Built `RecentApps.previous(pkg)` as a 1-Tap **Flip** Button
- **Impact:** Medium | **Effort:** Small
- **Evidence (verified in code):** `RecentApps.java:44-47`; `AppStream.java:334-351`
- **Problem:** `RecentApps.previous(current)` is already written and unit-tested, but never wired into the UI. Switching back and forth between two apps (e.g., browser + notes/calculator) currently takes 3 steps (swipe -> Recents -> tap row in dialog).
- **Fix:** Either make a short tap on **Recents** flip directly to `RECENT.previous(pkg)` (with long-press opening the full recents list) or add a dedicated **Flip** button right under Home in the panel.

### G4. Smooth `SurfaceView` Panning on Android 10 Go (Mali-G52)
- **Impact:** Medium | **Effort:** Small
- **Evidence (verified in code):** `AppStream.java:1072-1074`
- **Problem:** `stage.animate().translationY(-pan).setDuration(160).start()` animates a parent containing a `SurfaceView` (`AspectSurfaceView`). On Android 10 Go / Mali-G52, `SurfaceView`'s hardware video overlay updates on SurfaceFlinger's schedule while `ViewPropertyAnimator` updates on the UI thread, which can cause a 1–2 frame black tear during the 160 ms slide.
- **Fix:** Snap `stage.setTranslationY(-pan)` directly (or keep duration ≤`80 ms`) when `pan` changes; snapping matches the tablet keyboard's own appearance with zero `SurfaceView` desync.

---

## 4. Battery, CPU, GPU & RAM Improvements

### P1. Eliminate Redundant `KeyboardWatch` `PopupWindow` Layer & Layout Thrash on Android 10
- **Impact:** Medium | **Effort:** Small
- **Evidence (verified in code):** `AppStream.java:417-422, 496-497, 964-986`; `KeyboardWatch.java:50-58`
- **Problem:** Round 39 fixed Android 10 keyboard detection via `SOFT_INPUT_ADJUST_RESIZE` + `w.getDecorView().setOnApplyWindowInsetsListener` (`AppStream.java:417-422`), which works directly without any popup window—**yet `AppStream.java:496-497` still creates and shows `KeyboardWatch`!** That keeps an extra full-height `PopupWindow` SurfaceFlinger layer alive on the 2 GB Mali-G52 GPU AND fires `KeyboardWatch.look()` (`OnGlobalLayoutListener` on both `probe` and `anchor`) on every layout/pan pass.
- **Fix:** Skip creating `KeyboardWatch` on Android 11+ (where `WindowInsets.Type.ime()` is authoritative) and on Android 10 once `insetsWork == true` (dismiss `kbWatch` immediately when `insetsChanged` sees its first non-zero keyboard inset, freeing the `PopupWindow` and both `OnGlobalLayoutListener`s!).

### P2. Add Lease-Bound `PARTIAL_WAKE_LOCK` in `StreamGuard` for One UI Battery Saver + Panel-Off
- **Impact:** Medium | **Effort:** Small
- **Evidence (verified in code):** `StreamGuard.java:59-72`; `SenderService.java:30`; `ScreenPrefs.java:278`
- **Problem:** `StreamGuard.holdScreen()` acquires only the deprecated `SCREEN_DIM_WAKE_LOCK`. When `appPanelOff = true` (default) turns off the Galaxy A15's OLED panel (`PanelPower`) while One UI **Battery Saver is ON**, Samsung's power manager can aggressively throttle CPU/Wi-Fi or suspend `ScreenEncoder` because no `PARTIAL_WAKE_LOCK` is held.
- **Fix:** Acquire a lease-renewed `PowerManager.PARTIAL_WAKE_LOCK` alongside `SCREEN_DIM_WAKE_LOCK` in `StreamGuard.holdScreen()` (released by the exact same `GuardRules.LOCK_MS` watcher lease and `letGoAll()`), and surface `isIgnoringBatteryOptimizations` in the phone readiness status so Battery Saver never throttles active streams.

### P3. Avoid Polling `AppSession.status()` Toast After Every Launch If Everything Succeeded
- **Impact:** Low | **Effort:** Small
- **Evidence (verified in code):** `AppStream.java:629-632, 1340-1352`
- **Problem:** 6 seconds after every Run app launch, `AppStream` makes an extra `GET /screen/appdark` HTTP request over 2.4 GHz Wi-Fi and pops up a `Toast.LENGTH_LONG` (`"Phone: ..."`) even when panel-off and animations succeeded cleanly. (Keeping it only on failure—or checking `X-Engine`/headers—avoids an unnecessary Wi-Fi round-trip and toast clutter.)

---

## 5. Code Quality & Maintainability Improvements

### C1. Deduplicate the Identical Picker UI in `AppStream.showPicker()` and `AppStream.switchPicker()`
- **Impact:** Medium | **Effort:** Small
- **Evidence (verified in code):** `AppStream.java:214-271` vs `AppStream.java:1138-1185`
- **Problem:** ~60 lines of `EditText` + `ListView` + `ArrayAdapter` + `TextWatcher` + `RealScreenRules.stays` formatting are copy-pasted verbatim between `showPicker()` and `switchPicker()`. Extracting a single `AppPicker` (or the unified `PhoneHubView` in G2) removes the duplication and ensures fixes (like deduplicating Recents or caching) apply everywhere.

### C2. Clean Up `Screen.java:727-741` Redundant `target == 0` Check
- **Impact:** Low | **Effort:** Small
- **Evidence (verified in code):** `Screen.java:726-742`
- **Problem:** Line `727` checks `if (appCtl && target == 0 && !(ch == 't' || ch == 'k')) continue;`, then lines `732-739` handle `RemoteKeyboard`, then line `740` checks `if (appCtl && target == 0) continue;`. That means if `target == 0` (no virtual display open yet) and `RemoteKeyboard.canType()` happens to be true, keystrokes/text could still be injected into whatever field is on the phone's own screen! Guarding `if (appCtl && target == 0) continue;` **before** the `RemoteKeyboard` dispatch guarantees `?app=1` input can never leak onto display 0.

### C3. Remove Stale Comment Duplication in `ScreenPrefs.java:349-362`
- **Impact:** Low | **Effort:** Small
- **Evidence (verified in code):** `ScreenPrefs.java:349-362`
- **Problem:** Three stacked Javadoc blocks sit directly above `realUpright()` (the first two belong to `appAutoKeyboard()` and `appMotionMode()` further down). Moving each comment onto its own method keeps the codebase clean.

---

## 6. Feature Improvements (Next-Round Roadmap)

1. **Close All Session Apps vs Close Current (`AppStream.java:1436`):** Now that Run app supports switching across multiple apps without closing the previous ones, tapping **Close app** only force-stops the *last* `pkg`. Track a `Set<String> sessionPkgs` in `AppStream` and offer **Close current** (and switch to `RECENT.previous`) vs **Exit & close all** (calling `/screen/appclose` for each, or letting `PhoneTidy` handle them cleanly).
2. **Notifications Shade Button (`POST /screen/shade`):** Add a single-tap button in the panel that runs `cmd statusbar expand-notifications` on the phone (useful in `real` mode or when checking an OTP/alert without leaving Run app).
3. **Next Dedicated Device-Tested Round (Deferred by `docs/RUN_APP_HUB_PLAN.md`):**
   - **Persistent Virtual Display across brief Wi-Fi drops (Route 1):** Keep `VirtualDisplay` alive for a 20–30 s grace window on unexpected TCP drop so a 2.4 GHz blip or tablet sleep/wake never destroys the running app.
   - **Live Rotation Resize (`VirtualDisplay.resize`):** Resize `appDisplay` between `600×1024` and `1024×600` on tablet rotation.
   - **2-Finger Pinch-to-Zoom & `ACTION_CANCEL`:** Extend `ctl` protocol (`c x y` + 2-pointer `M ...`) so maps/photos/PDFs pinch-zoom natively and cancelled touches never become phantom clicks.

---

## Settled Decisions Respected (Not Resubmitted)

Per `docs/AUDIT_REVIEW_2026-12-11*.md` and `docs/RUN_APP_HUB_PLAN.md`, the following were intentionally left out of this review:
- No `VIRTUAL_DISPLAY_FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS` (Samsung One UI DeX bug).
- No phone screen resize, `RemoteKeyboard`, or `MotionPlan` changes for `RealScreenRules` / Novig (owner decision `85d1faa`).
- No changes to owner A/B encoder defaults (30/60 fps, CBR/VBR, GOP, `MirrorSizing`, `600×1024` vs `608×1040`, HEVC default) or `SO_SNDBUF` / `BitrateGovernor` floor.
- No Lock button in the virtual-display panel (turning off the phone would stop the virtual-display app).
- No third-party libraries.

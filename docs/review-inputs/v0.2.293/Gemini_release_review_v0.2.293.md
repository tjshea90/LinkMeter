# LinkMeter `v0.2.293` (`9e62a6d`) Comprehensive Release & Phone-Probe Audit

**Prepared for:** Trevor & Claude Code (strictly read-only review; zero repo modifications made)  
**Date:** 2026-12-12  
**Reviewed range:** `b2bf874` (`v0.2.285`) → `9e62a6d` (`v0.2.293`, Rounds 41 & 42) + live phone probe (`Phprobe.txt`)  
**Target hardware & link:**
- **Phone (sender / 2.4 GHz hotspot host):** Samsung Galaxy A15 5G (`SM-S156V`, MediaTek Dimensity 6100+ / `mt6835`, Mali-G57 MC2, 4 GB RAM, Android 17 / SDK 37.0, 1080×2340 @ **90 Hz**, Battery Saver ON: `low_power=1`, `low_power_sticky=1`, `low_power_back_data_off=1`, `wifi_power_save=120`, `screen_off_timeout=15000`, Shizuku `13.7.0-thedjchi` connected).
- **Tablet (receiver):** Android 10 Go edition, MediaTek `MT8168` (quad-core Cortex-A53 @ 2.0 GHz, Mali-G52 MP1), 32-bit ARMv7, 2 GB RAM, 600×1024 (~170 dpi, 60 Hz).
- **Hard constraints:** Pure Android SDK + Java only; zero speed/function regression; Novig untouched-phone rule preserved (`RealScreenRules` stays on display 0, no virtual display, no density/font/keyboard/animation/panel changes).

---

## 1. Executive Summary

Rounds 41 (`v0.2.290`) and 42 (`v0.2.293`) delivered major wins: the Round 41 hardening fixes (`AppDark` restore race, `AppSession` single settle wait and timeout-safe restore guards, `DisplayTop` `HANDED_OFF` + progressive polling, `BuiltInVideo.awaitFirst` cancellation) and the Round 42 **Run app GUI** (`AppDrawer` icon grid + search + opened-from-tablet row inside the Run app window, `Last app` button, two-column sideways panel via `PanelFit`, middle-band `EdgeSwipe`).

However, **`ScreenTab.java`, `VideoStream.java`, and `Client.java` were not modified between `v0.2.285` and `v0.2.293`**. As a result, **all root causes behind your slow screen-sharing connections, `"Couldn't connect to phone"` errors, frequent dropouts, and sudden drops to still pictures remain live in `v0.2.293`**, and our inspection of `VideoStream.java` uncovered an additional half-open TCP hang (`setSoTimeout(0)` with no idle keepalive). Meanwhile, the new Round 42 `AppDrawer` + `Thumbs` + `Screen.appIcon` code has a few targeted performance, memory, and UX bugs that are easy to fix for your 2 GB Cortex-A53 tablet.

| Priority | ID | Area | Issue | Primary Files |
|---|---|---|---|---|
| **P0 Critical** | **C1** | Screen Sharing | Zero-retry permanent fallback to Still pictures on any pre-frame failure or reconnect blip | `ScreenTab.java` |
| **P0 Critical** | **C2** | Screen Sharing | 3 s connect / 15 s read timeouts lose to Battery Saver (`wifi_power_save=120`) + HEVC→H.264 startup | `VideoStream.java`, `ScreenTab.java`, `BuiltInVideo.java` |
| **P0 Critical** | **C3** | Screen Sharing | 15 s phone `screen_off_timeout` + no `StreamGuard.holdScreen()` on plain Screen tab causes repeated 3 s wake/unlock cuts | `Screen.java`, `ScreenTab.java` |
| **P0 Critical** | **C4** | Video Pipeline | `VideoStream` sets `SO_TIMEOUT = 0` with no keepalive → infinite freeze on half-open 2.4 GHz Wi-Fi drops | `VideoStream.java`, `Screen.java`, `Client.java` |
| **P1 High** | **C5** | Run App Video | `AppStream.ended()` shares the same `!gotFrame` trap → stops auto-reconnecting on the first failed retry | `AppStream.java` |
| **P1 High** | **V1** | Video / Battery | 90 Hz SM-S156V display encoded uncapped with `KEY_OPERATING_RATE = Short.MAX_VALUE` when `fps == 0` | `ScreenEncoder.java` |
| **P1 High** | **B3** | GUI / Speed | `AppDrawer.bindIcon()` swaps `LetterIcon` before cached `Bitmap` on every keystroke/bind → layout thrash | `AppDrawer.java`, `Thumbs.java` |
| **P1 High** | **E1** | Battery | `LinkMeter:fastwifi` partial wakelock held `5h 38m` (`FastRelayCore` 120 s flow idle + 15 min lease renewals) | `FastRelay.java`, `FastRelayCore.java` |
| **P2 Medium** | **B1** | Run App Bug | `openDrawer()` hides drawer on failed `/screen/apps` without calling `drawerClosed()` → suppresses keyboard restore | `AppStream.java` |
| **P2 Medium** | **B2** | Run App UX/CPU | `closeApps()` fires N parallel Shizuku `am force-stop` calls without disabling `×`/`Close all`; `update()` disarms two-tap Close all | `AppStream.java`, `AppDrawer.java`, `Screen.java` |
| **P2 Medium** | **B4** | Memory / Safety | `Thumbs.waiting` holds strong `ImageView` refs across dismissed dialogs + cross-thread `getTag()` | `Thumbs.java` |
| **P2 Medium** | **B5** | Speed / Wi-Fi | `Screen.appIcon()` does 2 binder IPCs before cache hit and sends PNG; `Screen.apps()` loops ~120 `getPackageInfo` calls | `Screen.java` |
| **P3 Low** | **V2–V4, A1–A2** | Polish | Synthetic PTS drift, `display 0` touch refusal during wake transitions, `Http.enc` consistency, `Close app` session apps | `VideoStream.java`, `ShellMain.java`, `AppStream.java` |

---

## 2. Priority 1 (Critical): Screen-Sharing Connection Reliability & Drops to Pictures

All findings below are verified against both `v0.2.293` source code and `Phprobe.txt`.

### C1 — Zero-Retry Permanent Fallback to Still Pictures (`ScreenTab.java:815, 983–998, 1039–1046`)
- **Verified code:**
  - `ScreenTab.videoEnded()` (lines 983–986):
    ```java
    if (!gotFrame) {
        fallBack(why);
        return;
    }
    ```
  - `fallBack(why)` (lines 1039–1046) permanently sets `mode = 1` (Still pictures) with no automatic retry or recovery path back to video.
  - Worse, when a working stream drops, `videoEnded()` schedules a reconnect after `600 ms` (line 998), and `startVideo()` resets `gotFrame = false` (line 815). If the 2.4 GHz Wi-Fi hiccup or phone encoder teardown takes longer than `600 ms`, the reconnect fails while `!gotFrame` is true and **permanently drops you to Still pictures**.
- **Fix for Claude Code:**
  1. Track `boolean hadFrameThisSession` (reset only when the user leaves the Screen tab or manually switches modes) separately from `gotFrame`, and track `int preFrameRetries`.
  2. In `videoEnded()`, on transient network/timeout errors (`why` from `ConnectFailed`, `SocketTimeoutException`, or mid-session reconnect where `hadFrameThisSession == true`), retry up to **3 times** with backoff (`800 ms`, `2000 ms`, `4000 ms`) before calling `fallBack(why)`. Only fall back immediately on hard decoder/config failures (`"no video decoder"`, HTTP 400/403).
  3. When `fallBack()` does trigger, show a compact one-tap **"Retry video"** action on the status bar (and reset `fellBack = false` when the user taps it or returns to the tab).

### C2 — Tight 3 s Connect / 15 s Read Timeouts vs. Battery Saver & HEVC→H.264 Fallback (`VideoStream.java:275`, `ScreenTab.java:747`, `BuiltInVideo.java:108, 140`, `Screen.java:964–983`)
- **Verified code + probe:**
  - `Phprobe.txt` confirms `low_power=1`, `low_power_sticky=1`, `low_power_back_data_off=1`, and `wifi_power_save=120` on the SM-S156V.
  - `VideoStream.loop()` (line 275) passes `connectMs = 3000` and `readMs = 15000` for plain Screen tab video (`!query.startsWith("app=") && !query.startsWith("launch=")`).
  - Under `wifi_power_save=120` + Battery Saver on 2.4 GHz, brief radio sleep/CPU stalls exceed `3,000 ms` → `Client.ConnectFailed` → `"Couldn't connect to phone"` / `"no answer"`.
  - On the read side, `BuiltInVideo.open()` waits up to `9 s` for `LMSTREAM` (`BuiltInVideo.java:108`) + `6 s` for `awaitFirst()` (`BuiltInVideo.java:140`) = **15 s** for a single codec attempt. If HEVC fails and `Screen.java:964–983` falls back to H.264, startup exceeds `15 s` → `SocketTimeoutException` → `!gotFrame` → immediate permanent fallback to pictures.
  - `ScreenTab.profileCall()` (line 747) uses an even tighter `2,500 ms` connect timeout.
- **Fix for Claude Code:**
  1. Raise `connectMs` in `VideoStream.loop()` (line 275) from `3000` to `6000` (and `ScreenTab.profileCall()` line 747 from `2500` to `5000`).
  2. Raise plain Screen tab `readMs` in `VideoStream.loop()` from `15000` to `25000` (matching worst-case HEVC→H.264 startup + Battery Saver slack).
  3. Enable `s.setKeepAlive(true)` in `Client.connect()` (`Client.java:117`).

### C3 — 15-Second Phone `screen_off_timeout` + Missing `StreamGuard.holdScreen()` on Plain Screen Tab (`Screen.java:152–154`, `ScreenTab.java:767–778`, `Phprobe.txt`)
- **Verified code + probe:**
  - `Phprobe.txt` line 264: `screen_off_timeout = 15000` (15 seconds).
  - `Phprobe.txt` lines 9–12: four `Wake (tablet)` events in 12 minutes (`17:10:06`, `17:12:48`, `17:15:20`, `17:22:58`), each taking **3.0–3.4 s** (`wake key done` ~740–757 ms + PIN unlock).
  - `Screen.java:152–154` only acquires `StreamGuard.holdScreen(c, "LinkMeter:app-display")` when `app=`, `launch=`, or `panel=1` is present—**never** for plain Screen tab video. If Screen tab's optional `beginProfile()` is off or fails its 2.5 s connect, the phone turns its screen off after 15 seconds, returns `{"off":true}`, kills the video, and forces another 3.0–3.4 s wake/unlock cycle.
- **Fix for Claude Code:**
  1. Pass an explicit `&keep=1` query flag from `ScreenTab.startVideo()` when the user's "Keep screen on" option is enabled (or always while actively viewing Screen tab video), and include `"1".equals(r.q("keep"))` in `Screen.java:152`'s `StreamGuard.holdScreen()` condition so the screen stays awake on a renewable lease without depending on `beginProfile()`'s separate HTTP call.
  2. Keep `StreamGuard`'s existing automatic release in the `finally` block (`Screen.java:166`) so the phone still sleeps normally the moment the stream closes.

### C4 — Infinite Freeze on Half-Open Wi-Fi Drops (`VideoStream.java:301, 326`, `Screen.java:1126`)
- **Verified code:**
  - `VideoStream.java:301` sets `s.sock.setSoTimeout(0)` (infinite) right after reading the HTTP headers, and then blocks in `din.readInt()` (line 318).
  - On a 2.4 GHz hotspot with `wifi_power_save=120`, a silent Wi-Fi drop or half-open TCP stall leaves `din.readInt()` blocked indefinitely—the video freezes with no error and no reconnect.
  - Notably, `VideoStream.java:326` **already handles zero-length keepalive frames**:
    ```java
    if (len == 0) {
        continue;
    }
    ```
  - However, `Screen.java` (`pumpBuiltIn`) never sends a 4-byte `0` keepalive when the screen is static!
- **Fix for Claude Code:**
  1. In `Screen.pumpBuiltIn()` (and `ScreenEncoder.java`'s `dequeueOutputBuffer(info, 200_000)` loop), emit a 4-byte zero keepalive (`out.writeInt(0); out.flush();`) whenever no frame has been written for `5,000 ms`.
  2. In `VideoStream.java:301`, set `s.sock.setSoTimeout(15000)` when talking to a phone that sends keepalives (or advertise `X-Keepalive: 1` in `Screen.java:1083` so older phones stay 100% compatible with `setSoTimeout(0)`). Half-open Wi-Fi drops will then detect and auto-reconnect within 15 seconds instead of freezing indefinitely.

### C5 — `AppStream.ended()` Stops Reconnecting on the First Failed Retry (`AppStream.java:662, 751–766`)
- **Verified code:**
  - `AppStream.startVideo()` resets `gotFrame = false` (line 662).
  - On a mid-session drop, `ended()` increments `failures++` (line 760) and retries after `700 ms` (line 766). If that single retry fails before the first frame arrives, `ended()` hits `if (!gotFrame || failures >= 3)` (line 751) at `failures == 1` and gives up immediately (`"Tap here to try again."`).
- **Fix for Claude Code:**
  - Track `boolean hadFrame` across reconnects (reset only in `show()` or `switchTo()`), and only short-circuit on `!gotFrame` when `!hadFrame && failures == 0` AND the failure is a non-transient refusal (not a connect/read timeout). Use progressive backoff (`700 ms`, `1500 ms`, `3000 ms`) across the 3 retries.

---

## 3. Priority 2: New `v0.2.293` (Round 42) Bugs, UX Friction & Edge Cases

### B1 — Failed Drawer Fetch Skips `drawerClosed()`, Suppressing Keyboard Restore (`AppStream.java:1275–1277`)
- **Verified code:**
  - When `openDrawer()` fails to fetch `/screen/apps` and `drawer.model() == null`, lines 1275–1277 call `drawer.hide()` directly without calling `drawerClosed()`.
  - If the phone's app had `fieldWanted == true` before or during the fetch, the tablet keyboard never reopens (breaking Round 42 R8).
- **Fix:** Call `drawerClosed();` right after `drawer.hide();` on line 1276.

### B2 — `closeApps()` Spawns N Concurrent Shizuku `force-stop` Calls & Doesn't Disable Buttons (`AppStream.java:261–291`, `AppDrawer.java:303–313, 345–349`)
- **Verified code:**
  - `AppStream.closeApps()` loops over `apps` and fires all `POST /screen/appclose` requests simultaneously. Tapping `Close all` for 5 apps spawns 5 concurrent `Priv.run("am force-stop ...")` shell processes on the phone in Battery Saver, and tapping `×` twice sends duplicate force-stops because the button stays enabled.
  - Additionally, while the user has armed `"Tap again to close N"` (`AppDrawer.java:306`), if `openDrawer()`'s background `/screen/apps` refresh completes, `drawer.update()` calls `fillChips()` and silently resets the armed button back to `"Close all"`.
- **Fix for Claude Code:**
  1. Disable the tapped `×` (and `Close all`) button and dim its alpha (`0.4f`) while its close request is in flight.
  2. Queue `closeApps()` sequentially on the tablet (or support a comma-separated batch `POST /screen/appclose?apps=pkg1,pkg2` on the phone that runs one shell command) so Shizuku never spawns N parallel processes.
  3. In `AppDrawer.fillChips()`, skip rebuilding the chip row if the `current` + `opened` package list is identical to what is already displayed, preserving the armed `"Tap again to close N"` state across background list refreshes.

### B3 — `AppDrawer.bindIcon()` Swaps `LetterIcon` Before Every Cached `Bitmap` (`AppDrawer.java:365–382`, `Thumbs.java:128–134`)
- **Verified code:**
  - On every `GridView.getView()` call—which runs for every visible cell on **every keystroke** in the search box (`TextWatcher` → `refill()` → `notifyDataSetChanged()`)—`AppDrawer.bindIcon()` unconditionally executes `iv.setImageDrawable(letter)` (line 375) **before** calling `thumbs.load(...)` (line 381), which then immediately calls `target.setImageBitmap(b)` on a memory cache hit (line 132).
  - Because `LetterIcon` has intrinsic dimensions `-1×-1` and the cached `Bitmap` has `iconPx×iconPx`, swapping them triggers **two drawable updates and a `requestLayout()` per cell per keystroke** on your quad-core Cortex-A53 tablet.
- **Fix for Claude Code:**
  - Add a `Bitmap peek(String key)` method on `Thumbs` (or pass the fallback `Drawable` into `thumbs.load(iv, key, ..., fallback)`):
    1. If `key.equals(iv.getTag())` and `iv.getDrawable() instanceof BitmapDrawable`, return immediately (zero work).
    2. Check `cache.get(key)` first; if present, call `iv.setImageBitmap(b)` directly without ever setting `letter`.
    3. Only set `letter` on a memory cache miss.

### B4 — `Thumbs.waiting` Strong `ImageView` References & Cross-Thread `getTag()` (`Thumbs.java:78, 143–187, 204–212`)
- **Verified code:**
  - `Thumbs.waiting` maps `key -> ArrayList<ImageView>` with strong references. If the user opens the first-pick `Dialog`, scrolls through 60 apps while the phone is slow, and dismisses the `Dialog`, the singleton `Thumbs` holds strong references to the dismissed `Dialog`'s `ImageView` hierarchy (and Context) until every queued job drains.
  - `Thumbs.make()` (lines 205–211) calls `ts.get(i).getTag()` from background worker threads while the UI thread calls `target.setTag(key)` during fast scrolling.
  - Lock nesting: `Thumbs.load()` acquires `synchronized (this)` inside `synchronized (stack)` (lines 178–186); while safe today, it is fragile if any future code acquires `stack` inside `this`.
- **Fix for Claude Code:**
  - Store `WeakReference<ImageView>` in `waiting` (pruning cleared refs), and keep a lightweight `volatile` or synchronized `Map<ImageView, String>` (or `WeakHashMap`) for desired keys if strict thread safety is desired, or accept the benign tag read while eliminating the strong `Dialog` leak via `WeakReference`.

### B5 — `Screen.appIcon()` Binder IPCs Before Cache Hit & PNG vs. WebP; `Screen.apps()` Loop (`Screen.java:1266–1274, 1317–1354`)
- **Verified code:**
  - `Screen.appIcon()` calls `pm.getPackageInfo(pkg, 0)` (line 1320) and `pm.getLaunchIntentForPackage(pkg)` (line 1325) on every request **before** checking `ICONS`.
  - `Screen.appIcon()` encodes icons as `PNG` (`Screen.java:1342`), which is typically 2–3× larger than WebP for 48–96 px app icons.
  - `Screen.apps()` (lines 1266–1274) executes `pm.getPackageInfo(pkg, 0)` inside the per-app loop (~100–150 binder IPCs on every cold build).
- **Fix for Claude Code:**
  1. In `Screen.apps()`, call `pm.getInstalledPackages(0)` **once** before the loop to build a `HashMap<String, Long>` of `packageName -> lastUpdateTime` (1 binder call instead of ~120).
  2. In `Screen.appIcon()`, call `d.mutate()` before `d.setBounds(...)`, and consider encoding with `Bitmap.CompressFormat.WEBP` (quality 85; natively decoded by `BitmapFactory` on Android 10 and saves ~50–70% Wi-Fi bytes + cache RAM on both devices). Keep `image/webp` or `image/png` transparently (Android's `BitmapFactory.decodeByteArray` detects format from magic bytes regardless of extension).

---

## 4. Priority 3: Video Quality, Speed & Smoothness

### V1 — 90 Hz Phone Display Encoded Uncapped at Max VENC Clock (`ScreenEncoder.java:362, 369–370, 392`)
- **Verified code + probe:**
  - `Phprobe.txt` line 439 confirms the SM-S156V built-in screen runs at **90.0 Hz** (`1080 x 2340, renderFrameRate 90.0`).
  - When `fps == 0` ("auto" in `ScreenTab.java:819`), `ScreenEncoder.format()` omits `max-fps-to-encoder` (line 369) and sets `KEY_OPERATING_RATE = Short.MAX_VALUE` (line 392).
  - Result: the phone encodes **90 fps** for a **60 Hz** tablet, wasting **+50% encoder power/heat**, forcing the MediaTek Dimensity 6100+ VENC clock to maximum frequency, and **reducing bits per frame by 33%** at 4 Mbps (visibly softer motion during fast scrolling).
- **Fix for Claude Code:**
  - Always cap `int capFps = fps > 0 ? Math.min(fps, 60) : 60;` in `ScreenEncoder.format()` (unless a future >60 Hz tablet explicitly asks for >60): set `f.setFloat("max-fps-to-encoder", capFps)` and `f.setInteger(MediaFormat.KEY_OPERATING_RATE, capFps)` instead of `Short.MAX_VALUE`.

### V2 — Synthetic PTS Drift in `VideoStream.Feeder` (`VideoStream.java:440`)
- **Verified code:** `pts += 16666` assumes constant 60 fps even when the screen is idle or running at 30 fps.
- **Fix:** Use monotonic capture/arrival microseconds (`long nowUs = SystemClock.elapsedRealtime() * 1000L; pts = Math.max(pts + 1000, nowUs);`) so MediaTek's decoder heuristics see realistic frame spacing.

### V3 — `ERR refused: d on display 0` Touch Refusal (`ShellMain.java:444–448`, `Phprobe.txt:17`)
- **Verified probe + code:** `Phprobe.txt` recorded `Touch helper: 1 touches/keys refused or failed, the last: ERR refused: d on display 0`. This occurs when a tap arrives during the 3.0–3.4 s Wake+PIN unlock transition on Android 17 / One UI.
- **Fix:** Fixing **C3** (preventing the 15 s screen-off cuts) eliminates the spurious wake transitions that trigger it. In `ShellMain.java:430–448`, if `ACTION_DOWN` returns `Boolean.FALSE`, set a `downRefused = true` flag until the next `ACTION_DOWN` so orphaned `ACTION_MOVE`/`ACTION_UP` events from that refused gesture aren't injected with a stale `down` timestamp.

---

## 5. Priority 4: GUI & Usability Improvements

### G1 — Instant, Zero-Jank Search in `AppDrawer`
- Fixing **B3** (skipping `LetterIcon` on `Thumbs` cache hits + tag short-circuit) removes the ~150 redundant drawable swaps per search query, making typing in `AppDrawer` instantaneous on the 2 GB tablet.
- Add a small clear (`×`) button inside the right end of `AppDrawer`'s search `EditText` (visible when `search.length() > 0`) so clearing a filter takes one tap instead of holding Backspace.

### G2 — One-Tap Video Recovery Banner When Still-Picture Fallback Happens
- Paired with **C1**, if `ScreenTab` ever falls back to Still pictures after exhausting retries, show a non-intrusive **"Video paused — tap to retry"** pill at the top of the viewer instead of requiring the user to open the mode chips manually.

### G3 — `Close app` vs. Multi-App Session Clarity (`AppStream.java:344–347, 1633–1641`)
- Today, tapping **Close app** force-stops only the currently visible `pkg`, leaving other apps opened during the same Run app session running on the phone (as noted in `ROUND42_FINDINGS.md`).
- **Recommendation:** Keep a single tap on **Close app** closing only the current app (safe, never loses work in other apps), and add a **long-press** on **Close app** (or a subtle count badge when `RECENT.others(pkg).size() > 0`) to open the drawer's `Opened from the tablet` row or offer a quick "Close all N session apps" confirmation.

### G4 — `BarButton` Two-Column Panel Polish (`AppStream.java:1485–1520`)
- `PanelFit` + `BarColumn.setColumns(2)` cleanly solves the 11-button sideways layout. One minor edge case: in `showPanel()` (line 1491), `panel.setTranslationX(...)` runs immediately after `fitPanel()` updated `lp.width` (before layout), which is fine because `lp.width` is already `want` (`128 dp` for 2 columns). Verified clean!

---

## 6. Priority 5: RAM, CPU, GPU & Battery Efficiency (Zero Speed/Function Loss)

### E1 — `LinkMeter:fastwifi` Partial Wakelock Holding Phone Awake (`FastRelay.java:217–243`, `FastRelayCore.java:73, 269–272`, `Phprobe.txt:363, 412–414`)
- **Verified probe + code:**
  - `Phprobe.txt` shows `PARTIAL_WAKE_LOCK 'LinkMeter:fastwifi' ACQ=-53s274ms`, `Total partial wakelock time: 5h 38m 11s` (38% of total 14h 39m screen-off time!), and `Total WiFi Multicast wakelock time: 18h 15m 52s`.
  - In `FastRelayCore.java:73`, `FLOW_IDLE_MS = 120_000L` (2 minutes). Any background tablet TCP/UDP flow (Play Services check-in, DNS, NTP) keeps `flows` non-empty for 2 minutes, and `FastRelayCore` calls `busy.busy(true)` every minute, renewing `LinkMeter:fastwifi` for 15 minutes (`FastRelay.java:236`) and elevating the thread to `THREAD_PRIORITY_DISPLAY`.
- **Fix for Claude Code:**
  - Keep `FLOW_IDLE_MS = 120_000L` for flow table expiry (so idle TCP connections aren't dropped!), **but decouple the CPU wakelock from `flows.isEmpty()`**: track `lastPacketMono` (when actual bytes moved) and release the `LinkMeter:fastwifi` wakelock + drop `THREAD_PRIORITY_DISPLAY` back to `THREAD_PRIORITY_DEFAULT` after **15–20 seconds of zero packet activity** even if idle TCP sockets remain open in `flows`.
  - Zero latency impact when active (the first incoming packet immediately re-acquires the lock), and dramatically cuts screen-off phone battery drain!

### E2 — Phone Encoder Power Savings via 60 fps Cap (**V1**)
- Capping `max-fps-to-encoder` and `KEY_OPERATING_RATE` at `60` on the 90 Hz SM-S156V saves significant phone GPU/VENC/thermal battery without any loss on your 60 Hz tablet.

### E3 — Tablet RAM & GC Hygiene (**B3**, **B4**, **B5**)
- Eliminating `LetterIcon` churn on cache hits (**B3**), switching `Thumbs.waiting` to `WeakReference` (**B4**), and encoding app icons as WebP (**B5**) reduce GC pauses and memory pressure on the 2 GB Android 10 Go tablet while making the app drawer noticeably snappier.

---

## 7. Code Efficiency & Architecture Hygiene

- **A1 — URL encoding consistency (`AppStream.java:1346, 1636`):** Use `Http.enc(newPkg)` in `switchTo()` and `Http.enc(pkg)` in `end()` to match `closeApps()` (line 273) and `AppDrawer.fetch()` (line 389).
- **A2 — `Thumbs` lock hierarchy (`Thumbs.java:178–188`):** Document or unify the `stack` vs `this` lock order so `synchronized (this)` is never unexpectedly inverted against `synchronized (stack)` in future edits.
- **A3 — What `v0.2.293` + `Phprobe.txt` already confirmed healthy (do not churn):**
  - Shizuku `13.7.0-thedjchi` (`api 13 patch 6`, `uid=2000`) is connected and stable.
  - Doze/App Standby (`user,com.tj.linkmeter,10296`, bucket `5`, `RUN_ANY_IN_BACKGROUND: allow`) is properly configured.
  - `BitrateGovernor` (`4000 kbit/s`, 0 cuts, 0 raises) and `SettleKeyframe` (`10` requested, `12` keyframes sent) are working cleanly.
  - Android 17 `dumpsys activity activities` shape matches `DisplayTop.java` regex + `topResumedActivity` skip.
  - Round 41 fixes (`AppDark` restore race, `AppSession` single settle wait & timeout-safe restore, `BuiltInVideo.awaitFirst` cancellation, `DisplayTop.HANDED_OFF`) and Round 42's `DrawerModel`, `PanelFit`, `BarColumn`, `EdgeSwipe` middle band, and Novig untouched-phone guardrails are all clean and well-tested.

---

## 8. Recommended Implementation Order for Claude Code

1. **Phase 1 — Screen-Sharing Stability & Dropouts (Highest Impact):**
   - Implement **C1** (`ScreenTab.java` pre-frame retries + `hadFrameThisSession` + one-tap Retry video banner).
   - Implement **C2** (`VideoStream.java` 6 s connect / 25 s read timeouts; `ScreenTab.profileCall` 5 s connect; `Client.java` `setKeepAlive(true)`).
   - Implement **C3** (`Screen.java:152` `StreamGuard.holdScreen` on `&keep=1` for plain Screen tab).
   - Implement **C4** (`Screen.pumpBuiltIn` / `ScreenEncoder` 5 s `writeInt(0)` idle keepalive + `X-Keepalive: 1` + `VideoStream.java` `setSoTimeout(15000)`).
   - Implement **C5** (`AppStream.ended()` `hadFrame` retry fix).
2. **Phase 2 — Video & Battery Wins:**
   - Implement **V1** (`ScreenEncoder.java` 60 fps cap + `KEY_OPERATING_RATE` cap instead of `Short.MAX_VALUE`).
   - Implement **E1** (`FastRelayCore.java` decouple `busy(false)` wakelock release from 120 s `FLOW_IDLE_MS` to 15–20 s of packet inactivity).
   - Implement **V2** (real monotonic PTS in `VideoStream.Feeder`) & **V3** (drop orphaned `m`/`u` after refused `d` in `ShellMain.java`).
3. **Phase 3 — Round 42 AppDrawer & Thumbs Polish:**
   - Implement **B3** (`Thumbs.peek` / skip `LetterIcon` on cache hit + tag short-circuit) & **B4** (`WeakReference<ImageView>` in `Thumbs.waiting`).
   - Implement **B1** (`drawerClosed()` on failed `/screen/apps`), **B2** (disable close buttons while in flight + serialize/batch `appclose` + skip chip rebuild when unchanged), **B5** (`pm.getInstalledPackages(0)` single IPC + WebP icons), **G1** (search clear `×`), and **A1** (`Http.enc`).
4. **Verification Checklist:**
   - Run `bash tools/test.sh` (add unit tests for `ScreenTab` retry policy if extracted to pure Java, `FastRelayCore` packet-idle wakelock release, and `AppDrawer`/`DrawerModel`).
   - Verify Novig untouched-phone path (`launch=`, no virtual display, no `dens`/`fs`/`kb`/`mo`/`panel`).
   - On-device check (SM-S156V in Battery Saver + 15 s screen timeout ↔ Android 10 Go tablet on 2.4 GHz hotspot): confirm plain Screen tab stays on video past 15 s with zero spurious wake/unlock cycles, recovers from a brief Wi-Fi toggle without locking into Still pictures, and shows smooth instant typing in `AppDrawer`.

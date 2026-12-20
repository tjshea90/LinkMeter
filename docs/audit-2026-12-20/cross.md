# Audit 2026-12-20, area cross

(Started. Findings are appended below as they are found.)

Base read: /home/claude/lm-audit at 5aebff5 (round 57 wip on v0.2.326 / round 56 fd19e8c). 354 Java files, ~95k lines.
Prior audits read (not redone): POWER_AND_SIGNAL_AUDIT (r28), REVIEW_ROUND52, POWER_REVIEW_R55_PHONE/TABLET.
Plan of inventories: (1) wake/wifi locks, (2) timers/alarms/loops, (3) sockets/timeouts, (4) register/unregister, (5) foreground services,
(6) static collections, (7) executors, (8) processes, (9) main-thread I/O, (10) catch/spin, (11) manifest. Round 56 new code (ChatHub,
ChatLog, ChatMerge, ChatListener, TextsIdle, SmsApi, SmsStore, SmsService) swept in each inventory.
Last done: setup; next: inventory 11 manifest, then 1 wake locks.

## Inventory 11: manifest (checked and sound)
- Static receivers: only `BootReceiver` (BOOT_COMPLETED, MY_PACKAGE_REPLACED): rare events, no connectivity/battery/package receivers. `SmsResultReceiver` not exported (own PendingIntents).
- Exported components all guarded: MainActivity (launcher); BlackoutActivity exported but `onCreate` finishes unless `allow()` was called in the last 20 s (BlackoutActivity.java:44-48); ShizukuProvider (INTERACT_ACROSS_USERS_FULL); LauncherBridge/TikLiveBridge (uid + pinned cert, per comments; deeper check is the tablet auditor's); ChatListener/RemoteKeyboard/FloatingPhoneAccess/ActivityTitleAccess/FastTile/FastVpn/ActivityVpn bound only by system permissions.
- No JobScheduler/JobService anywhere (grep JobScheduler|JobService|JobInfo: none); `PocketJob`/`TikLiveWakeJob` are plain threads.
- FGS types: all `specialUse` (no 6 h dataSync cut-off). `LinkMeterApp.onCreate` only installs CrashNote (cheap) + `onTrimMemory` -> Thumbs.trim.

## Inventory 1: wake locks and Wi-Fi locks (checked and sound)
Every acquire found by grep `newWakeLock|createWifiLock|acquire(`:
- `Awake` (phone, linkmeter:bt / linkmeter:work): non-refcounted, every acquire is `acquire(ms)` timed, `Holds` keeps per-holder ends; callers `Actions.java:66/78` (workDone in finally), `BtServer.java:336-397, 526-614`, `Screen.java:1387/2009` all paired; worst case each lease runs out (max 120 s REQUEST_AWAKE_MS, 45 s Run app hold).
- `FastRelay.java:232-248` (phone, fastwifi): 15 min backstop, renewed only while traffic (WakeTail, round 28).
- `StreamGuard.java:62-170` (phone, SCREEN_DIM, 90 s leases), round 55 checked.
- `MainActivity.java:241-256` (tablet, SCREEN_BRIGHT remote-screen): `acquire(10 min)`, renewed every 5 min only while `holdAwake && resumed` (line 213), released in holdLock(false) and onDestroy.
- `PocketJob.java:133-181`, `TikLiveWakeJob.java:111-141` (tablet, PARTIAL, timed LOCK_MS), released in finally (Errors too).
- Wi-Fi locks: `FastVpn.holdWifi` (tablet, HIGH_PERF on API 29) only while VPN is up; released in `tearDown()` which every down/revoke/destroy path calls (FastVpn.java:318, 381, 501, 552, 691, 800, 816). `VideoWifi` (tablet) counted, `hold()` at VideoStream.java:337, `letGo()` in the `finally` at :429 (Errors too), released 10 s after the last stream.
- FLAG_KEEP_SCREEN_ON: MainActivity (Screen tab / keepOn option), AppStream:547 (Run app window), BlackoutActivity (phone, by design while AppDark).
No unbounded wake lock found.
Last done: inventories 11 and 1; next: inventory 2 (alarms, handler loops, timers, sleep loops).

## Round 56 new code, first pass (ChatHub, ChatListener, TextsIdle, SmsService idle, ChatLog, SmsStore.hasCopy)
Checked and sound:
- `ChatListener` filters by package before any work; when bound by Android after a restart with no `ChatHub` it calls `requestUnbind()` (ChatListener.java:17-27); `ChatHub.connected` also unbinds when `SmsService.textsAwake()` is false (ChatHub.java:167-176).
- `ChatHub.work` executor: 1 thread, `allowCoreThreadTimeOut(true)` 20 s (ChatHub.java:96, 101): no idle thread. Every job catches RuntimeException (review R6).
- `ChatHub.buttons` LinkedHashMap capped at 200 (removeEldestEntry); `goneAt` entries removed after 3 s; `ChatLog` capped 3000 msgs / 1.5 M chars / 400 convs / 3000 tombstones / 180 days.
- `ChatMerge.decide`: an entry is undecided at most 3 minutes (DECIDE_MS), asked at most every 5 s (RECHECK_MS) -> `SmsStore.hasCopy` is 2-3 small bounded queries (LIMIT 200/100/200); with no READ_SMS `canRead()` makes it a no-op.
- `TextsIdle` / `SmsService.scheduleIdleLook`: 90 s after the last counted /sms request the observers, their thread and the listener sleep; bg=1 (badge) and /sms/part do not count; `QUIET` ThreadLocal keeps a bg look from starting observers.
- MEASURED on the server (x86, not the phone; scratch harness /tmp/lmbench, ChatLog compiled as is): with a full log (3000 entries, 684 KB file) `take()` of a 25-line notification with one new line = 6-12 ms (one full JSON rewrite + fsync), with nothing new = 0.4 ms; cold `load()` = 38 ms. Estimate phone 5-10x slower: 30-120 ms per NEW message while Texts is in use, nothing while Texts sleeps. Acceptable: no finding.
Minor note (not a finding): the idle look is a main-looper `postDelayed` (uptime clock), so on a phone that suspends between packets the unbind can come later than 90 s of wall time; while bound, every app's notification (not only Messages) is a binder call into LinkMeter that is dropped at once. Cost tiny; leave.
Last done: round 56 Texts/Chats first pass; next: inventory 2 handler loops (AppStream, ScreenTab, FloatingPhoneController, TextsTab, HomeTab, MainActivity ...), CtlChannel, MirrorRate.

## Inventory 2: alarms, timers, scheduled executors, sleep/wait loops, handler loops (checked and sound unless a finding says otherwise)
- AlarmManager: only `Eco` (phone, ELAPSED_REALTIME non-wakeup, only while the saver profile is on; Eco.java:477/486) and `HeadsetMicService` (tablet, ELAPSED_REALTIME_WAKEUP rest look, only while the mic switch is on and the screen is off; :326). No setRepeating anywhere. No JobScheduler.
- Scheduled executors: `BtLink.timer()` / `BtServer.timer()` (core thread times out 20/30 s, removeOnCancel: no thread while idle); `MirrorRate.ONE` (daemon single thread that never times out: one parked thread on the phone after the first screen share; no CPU, a few hundred KB of stack/heap at most: informational only); `CtlChannel.ex` (tablet, a 60 s "p" keep-alive per touch channel; the channel is closed in ScreenTab.onHide/pauseForApp (ScreenTab.java:624-640, 679-689) and in AppStream autoPause/end (AppStream.java:1887-1903, 1973-1997), so it lives only while touch is in use; ScheduledThreadPoolExecutor uses the monotonic clock, it never wakes a sleeping tablet).
- Bounded retry loops with sleeps, all end by themselves: `AppDark` recover (20 x 15 s), `AppSession.retryLoop` (20 x 15 s), `BandLeftover` (bounded tries, daemon), `TabletWifi.settled` (LOOKS x LOOK_MS), `TabletHeadset.waitUntil` (deadline), `SenderService.serve` bind (8 x 500 ms) and accept error pause 200 ms (no spin), `ScreenEncoder.watchRotation` (2 s poll inside the Shizuku encoder process, which exits with its pipe).
- Tablet long-poll loops: `TextsTab.watchLoop` (badge) runs only while the activity is resumed and another tab is shown (MainActivity.java:293-299 -> TextsTab.watchWhileHidden); on a protocol-4 phone it is one quiet look a minute (QUIET_LOOK_MS) that wakes nothing of Texts on the phone. `CallWatch`, `MiniTexts` reviewed in round 55.
- 1 s UI clocks `CallBanner.tick` (only while VISIBLE) and `InCallView.tick` (while attached; only exists during a call); `BootSection.refresh` (1 s busy / 5 s) is a Settings-tab view (tab-scoped).
- `SmsService` idle look (main looper, every request end re-arms it at 90 s; then re-arms only while `TextsIdle.look` > 0) ends when Texts sleeps.
Last done: inventory 2; next: inventory 3 sockets/timeouts (Client, Http, BtLink/BtServer, FastRelayCore, SpeedTest, Translator, PhoneFinder, ScreenEncoder pipes, LocalSocket).

## Inventory 3: sockets and HTTP (checked and sound)
- `Client.connect` (tablet, every request): connect timeout + `setSoTimeout(readMs)` always set (Client.java:107-134); no caller passes readMs 0. Infinite reads only where a stream is meant to be quiet: `CtlChannel` (closed with its tab/app, 60 s keep-alive), `VideoStream` (8 s beat timeout with a phone that beats; 0 only with an old phone), `PhoneSound` (silence is not sent; AppStream.ended stops the sound on every video drop so a dead sound socket is replaced: AppStream.java:902-906, audit 2026-12-13 (10)).
- Phone stream sockets with `setSoTimeout(0)` (`Screen.videoRun` :1048, `Screen.audio` :1763) are covered by `StreamGuard` (TCP user timeout 45 s, keep-alive, 4-minute silence), round 55.
- Phone server: `Http` head deadline + READ_MS (Http.java:83-125), `SenderService` busy answer 1.5 s timeout (:235), outside callers closed before a read (round 52).
- Bluetooth: `BtLink` connect/greeting/read guarded by timer closes (BtLink.java:250, 259, 325, 416); `BtServer` hang-up timers (:587).
- `SpeedTest.open` 5 s / 10 s, `Translator.http` CONNECT_MS/READ_MS + disconnect in finally; `FastVpn` probe 3 s; `KeeperGone` 0.5 s / 1.5 s.
- NIO (`FastRelayCore`, `TunStack`, `ActivityVpn`) non-blocking selectors, round 28/55.
No LocalSocket anywhere.
Last done: inventory 3; next: inventory 4 register/unregister.

## FINDINGS

### C1 (Medium) Run app's "pause half a minute after the tablet's screen goes off" (round 57 T6, and the older focus-loss path) runs on the uptime clock, so on a sleeping tablet it can come minutes late
- Where: `AppStream.java:1922-1935` (screenWatch: `act.ui.postDelayed(autoPause, ScreenPace.RUN_AWAY_MS)` on SCREEN_OFF), `AppStream.java:1958-1971` (`focus(false)` posts the same), `autoPause` :1887-1903. `ScreenPace.RUN_AWAY_MS` = 30 s.
- Evidence: `Handler.postDelayed` counts `SystemClock.uptimeMillis()`, which stops while the tablet's CPU is suspended. With the screen off nothing on the tablet holds a partial wake lock for Run app (grep: AppStream has no WakeLock; MainActivity's SCREEN_BRIGHT lock is the Screen tab's `holdAwake` only; `VideoWifi` is a Wi-Fi lock, not a CPU lock). The tablet then sleeps between incoming packets; a quiet app sends only the 2 s video beat (VideoBeat) and the sound sends nothing on silence, so uptime advances only during the short wake for each packet. The project already knows this pitfall: `HeadsetMicService` (round 55 T2) uses an `AlarmManager` ELAPSED_REALTIME_WAKEUP listener "because a Handler's wait does not count deep sleep" (docs/POWER_REVIEW_R55_TABLET.md T2).
- Scenario: Tj opens an app with Run app (phone keeps BlackoutActivity on at lowest brightness, the app's own display, the encoder, StreamGuard leases), the app is still (a chat, a menu), the tablet screen goes off with no lock screen. The 30 s pause needs 30 s of AWAKE time; with a wake of a fraction of a second per 2 s beat it can take several minutes of wall time, and all that time the phone keeps its screen (black), CPU and encoder running and both radios carry the stream. With a moving picture or sound playing the tablet stays mostly awake, so the pause is roughly on time there.
- Effect (estimate, not measured): per screen-off of a quiet Run app, roughly 2-10 extra minutes of the phone's Run-app drain (black screen at min brightness + CPU + encoder + Wi-Fi, estimated 150-400 mA on the A15) and of the tablet's Wi-Fi.
- Fix: arm the screen-off pause with `AlarmManager.set(ELAPSED_REALTIME_WAKEUP, elapsedRealtime()+RUN_AWAY_MS, "linkmeter:run-away", listener, act.ui)` (cancel on RUN_STAY, focus back, end), exactly like `HeadsetMicService.restLook`; or take a 35 s timed PARTIAL wake lock on SCREEN_OFF so the Handler timer runs to time. Keep the Handler path for focus loss with the screen on (the CPU is awake then).
Last done: C1 + inventory 4 in progress; next: finish inventory 4 (registrations), then 5 foreground services.

## Inventory 4: receivers, observers, network callbacks, profile proxies (checked and sound)
Each registration found by grep and its undo:
- Phone, service lifetime (undone in `SenderService.onDestroy` :293-320 via stopPart, each step isolated): `BtServer` receiver (:247/263), `Radios.watch` AP-state receiver (:55/69), `FastDirect` watcher (:402/416), `BootAssist` network callback (:66/100, also ends itself), `Eco` SCREEN_ON receiver (only while the saver is on; :559-595), `CallBackend` phone-state + volume receivers (only while Calls is on; :147-187), `HeadsetLink` receiver + HEADSET/A2DP proxies (only while Calls is on; `stop()` unregisters and closes both proxies :197-220), `SmsStore` 4 content observers (round 56: unregistered by `SmsService.sleep` 90 s after the last Texts request and on service stop).
- Round 56 `ChatListener`: not a register; bound/unbound with requestRebind/requestUnbind (see round 56 section). Service stop does not call `ChatHub.sleep()` directly, but the pending idle look still runs (main looper, process alive) and a killed process is rebound by Android -> `onListenerConnected` with no hub -> unbind. Sound.
- Tablet: `FastVpn` gate receiver + Settings observer + network callback (VPN service lifetime, :417-470, 657-670), `HeadsetMicService` receiver (:164/194), `FloatingPhoneController` SCREEN_ON/OFF (:203/257), `AppStream.watchScreen` (round 57 T6, registered at open :643, unregistered in end() :1976), `TabletHeadset` receiver + proxies (refcounted by listeners; HeadsetPanel adds/removes with its screen :522/527), `WifiBack` network callback (only while a listener is registered, round 55).
- `Status` battery reads use `registerReceiver(null, ...)` (sticky read, nothing registered).
No registration found without an undo.

## Inventory 5: foreground services and their stop paths (checked and sound)
- Phone `SenderService` (specialUse, START_STICKY): always on by design (Tj's choice); idle cost = accept thread + sleeping parts (round 28/55). Started at boot only if `Cfg.autoStart` or after an update (BootReceiver.java:23).
- Tablet `SenderService`: only when the tablet's file sharing is switched on (BootReceiver.java:24).
- `FastVpn`, `ActivityVpn`, `FloatingPhoneService`, `HeadsetMicService`: only while the user's switch is on; FastVpn tears the tunnel and its Wi-Fi lock down with the screen off (gate receiver acts at once); while paused it re-looks every 30 s of AWAKE time (`PAUSE_LOOK_MS`, Handler: never wakes the tablet; negligible).
- No foreground service type other than specialUse (no 6 h dataSync limit; no mediaProjection/microphone types needed: the phone captures through Shizuku processes).
Last done: inventories 4 and 5; next: inventory 6 static collections and caches.

## Inventory 6: static collections and caches (checked and sound)
- Bounded: `Screen.ICONS` LRU 1.5 MB, `ICON_CHECKED` LRU 256; `Thumbs` LRU by memory + `onTrimMemory`; `HotspotJournal` 20; `Screen.POWER_LOG` capped; `ShareProvider.FILES` 100; `SmsResultReceiver.SEEN` 200; `ChatHub.buttons` 200; `ChatLog` caps (round 56); `SmsOutbox` 1000 / 90 days / 60 MB; `SmsApi.recentSends` LinkedHashMap with eldest removal; `TextsViews.OPEN` weak refs, cleaned on add and cleared on close.
- Add/remove paired: `BtServer.OPEN`, `BuiltInVideo.LIVE`, `StreamGuard.SOCKETS/LOCKS`, `PhoneClip.LISTENERS`, `RemoteKeyboard.LISTENERS`, `WifiBack.LISTENERS`.
- Cleared per run: `SpeedTest.VALS/PHASES`.
- Constant tables: `FileKind`, `Translation` dictionaries, `CallRules.EMERGENCY_NUMBERS`, `ChatHub.APPS`.
- Grows with the phone's own data only: `SmsStore.idsByKey` (one entry per conversation key, never cleared on purpose, SmsStore.java:624) and `canon` (replaced on each scan): bounded by the number of conversations on the phone.
Last done: inventory 6; next: inventory 7 executors / thread pools.

## Inventory 7: executors and thread pools (checked and sound)
All idle threads end by themselves except two harmless ones: `SenderService.pool` (0 core, 16 max, 20 s, SynchronousQueue + busy answer); `ChatHub.work` (1, allowCoreThreadTimeOut 20 s); `BtServer.DOOR` (1, allowCoreThreadTimeOut 10 s); `BtLink/BtServer.timer()` (allowCoreThreadTimeOut 20/30 s); `CallWatch.net`, `CallsTab.net`, `TextsTab.net` (`Pools.napping`: 30 s); `ScreenTab` :758 (0 core); `BootDriver.io` (cached pool, 60 s, daemon); `AttachPreview` single thread shut down on dismiss (:346-359); `PhoneFinder` pool shutdownNow (:86); `FastVpn.poolHelper` shutdown (:774); `CtlChannel.ex` shut down in `close()` (per touch channel). Exceptions: `MirrorRate.ONE` (daemon single scheduled thread, never times out: one parked thread on the phone after the first screen share, no CPU; informational).
Last done: inventory 7; next: inventory 8 shell processes (Priv.run/spawn, Shizuku newProcess, Runtime.exec): streams drained, destroyed, waited with timeout.

## Inventory 8: shell processes (Shizuku newProcess, ProcessBuilder) (checked; one finding C2)
- `Priv.run` (every shell command): reader thread drains stdout (capped 200 KB), `join(timeout)`, `destroy()` on timeout, RuntimeException caught (round 55 R1). Sound.
- Long-lived helpers (`AppDark` panel-hold :235, `BuiltInVideo` :97, `Screen` inject :696, screenrecord :1407, audio :1765): round 55 checked, each lives only while its line is open and is destroyed with it.
- `Priv.start` wraps reflection errors (incl. a dead binder inside InvocationTargetException) as IOException.
- In the Shizuku-side helpers: `ShellMain.dumpBluetooth` drains on a thread, join 8 s, destroy (:186-210); `PanelPower.viaCommand` (:215-232) reads up to EOF BEFORE its `waitFor(10 s)`, so its 10 s limit only applies after the output closed (a hung `cmd display` would hang that helper call). Rare, inside the helper process, not an app thread: informational, no finding.

### C2 (Low) `Screen.rawCapture` reads screencap's output with no time limit while holding FRAME_LOCK; the PNG fallback has an 8 s limit
- Where: `Screen.java:2380-2408` (`Priv.spawn("exec screencap")`, `din.readFully(h)` / `readFully(raw)`), called under `synchronized (FRAME_LOCK)` from `frame()` :2412-2420. The fallback `Priv.run("screencap -p ...", 8)` :2448 is bounded.
- Scenario: screencap stalls (SurfaceFlinger busy right after a display change, a Samsung secure-window state) or the Shizuku server is restarting with the pipe still open: the request thread blocks for ever, `p.destroy()` in the finally never runs, and FRAME_LOCK is held, so every later picture request (the tablet's pictures mode asks every 1.2 s / 3 s) queues behind it, each taking one of the 16 request workers until the pool answers 503 "busy". Recovery only by a service restart. Rare (not seen in reports); the cost when it happens is the whole phone server degrading.
- Effect (estimate, not measured): none in normal use; prevents a rare stuck-server state.
- Fix: run the read on the existing pattern (a reader thread + `join(8000)` + `p.destroy()`), or a watchdog `ScheduledFuture` that calls `p.destroy()` after 8 s (destroy closes the pipe and the blocked `readFully` throws), then fall back to the PNG route as now.
Last done: inventory 8 + C2; next: inventory 9 main-thread disk/network I/O and SharedPreferences commit().

## Inventory 9: main-thread disk/network I/O, SharedPreferences commit() (checked; nothing new)
- 38 `commit()` calls (AppSession 13, MirrorRate 6, RemoteProfile 4, OpenedApps 4, Eco 4, AppDark 4, BandLeftover 2, Cfg 1): all phone-side, run on request/worker/shell threads where the value must be on disk before the next shell step (round 52 confirmed "only where intended"); `Cfg.java:442` (a11yOffDone) is one small commit per boot/update from BootReceiver. Settings writers in `Cfg` use apply().
- Network on the main thread would throw NetworkOnMainThreadException (target SDK); none seen in reports or code paths read.
- Tablet UI-thread file reads (for the tablet auditor, not a cross finding): `TextsTab.begin()` (:339-353) decrypts and parses the saved thread list (`cache.loadThreads()`, AES-GCM + JSON of up to 100 threads) and `openStorage()` sweeps the vault folder on the UI thread when the Texts tab opens; by design ("the saved copy at once"), estimated tens of ms on the Go tablet (not measured).
Last done: inventory 9; next: inventory 10 (RuntimeException escaping long-lived threads; spin on repeated exceptions).

## Inventory 10: exceptions in long-lived threads, spins (checked and sound)
Read: `SenderService.serve` accept loop (IOException -> 200 ms pause; RuntimeException in `serveOne` caught, round 55), `BtServer.acceptLoop` (IOException|RuntimeException ends the loop, re-listen guarded against 3 quick ends: BtServer.java:507-560), `StreamGuard.watch` (only sleeps + lock renewals; ends when nothing is open), `Thumbs.work` (RuntimeException|OOM caught per job), `FastRelayCore.run` (per-connection RuntimeException closes that connection; an error budget `errors.allow` stops a burst instead of spinning: :246-257, 274-281), `HomeTab` poll HandlerThread (quit in onHide), `TextsTab.watchLoop` (IOException|RuntimeException -> backoff, round 51 R5), `ChatHub.work` jobs (RuntimeException caught, round 56 R6), `Priv.run` reader (round 55 R1), `TikLiveWakeJob`/`PocketJob` (state fixed in finally). `CtlChannel.listen` reader catches both.
Small note (no finding): `ScreenTab.connectCtl` (:1407-1463) catches only IOException around `CtlChannel.open`; a RuntimeException there would leave `ctlTrying` true until the tab is rebuilt (touch stays in slow mode). `Client.connect` already turns connect RuntimeExceptions into ConnectFailed (IOException), so the remaining risk is very small.
Last done: inventory 10; next: round 56 SmsApi diff (stamp/long-poll, chats), then cross-version/old-new mixes, then summary.

### C3 (Low) Round 56: with chats present, the Texts list request scans the phone's conversations twice after every change (80 rows, then 320)
- Where: `SmsApi.threads` (SmsApi.java:393-421): `backend.threads(limit)` (limit 60 -> `SmsStore.rawThreads(80)`) and then, when `chats.convs()` is not empty, `backend.threads(300)` (-> `rawThreads(320)`). `SmsStore.rawThreads` (SmsStore.java:543-550) reuses its cache only when `cacheMax >= max`, and every new text/chat bumps `dirty`, so after each change the first call scans 80 conversations and the second, with a larger max, scans 320 again (plus `namesOf` for 300 threads in `SmsStore.threads` :858-869).
- Also: `SmsApi.thread` (:450) calls `chatView(backend.threads(300))` without the "no chats" guard the list route has (re-check N5), so with no chats at all a conversation view still scans/names 300 conversations; harmless for Tj (he has chats) but wasted work otherwise. The order there is good (the 320 scan comes before `header()`'s 100, which then hits the cache).
- Scenario: Tj has Texts open, a message arrives (dirty++), the tablet refreshes the list: two provider scans instead of one.
- Effect (estimate, not measured): one extra 80-row threads query + canonical-address mapping per list refresh after news, roughly 10-40 ms of phone CPU and that much latency on the tablet's list; nothing while Texts sleeps.
- Fix: when `chats.convs()` is not empty, call `backend.threads(300)` once, build `merged` from it and cut to `limit` at the end (the existing `limit >= 300 ? merged` branch already shows the shape); in `thread()` and `chatThread()`/search, check `chats.convs().isEmpty()` before calling `backend.threads(300)`.
Last done: C3; next: remaining sweep of round 56 (SmsHttp/RemoteSms bg paths, TextsTab round 57 diff), then rank and summarize.

C1 refinement (checked after): the phone side of C1 is bounded. The phone's `StreamGuard` closes all streams when nothing came from the tablet for `GuardRules.LEASE_MS` = 4 minutes (GuardRules.java:16, 34-39; ticks every 20 s). The tablet's only regular sign of life in Run app is the touch line's "p" every 60 s (`CtlChannel`, monotonic executor, also delayed while the tablet sleeps) which `Screen.java:870` counts as presence, and requests touch `Presence` in `Api.java:58`. So the worst case per screen-off of a quiet Run app is about 4-4.5 minutes of the phone's Run-app drain instead of 30 s (estimate: ~10-30 mAh per occurrence on the phone, not measured), after which the tablet sees the stream end and, since it is not yet "paused", may try to reconnect when it next wakes (`AppStream.ended` :879-912 posts `startVideo` with a short uptime delay) until the late `autoPause` finally runs. Severity stays Medium: the fix is small and the T6 promise ("half a minute") is not kept on a sleeping tablet.

## Round 57 (wip 5aebff5) tablet changes swept
- `TextsTab` T4 poll: `WifiBack.add` in onShow (also when locked) / `remove` + `notifyAll` in onHide; `WifiBack.add` ignores duplicates (WifiBack.java:53-65); the poll's wait is a monitor wait ended by its generation. Sound.
- `ScreenTab` T3b (`waitingForScreen = true` before `showOff()`): no timer or resource added. Sound.
- `AppStream` T6: receiver registered at open, unregistered in `end()`; the timer it arms is C1.
- Other Handler loops outside tabs re-checked: `SmsStore` notifier (250 ms debounce) and contacts re-read (4 s, once per change), `FastDirect.check` (bounded tries), `ActivityVpn` retry (user's VPN only), `AppSession`/`AppDark` restores (bounded), `LeverLink`, `HeadsetHandOver` (one-shot). Nothing repeats without a reason.

## SUMMARY (ranked) — cross-cutting area
| Id | Sev | One line |
| :- | :- | :- |
| C1 | Medium | Run app's 30 s pause after the tablet screen goes off (round 57 T6) is a main-looper `postDelayed` (uptime clock); on a sleeping tablet with a quiet app it can take minutes; phone side capped by StreamGuard's 4-minute lease. Fix: AlarmManager ELAPSED_REALTIME_WAKEUP listener (as HeadsetMicService) or a 35 s timed partial wake lock on SCREEN_OFF. |
| C2 | Low | `Screen.rawCapture` reads screencap with no time limit under FRAME_LOCK (the PNG fallback has 8 s): a stalled screencap would block every later picture request and fill the request pool. Fix: reader thread + join(8 s) + destroy, or a destroy watchdog. |
| C3 | Low | Round 56 Texts list with chats scans the phone's conversations twice after each change (80, then 320 rows); `/sms/thread`, chatThread and search call `backend.threads(300)` even with no chats. Fix: one 300 scan when chats exist; check `chats.convs().isEmpty()` first elsewhere. |
Informational (no change needed): `MirrorRate.ONE` keeps one parked daemon thread after the first share; `SmsService` idle look and FastVpn's paused re-look run on the uptime clock (harmless); `PanelPower.viaCommand` waits only after EOF; `ScreenTab.connectCtl` catches only IOException; `TextsTab.begin()` decrypts/parses the saved list on the UI thread (tablet auditor's call).
Measured (server, not phone): `ChatLog.take` with a full 3000-entry log 6-12 ms per new message, 0.4 ms when nothing is new, cold load 38 ms.
All 11 inventories done; "checked and sound" lists are above each inventory heading.
Last done: ALL inventories + summary. Next (for anyone continuing): nothing required in this area; optional deeper looks: (a) measure C1 on the tablet (Run app, quiet app, screen off, time until "Paused to save the batteries"), (b) a device check of C3's timing with `dumpsys` or the Phone tab probe.

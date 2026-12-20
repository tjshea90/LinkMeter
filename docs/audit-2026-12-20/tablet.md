# Audit 2026-12-20, area tablet

(Started. Findings are appended below as they are found.)

## Session log (tablet auditor, Opus subagent, started 2026-12-20 ~22:00Z)
Base read: /home/claude/lm-audit HEAD 5aebff5 (v0.2.326 + round 55 late tablet fixes T6/T3b/T4 Texts poll). Line numbers below are of 5aebff5.
Already done before (do NOT redo): docs/POWER_REVIEW_R55_TABLET.md T1-T5 (floating phone screen-off, headset SCO rest, ScreenTab pictures pacing,
WifiBack reconnect, Home time format) + T6 (Run app pauses 30 s after screen off) + T3b. Not-changed list there: Texts badge refetch 100 threads,
VideoStream 20 ms dequeue, AppStream 30 s autopause.
Plan (from power-r55-tablet notes "Next"): 1) everything that runs with LinkMeter CLOSED on the tablet (manifest, alarms, jobs, receivers, services);
2) VideoStream drain, sound, ClipShare, TabletWifi, LauncherBridge/TikLiveBridge jobs, FastVpn on tablet; 3) round 56 changes (Texts chats) tablet side;
4) remaining tabs/hot paths.

Last read: docs only; next: AndroidManifest.xml + every receiver/service/job.

### Group 1: what runs with LinkMeter closed on the tablet (manifest, receivers, providers, jobs)
Read: AndroidManifest.xml, LinkMeterApp, BootReceiver, SenderService (tablet path), LauncherBridge, PocketJob, TikLiveBridge, TikLiveWakeJob, docs/TIKLIVE_WAKE.md.
Checked and SOUND:
- Manifest: no JobService, no AlarmManager receivers, no widgets, no exported broadcast besides BootReceiver. Tablet-side long-lived things are only
  what the user switched on: SenderService (only with "share files"), HeadsetMicService, FloatingPhoneService / FloatingPhoneAccess, FastVpn, ActivityVpn.
- BootReceiver.java:13-49: starts only switched-on things; FastVpn only when VpnService.prepare()==null. Sound.
- SenderService on the tablet (:76-98): only the accept thread blocked in accept() and a pool with 0 core threads / 20 s keep-alive; no timers, no locks. Sound.
- PocketJob.java:173-218 and TikLiveWakeJob.java:117-147: partial wake locks have a timeout (260 s / 300 s), setReferenceCounted(false), released in finally;
  every wait loop is bounded by elapsedRealtime (HOTSPOT_WAIT 90 s, JOIN 45 s). Sound for battery.
- LinkMeterApp.onTrimMemory trims the picture cache. Sound.

T1 (Low, reliability) PocketJob / TikLiveWakeJob run up to 260-300 s on a bare thread in a process that has no foreground component once the provider
  call returns (LauncherBridge.java:53-57 -> PocketJob.java:167; TikLiveBridge.call -> TikLiveWakeJob.java:107). Scenario: Launcher (home) or TikLive
  (a heavy video app) in front on the 2 GB Go tablet, floating phone and headset mic off: LinkMeter's process is "cached" (oom_adj 900+) for the
  whole run and is the first thing lmkd kills under memory pressure; the run then just stops half way (PocketJob.load() later reports "cut off";
  TikLive gets IDLE/no answer). The partial wake lock keeps the CPU on but does not protect from the low-memory killer.
  Effect: reliability only (estimate, not measured; how often depends on memory pressure; TikLive playing video makes it more likely).
  Fix: hold the process up while a job runs, e.g. a short foreground service started from call() (allowed from background on Android 10; stop it in
  the job's finally), or at least note it in the docs. Not a battery issue.

Last read: group 1 files above; next: FloatingPhoneService / FloatingPhoneAccess / FloatingPhoneController (re-check after R55 T1), CallWatch, MiniTexts.

### Group 2: floating phone + CallWatch (re-check after R55 T1)
Read: FloatingPhoneController.java:100-330 (lit, screenOn receiver, start/stop, syncHold, syncService), CallWatch.java:100-452, MainActivity.java:40-325 (lifecycle, holdWatch/releaseWatch, keep-on, wake lock).
SOUND: R55 T1 (screen-off release of the watch, texting card, card tick) is correct; receiver registered in start(), unregistered in stop(); lit read after registration.
MainActivity: SCREEN_BRIGHT wake lock only with holdAwake (Screen tab) and 10 min timeout + renew only while resumed; released in onDestroy/holdLock(false). Sound.

T2 (Medium, battery leak) CallWatch.wake() starts a listening loop even when NOBODY holds the watch (holds == 0), and that loop then runs until some
  later start()/stop() pair. Evidence: CallWatch.java:264-272 `wake(){ parked=false; if(!running) launch(); ...}` has no `holds > 0` check (compare
  refresh() :248 and ensureRunning() :215, which both check holds). wake() is called after EVERY action request finishes, on a pool thread
  (CallWatch.run :363-379 -> `wake()` at :379), and after CallsTab's logSeen (CallsTab.java:778-782). stop() (:223-241) is the only thing that sets
  running=false, and only when called.
  Scenario: Calls tab (or the floating card) -> "Connect headset" (phone looks up to 25 s, RemoteCalls.headsetConnect) or End call / Answer / volume;
  the user presses Home or the tablet's screen goes off before the answer comes. onPause -> releaseWatch -> stop(): holds 0, running false. The
  answer then arrives -> wake() -> launch(): a new loop with running=true and holds=0. It long-polls /call/now (RemoteCalls.WAIT_S = 20 s) all
  night: ~180 requests an hour, each answer waking the tablet AND the phone (the very thing R55 T1 removed), until LinkMeter is next opened and
  paused again or the floating phone takes and drops a hold. Also launches when Cfg.callsWatch is off (then it parks, waking every 5 min: cheap).
  Effect (estimate, not measured): same as R55 T1's "about 180 long requests an hour" on both devices whenever it happens; it happens after an
  ordinary action + leaving the app within the request's time (a few seconds, up to 25 s for headset connect, longer over Bluetooth).
  Fix: in wake() launch only `if (!running && holds > 0 && Cfg.callsWatch(act))`; when nobody holds, do nothing (the next holder's start()/refresh()
  asks at once anyway). One-line change; add a test in the pure rules if wanted.

Last read: CallWatch, FloatingPhoneController (hold parts), MainActivity lifecycle; next: MiniTexts, HeadsetMicService (re-check), then VideoStream drain.

### Group 3: MiniTexts + HeadsetMicService (re-check after R55 T2/T4)
Read: MiniTexts.java:20-60, 355-481 (watch loop, start/stop/close); HeadsetMicService.java:60-411; HeadsetMicRules.java.
SOUND: MiniTexts watch ends on stop()/close() (gen + notifyAll), pools are daemon singles shut down in close(); HeadsetMicService unregisters its
receiver, cancels the rest alarm and handler posts in onDestroy, balances SCO starts/stops (R1); waitForHeadset stops asking after 3 tries when no
headset profile is connected. R55 T2 rest logic is right.

T3 (Low, battery, needs a device check) Headset mic "rest" can be blocked all night by a SILENCED recorder. HeadsetMicService.recording()
  (HeadsetMicService.java:346-353) counts ANY active recording configuration; on Android 10 an app in the background that keeps an AudioRecord open
  is still listed but silenced (AudioRecordingConfiguration.isClientSilenced(), API 29). Scenario: an app left a recorder open (a hotword/voice app,
  a recorder that did not release) with the screen off: restNow() stays false (HeadsetMicRules.restNow), SCO stays up all night AND the
  ELAPSED_REALTIME_WAKEUP look fires every minute (RECHECK_MS) -> ~60 tablet wake-ups an hour plus the SCO link. Whether such an app exists on
  Tj's tablet is unknown (estimate, not measured).
  Fix: on API 29+ count only configurations with !isClientSilenced(); optionally stop re-looking after N minutes of "recording" (keep SCO, drop the
  minute alarm, look again at the next screen-off). Device check: dumpsys audio | grep -A3 "RecordActivityMonitor" with the screen off.

(Minor, not a finding) MiniTexts.watch (MiniTexts.java:428-476) catches only IOException/InterruptedException; a RuntimeException from the link
  would end the process (uncaught on a worker thread). Parsing is defensive (Json.str/num use instanceof), so I found no concrete trigger; TextsTab's
  loops catch RuntimeException since round 51 R5 - same pattern would be cheap insurance.

Last read: MiniTexts, HeadsetMicService; next: VideoStream drain / VideoWifi / decoder, then sound (PhoneSound / AudioHelper on the tablet).

### Group 4: VideoStream / VideoWifi / Run app pause timing
Read: VideoStream.java (whole), VideoWifi.java (whole), AnnexBFramer allocations, AppStream.java:600-650, 1880-2073 (surface, autoPause, screenWatch,
focus, end, sleepPhoneWhileAway), ScreenTab.onHide :625-652.
SOUND: VideoStream releases the decoder after joining the drain thread (stop then release, in finally), closes the stream, VideoWifi hold/letGo are
paired in loop()'s try/finally; the read buffer is reused (grows only), AnnexBFramer reuses one 128 KB buffer (grows to MAX_PENDING), no per-picture
allocation except SpsFix on SPS pictures; socket has connect 3 s / read 25-45 s, then BEAT_TIMEOUT 8 s with a beat-capable phone. ScreenTab.onHide
stops its streams, polls, ctl line and asks the phone to sleep at once (no delay). The 20 ms drain dequeue was already judged (R55 "not changed").

T4 (Medium, battery: mostly the PHONE's) Run app's screen-off pause (R55 T6) and its focus-loss pause wait on a main-thread Handler, which does
  not count deep sleep. AppStream.java:1930-1931 `act.ui.postDelayed(autoPause, ScreenPace.RUN_AWAY_MS)` (30 s) on SCREEN_OFF, and :1969 on focus
  loss. Handler delays run on uptimeMillis; HeadsetMicService.java:84-87 says exactly this and uses AlarmManager for that reason.
  Scenario: Run app open on a "real" app (sound is muted by default for those, AppStream.java:172), tablet screen goes off (power button / timeout).
  MainActivity stops, the dialog's SurfaceView surface is destroyed -> stopVideo() (AppStream.java:624-627), so no video packets keep the tablet
  awake; nothing else holds a wake lock, the tablet suspends within seconds, and the 30 s are counted only while something else wakes it.
  autoPause (ctl line closed, sound stopped, sleepPhoneWhileAway() -> the phone told to sleep) then comes minutes to hours late. Meanwhile the
  phone keeps the app session (its own display/AppDark black screen with the panel off, touch line open) and stays awake.
  Effect (estimate, not measured): the phone stays awake with the app session for as long as the tablet sleeps undisturbed instead of 30 s;
  with sound on, AudioFlinger's wake lock keeps the tablet awake so the delay is near real time (then the cost is the 30 s only).
  Fix: at SCREEN_OFF either (a) take a PARTIAL_WAKE_LOCK with a 35 s timeout, released in autoPause / SCREEN_ON, or (b) use
  AlarmManager.set(ELAPSED_REALTIME_WAKEUP, now+30 s, tag, listener, act.ui) as HeadsetMicService.setLook does; keep the Handler for focus loss
  with the screen on (the CPU is awake then). Also send the phone's sleep (sleepPhoneWhileAway) under that same wake lock so the request is not
  frozen half way.

Last read: video path + Run app pause; next: sound (PhoneSound, AudioHelper, SoundRules), ClipShare, then TabletWifi, FastVpn tablet.

### Group 5: sound + ClipShare
Read: PhoneSound.java (whole), ClipShare.java:25-190, Client.put/connect timeouts.
SOUND: PhoneSound reuses its packet/PCM buffers, drops late sound (SoundRules), releases AudioTrack and decoder in finally, stop() closes the
stream; its read timeout 0 is covered by AppStream closing the sound with the picture (audit 2026-12-13 (10)). ClipShare: no listener, no poll;
reads the clipboard only at window focus, one GET per phone notice (coalesced), one PUT thread per send with 3 s connect / 30 s read timeouts.
Nothing to report. (Cost note only: while Run app sound is on and the phone sends silence, the AudioTrack stays active, so AudioFlinger keeps the
tablet's CPU and audio path awake; inherent to streaming, and it ends with autoPause.)

Last read: PhoneSound, ClipShare; next: TabletWifi (+Rules), FastVpn on the tablet, ActivityVpn tablet.

### Group 6: TabletWifi + FastVpn on the tablet
Read: TabletWifi.java (whole) and its callers (HomeTab button paths, TikLiveWakeJob), TabletWifiRules header; FastVpn.java:60-120, 330-800
(attempt, pauseFor, gate receiver/observer, retry back-off, probe, holdWifi/releaseWifi, tearDown, network callback), SocketPool.
SOUND: TabletWifi runs only on a press or the TikLive job; settled() is bounded (24 x 250 ms). FastVpn: the VPN and its HIGH_PERF/LOW_LATENCY
Wi-Fi lock exist only while the screen is on and unlocked (gate at SCREEN_OFF/ON/USER_PRESENT + launcher word); tearDown releases the lock,
stops the pool, wakes the tun reader and joins the engine; the paused look (30 s) and the waiting back-off (30 s doubling to 5 min) are
Handler posts on the service thread, so they stop counting in deep sleep (right here: nothing to do while asleep); network callback uses a
default NetworkRequest (NOT_VPN), so its own VPN does not echo; probe has 3 s connect/read timeouts; SocketPool sockets are unconnected and
the helper thread is shut down with the pool. Nothing to report.

Last read: FastVpn, TabletWifi; next: round 56 tablet changes (AppStream diff, ScreenTab/ScreenPace diff, TextsTab badge quiet look), then
HomeTab/PollPace, MainActivity start-up, ActivityVpn tablet.

### Group 7: round 56 tablet changes (AppStream.open for Google Messages, T6 receiver, ScreenTab T3b, TextsTab)
Read: git diff 2bb8bdb..HEAD of AppStream, ScreenTab, ScreenPace, TextsTab, RemoteSms, TextThread; TextsTab.java:540-700 (badge watch), :940-1010 (poll).
SOUND: watchScreen registered at show, unregistered in end(); T3b sets waitingForScreen; badge watch with a protocol-4 phone looks once a minute
(bg=1) instead of a held request, ends at once on watchWhileHidden(false) (notifyAll); mark-read change (v4) is correct.

T5 (Low, battery/speed) The Texts tab keeps its own waiting request (and list refetches) running UNDER the Run app opened from it.
  AppStream.open (AppStream.java:195-215, round 56 "Open Google Messages from the phone", TextsTab.openMessagesApp) clears onOpenHook/onCloseHook,
  so nothing tells the Texts tab that a full-screen app now covers it; MainActivity stays resumed with cur == Texts, so TextsTab.startPolling's
  loop (TextsTab.java:943-1010, 20 s held /sms/stamp, then onNews refetch of the list/thread on every change) and, on the phone, the Texts side
  (observers + the chats notification reader, round 56) stay awake for as long as the user reads Google Messages on the Run app.
  Effect (estimate, not measured): one held request every 20 s plus a list fetch per incoming message, competing with the Run app's video on the
  hotspot, for the time Google Messages is shown; small, but it is exactly the "nothing of Texts runs while the Texts tab is not in use" rule.
  Fix: pass an onOpen/onClose hook from TextsTab (as the Screen tab does) that calls the tab's onHide-like poll stop (pollGen++, WifiBack.remove)
  and restarts startPolling() on close; or have MainActivity treat an open Run app as "tab not shown".

Last read: round 56 tablet diffs; next: HomeTab poll/PollPace, MainActivity start-up (render), ActivityVpn tablet, Reach/BtLink close.

### Group 8: Home poll, MainActivity start-up / tab switching, Net lookups
Read: PollPace.java (whole), HomeTab.java:150-195 (chain), MainActivity.java:325-560 (render, buildTabs, showTab), Tab.java, Net.java:22-90,
Status.json (phone /s, for cost only).
SOUND: tabs build their views only when shown and drop them when left (low memory, at the cost of a rebuild per switch: right trade for 2 GB);
one Home chain at a time (hasCallbacks guard); Bluetooth route slows to 60 s and stops after 5 min idle; render() releases watches and listeners.
configChanges keeps the activity across turns (no re-create). Net.phoneHost is 2-3 binder calls per request: negligible.

T6 (Low, battery: phone + tablet) Home's pace over the HOTSPOT never slows while nobody touches the tablet. PollPace.next (PollPace.java:43-70):
  over Wi-Fi it returns baseMs (Cfg.intervalMs default 5000, Cfg.java:161-162) for as long as Home is shown; only Bluetooth has the
  "fresh for a minute, then slow, then stop" rule. The phone's /s (Status.json, Status.java:29-120+) reads the battery sticky intent, the
  battery current, hotspot/radio/airplane/location state, Bluetooth door state, cell info (cell(c,o,air)) and runs HotspotSaverOff.poll on
  every call. Scenario: tablet left on Home with the "keep the tablet's screen on" setting or a long screen timeout (a dashboard on a stand):
  720 status requests an hour, each waking the phone's CPU (screen off, otherwise idle) and doing cell/radio reads.
  Effect (estimate, not measured): keeps the phone out of deep idle for as long as Home is on screen; a few % of phone battery per hour
  of unattended dashboard time. Fix: apply an idle step on the hotspot too, e.g. baseMs for the first 2-5 minutes after the last touch, then
  max(baseMs, 15-30 s) until the next touch (onUserInteraction already exists, MainActivity.java:536-541). Keep baseMs while following a switch.
  (Phone auditor: the per-call cost of /s is yours to judge; cross-ref.)

Last read: Home pace, MainActivity, Net; next: ActivityVpn on the tablet, BtLink/Reach close, CallsTab/ControlTab/SignalTab timers quick scan.

### Group 9: BtLink (tablet Bluetooth client)
Read: BtLink.java:30-200, timer(), the idle close at :331; BtServer header (phone: wake lock only per request).
SOUND: MainActivity.onPause closes the link (closeSoon on a thread); connect/greeting/read guards close a stuck socket; the timer's thread times
out after 20 s idle.

T7 (Low, battery) After a background job (pocket return, TikLive wake) the Bluetooth link to the phone is left open until the idle close, and
  that close is counted on a clock that stops in deep sleep. BtLink's idle close is `timer().schedule(BtLink::close, REUSE_MS + 5000, ...)`
  (BtLink.java:331, 30 s); ScheduledThreadPoolExecutor measures with System.nanoTime (CLOCK_MONOTONIC), which does not advance while the
  tablet is suspended. PocketJob.runJob / TikLiveWakeJob.run release their wake lock in finally (PocketJob.java:209-217,
  TikLiveWakeJob.java:139-146) and never close the link. Scenario: pocket return over Bluetooth with the tablet's screen off -> job ends ->
  the tablet suspends -> the RFCOMM connection to the phone stays up (both radios keep an ACL link, the phone's BtServer keeps the Conn and
  its reader thread) until the tablet has been awake ~30 s in total, possibly all night.
  Effect (estimate, not measured): small per hour (an idle ACL link in sniff mode, well under a few mA) but it spans the whole night, on the
  very path meant to put the phone to rest. Fix: call BtLink.close() (already off the UI thread) at the end of both jobs' finally, unless the
  app is in front (MainActivity in front uses the link itself).

Last read: BtLink; next: ActivityVpn on the tablet, then a timer sweep of the tablet tabs (postDelayed/Thread in CallsTab, ControlTab, SignalTab, SpeedTab, FilesTab, SettingsTab, ScreenTab, AppStream statsTick).

### Group 10: accessibility services, ActivityVpn (tablet), tab timer sweep, notifications
Read: res/xml/floating_phone_access.xml, activity_title_access.xml, ActivityTitleAccess.java:38-116, docs/FLOATING_PHONE.md point 6 (LM3);
ActivityVpn timers (retry only); postDelayed/new Thread sweep of SpeedTab, SignalTab (onHide bumps scanGen/followGen, stopHunt), ControlTab,
CallsTab, FilesTab, SettingsTab (headset tick removed while paused), CallBanner (1 s tick only while a call shows), FastCard (one chain);
startForeground/notify callers.
SOUND: FloatingPhoneAccess asks for no events and declares no feedback type (LM3), so it costs other apps nothing; tab timers are generation-
guarded or removed in onHide; notifications are posted on state changes only (FastVpn.pauseFor guards repeats).

T8 (Low, speed of OTHER apps on the tablet) ActivityTitleAccess, once switched on in Android's Accessibility settings, stays bound and LISTED to
  every app even while LinkMeter's own switch or the Activity Log is off. activity_title_access.xml declares feedbackGeneric (needed for its one
  event type); per LM3's own reading of Android 10 (docs/FLOATING_PHONE.md point 6) a listed service makes every Compose app on the tablet do its
  screen-reader work (YT Lite measured about a third of its scrolling time). ActivityTitleAccess.onAccessibilityEvent (:75-83) only returns early
  when Cfg.activityLogOn / activityTitlesWanted are off; nothing calls disableSelf().
  Scenario: the user tried the browser-reading round once (switched it on in Android's settings) and later switched it off in LinkMeter, or
  stopped the Activity Log: Android keeps the service on, and YT Lite / other Compose apps keep paying.
  Effect (estimate, from LM3's measurement): up to ~1/3 more scrolling work in Compose apps while it stays enabled. Fix: when the in-app half
  goes off (and at onServiceConnected when it is off), call disableSelf() (API 24+; the user re-enables in Android's settings), or at least
  say on the Activity Log card that Android's switch should be turned off too.

Last read: a11y configs, ActivityTitleAccess, timer sweep; next: ScreenTab state poll + AppStream statsTick quick check, then final ranked summary.

(Minor notes, not findings: AppStream.statsTick (AppStream.java:966-975) re-posts every 2 s while the Run app is PAUSED with the stats overlay on;
CallWatch.refresh()/launch() at every resume or screen-on leaves the previous held /call/now request open until it returns (<= ~20 s, at most
one or two at a time thanks to the 1.5 s gap). Both cheap.)

## TABLET AREA: DONE (tablet auditor, 2026-12-20). Ranked summary
| Id | Sev | One line | Where |
| :- | :- | :- | :- |
| T2 | Medium | CallWatch.wake() starts a listening loop with nobody holding the watch; after an action whose answer lands once the app was left / the screen went off, /call/now long-polls run all night (~180/h, waking tablet and phone) until the next resume+pause | CallWatch.java:264-272, :379; CallsTab.java:778-782 |
| T4 | Medium | Run app's 30 s pause after screen-off (R55 T6) and after focus loss is a main-thread Handler delay, which stops counting in deep sleep; with sound off the tablet sleeps and the pause (and the phone's sleep order) can come hours late, keeping the phone's app session awake | AppStream.java:1930-1931, :1969 |
| T1 | Low | Pocket-return and TikLive-wake jobs (260-300 s) run on a bare thread in a cached process: lmkd on the 2 GB tablet may kill them half way (reliability) | PocketJob.java:167, TikLiveWakeJob.java:107 |
| T3 | Low | Headset-mic rest counts silenced recorders as recording: SCO stays up and a 1-minute wake-up alarm runs all night if some app leaves a recorder open | HeadsetMicService.java:346-353 |
| T5 | Low | Texts tab's held request and refetches keep running under the Run app opened from Texts ("Open Google Messages") | AppStream.java:195-215, TextsTab.java:943-1010 |
| T6 | Low | Home polls the phone every 5 s over the hotspot for as long as it is shown, with no idle slow-down (Bluetooth has one) | PollPace.java:43-70, Cfg.java:161 |
| T7 | Low | After a background job the Bluetooth link stays open; its 30 s idle close uses a clock that stops in deep sleep | BtLink.java:331, PocketJob/TikLiveWakeJob finally |
| T8 | Low | ActivityTitleAccess stays enabled and listed (feedbackGeneric) when LinkMeter's own switch is off: every Compose app on the tablet pays screen-reader cost (LM3) | activity_title_access.xml, ActivityTitleAccess.java:75-83 |
Not run on a device; all effects are estimates, not measured.

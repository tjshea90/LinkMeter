# Pre-release review for v0.2.329 (round 59: the battery audit fixes)

Guards the closing checkpoint of branch `claude/funny-wright-6hr5mm` (expected CI run 329 = v0.2.329). THE USER SAID (Tj, 2026-12-21): "Read the
attached reports and build and implement all findings which are accurate and do not harm the app speed or features but improve battery on the
phone or tablet". Diff reviewed: `f184663` (v0.2.328) to the branch head before the review (`git diff f184663 -- app tools/test`). The reviewer was
ONE separate fresh-context session (the Agent tool; it got the diff, the repo, the audit finding ids and Tj's words, never the writer's reasoning).
It ran `tools/test.sh` (exit 0) and wrote nothing in the repo. Its report is reproduced below, then what was done about each finding.

## What was done about each finding (2026-12-21)

| Id | Sev | Done |
| :- | :- | :- |
| R1 | High | FIXED. `ActivityLogView.pollRemote(g, since)` keeps its own `since` and advances it from the answer it just got, so the next ask no longer waits for the UI thread to apply the last one. `otherSince` is still moved only by applied answers and seeds the next run (`startLoops`), so a run stopped before its answer was applied leaves the next run to ask from the same point again (nothing lost, nothing doubled). |
| R2 | Medium | FIXED. The first held request of a loop waits 20 s, the later ones 55 s (`RemoteCalls.waitS(held)`, `TextsTab.pollWaitS(held)`, used by `CallWatch.loop`, `TextsTab.startPolling`, `TextsTab.watchLoop`, `MiniTexts.watch`; `held` goes back to false after a failure). Every restart of a loop (`refresh`, `stop`, tab change) begins with an immediate empty-stamp look and then that 20 s request, so switching apps back and forth leaves phone workers for 20 s at most, as before; a screen that stays in front still gets the 55 s (one request a minute, the battery gain). Pinned in `CallApiTest` (`RemoteCalls.WAIT_S <= CallApi.MAX_WAIT_S`, `FIRST_WAIT_S <= 25` so an older phone's cap never cuts it, `waitS`). |
| R3 | Low | FIXED (the cheap part). The tablet's read timeout for a held request is `wait + max(12, wait/2)` seconds (`RemoteCalls.now`, `RemoteSms.stamp`): 20 s keeps its 12 s margin, 55 s gets 27 s (the same 60% stretch the 20 s wait always tolerated). Dead-link detection while nothing else drops the request takes up to 82 s instead of 67 s; `CallWatch.refresh()` (app back in front) still drops it at once. Javadoc "half a minute" in `CallWatch` corrected. STILL A DEVICE CHECK: phone screen off, hotspot on, tablet on Calls or Texts for about 10 minutes: no "can't reach the phone" flaps. |
| R4 | Low | FIXED. `PollPace`: the minute step after 15 minutes without a touch applies only while every question was answered (`misses == 0`); with a miss on the list the old 20 s / 30 s steps stay, because a touch does not ask at once then. `PollPaceTest` updated and extended (1, 5, 6, 9 misses after an hour; the exhaustive loop's expectation). |
| R5 | Low | FIXED. The sharp still is never narrower than 540 px (`ScreenTab.maybeStill`): Saver's 432 would have made it no wider than the video. Fast (540), Balanced (720) and Sharp (1080) follow the preset as before the review. |
| R6 | Low | ACCEPTED, reason: the diff changes only the socket and queue sizes of the screenrecord route, which `?launch=` (Novig) shares; the display, the engine and what the phone makes are unchanged (the CLAUDE.md rule is about the display/engine path). The smaller queue (8 reads, 0.5 MB) and the send buffer sized from the bitrate (the built-in engine's `VideoQueue.sendBuffer`) make a slow link push back on screenrecord sooner instead of showing seconds of old picture; screenrecord itself drops frames under back-pressure. If Tj sees Novig stutter on a weak hotspot, restore `128 * 1024` and `new LinkedBlockingQueue<>(32)` in `Screen.java` (both marked "battery audit 2026-12-21 (B-02)"). |
| R7 | Low | FIXED. `CallApiTest` pins the long waits; `HeadsetMicRulesTest`'s simulated tablet now drives the real 3-argument `nextLookMs` with a `looksSoFar` counter as `HeadsetMicService` does (new case 2b: a 45-minute recording is let go within five minutes after it ends, few looks; a whole night of looks is about a hundred, not 480). The Guard lease counting stays untested (it lives in Android-bound `Guard`); R8 below hardens it instead. |
| R8 | Low | FIXED (1 and 2); 3 and 4 NOTED. (1) `letGoOfWake` takes the lease again if a look thread began between its count and the release; (2) a `Thread.start()` that throws counts its look down and clears `RECOVERING`. (3) A look thread of an earlier tick that ends between the wake and its own tick can release the lease before the look runs: a tiny window, and the tick then runs without the 120 s lease like every non-wake tick. (4) After the early release the follow-up ticks are uptime handler posts that stall while the phone sleeps, where the old 120 s lease covered about five of them (the "data down for 2 minutes" decision): that is the B-03 trade (the lease no longer holds the CPU awake for nothing); the next wake or alarm continues the look. |
| R9 | Low | FIXED. `CallBanner.pause()` is sticky (`paused`): answers of the watch repaint the strip but start no 1 s tick while the app is out of sight; `MainActivity.onResume` calls `callBanner.resume()`. |

Re-checked after the fixes: `tools/test.sh` (0 failed), `./gradlew --no-daemon assembleRelease` (BUILD SUCCESSFUL); see HANDOFF.md for the numbers of the final run.
The reviewer's points were read again against the fixes: R1 (the worker's `since` can only grow from answers it received, a stale generation ends the loop before it asks again), R2 (every call site of the long wait goes through `waitS`/`pollWaitS`; `grep -rn "POLL_WAIT_S\|RemoteCalls.WAIT_S"` finds only the helpers).

## The reviewer's report (word for word)

**Pre-release review of the round 59 diff (`git diff f184663 -- app tools/test`)**

I read all of `lm_r59_src.diff` and the surrounding code. I ran `tools/test.sh` on the tree and it exited 0 with every suite at 0 failed. I wrote and changed nothing in the repo. I found 1 High, 1 Medium and 5 Low. Nothing could be run on a device.

### High

**R1 — High — `ActivityLogView.java:254` and `:283-291` — "The other device" list shows rows twice**
- **What is wrong:** The diff moved the `otherSince` update out of the worker thread (`applyRemote`) into the main-thread `act.ui.post`. But the worker loop in `pollRemote` reads `otherSince` again straight after `applyRemote` returns (`ra.rows(otherSince, …)` at line 254). It has no ordering with the main thread, and the field is not volatile.
- **Scenario:** The user opens the viewer and taps "The other device". The first answer carries the whole history (`since=0`). The worker posts it and immediately builds the next request. Before that, it only calls `Net.peerHost` (binder calls to `ConnectivityManager`), `peerToken`, and creates a `PeerLink` and `RemoteActivity`. The main thread has most likely not yet run the post, so the worker asks with the stale `since=0` again.
- **Outcome:** `ActivityApi.since()` returns every row with `whenMs > since`, and a non-empty answer is not held. So the same rows come straight back, and `otherRows.addAll` appends them a second time. Every later answer where the worker wins the race is duplicated the same way.
- **Suggested fix:** Give the worker a local `since`. `pollRemote(g, startSince)` advances its own `since` right after each answer and passes that to the next `rows()` call. The `g == gen` post additionally stores the applied value in `otherSince`. `startLoops()` seeds the new run from `otherSince`, so a pause/resume still loses and doubles nothing.

### Medium

**R2 — Medium — `CallWatch.java:211/257/269`, `TextsTab.java:970`, `SenderService.java:76` — abandoned long polls hold phone worker threads up to 60 s**
- **What is wrong:** Nothing closes the socket of a request the tablet has abandoned. `CallWatch.stop()`/`launch()` only bump `gen`. `TextsTab.endPoll()` only bumps `pollGen`. The old thread stays blocked in its read, and the phone's handler stays in `ChangeGate.await` or the `SmsApi.stamp` loop until its wait ends. That wait is now up to 55–60 s; it was 20–25 s.
- **Scenario:** `MainActivity.onPause` calls `callWatch.stop()` and `cur.onHide()`. `onResume` calls `callWatch.start()`/`refresh()` and `cur.onShow()`. Each app switch therefore leaves up to two live requests on the phone (calls and, with Texts open, texts) plus the new ones. Alt-tabbing about every 10 s for a minute, for example while copy-pasting from Run app, leaves about 10 zombies.
- **Outcome:** The phone's pool is `ThreadPoolExecutor(0, 16, …, SynchronousQueue)` and about 5 slots are usually in use (video, touch, audio, the live polls). The 17th concurrent request gets `refuseBusy` (503 "phone busy"), including video and touch. The same switching rate was about 2.5× less dangerous before.
- **Suggested fix (any one):** The first request after a (re)start asks `wait=20`, and later requests in the same loop ask 55. A zombie then lives at most 20 s. Or the tablet closes the abandoned request's socket. Or the phone gives each `/call/now` and `/sms/stamp` a per-peer ticket and ends older holders when a newer request arrives.

### Low

**R3 — Low (unverified, needs a device) — `RemoteCalls.java:114`, `RemoteSms.java:124`, `ChangeGate.java:21-28`, `SmsApi.java:615` — less room before the 55 s poll hits its read timeout**
- **What is wrong:** The phone's wait loops run on `System.nanoTime()` and `Object.wait`, which do not advance while the phone's CPU is suspended. `docs/POWER_REVIEW_R55_PHONE.md:42` says this about the timed Java waits. The tablet's read timeout is `wait + 12 s`. With 20 s the phone could stretch by about 60% before the tablet timed out; with 55 s only by about 22%.
- **Outcome if the phone suspends during a held poll:** the tablet times out first, which reads as "can't reach the phone", and the call and text loops fall into their 2/4/8/… s back-off.
- **Related:** Dead-link detection now takes up to 67 s instead of 32 s. `CallWatch.refresh()` (app resume) is the only thing that drops a half-open request. The `stop()` javadoc at `CallWatch.java:222` still says "within half a minute".
- **Device check:** phone screen off, hotspot on, tablet on Calls or Texts for about 10 minutes; watch for "can't reach" flaps.
- **Suggested fix:** use a proportional margin, for example `w + 12 + w/2` seconds. Or measure the phone's wait with `elapsedRealtime`.

**R4 — Low — `PollPace.java:73-75`, `HomeTab.java:175, 432-444` — Home can stay stale up to 60 s after a touch**
- **Scenario:** The tablet has been idle for 15 minutes or more while the phone was unreachable over the hotspot (`misses` 1–9), so `lastOverHotspot` is false. `onUserInteraction` only forces an immediate poll when `lastOverHotspot` is true, so a touch does not ask. The next poll can be up to 60 s away. Before the diff that wait was 15–30 s.
- **Not a defect:** a press (`askNow`), the follow-up and the hotspot-back look are unaffected, and a Home that last got a hotspot answer is asked at once on a touch.
- **Suggested fix:** in the deep tier, cap the wait at `WIFI_IDLE_MS` while `misses > 0`, or let a touch after 15 minutes ask once over the hotspot only.

**R5 — Low — `ScreenTab.java:~1246` — the "sharp" still is now at the video's own width for Saver and Fast**
- **What is wrong:** `Math.max(320, Math.min(1080, vidWidth()))` gives 432 or 540 px for the Saver and Fast presets (it was raised to 720). The still then has the video's resolution; only the codec blocking is gone.
- **Why it matters:** this is a small loss of the feature for those users, and a judgment call against constraint (1).
- **Suggested fix:** keep a 540–720 floor, or lower it only for the Saver preset.

**R6 — Low (interpretation of constraint 4) — `Screen.java:~1399-1420`, `VideoStream.java:341` — the Novig stream's buffers changed**
- **What is wrong:** `?launch=` is the Novig route (`RealScreenRules`), and it runs through this screenrecord branch. The diff changes its transport: the phone send buffer goes from a flat 128 KB to 32–93 KB, the reader queue from 32 reads to 8, and the tablet receive buffer from system default to 256 KB.
- **What is unchanged:** the display and engine are untouched and nothing Novig could detect changed, so this fits the author's reading ("display/engine").
- **Risk:** this branch has no `VideoQueue` skip-to-keyframe logic. Under Wi-Fi jitter, screenrecord now stalls sooner and may drop frames rather than send late ones.
- **Suggested fix:** the owner should decide. The simplest strict-reading fix is to keep the old buffers when `onScreen`.

**R7 — Low — `tools/test/SmsV2Test.java:301`, `tools/test/HeadsetMicRulesTest.java:57,117`, Guard — the tests do not pin the new behavior**
- **Poll cap:** `eq(SmsApi.MAX_WAIT_S, waitSeconds("999"))` passes for any cap value. The new `55 → 55` check only pins "at least 55". Nothing pins `RemoteCalls.WAIT_S <= CallApi.MAX_WAIT_S`, `TextsTab.POLL_WAIT_S <= SmsApi.MAX_WAIT_S`, or that the cap is 60.
- **Headset simulation:** the "whole simulated nights" model still calls the old two-argument `nextLookMs`, which the service no longer uses. Its claim "let go within a minute" is no longer true for the real service (up to 5 minutes after a long recording).
- **Guard:** the lease counting (`WAKE_HELD`, `LOOK_THREADS`) has no test. It could move into a small pure class.

**R8 — Low — `Guard.java:129-134, 160-170, 198` — wake-lease edge cases**
1. `letGoOfWake()` checks `LOOK_THREADS.get() == 0` and then does the compare-and-set. The check and the act are not atomic. A tick that starts a thread in between loses its lease early. The window is microseconds.
2. If `Thread.start()` throws (for example OOM from `pthread_create`), `LOOK_THREADS` stays above 0 for good. The lease then falls back to the 120 s cap, which is harmless. `RECOVERING` also stays true, but that was already the case.
3. A background look thread from an earlier tick that ends between `onReceive` and the wake's own `TICK` releases the lease before the look runs. The window is tiny.
4. After the early release, the follow-up ticks are `Handler` posts on uptime and stall while the phone sleeps. The old 120 s lease covered about five of them (the "data down for 2 minutes" decision). This is a behavior trade-off of B-03, not a crash. It is worth a line in the review notes.

**R9 — Low — `MainActivity.java:499-503` with `CallBanner.pause()` — LM-T3's saving is lost during a call with the floating phone**
- **What is wrong:** `pause()` is not sticky. The shared `CallWatch` keeps running through the floating phone's hold, and the activity's `watchListener` stays registered until `onDestroy`. Each answer while paused calls `callBanner.refresh()`, which re-arms the 1 s tick.
- **Suggested fix:** keep a `paused` flag in `CallBanner.refresh()` that skips the `postDelayed`, cleared by `onResume`.

### Checked and found sound

- **Constraint 2:** `VideoStream.java:534` still has `dequeueOutputBuffer(info, 20000)`. `pumpBuiltIn`'s wait is 1000 ms while skipping, otherwise at least 200 ms (CPU-lease case) or 5000 ms, and `VideoQueue.await` floors at 1 ms, so it never spins. The 1 s keyframe re-ask is intact: the wait starts after `keyAskAt`, so `now - keyAskAt >= KEY_WAIT_MS` holds on wake. Every `gone` path destroys the helper, so the queue closes and the pump wakes at once. `ScreenEncoder` still waits 200 ms before the first picture, then the time left to the 2 s sign of life, never less than 50 ms.
- **Constraint 3 (version mixes):** A new tablet asking `wait=55` of an old phone gets an answer after 25 s with an unchanged stamp, and the loops simply ask again (read timeout is 67 s). An old tablet asking 20 of a new phone behaves as before. `RemoteCalls` clamps to the shared `CallApi.MAX_WAIT_S`, which is 60. Presence, StreamGuard (4 min), Eco (10 min), AppDark (10 min) and `FloatServiceRules.LINGER_MS` (90 s) all still hold with 55 s polls.
- **Constraint 5:** Guard and HotspotSaverOff are unrelated to B-03. HotspotSaverOff's saver-off checks are event-driven (hotspot and saver broadcasts, service start). Only its fallback nudge rides on the tablet's status polls, at most every 30 s. The deep tier can stretch that fallback to 60 s when the tablet is idle for 15 minutes; the main path is untouched.
- **ScreenTab stillTick parking:** Dekker-safe with volatile `stillParked` and `packetSeq`. It re-arms after `onShow`, after video restarts (`stillSeq = -1`, and the first packet wakes it) and after the Advanced-panel toggle (video restarts). It does not park while a fetch is in flight.
- **ActivityLogView, apart from R1:** `gen` handles stale local and remote answers, and a resume starts exactly one loop of each. `seenLen` and `seenMod` advance only when the rows are applied. The backwards index is correct. All list mutation and adapter calls are on the main thread, and a count change without a notify cannot happen. Dismiss, `closeOpen`, `pauseOpen` and `resumeOpen` pair up, and `current` is cleared. Rotation now closes the viewer, where before it leaked.
- **AudioHelper drain gate:** `rec.read` still paces the loop, so the `continue` cannot spin. The 24-block tail is 0.5 s. The first sound resets the count and its block is drained at once.
- **HeadsetMicService:** `looksSoFar` is reset on screen-on, on screen-off and on restart, and incremented only when a look does not rest. The schedule is 5×1 min, then 5×3 min, then 5 min. Screen-on ends it at once.
- **Tests the reviewer ran:** `PollPaceTest` (54287 checks), `SoundRulesTest` (17) and `HeadsetMicRulesTest` (64) all pass. The PollPace test changes are correct updates (4 min, 15 min−1, 15 min, 60 min), not weakened ones.

**Verdict: not ready to release** (before the fixes above). R1 (High) needs a fix and a re-check. R2 (Medium) should be fixed, or have a written reason for leaving it open. R3 and R6 need the owner's decision or a device check. R4, R5 and R7–R9 can follow in a later release.

## Findings of the audit reports NOT built (reasons)

Owner decisions: B-05 (mirror margin), B-07 (Run-app floors), B-08 (pictures default fps), B-13 (ActivityTitleAccess soft-off). Saves almost nothing or risks function: B-12 and LM-T4 (FastVpn look: an uptime handler on an awake phone; a longer wait could slow Fast Wi-Fi's return), B-09 (Guard tick to a NetworkCallback: the tick is the safety net), B-14 (duplicate polls: the radio is awake while video runs), B-15 (bounds: parked threads cost no battery; capping MirrorRate's retry could leave the display at 60 Hz), B-04's `missedCount` cache (stale badge: the call-log row is written after the phone-state broadcast), B-11b and the small B-16 items, VideoBeat (at most 1 s of wake), LM-T5 (recycle walk: use-after-recycle), LM-T6 (animator cancel). DO-NOT-DO list kept: `VideoStream` 20 ms dequeue, no `await(0)`, the 1 s keyframe re-ask.

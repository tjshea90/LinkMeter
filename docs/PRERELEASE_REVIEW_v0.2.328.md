# Pre-release review for v0.2.328 (round 58: the 15 small findings of the 2026-12-20 audit)

Guards the closing checkpoint of branch `claude/audit-fixes-r58` (expected CI run 328 = v0.2.328). THE USER SAID (Tj, 2026-12-21): "Build all 15"
(the Low findings of `docs/AUDIT_2026-12-20.md`). Diff reviewed: `d7561c3` (v0.2.327) to the branch head before the review. The reviewer was
ONE separate fresh-context session (Opus 5.5, maximum effort) given only the diff, the repo, the audit files and Tj's words. Its report is
reproduced word for word below.

## What was done about each finding (tj outlook session, 2026-12-21)

| Id | Sev | Done |
| :- | :- | :- |
| R1 | Low | FIXED. `ChatLog.version()` no longer loads the log (the counter lives in memory), so the tablet's badge look does not read it back. |
| R2 | Low | FIXED. The airplane auto-off alarm's receiver takes `Awake.work` for 120 s, so the recovery it starts is not cut by a suspend. `setAndAllowWhileIdle` stays inexact (Android may deliver it some minutes late; still far sooner than before). |
| R3 | Low | FIXED. `save()` says whether it wrote; a failed write keeps the log dirty and in memory, `unload()` lets nothing unwritten go, and the next change schedules another save. |
| R4 | Low | FIXED. Jobs end the Bluetooth link with `BtLink.closeWhenFree()` (under the request lock: after a request in flight, never under it). |
| R5 | Low | FIXED. Over Bluetooth only presses count (as before); over the hotspot any touch counts (`lastTouch`), and a touch after an idle spell asks at once. |
| R6 | Low | FIXED. `JobKeeper` stops with `stopSelfResult(lastStart)`, so a job that started meanwhile keeps the service. The notification for the length of a job is by design (Android requires one for a foreground service). |
| R7 | Low | FIXED. "Erase password" switches Android's titles service off too. With only the Activity Log switched off, the titles service stays (switching the log on again should not need Android's settings). |
| R8 | Low | FIXED. ChatsTest counts the writes (three changes, one write); WifiBackRulesTest keeps an untouched comparison with a bound of one extra Bluetooth look per outage. |
| R9 | Nit | FIXED (no cancel before set; the comment says what Doze does). |
| R10 | Nit | FIXED. Texts' sleep unloads the log on the save thread, not on the phone's main thread. |
| R11 | Nit | FIXED (javadoc order, comment label). TextThread's own short timers under the Run app end by themselves: left. |

After the fixes: whole-app javac type-check exit 0, `tools/test.sh` 30 cases 0 failed. CI is the real build. No High or Medium finding.

---

## The reviewer's report (word for word)

# Pre-release review of round 58 (audit fixes "Build all 15"), branch claude/audit-fixes-r58

Reviewer: separate session that did not write the code. Read: CLAUDE.md, docs/AUDIT_2026-12-20.md, docs/audit-2026-12-20/{phone,tablet,cross}.md,
the full diff `git diff d7561c3 HEAD -- app tools` (26 files, +535/-41, including the manifest) and the code around every touched method.
Checks run here: `bash /home/claude/lmcheck/check.sh` -> "typecheck exit 0"; `bash tools/test.sh` -> exit 0 (every suite 0 failed).
One scratch run outside the repo (/tmp/r58s, a copy of WifiBackRulesTest with one extra print) is quoted in R8.
Nothing was run on a device. Gradle was not run.

No High or Medium finding. Line numbers are of HEAD 9e5e4a3.

## Findings

### R1 (Low) P2's unload is undone within a minute by the tablet's badge look, at the cost of a full re-parse each time
- Where: `ChatLog.version()` (ChatLog.java:197-200) calls `load()`; `ChatHub.stamp()` (ChatHub.java:594-596) calls it; `SmsApi.currentStamp()`
  (SmsApi.java:511-514) calls that for every /sms/stamp, including the tablet's quiet badge look `/sms/stamp?bg=1` (RemoteSms.quietStamp,
  RemoteSms.java:144-145; TextsTab.watchLoop asks it once a minute while LinkMeter is in front on another tab).
- Scenario: Tj uses the Texts tab, then goes to Home with LinkMeter still in front. 90 s later Texts sleeps on the phone and
  `ChatHub.sleep()` -> `log.unload()` frees the parsed log. Within a minute the badge look arrives (not counted, so Texts stays asleep),
  `version()` -> `load()` reads and parses the whole file again (up to ~1 MB JSON; the audit measured a cold load at 38 ms on the x86
  server, so a few hundred ms of the A15's CPU) and keeps it in memory until the next Texts visit ends. So in the "app in front, another
  tab" case P2 buys one extra full parse per Texts visit and no lasting memory saving. (With the tablet away the saving holds.)
- Evidence: `load()` never touches `version` (ChatLog.java:588-641), so `version()` has no reason to load.
- Fix: `synchronized long version() { return version; }` (drop the `load()`); the result is identical because the counter lives only in memory.
  A `bg=1` /sms/threads (only on change) still loads the log, which it needs.

### R2 (Low) P3: after the wake-up alarm, the airplane-mode recovery runs without any wake lock, and the alarm is inexact
- Where: Guard.java:56-61 (receiver posts TICK), Guard.step 141-149 (`Actions.recoverTimers` on a new thread), Actions.radioBack 685-698
  (`Priv.run("cmd connectivity airplane-mode disable", 15)`, `waitRadioState` up to 20-30 s, a second try).
- Scenario: phone in airplane mode, screen off, Doze. The `ELAPSED_REALTIME_WAKEUP` alarm wakes it; AlarmManager holds its wake lock only
  until the broadcast is finished (onReceive returns). TICK runs right after on the main looper and starts "linkmeter-recover", which holds
  nothing (no `Awake.work`; grep: Awake is used only in Actions 66/78, BtServer, Screen). The phone may suspend again before or during the
  Shizuku call and the radio waits, so the 15-minute promise can still slip to the next wake-up. Separately, `setAndAllowWhileIdle` is an
  inexact alarm (heuristic window, up to ~75 % of the delay), so "on time" means roughly 15 to 26 minutes, not 15.
- Why only Low: dormant path (only an older tablet still sends `airplane_on`, docs/SAFETY.md:54), and once airplane mode is switched off the
  system holds its own locks.
- Fix: in `onReceive`, take `Awake.work(ctx, GUARD_WAKE, 90_000)` and release it in the recover thread's `finally` (or call `goAsync()` and
  finish after `recoverTimers`); say "about 15 minutes" in the comment. Optional: also set `running = true` in the receiver path (see sound
  list: a second TICK chain is not reachable today, but the receiver is the only TICK poster that does not go through `start()`).

### R3 (Low) P2: `unload()` after a save that failed drops the unsaved changes for good
- Where: ChatLog.flush 216-222 (`dirty = false` before `save()`), save 653-682 (returns silently on IOException or a failed `mkdirs`/rename),
  unload 228-237 (clears convs/msgs/gone and sets `loaded = false`).
- Scenario: the save fails once (storage full, an I/O error). Before round 58 the in-memory log stayed for the whole process life and was
  written again at the next change. Now Texts' sleep (or the service stop, P6) calls `unload()`, which flushes (fails again), then clears
  memory; the next use reads the older file: new chat lines, mark-reads and the tombstones of messages removed on the tablet are lost
  (removed messages come back). Ids stay unique (`next` reseeds from the clock), so no id reuse.
- Fix: let `save()` return whether the file was written; in `flush()` keep `dirty = true` on failure, and in `unload()` skip the clearing
  when it is still dirty (it will be tried again at the next change or sleep).

### R4 (Low) T7: `BtLink.close()` at the end of a job can cut another thread's request in flight
- Where: PocketJob.java:181-187 and TikLiveWakeJob.java:141-147 call `BtLink.close()`; `close()` (BtLink.java:176-188) takes only `LOCK`, not
  `BtLink.class`, which every call holds for its whole exchange (BtLink.call 277-281).
- Scenario: LinkMeter not in front, hotspot off (the pocket return just turned it off), the floating phone card or MiniTexts, or the other job
  (pocket return and TikLive wake can overlap) is in the middle of a request over Bluetooth when a job ends. Its socket is closed under it:
  a GET is asked again on a new connection (cheap), but a POST (answer/end a call from the floating card, a sent text) ends with "the
  Bluetooth connection was lost while asking (the phone may or may not have done it)" and `failed(c)` is recorded against the link.
- Note: `MainActivity.onPause` already does the same (`BtLink.closeSoon()`, MainActivity.java:143-145), so this is the same class of risk as
  before, now at one more moment.
- Fix: a `closeIfIdle()` that takes `synchronized (BtLink.class)` before closing (the job's finally is off the UI thread, so waiting for an
  exchange to end is fine), or close only when `lastUsed` is older than a second or two.

### R5 (Low, behaviour change) T6: after an idle spell a touch does not bring the chosen pace back until the 20 s wait ends; touches now also feed the Bluetooth clock
- Where: HomeTab.onUserInteraction 424-428 / touched 431-433 only set `lastAction`; the wait already queued in the chain (HomeTab.java:170-182)
  stays. `lastAction` is also the `sinceActionMs` of the Bluetooth branch of PollPace.next (PollPace.java:49-62).
- Scenario 1 (hotspot): a Home screen kept on (stand, keep-on option), nobody touched it for 3 minutes, so the chain waits 20 s. Tj walks up and
  touches it: the status shown can still be up to 20 s old (before round 58, at most 5 s). Waking the screen is fine (onResume -> onShow
  restarts the chain at once); only the "screen already on" case is slow.
- Scenario 2 (Bluetooth, phone on Standby): before round 58 only presses counted; now every touch (a scroll) restarts the "15 s for a minute"
  phase and the 5-minute stop clock, so a user scrolling Home over Bluetooth keeps asking a Standby phone every 15 s. Bounded by real touches
  and arguably "somebody at the screen", but it is a change to a rule the PollPace javadoc states for Bluetooth.
- Fix: in `onUserInteraction`, when the previous `lastAction` was at least `WIFI_FRESH_FOR_MS` ago and the last look went over the hotspot,
  re-post `pollTask` now under `chain` (as `askNow` does, without `pressed = true`). Decide explicitly whether touches count for Bluetooth; if
  not, keep a separate `lastTouch` that only the hotspot branch reads.

### R6 (Low) T1: a job that starts just as the last one ends can be left without JobKeeper
- Where: JobKeeper.release 49-63 calls `s.stopSelf()` outside `LOCK`; hold 28-46.
- Scenario: job A ends (holds 1 -> 0, `s = live`), and before A's `stopSelf()` reaches the system, job B calls `hold()` (0 -> 1) and
  `startForegroundService`. `stopSelf()` (no start id) stops the service anyway: B's onStartCommand still runs, then onDestroy; B runs the
  rest of its up-to-5 minutes with nothing raising the process, i.e. the T1 problem for that run.
- Not a crash (checked): the instance A is already foreground, so the system clears B's "must call startForeground" at once when it delivers
  the start (ActiveServices.sendServiceArgsLocked), and the stop finds nothing pending. It would crash ("did not then call
  Service.startForeground()", the very error ActivityVpn.java:159-162 already fought) only if A's `startForeground` had thrown, which it does
  not on Android 10. Not verified on a device.
- Fix: remember the last `startId` in onStartCommand and stop with `stopSelfResult(lastStartId)` (the system refuses it when a newer start
  arrived), or post the stop to the main thread and re-check `holds == 0` there.
- Also (behaviour users will notice): every pocket return / TikLive wake now shows an ongoing "LinkMeter is finishing a task" notification for
  up to 5 minutes (Android raises a foreground service's MIN channel to LOW, so it shows in the shade). Mention it in the release note.

### R7 (Low) T8 covers only the titles switch: the service stays listed after "Erase password" and while the Activity Log is off
- Where: ActivityTitleAccess.titlesOff is called from ActivityLogCard.onTitlesToggle(false) and from onServiceConnected when
  `activityTitlesWanted` is false. `Cfg.clearActivityPassword` (Cfg.java:630-638) sets `activityTitlesWanted` false without calling it; with
  `activityLogOn` false and titles still wanted, the service stays listed (onAccessibilityEvent just returns, ActivityTitleAccess.java:106).
- Effect: the Compose screen-reader cost T8 is about stays until the next bind (reboot) in the erase case, and for as long as the Log is off in
  the other. Fix: call `ActivityTitleAccess.titlesOff()` in the erase path (on the main thread, from the card), and consider
  `!activityLogOn || !activityTitlesWanted` as the condition in onServiceConnected and when the Log is switched off.
- Behaviour note (intended, but visible): switching the service on in Android's Accessibility settings while LinkMeter's titles switch is off
  now flips it straight back off. The card's own flow sets the flag first, so that path works.

### R8 (Low, tests) Two changed tests check less than they say
- tools/test/ChatsTest.java:189 `check(!f.exists() || a.all().size() == 2, "changes are kept in memory until the delayed save")` is always
  true (the in-memory log always has the 2 entries), so it does not test that nothing was written yet. Use `!f.exists()` (the 1.5 s delay is
  long against the few ms between the calls) or a test hook.
- tools/test/WifiBackRulesTest.java:242-247: the round-55 claim "the news adds no Bluetooth call" is now asserted only with a touch every
  minute; the untouched (idle) case only gets an absolute bound. A scratch copy that also ran the idle case without the news printed
  `IDLE bt new=32 old=22` (16 outages): in this strictly periodic simulated world the news lines up the 20 s chain with the outages and costs
  about one extra Bluetooth look per outage (2 instead of 1). Real outages are not periodic, so this is probably a phase artefact and not a
  device problem, but the weakened assertion would no longer catch a real regression. Suggest keeping an idle comparison with a tolerance,
  e.g. `newIdle <= oldIdle + joins.length`, with the reason in the comment.

### R9 (Nit) P1: two AlarmManager binder calls at the end of every counted /sms request
- Where: SmsService.scheduleIdleLook 99-106 -> lookAlarm 123-136 (`cancel` then `set`).
- `set()` with the same OnAlarmListener already replaces the earlier alarm, so the `cancel` is redundant; and re-arming on every request end
  (the 20 s long poll, list and thread fetches) is system_server work that could be skipped when the armed alarm is within a few seconds of
  the new time. Cheap per call; Nit.
- Comment accuracy: "it goes off at the phone's first moment awake after the 90 s" is not true in Doze (non-wakeup alarms are held until a
  maintenance window or the end of idle); the Handler still covers awake time, so the combination is still right.

### R10 (Nit) P2/P1: the final save now runs on the phone's main thread while holding the IDLE lock
- `idleLook` (main looper) holds `IDLE` and calls `ChatHub.sleep()` -> `log.unload()` -> `flush()` -> a full write with fsync (tens to ~100+
  ms on the A15 for a full log, more if the saver thread is mid-write, since both take the ChatLog monitor). Every new counted /sms request
  waits in `IDLE.begin` meanwhile. Far from an ANR; could be moved by scheduling the unload on the SAVER thread (it would need the sleep
  decision to stay under IDLE, which it does: only the write would move).

### R11 (Nit) comments
- Screen.java:2378-2379: the method's javadoc "The screen as raw pixels straight from screencap" now sits above the new field
  `RAW_CAPTURE_MS` (two javadocs in a row); `rawCapture()` lost its own.
- ScreenTab.java:693 says "round 57 review R9"; the change is round 58, audit R9.
- T5 (TextsTab.pauseForApp) ends the stamp poll but not the open conversation's bounded retry/recheck timers (TextThread 400-420 pause() is
  not called); they end by themselves (FetchDue 3-30 s until a fetch succeeds; send recheck for its window). Nit.

## Checked and found sound
- P1 (SmsService): the alarm and the Handler cancel each other correctly in all orders (look < 0: `cancelLooks`; look > 0: both re-armed under
  the class lock; a stale delivery after cancel runs `IDLE.look` which returns 0 and does nothing). `alarmCtx` is written before
  `scheduleIdleLook` on the same thread and read under the class lock. Lock order IDLE -> SmsService.class -> (ChatHub.buttons, ChatLog) has
  no reverse path: ChatLog is a leaf lock (no callbacks out of it), and nothing holding SmsService.class or ChatLog takes IDLE.
  Non-wakeup `ELAPSED_REALTIME` + listener needs no permission and wakes nothing.
- P2 (ChatLog): no double save or lost save in the normal path (`dirty` set once per batch, `flush` under the monitor; an unload's flush makes
  the scheduled one a no-op; a change after an unload schedules its own). Version counter kept across unload (tablet's `since` never goes
  back); ids stay unique after reload (`next = max(seed(), file next)`, seed from the clock). Readers during unload are serialised by the
  monitor and reload by themselves. SAVER thread: daemon, keep-alive 10 s > 1.5 s delay, so a queued save is never stranded.
- P6 (SenderService.onDestroy): ChatHub.sleep in its own stopPart; it also flushes the log, which improves durability on a service stop.
- C3 (SmsApi.threads): with chats, `threads(300)` (rawThreads(320)) first, then `threads(limit)` (rawThreads(limit+20) <= 320) is a cache hit
  (SmsStore.rawThreads 548) unless the database changed in between; without chats no 300-row scan; `chatView300()` returns null before
  any scan when there are no chats; `limit >= 300` still uses `merged`. Results identical to before.
- P4 (ChatMerge.nameIndex): equivalent to the old loop (same filter: one address, no comma in key, empty names never match a non-empty
  title; two different keys with one name -> no guess); built only when a conversation needs a name lookup.
- C2 (Screen.rawCapture): `sh -c "exec screencap"` makes screencap the process Shizuku's destroy kills, so a stalled read ends with EOF/IOException;
  the dog is cancelled in finally; a second destroy is caught; 8 s is ample for a ~10 MB raw frame. Pool thread times out (20 s) with
  removeOnCancel.
- P5 (SpeedTest): RuntimeException is now a failed test in both the runner and the io workers; `describe(e)` compiles for it.
- P7 (Updater): the apk is copied to /data/local/tmp before `pm install`, so deleting the app's copy after `Priv.run` returns (or times out at
  90 s) cannot break an install in progress; on success the process is usually killed first, and deleting after a committed install is
  harmless.
- P3 (Guard): receiver registered once per process with RECEIVER_NOT_EXPORTED on 33+ (targetSdk 34 requires a flag); the PendingIntent is the
  app's own (FLAG_IMMUTABLE, explicit package, request code 55 unique), re-armed by `Guard.resume` after a restart or reboot; an early end of
  airplane mode leaves a harmless extra TICK (STOP when nothing is pending). All writers of `Saved.pendingRadio` call `Guard.arm`, so the
  receiver's TICK cannot start a second chain today.
- T1 (JobKeeper): tablet only (PocketJob/TikLiveWakeJob return early unless Cfg.TABLET); FOREGROUND_SERVICE_SPECIAL_USE declared, type and
  subtype property in the manifest, `FOREGROUND_SERVICE_TYPE_SPECIAL_USE` passed on 34+; startForeground is always called before any stop
  (a service started after all jobs ended stops itself after it); notification id 58 clashes with none (1, 2, 7, 8, 9, 10, 77);
  START_NOT_STICKY; Android 10 allows the background start.
- T3 (HeadsetMicService): silenced recorders hear only silence, so resting SCO for them loses nothing; a VoIP or recorder app with a foreground
  service is not silenced and still keeps the call mode up. minSdk 29, so the version check is always true (harmless).
- T5 (TextsTab/AppStream): hooks run in show() and end()/pickEnded(); the "Apps" button inside the Run app keeps Texts paused (closeOwed) until
  the next app ends or the list is cancelled; onShow/WifiBack/applyState after the activity resumes under the Run app are all guarded by
  `appCovers`; resumeAfterApp reloads state, so news read in Google Messages arrives at once; the phone's Texts may sleep meanwhile and
  rebinds with R3's "read while nobody listened" pass. The 3-argument `open` still clears the hooks.
- R9 (ScreenTab): no second statePoll chain (pause removes the pending post; an answer that comes back during the app re-posts a run that
  returns at once; resume bumps pollGen and removes before posting).
- T6 (PollPace): following a switch keeps 3 s; a slower chosen interval stays; misses still lengthen; tests updated consistently
  (the misses loop goes only to 3, where idle and the 20 s step agree).
- T7: the link is kept when LinkMeter is in front (MainActivity resumed).
- T8: `Ui.Toggle.show` detaches the listener before setChecked, so painting the card never calls `titlesOff`.
- Version mixes: no wire format or route changed in this round; nothing depends on the other device's version.

## Not verified
- Anything on a device: the battery effects, JobKeeper's notification appearance on Android 10 Go, `isClientSilenced` values on the
  tablet (`dumpsys audio`), that a RECEIVER_NOT_EXPORTED context receiver gets the app's own AlarmManager PendingIntent on Android 16
  (expected: the PendingIntent is sent as the app's uid), the exact Doze timing of both alarms.
- The AOSP reasoning in R6 (sendServiceArgsLocked clearing fgRequired for an already-foreground service) is from memory of Android 9/10
  sources, not re-read here.
- Shizuku's remote process: that destroy() closes the pipe the client reads from (the PNG path relies on the same behaviour already).

# Round 55: power and speed review, PHONE side (2026-12-19)

THE USER SAID (Tj): "review the entire apps for speed and battery efficiency improvements and that they properly sleep when not in use".
Earlier: "make sure nothing is wasteful on either the phone or tablet batteries and that the apps properly sleep when not in use". And:
"Leave the Hotspot on unless i do the launcher app return to custom launcher gesture or turn off the Hotspot explicitly" (nothing here
switches the hotspot off; nothing that does was touched).

Scope: everything that runs on the PHONE (Samsung Galaxy A15 5G, Android 16): the always-on `SenderService` and all it starts. The tablet
side is a separate worker's (`docs/POWER_REVIEW_R55_TABLET.md`). Branch `claude/power-r55-phone`, from `main` = v0.2.321 (`7f7ff85`).
Every finding was read in the code before anything was changed ("do not assume correctness"). Line numbers below are those of `7f7ff85`
unless said otherwise. NOT RUN ON A DEVICE: Gradle cannot run here (dl.google.com 403); the whole app type-checks with javac
(android-all + Shizuku jars, `exit 0`) and `tools/test.sh` passes. Battery figures are estimates with their reasoning, NOT MEASURED.

Earlier audits this builds on, not redone: `docs/POWER_AND_SIGNAL_AUDIT.md` (round 28: Fast Wi-Fi wake tail, screen buffers freed after 20 s,
Run app sleep on close), `docs/DEEP_SLEEP.md`, `docs/REVIEW_ROUND52.md`, `docs/TIKLIVE_WAKE.md`, the pre-release reviews.

## 1. Findings and what was done

| Id | Sev | Where (7f7ff85) | Evidence | Done |
| :- | :- | :- | :- | :- |
| F1 | Medium | `Status.java:234-277` (`cell`, `fromRegistry`) | The status (every 5 s while the tablet's Home tab is open; over Bluetooth while the hotspot is off) started a Shizuku shell `dumpsys telephony.registry \| grep \| cut \| head` (line 255) whenever Android gave no signal READING (`got` false, line 234), at most every 15 s (line 252). Android gives no reading in airplane mode (also LinkMeter's own deep sleep), without service and without a SIM, and Android's `SignalStrength` and the dump are the same record (the telephony registry), so the shell could only say "level 0" again. In a deep sleep every look of the tablet over Bluetooth (15 s for a minute, then every minute: `PollPace`) is more than 15 s after the last, so EVERY look ran a shell (9 per 5-minute visit) and every answer waited for it (up to its 10 s timeout) while holding the Bluetooth wake lock. Without service, with the Home tab open: a shell every 20 s for as long as it lasts. | New pure `CellRead` (`askDump`, `levelWithoutCell`) + `tools/test/CellReadTest.java` (45 checks, incl. the deep-sleep visit: 9 shells before, 0 now; no service: 30 shells in 10 minutes before, 0 now). `Status.cell`: when Android answered, its own level is the answer (0 = the tablet's "None", as the dump gave); the dump only when there is no phone permission, Android refused the question or gave no record at all, and never in airplane mode. |
| F2 | Low | `Updater.java:27-42, 53-69`; called from `Status.java:65-70` | Every status read `install.log` from shared storage (`getExternalFilesDir` + stat + open + read): for as long as the file exists, i.e. always after the first update made from the tablet (nothing deletes it; `cleanup` deletes only `update.apk`). And asked `getPackageInfo` twice for the app's own version, which cannot change while the process lives (an update ends the process). `PhoneTab.onShow` (line 452-454) already read the log once "not at every tick: it reads the update log": the status was the one place left that did. | `Updater`: version code and name kept per process (a failed lookup is not kept); the install log read at most once a minute (new pure `ReadAgain` + `tools/test/ReadAgainTest.java`, 735 checks: an hour of statuses reads it 60 times instead of 720) and at once after an install's command came back (`forgetLog` in `install`'s thread, so a FAILED update is shown at the next status as before). The install thread also catches RuntimeException now. |
| F3 | Low | `RemoteProfile.java:40-64` (`CHECK`) | A remote screen session whose end could not put the settings back (a settings line that does not take, Shizuku going away mid-way) was tried again every 15 s for as long as the phone ran, each try a new thread and two shell commands (`read` + write), and a slow try (up to 35 s: 15 s + 20 s shell timeouts) got a second one started beside it (they queued on the Eco lock). Worse: the end thread caught only IOException (line 57), while `end()` -> `put()` throws IllegalArgumentException for a saved value that is not a number (line 174-176): that would end the whole app, and the sticky restart re-arms the same end 15 s later (`recover`, line 111-116): a crash loop. | `ProfilePlan.checkAfterMs` (pure; `tools/test/ProfilePlanTest.java` section 12): after failed ends the watchdog waits longer each time (the count is read when the next look is queued, before the try in flight ends, so in practice 15 s, 15 s, 30 s, 1, 2, 4, then 5 minutes: pre-release review R6) (two hours of a failing end: about 28 tries instead of 480); a try that works or a new session starts the count again. `RemoteProfile`: one end at a time (`ENDING`), RuntimeException caught (no crash), success judged under the end's own lock (`endForWatch`) so a session that begins right after is not counted as a failure. |
| R1 | Low | `Priv.java:129-143`, `Screen.java:698-722` | Shizuku's process object turns a dead binder (`RemoteException`) into a plain `RuntimeException` in `getInputStream`, `exitValue`, `destroy` (checked in `rikka/shizuku/ShizukuRemoteProcess.class` of the Shizuku 13 API jar with javap). `Priv.run`'s reader thread (every shell command of the app) and the touch helper's output reader called `getInputStream` on their own thread and caught only IOException: Shizuku stopping in the moment after a command started would end the whole phone app (the service comes back by itself, but every part restarts and the tablet loses the link meanwhile). Rare, and costly when it happens. | Both catch RuntimeException too: the command then reads as failed (no `[rc=0]`), the touch line as "the helper did not start". The other Shizuku stream readers were checked and already safe (request threads, where `SenderService.serveOne` catches RuntimeException; `AppDark`'s reader catches it). |

## 2. Checked and found sound (no change), with the evidence

Resting phone (tablet away, asleep, or TikLive closed): nothing of LinkMeter's runs on a timer and no wake lock is held.
- `SenderService.java:76`: request pool of 0 core threads that die after 20 s; `:184-212` the accept thread sleeps in `accept()`; a failing `accept()` pauses 200 ms (no spin). No wake lock, no Wi-Fi lock, no timer.
- `BtServer.java:508-545`: blocking RFCOMM `accept()`; wake lock only per connection (`GREETING_AWAKE_MS` 5 s, `:50`; per request until the answer is out, at most `REQUEST_AWAKE_MS` 120 s, `:52, :581, :602`); its timer thread exists only while a connection is open (`:562-571`); an idle connection is closed after 90 s (`LinkServer.java:27`). The Bluetooth keep-on retries hold the CPU only for the short settle (`:331-347`).
- `FastRelayCore.java:223-227`: `select()` without a timeout when nothing is pending (deadline-based otherwise); `FastRelay.java:217-243` wake lock only while relayed traffic flows (`WakeTail`, round 28).
- `Eco.java:471-481`: one NON-wakeup alarm, only while LinkMeter's saver is on, every 10 minutes (`SaverPlan.java:146`); the 2 s ping of the tablet only when the hotspot is on and the tablet has not been heard for 10 minutes (`SaverPlan.java:211-237`).
- `Guard.java:85-129`: ticks (20 s, then 60 s, main-looper so only while the CPU is awake anyway) only while LinkMeter's own radio change is in place (`Saved.java:126-128`); LinkMeter's deep sleep does not set it (it writes no `airUntil`).
- `RemoteProfile` CHECK only while a remote screen session is on; `BootAssist.java:131-184` event-driven and ends itself (Shizuku up, or 20 minutes); `HotspotSaverOff.java:76-87` event-driven plus a status nudge at most every 30 s while the hotspot AND Android's saver are on; `CallBackend.java:94-110` receivers only when Calls is on, the 3 s watchdog only during a call; `HeadsetLink` sleep loops only inside user-pressed actions.
- The Shizuku helper processes live only while their line is open: touch helper refcounted (`Screen.java:762-784`), encoder ends with its pipe (`ScreenEncoder.java:178-204`), `panel-hold` blocks on its input (`PanelPower.java:85-109`), audio sends nothing on silence (`AudioHelper.java:161`, `SoundRules`).
- `StreamGuard.java:148-192` + `GuardRules`: every stream ends within about a minute of the tablet vanishing (TCP user timeout 45 s, keep-alive 20+3x10 s) or after a 4-minute silence; screen locks are 90 s leases. The Run app CPU hold (`Screen.java:2005-2009`) is dropped in `finally` (`:1386`).
- No periodic notification updates (only `startForeground` once, `Notice` on rare events, rate-limited in `Guard.java:119`).
- Memory over days: every static collection is bounded (icons: 1.5 MB LRU, `Screen.java:1659-1662`; `SmsResultReceiver.java:30` 200; `ShareProvider.java:42` 100; `HotspotJournal` 20 in memory / 25 stored; `POWER_LOG` capped `Screen.java:442`; `VideoRing` 20); the screen buffers are freed 20 s after the last picture (round 28).
- The Activity Log's VPN (only when Tj starts it, password-gated) blocks in `poll(-1)` (`ActivityVpn.java:579-601`): no spin.
- The tablet's long-polls (the call watch asks `/call/now` with a 20 s wait, `RemoteCalls.java:30`; the Texts tab `/sms/stamp`) wait on the
  phone in a monitor wait (`ChangeGate.java:21-28`), not a sleep loop; the stamp also looks again once a second (`SmsApi.java:391`), a timed
  Java wait that never wakes a suspended phone, and with working observers the gate wakes it at once. Left as it is.
- The shared clipboard is watched with Android's own listener inside the touch helper (`ShellClip.java:54, 240-267`), not polled.
- The deep "Hotspot off" (`DeepSleep`) waits only inside the action's own bounded hold (210 s, `Actions.java:87-98`), released in `finally`
  (`Actions.java:77-79`).
- Doze and App Standby: "Prepare phone" puts LinkMeter on the Doze allow-list, in the "active" standby bucket and allows background work
  (`Actions.java:409-414`): that is what lets the Bluetooth door and the server answer a dozing phone, and LinkMeter uses no jobs on the phone.
  Its one alarm (Eco) does not wake the phone, so Doze deferring it is harmless (it only asks whether the tablet has gone).

The status (`/s`), apart from F1 and F2: about 20 reads, each in memory or one binder call; the slow ones are already cached (`CrashNote.text` once per process `CrashNote.java:108-117`; the Bluetooth name every 5 minutes `BtServer.java:155-173`; the Doze allow-list every 30 s `FastRelay.java:115-127`; the hidden hotspot method looked up once `Radios.java:82-94`). `Cfg.setTablet` writes only on change (`Cfg.java:133-139`). Requests are parsed from a buffered stream with a head deadline (`Http.java:77-90`).

Speed: the status no longer waits for a shell in airplane mode / without service (F1); the answer to `/s` and `/screen/state` skips the package lookups (F2). Cold start: `BootReceiver` starts the service at once; every part `SenderService` starts hands its slow work to a thread (`Eco`, `Guard`, `AppDark.recover`, `AppSession.recover`, `MirrorRate.recover`, `BtServer`'s door thread, `HotspotSaverOff`), so the main thread is not held. Bluetooth reconnect: the phone's side greets at once on accept; its only delay was F1's shell in a deep sleep.

## 3. Not built, with the reason

- N1 Texts observers stay registered from the first `/sms` request until the service stops (`SmsStore.java:110-156`), and every change of the contacts re-reads the whole contact list 4 s later (`:288-318`). An idle sleep (let go after N minutes without a Texts request; the next request already brings them back, `ensureWatching`) is mechanically safe, but the saving is small (one contacts query per contacts change, a few hundred KB) and the Calls feature shares the same names. Left; worth it only if the Probe ever shows LinkMeter's CPU while Texts is unused.
- N2 `Radios.hotspot` lists every network interface when Android's hidden call is not available and no hotspot change was heard since the service started (`Radios.java:126-128`, `Boot.java:113-131`): after each update made from the tablet that is every status until the hotspot next changes. About a millisecond each; a few-second cache would be safe (a real change is announced and wins, `RemoteRoutes.java:89-97`). Left for a later round: the gain is too small to justify another moving part now.
- N3 The status JSON carries the hotspot journal (up to 6 lines) and the crash note at every poll (about 2-3 KB), also over Bluetooth. Sending them only to the Phone tab would be a protocol change of both apps (an old/new version mix): noted for the parent, not changed.
- N4 HTTP keep-alive for the 5 s status polls: a protocol change of both apps; a TCP handshake on the hotspot costs next to nothing. Not built.
- N5 The encoder's operating rate is set to the maximum when the tablet asks for "as fast as the phone draws" (`ScreenEncoder.java:406`): a round-43 choice for smooth video; not reopened without a measurement.

## 4. Trade-offs written down

- F1: in airplane mode and without service the Home tab's cell line now reads "None · no data" (Android's own words) where the dump said "None · Unknown"; the level is the same (0). With no phone permission nothing changed. In airplane mode without the phone permission the line now says "no phone permission" (the dump is not asked: the radio is off anyway).
- F2: the install log could be up to a minute old in the status only if something other than LinkMeter's own install wrote it (nothing does). The version is the RUNNING app's, which is what every caller wants.
- F3: when ends keep failing and the cause then clears (Shizuku back), the settings go back within 5 minutes instead of 15 s; a normal end is exactly as before (15 s pace, first try).
- R1: none: a crash becomes a failed command.

## 5. Battery picture of the phone side (estimates, NOT MEASURED)

Resting (tablet away or asleep, TikLive closed, hotspot on as Tj wants): LinkMeter's own code costs essentially nothing: no timer, no wake
lock, no poll. What is on is on by design: Bluetooth on and listening (page scan, about 1 % duty: estimated well under 1 mA), the
foreground service's memory (no CPU), and the hotspot itself (Tj's choice; Samsung's SoftAP, estimated tens of mA with an idle tablet on
it, the radio's cost, not LinkMeter's). Unchanged by this round except that two rare failure loops (F3, R1) can no longer run.

Tablet's Home tab open over the hotspot (a status every 5 s): per status a few milliseconds of CPU, now about 1-2 ms less (two package
lookups and a storage read gone); without service, a shell every 20 s is gone (estimated 0.1-0.3 s of CPU each, about 0.5-1.5 % of one core
for as long as it lasted).

Deep sleep (airplane mode, hotspot off) with the tablet looking over Bluetooth: up to 9 shells per 5-minute visit are gone, and each answer
comes back sooner (no wait for a shell; estimated 0.2-1 s on a dozing phone), so the Bluetooth wake lock is let go of sooner.

Screen tab / Run app: dominated by the encoder, the Wi-Fi and the screen, all already tuned (frame cap 60, no B-frames, repeat-frame on a
still screen, 20 s keyframes, adaptive bitrate, silence not sent, panel off / black screen options). No change.

## 6. What Tj should check on the phone (after the release is on BOTH devices)

1. Tablet Home tab, phone in normal service: the phone's cell line shows as before (for example "Good · 5G · -95 dBm").
2. "Hotspot off" (the deep form, phone in airplane mode), then the tablet's Home or Phone tab over Bluetooth: the cell line says "None", and
   the tablet's looks answer at least as fast as before.
3. The next time the phone's app is updated from the tablet: the Phone tab still shows the update's result and the new version.
4. Screen tab and Run app: touches and typing still work (the touch helper's reader was changed).
5. If Android's battery screen ever names LinkMeter again: Phone tab > More > "Probe phone" (its power section) and Settings > Battery >
   LinkMeter, sent together.

## 7. How it was checked

- The whole app type-checks: `/home/claude/lmcheck/check.sh <checkout>` (javac against android-all + the Shizuku 13 jars + a stub R): `exit 0`
  before and after.
- `bash tools/test.sh`: exit 0 before and after. New: `CellReadTest` 45 checks, `ReadAgainTest` 735 checks; `ProfilePlanTest` now 5085
  checks (its section 12 is new).
- Each new test was shown to catch a broken rule (the rule changed by hand in a copy, the test run against it): `askDump` that ignores
  airplane mode (3 failures), `levelWithoutCell` that turns a negative level into 0 (3), `ReadAgain.due` that keeps a copy from the future
  (1), `checkAfterMs` without its cap (43).
- Shizuku's `RemoteProcess` was read with javap from the API jar the app is checked against (R1).

## 8. For the parent and the tablet worker

- Files touched: `CellRead.java` (new), `ReadAgain.java` (new), `Status.java`, `Updater.java`, `ProfilePlan.java`, `RemoteProfile.java`,
  `Priv.java`, `Screen.java` (one catch), tests `CellReadTest.java`, `ReadAgainTest.java` (new), `ProfilePlanTest.java` (section 12),
  `tools/test.sh` (the two new tests registered right after PeerRulesTest, NOT at the end, to keep clear of the tablet worker's additions).
- SHARED CODE: `Updater.versionCode` / `versionName` are also called on the tablet (`LauncherBridge.java:52`, `ScreenTab.java:1784`). They are
  now kept per process; that cannot change what they return on either device (an update ends the process).
- Contract: no field of the status was added or removed; in airplane mode / without service `lvl` is Android's own level and `net` Android's
  own word. No new action, route or X-Caps. An older tablet reads it exactly as before.
- HANDOFF.md was NOT edited (both workers would conflict there); the parent adds the RESUME HERE entry when it integrates.
- The pre-release review must still read this diff (CLAUDE.md rule); points to look at: `RemoteProfile`'s `ENDING`/`failedEnds` under a
  session that ends while a new one begins, and `Updater.lastResult`'s lock.

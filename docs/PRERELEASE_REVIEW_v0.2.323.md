# Pre-release review for v0.2.323 (round 55: power and speed review of phone and tablet)

Guards the release of branch `claude/power-r55` (the closing checkpoint; expected CI run 323 = v0.2.323). Diff reviewed: `7f7ff85` (v0.2.321)
to `4232fd0` (the merge of tj Gmail's two worker branches plus the tablet report), app and tools. The reviewer was ONE separate fresh-context
session (Agent tool, Opus 5.5 at maximum effort) that got only the diff, the repo and the task's sources (Tj's words, the two reports), never the
writer's reasoning. Its report is reproduced word for word below, after "What was done about each finding".

## What was done about each finding (tj outlook session, 2026-12-19)

| Id | Sev | Done | Re-check |
| :- | :- | :- | :- |
| R1 | Medium | FIXED. `HeadsetMicRules.stopsBeforeStart` / `stopsOnRelease` (pure) + `HeadsetMicService`: at most one `startBluetoothSco()` is ever outstanding (`scoStarts`); a start when our call mode is already up (last SCO broadcast CONNECTED, `scoConnected`) is skipped; a start that got nothing is stopped before the next; a release sends one stop per outstanding start (at least one). | `HeadsetMicRulesTest.balance`: 2000 random event orders, never more than one start outstanding, every release ends at zero; mutant (no stop before restart) caught. Reviewer's scenario re-read against the fix: ACL connections now skip or re-balance, the rest's release brings the count to 0. Not verified on the tablet (needs `dumpsys audio`). |
| R2 | Low | FIXED. `ScreenTab.show(Frame)`: a real picture hides the black cover. | Read against the scenario: a late "off" after Wake can still show the cover for one picture interval, the next real picture removes it. Type-check 0. |
| R3 | Low | FIXED. `CallWatch.stop()`: when the last holder leaves, `status = IDLE`, so the floating phone shows "Looking for the phone…" (offline, buttons off) until the first answer, never the old call as live. | Readers of `status()` checked: CallBanner, CallsTab, ControlTab and the floating phone all treat anything but OK as not heard; IDLE is what a fresh watch has. |
| R4 | Low | FIXED. `WifiBackRules.Kick` (pure): the listeners raise a counter; the loops of `CallWatch`, `MiniTexts` and the Texts badge watch give the next two failures after a nudge a 2 s wait and never wait when a nudge came after they looked. | `WifiBackRulesTest.kicks` (incl. a day of nudges); mutant (no quick tries) caught. Wait/notify order read: the counter is raised before the monitor is taken, the loop checks it under the monitor. |
| R5 | Low | FIXED. `FloatingPhoneController`: the screen receiver is registered first, then the screen state read. | Read. |
| R6 | Low | DOC FIXED. `docs/POWER_REVIEW_R55_PHONE.md` F3 now gives the real spacing (15 s, 15 s, 30 s, 1, 2, 4, then 5 minutes). No code change (harmless). | Read. |

After the fixes: the whole app type-checks with javac (android-all 14 + Shizuku 13.1.5 jars, exit 0), `tools/test.sh` 30 cases 0 failed;
CI run 322 had built and tested the reviewed diff green. No High or Medium finding is left open.

---

## The reviewer's report (word for word)

# Pre-release review of round 55 (power and speed), branch claude/power-r55

Reviewer: separate session that did not write the code. Diff read: `git diff 7f7ff85 HEAD -- app tools` (7f7ff85 = v0.2.321, HEAD 4232fd0),
plus the code around every touched method. Sources checked against: docs/POWER_REVIEW_R55_PHONE.md, docs/POWER_REVIEW_R55_TABLET.md, CLAUDE.md.

Checks run here: `bash /home/claude/lmcheck/check.sh` gives `typecheck exit 0`. `cd /home/claude/linkmeter && bash tools/test.sh` ends `30 cases, 0 failed`,
and every new suite runs and passes (CellRead, ReadAgain, ProfilePlan section 12, ScreenPace, FloatServiceRules, HeadsetMicRules, WifiBackRules).
Nothing was run on a device. Gradle cannot run here.

No High findings. One Medium (R1). The rest are Low.

---

## Findings

### R1 (Medium): on Android 10 the headset-mic "rest" may not let go of the call mode (SCO), because the service calls startBluetoothSco() more than once with a single stop

- **Where:** `HeadsetMicService.java:194-227` (`engage`: `am.setBluetoothScoOn(true); am.startBluetoothSco();`, with no guard). It is reached from `again()` at
  `:165` (onStartCommand), `:114` (headset dropped the call mode), `:125` (headset profile connected), `:129` (**any** `ACTION_ACL_CONNECTED`),
  `:240` (waitForHeadset retries) and, new in round 55, `:271` (each screen-on after a rest). `release()` at `:340-351` calls `stopBluetoothSco()` once.
- **Evidence:** before Android 11, AudioService counted startBluetoothSco per client (`ScoClient.incCount` / `mStartcount`). Each start added one; each stop
  removed one; and the SCO link was taken down only when the total count reached 0. AOSP removed this count in a 2020 change (bug 150312620). Its message
  says that two `startBluetoothSco()` calls followed by one `stopBluetoothSco()` leave `mStartCount` non-zero, so `requestScoState()` never disconnects
  (https://gitlab.e.foundation/e/os/android_frameworks_base/-/commit/feb9b89705b7705c3dd74bb630ad95679547d8ce). The tablet is Android 10, which shipped
  before that change. `ACTION_ACL_CONNECTED` fires for **every** Bluetooth device, including the tablet's own RFCOMM link to the phone (`BtLink`, which
  Home uses whenever the hotspot is off and reopens after `closeSoon`). So while the call mode is already up, engage() is easily called again and again,
  and the count climbs.
- **Failure scenario:** the switch is on and the hotspot is off, so Home works over Bluetooth and opens several ACL connections to the phone. Each one is
  another `startBluetoothSco()`, and the count reaches N > 1. The screen goes off, and 2 minutes later `restLook` runs `release()`: one stop, so the count
  is N-1, which is not 0. `setBluetoothScoOn(false)` changes only the routing, so the SCO voice link stays up all night. That is the exact cost T2 claims
  to remove. The status still says "resting while the tablet's screen is off". Each screen-on adds one more start, so the count never returns to 0. The same
  leak was already there before round 55 when the switch was turned off (`onDestroy -> release()`); round 55 now builds its battery claim on that path.
- **Not verified on the device:** whether the tablet's vendor backported the AOSP change. Check on the tablet: switch on, use Home over Bluetooth for a few
  minutes, turn the screen off for 3 minutes or more, then run `adb shell dumpsys audio | grep -i -A3 sco` (and/or `dumpsys bluetooth_manager`) and see
  whether SCO is still connected.
- **Fix:** keep the start count at one or below. Hold an `scoStarted` flag. In `engage()` (API < 31), if `scoStarted` is already set, either skip the start
  when `am.isBluetoothScoOn()` / the last SCO state was CONNECTED, or call `stopBluetoothSco()` first and then start again. Set the flag after the start. In
  `release()`, stop only if the flag is set, then clear it. Calling stop an extra time on a count of 0 only logs a warning, so a cruder fix is to call
  `stopBluetoothSco()` a few times in `release()`. A pure rule plus a test can pin "starts minus stops is 1 or less".

### R2 (Low): pictures mode can be left behind a black cover after Wake (an old hole that the new immediate kick makes more likely)

- **Where:** `ScreenTab.java:1727-1739` (`phoneWokeUp` -> `kickPictures()`, new), `:1375-1393` (`show(Frame)`), `PhonePower.poll` (`PhonePower.java:108-114`).
- **Scenario:** Wake is pressed in pictures mode. `power.confirmed(true)` returns WOKE, and `phoneWokeUp()` clears `waitingForScreen`, hides the cover and
  now kicks a fetch at once (round 55). If `/screen/frame` still answers "off" at that moment (the display can follow the wake a little late),
  `show(f)` calls `applyPoll(false)`. That poll is ignored, because it falls inside the settle window after the press, so it returns NONE. `show(f)` then
  calls `showOff()` anyway, which makes the black cover visible again. Later pictures with a bitmap call `applyPoll(true)`, which gives NONE because
  `on` is already true. `show(Frame)` never hides the cover, so the pictures keep updating under a black cover with "Pictures · …" in the status line until
  the mode changes. Before round 55 the next fetch could also land in this window, but only by chance. Now a fetch is sent exactly then.
- **Not verified on the device** (it depends on how fast the phone's frame endpoint stops saying "off" after the wake is confirmed).
- **Fix:** in `show(Frame)`, when a bitmap arrives, call `hideOff()` (or hide the cover) whenever the cover is showing and the frame is real. Or call
  `showOff()` for an off-frame only when `applyPoll(false)` really gave WENT_OFF, or when `waitingForScreen` is already set. Another option is to delay the
  kick by a few hundred ms or past `PhonePower`'s settle window.

### R3 (Low): with the screen off, the floating phone keeps the last call picture, which is stale; it shows as live at the next screen-on until the first answer

- **Where:** `FloatingPhoneController.java:145-166` (screen receiver), `:290-302` (`syncHold`), `CallWatch.stop()` `:220-234` (keeps `status` and `now`).
- **Scenario:** a call is on or ringing, and the tablet's screen goes off. The floating phone lets go of the watch (T1), and `status` stays `OK` with the
  old `now`. The call ends while the screen is off. At screen-on, `update()` runs before the new loop's first answer, so the card shows the old call as on,
  with its clock counted from `receivedAt` (for example "Call 47:12") and its buttons enabled. Over the hotspot this lasts well under a second. If the phone
  cannot be reached, it lasts until the first request fails (connect timeout, several seconds). Before T1 the watch kept running, so the picture was
  never older than one long request.
- **Fix (small):** in the screen-on branch, or when the hold is taken again after a release, show the card as "checking…" (treat the status as not OK)
  until the first answer. Or have `CallWatch.stop()` mark the picture as old when the last holder leaves (for example `status = IDLE`) without clearing what
  the app's screens need.

### R4 (Low): the Wi-Fi nudge happens once and can be lost; a try that fails right after the join keeps the long back-off

- **Where:** `CallWatch.java:97-103, 326-345`, `MiniTexts.java:398-405, 458-468`, `TextsTab.java:574-581, 635-646`, `WifiBack.java:37-51, 165`.
- **Detail:** the listeners only `notifyAll()`. If the loop is not inside `wait` at that moment (a request is in flight, or it is between
  `failuresNow = failures` and `lock.wait`), the notify is lost. The `failuresNow` counter is not cleared when a new request starts, so the listener does
  notify during an in-flight request. If that request, or the one right after the nudge (800 ms after `onAvailable`), fails, the loop goes back to its full
  back-off (two minutes for CallWatch after 6 failures, one minute for the texts watches). The report says "seen in about a second instead of up to two
  minutes", but that holds only when the first try after the nudge works. With no network, requests fail at once, so the windows are short in practice.
- **Fix (if wanted):** use a "kick" generation counter (volatile int) that the listener increments. The loop reads it before the request and, before
  waiting, skips the wait if it changed. Optionally, after a nudge, use a short back-off (2 s) for the next one or two failures.

### R5 (Low, nit): floating phone, `lit` is read before the screen receiver is registered

- **Where:** `FloatingPhoneController.java:200-208`. `lit = interactive(ctx)` runs before `registerReceiver`. If the screen comes on in that gap, `lit` stays
  false while the screen is on, and the floating phone does not listen until the next off/on.
- **Fix:** register first, then read `interactive()`.

### R6 (Low, nit): RemoteProfile's back-off is one step later than the report says

- **Where:** `RemoteProfile.java:59-79`. `CHECK` posts its next look with `checkAfterMs(failedEnds)` right after **starting** the end thread, so it uses the
  count from before this try. The real spacing is 15 s, 15 s, 30 s, 1, 2, 4, 5 min, not "30 s, 1, 2, 4, then 5 minutes". This does no harm. Fix the doc,
  or compute the next delay in the end thread's `finally` and post it there.

---

## Checked and found sound

**Lock order and threads**
- `WifiBack.LOCK` is always taken inside the CallWatch monitor (`launch`/`reset`/`stop` -> `add`/`remove`), never the other way round. `TELL` drops
  `LOCK` before it calls listeners. Listeners take only `CallWatch.lock` (not the CallWatch monitor), `MiniTexts.pause` or `TextsTab.watchPause`, which
  only wait/notify inside. `registerNetworkCallback` with a Handler posts its callbacks and does not call back on the same thread. I found no inversion.
- The MiniTexts and TextsTab stop/notify paths cannot miss their end. The loop checks `watching && my == watchGen` (or `gen == watchGen`) under the pause
  monitor, and stop() changes the volatile fields before it takes that monitor to notify.
- HomeTab `wifiBackLook` runs on the poll worker, in line with `pollTask`. It re-queues under `chain` with remove-then-post, the same pattern as the
  existing presses (`:436`, `:939`), so there is never a second chain. ScreenTab `kickPictures` and the loop's repost under `picChain` with
  `hasCallbacks(this)` likewise keep a single chain, including a kick that arrives while a picture is being fetched. `bg` and `polling` are volatile in
  both tabs.

**WifiBack**
- The callback is registered only while someone listens. Every add has a matching remove: HomeTab `onShow`/`onHide` (MainActivity `onPause` hides the
  current tab), CallWatch `launch`/`stop`/`reset`, MiniTexts `start`/`stop`/`close`, TextsTab `watchWhileHidden` (and MainActivity `render` turns the
  watches off).
- `NetworkRequest.Builder()`'s default capabilities are NOT_RESTRICTED, TRUSTED and NOT_VPN (INTERNET is not required), so Fast Wi-Fi's VPN never
  matches. `knownVpn` is a harmless second check. ACCESS_NETWORK_STATE is in the manifest. The calls used all exist at API 29.
- A late `onAvailable` from an earlier registration is dropped (`callback != from`). An unregister removes a pending TELL.

**Floating phone (T1)**
- I found nothing on the tablet that rings, vibrates or turns the screen on for a call (no Vibrator, Ringtone or ACQUIRE_CAUSES_WAKEUP in the app), so
  resting with the screen off hides nothing the user could have noticed.
- `MiniTexts.start()` is now called at every `update()`, but it returns at once while `watching` is set, so there are no extra list fetches.
- The clock stops by itself, and a single `post(tick)` after `removeCallbacks` restarts it. The screen-on `update()` launches the watch, and the
  following `refresh()` is absorbed by `REFRESH_GAP_MS`, so there are not two loops.

**Headset mic (T2), apart from R1**
- `getActiveRecordingConfigurations()` on Android 10 returns other apps' active recordings, with their identity hidden for non-privileged callers, so
  "something records" can be seen.
- The SCO broadcasts that arrive during a rest are ignored. The alarm is cancelled in `onDestroy`, and a late delivery returns on `!running`.
- `AlarmManager.set(type, time, tag, OnAlarmListener, Handler)` is API 24. A restart with the screen off engages first and rests after 2 minutes.

**Pictures mode (T3), apart from R2**
- The pace is correct, the state poll runs in both modes (so a phone woken by hand is seen within 3 s, or 15 s at rest), and Wake reaches
  `phoneWokeUp -> kickPictures`.

**Home (T4)**
- The one look goes over the hotspot only, so no Bluetooth call is ever made (`Reach.hotspotOnly` never touches `bt`).
- A stopped Home stays stopped if the phone does not answer. A follow-up in progress only gets one earlier poll.

**Phone side**
- F1, CellRead/Status: the dump is skipped in airplane mode, and Android's own level (0) is used when it answered with no cell reading. The "no phone
  permission" wording is as documented.
- F2, Updater: the version is cached per process (an update kills the process). The log read is under `LOG_LOCK`. Calling `forgetLog` before and after
  the install means a failed install is shown at the next status, and a successful one comes up in a new process with an empty cache.
- F3, RemoteProfile: `ENDING` allows one end at a time, and `endForWatch` judges success under `Eco.class`, so a `begin()` that comes right after is not
  counted as a failure. `put()`'s IllegalArgumentException can no longer crash the watchdog thread. Request threads were already caught by `serveOne`.
- R1, Priv/Screen readers: a dead Shizuku binder now ends as a failed command (`Priv.run` joins with a timeout and destroys on timeout).

**Other**
- `HomeTab.timeFormat` is used on the UI thread only, and the time zone follows a change.
- Old/new version mixes: no new route, field or X-Caps. The `lvl`/`net` values stay in the old range, so an older tablet reads them as before.
- The hotspot rule: nothing in this diff switches the hotspot off.

**Not verified:** anything on a device, including R1's Android 10 behaviour on this exact tablet build and R2's timing; the battery figures in both reports.

# Review of two outside audits (Muse Spark and Gemini), 2026-12-11

The user pasted two audits of the twenty-eighth round (`docs/POWER_AND_SIGNAL_AUDIT.md`) and said: "AI messes up a lot. Do not assume
anything is correct. Do an independent review of each audit. Implement and build anything that can improve LinkMeter in any way, but
be careful not to break or slow anything down."

Every finding below was checked by reading the cited code (not the report's quotation of it). Verdicts:
**TRUE** = the code does what the report says; **PARTLY** = the fact is right, the size or the fix is not; **WRONG** = the code does not
do that, or it is already handled; **DEVICE** = cannot be told without the phone / tablet. "Done" names what changed (round 29).
Nothing here was run on a device. The Fast Wi-Fi end-to-end harness (`tools/fast_e2e.sh`, the REAL `TunStack` and `FastRelayCore` on a
real Linux tun device) was run before and after: same 28 checks, same speed (about 2600 Mbit/s down, 1950 up on the sandbox's loopback).

Things that were NOT in either report but were found on the way:
- `tools/fast_e2e.sh` did not compile since the twenty-eighth round (it lists the source files by hand and `FastRelayCore` now needs
  `WakeTail`; the script is in neither `test.sh` nor CI, so nothing noticed). Fixed; it also lists `ErrorBudget.java` now.
  **If a new pure class is added to `FastRelayCore` or `TunStack`, add it to that file list.**
- Both reports' quotations are sometimes not the code: Gemini's `Ring.drop()` (A1-3) is not the real method, and its `HeadsetMicService`
  and `AppStream` quotations are close but trimmed. Always read the file.

## Muse Spark

| ID | Claim | Verdict | What was done |
|---|---|---|---|
| A1-1 | Home's 5 s status poll keeps a screen-off phone's CPU from suspending; back off when idle | PARTLY | The poll is real, but it is a choice: `PollPace`'s header says "over the hotspot a question costs next to nothing" and the interval is the user's setting (Settings). Slowing it is a loss of freshness the user did not ask for. **Left; ask the user** (the Settings interval is the lever, 5 s is the default). |
| A1-2 | `accept()` calls `traffic()` before the key is checked: any device on the hotspot buys an 8 s wake lock per connection | TRUE | Done: `traffic()` and "tablet seen" now happen in `readHello` after a verified hello (pings included). Only devices on the phone's own Wi-Fi side could do it (the hotspot's password), so a small gain, free to take. |
| A1-3 | Chatter under 8 s keeps the CPU awake; a DNS reply is sent without `traffic()`; add a hard cap | PARTLY | The DNS reply: TRUE, done (`traffic()` before the count). Chatter under 8 s: that is the design (every 8 s of quiet lets the CPU sleep); a forced sleep window would add the radio's wake-up delay to the next page, against "speed first". Not done. |
| A1-4 | No `onTrimMemory`; `Thumbs` holds 4-10 MB and 2 threads for ever | TRUE | Done: `LinkMeterApp.onTrimMemory` -> `Thumbs.trim` (half at UI hidden, all at background / critical; does not make the cache; the pictures come back from the disk cache). |
| A1-5 | Fixed pools never let their core threads time out | TRUE (small) | Done for the three fixed pools (`CallWatch`, `CallsTab`, `TextsTab` net): `Pools.napping` (30 s). The single-thread pools cannot be changed that way and are one thread each. |
| A1-6 | `SenderService` pool of 16 is generous | WRONG as a problem | Threads only exist while a request is served (0 core, 20 s keep-alive), and two are held by the Screen tab's streams by design. Left. |
| A2-1 | Per-datagram `Cfg.trusted` copy + `knownKey` allocation in the relay's hot path | TRUE, small | The cost is microseconds per datagram (UDP is DNS and little else), but it is free to remove. Done: `Cfg.trustedGen` + `FastRelay.keys` = one volatile read; `FastProto.knownKey` compares in place (constant time, nothing copied, 12 new checks). The "forgotten tablet is out at once" rule holds: `clearTrusted` / `addTrusted` bump the counter. |
| A2-2 | `pump` does one read per selector event; try several reads / drop `TCP_NODELAY` downstream | WRONG / no gain | Level-triggered select refires; at 2.4 GHz speeds (< 100 Mbit/s) that is about 100 events a second. `TCP_NODELAY` is a latency choice the Speed tab cannot A/B per direction here. Left. |
| A2-3 | Relay sockets not bound to the cellular network; check Battery saver exemption at start | DEVICE | Unmeasured and a behaviour change (home Wi-Fi use). The exemptions exist only after "Prepare phone"; the Probe prints them. Left. |
| A2-4 | `TunStack`: 256 KB rings and 24 MB budget too big, RTO 300 ms go-back-N, reader park-polls | PARTLY | The numbers are real; the rings grow only on demand (16 -> 64 -> 256 KB) and the budget is a ceiling, not typical use; shrinking them costs window size = speed. The park only runs while the engine is 64 packets behind (CPU is busy then anyway). Not changed (nothing to measure on the tablet). |
| A2-5 | Relay buffer pool (64 x 64 KB) kept for ever; `MAX_PAIRS` 1024 | TRUE (small) | Done: the pool is trimmed to 8 buffers when the traffic stops and emptied at shutdown. `MAX_PAIRS` left. |
| A2-6 | Phone (AP side) holds no Wi-Fi lock | WRONG as a fix | A `WifiLock` is a client (STA) feature; the AP's power save is the driver's. Nothing to hold. |
| A4-1 | After Stop, Guard / CallService / FastDirect / RemoteProfile live on | PARTLY | `Guard` is a safety net that restores settings with no tablet and must survive (by design, its header says so); `RemoteProfile`'s 15 s check is the same kind of net (it re-arms only while a remote session's phone settings are still changed, and ends the session when the tablet is gone); `FastDirect.resume` runs once. The real misses: Calls' receivers and the headset Bluetooth listeners; open streams. Done: `CallBackend.stop` / `HeadsetLink.stop` (also when the Calls switch is turned off), `StreamGuard.releaseAll(why)` in `onDestroy`. |
| A4-2 | `FastVpn.pauseFor` looks every 30 s while paused | PARTLY | It is a self-heal for a missed screen / lock / launcher event; cost about three binder calls, once in 30 s, only with the screen on. Left (heal speed matters more than a millisecond). |
| A4-3 | `ActivityVpn` retries for ever; `FloatingPhoneController`; `CallWatch` hold | DEVICE | Features the user switches on; not verified every hide path. Left. |
| A5-1 | Cancel in the app picker leaves the phone woken and lit | TRUE | Done (`AppStream`): Cancel, back, outside touch and a failed list send Sleep when this tablet woke the phone. |
| A5-2 | Auto-pause after 30 s; reduce to 3 s; sleep the phone on pause | PARTLY | Sleep on pause: TRUE, done. 3 s: no (a pulled notification shade would stop and restart the picture; the 30 s is the grace). |
| A5-3 | `wokeIt` is a static; the owner may pick the phone up | TRUE, accepted | Only a phone that was ASLEEP at the start is slept, as for the Screen tab; a phone picked up mid-session is the same risk as there. Left. |
| A6-1 | Close 8765 / relay listeners while the hotspot is off | WRONG for now | Idle accept threads cost nothing; closing them breaks home-Wi-Fi use and was rejected in round 28 for that reason. Left. |
| A6-2 | `BtServer` wake lock 5 s / 120 s | WRONG | The greeting lock is let go the moment the greeting is out (`Watch.waiting`), the 120 s is only the ceiling for a request that hangs; strangers' connections get no more than the greeting. |
| A7-1 | One `RuntimeException` kills the relay for good | TRUE | Done: the event that threw closes its own connection and the relay goes on; `ErrorBudget` (20 in 10 s) still stops it so it cannot spin. |
| A7-2 | Channel row forces 2.4 GHz band; Auto restores the wrong band | PARTLY | The answer says "channel 6 (2.4 GHz)"; "Restore everything" puts back the band remembered before; Auto leaves the band as it is. Cosmetic. Left. |
| A7-3 | Relay uses the wall clock for deadlines | TRUE (small) | Done: `mono()` (nanoTime) for every deadline and timestamp; only `lastTabletAt` stays wall time (shown as "x ago"). |
| A7-4 | `Status.registry` race | WRONG as a problem | Two concurrent polls may both run a 15-second-rate shell command once; harmless. |
| A7-5 | Stale comment; `FastRelay.stop()` should release the lock itself | TRUE | Done (comment fixed; `stop()` releases; a stopped relay's later `busy` is ignored). |

## Gemini

| ID | Claim | Verdict | What was done |
|---|---|---|---|
| A1-1 | `HeadsetMicService` retries every 3 s for ever with no headset | TRUE (read; whether Android really sends DISCONNECTED at once is DEVICE) | Done: a "disconnected" that did not follow a "connected" goes through `waitForHeadset` (5 s .. 60 s); a real drop still retries at 3 s; the 6 s check is a named runnable cancelled on stop. |
| A1-2 | Relay buffer pool 4 MB for ever | TRUE (small) | Done (same as Muse A2-5). |
| A1-3 | `TunStack` rings never shrink | PARTLY (its quoted `drop()` is not the real code) | Growth is on demand, release is at close. Shrinking when empty would make a busy download re-grow on every pause (garbage on a 128 MB heap, slower); shrinking after an idle time needs a second timer per connection. Not done. |
| A1-4 | `FastVpn.pauseFor` every 30 s | PARTLY | See Muse A4-2. Left. |
| A1-5 | `stillTick` still runs every 1 s in pictures mode | TRUE, trivial | Left: it is a 1 s main-thread tick while the Screen tab is open on the tablet's screen; stopping it needs a restart at every mode change (the 200 ms video tick is what mattered, fixed in round 28). |
| A1-6 | `AccessibilityNodeInfo` not recycled on API 29 | TRUE, trivial | Left: only on browser window changes with titles on; an unrecycled node is garbage collected. |
| A2-1 | Samsung "Turn off 5G" / `RUN_ANY_IN_BACKGROUND` missing from setup | PARTLY | `RUN_ANY_IN_BACKGROUND`: TRUE (only the Probe asked for it), done (`Actions.setup` step "background work always allowed"). Samsung's switch: cannot be told here (the settings key names are unknown); done: the Probe now lists the system / global settings that look like Samsung's power-saving switches, so the next Probe answers it. |
| A2-2 | `TunStack` threads at default priority | TRUE | Done: both threads at `THREAD_PRIORITY_FOREGROUND` (the level Android gives the app in front; the phone's relay got DISPLAY in round 28), set by `FastVpn` through `TunStack.onThreadStart` so the pure code stays Android-free. Unmeasured: it can only help the engine against the browser's own threads. |
| A2-3 | Extra `select()` round trip per new connection | TRUE | Done: the hello is written straight after `finishConnect()` (same code path, `writable` flag); the end-to-end run (110 connections) is unchanged. |
| A2-4 | No `IP_TOS` on relay sockets | DEVICE | Left (an `0xA0` on bulk data can hurt aggregation). |
| A4-1 | Calls / headset / SMS receivers never stopped | PARTLY | Calls and the headset: done (see Muse A4-1). SMS observers start only when Texts is used (`SmsStore.ensureWatching` from a read), so they are in use; not stopped. |
| A4-2 | `FastDirect` leaks a HandlerThread / channel | TRUE, trivial | Left (one idle thread, only after Wi-Fi Direct mode was used once; `end()` already unregisters its receiver). |
| A4-3 | `Guard` never stopped | WRONG | By design (see Muse A4-1). |
| A5-1 | Three Run app screen-off gaps | TRUE (all three) | Done: Cancel / failed list sleeps; the Apps button no longer races Sleep against Wake (an instance `keepAwake` carries the phone from one app to the next; a `wokeIt` re-read in between could have lost it); auto-pause sleeps. |
| A5-2 | `AppDark.PANEL_CHECK` every 30 s; release the holder on sleep | PARTLY | The 30 s cap: TRUE, done (one look at the end of the grace time). Releasing the `panel-hold` helper when the phone sleeps: not done (it is the thing that puts the panel back; cannot be tried here). |
| A6-1 | Shed Calls / SMS / buffer pool when the hotspot goes off | PARTLY | The pool: done. Calls' listeners when the hotspot is off: not done (a call that rings while the tablet is away is still seen when it returns; stopping them is the Calls switch). |
| A7-1 | `FastRelay.stop()` does not join the thread; a dying thread can release the new relay's wake lock | PARTLY | The lock race: TRUE (small), done without a join (a `join` inside the class lock would wait for the dying thread, which wants the same lock): `busy` ignores a relay that is no longer current and `stop()` releases the lock. The bind race: the ports use `SO_REUSEADDR`, and toggles are seconds apart. |
| A7-2 | `StreamGuard` watcher is never restarted if interrupted | TRUE (nothing interrupts it today) | Done (it clears itself under the lock). |
| A7-3 | `StreamGuard.releaseAll()` at service destroy; `Client.readHead` reads byte by byte | TRUE | Done both: `SenderService.onDestroy` closes open streams (a stopped service no longer streams); `Client` reads reply heads through a 4 KB `BufferedInputStream` (big reads still bypass it). |

## To check on the devices (after installing)

1. Run app: open the picker, press Cancel: does the phone (if it was asleep) go back to sleep? Press "Apps" inside an app, pick another: no sleep between them, and sleep after the second one ends? Leave the tablet on Home for 30+ s with an app shown: the phone sleeps, "Tap here to continue" wakes it.
2. Tablet headset mic switch on with no headset: Settings card says "will keep trying" and the wait grows (no 3 s loop).
3. Phone > Calls switch off, then use the volume keys: LinkMeter should not appear in `dumpsys` receivers (`dumpsys activity broadcasts | grep linkmeter`), and Calls works again after switching on.
4. Fast Wi-Fi: speed and page feel the same or better (the engine's priority is the one unmeasured change); Probe: the new Samsung lines (power-saving switch names) and `RUN_ANY_IN_BACKGROUND` after "Prepare phone".

# Round 55: power and speed review, TABLET side (2026-12-19)

THE USER SAID (Tj): "review the entire apps for speed and battery efficiency improvements and that they properly sleep when not in use".
Earlier: "make sure nothing is wasteful on either the phone or tablet batteries and that the apps properly sleep when not in use". And:
"Leave the Hotspot on unless i do the launcher app return to custom launcher gesture or turn off the Hotspot explicitly" (nothing here
switches the hotspot off; nothing that does was touched).

Scope: everything that runs on the TABLET (Android 10 Go, 2 GB): `MainActivity` and its tabs, the floating phone, the headset mic service, the
Fast Wi-Fi and Activity Log VPNs, the jobs other apps start (TikLive wake, pocket return). The phone side is `docs/POWER_REVIEW_R55_PHONE.md`.

History of this round: started by the tj Gmail account's session, which split it into two workers (branches `claude/power-r55-phone` and
`claude/power-r55-tablet`, both from `main` = v0.2.321 `7f7ff85`). The phone worker finished its report; the tablet worker built and tested T1
to T5 (below) and stopped before writing this report. The tj outlook account's session picked the round up on 2026-12-19: merged both branches
into `claude/power-r55` (nothing dropped, both checkpoint lines kept), read every tablet change against the code, wrote this report, ran the
pre-release review and released. Line numbers below are those of `7f7ff85` unless said otherwise.

NOT RUN ON A DEVICE. Gradle cannot run here (dl.google.com 403): the whole app type-checks with `javac -proc:none` against
android-all 14 + the Shizuku 13.1.5 jars (exit 0) and `tools/test.sh` passes; CI is the real build. Battery figures are estimates with their
reasoning, NOT MEASURED.

## 1. Findings and what was done

| Id | Sev | Where (7f7ff85) | Evidence | Done |
| :- | :- | :- | :- | :- |
| T1 | Medium | `FloatingPhoneController.java:252-270` (`syncHold`), `:902` (`texts.start()`), `:124-133` (card clock) | The floating phone (accessibility or overlay host) holds the shared `CallWatch` whenever a card may be shown (pop-up switch on, pinned, dial pad or texting card open), and the screen state played no part. With the tablet's screen off nothing of it can be seen, yet the 20 s long request to `/call/now` (`RemoteCalls.WAIT_S`) went on all night, each answer waking the tablet AND the phone; an open texting card kept its own waiting request (`MiniTexts`), and an open phone card its 1 s clock. The screen-on receiver already asked the phone at once when the screen came back, so nothing is lost by resting. | `FloatServiceRules.wantsWatch(..., screenOn)`, `textWatch`, `cardTick` (pure, `tools/test/FloatServiceRulesTest.java`); the controller registers SCREEN_OFF too, keeps `lit` (unknown = on, and a failed receiver registration = on, i.e. as before), lets go of the watch, the texting card's watch and the clock with the screen off, and on screen on listens again, refreshes the watch and restarts the clock. Cards stay where they are. |
| T2 | Medium | `HeadsetMicService.java` (whole service; `engage` `:160-185`) | "Keep the headset mic on" keeps the Bluetooth headset in its call mode (SCO) for as long as the switch is on: a voice link open between tablet and headset all night with the screen off (both radios busy, and the headset's own battery). Nothing can be dictated to with the screen off unless an app is already recording. | `HeadsetMicRules` (pure, `tools/test/HeadsetMicRulesTest.java`, whole simulated nights): two minutes after the screen goes off, if no app records (`AudioManager.getActiveRecordingConfigurations`; unknown counts as recording), the call mode is let go ("resting", shown under the switch); while something records it stays and is looked at again every minute; nothing asks for the call mode while resting (retries, a headset connecting, the drop that IS the rest); the screen coming on asks for it at once. The look is an `AlarmManager` listener (ELAPSED_REALTIME_WAKEUP), not a Handler, because a Handler's wait does not count deep sleep. A (re)start with the screen off asks first and rests after the two minutes. |
| T3 | Medium | `ScreenTab.java:1263` (pictures loop) | Pictures mode asked the phone for a picture every 1.2 s while the PHONE's screen was off (`f.off`), for as long as the tab was shown, resting or not (`ScreenPace` rest was ignored here). No picture can come from a sleeping phone; each ask woke it (about 50 a minute). | `ScreenPace.pictureWaitMs` (pure, `tools/test/ScreenPaceTest.java`): a phone screen that is off is asked at the screen question's own pace (`pollMs`: 3 s, 15 s at rest); a failure waits 2 s (15 s at rest); a picture keeps the chosen rate. `kickPictures()` asks at once when the phone is seen waking (the Wake button / the screen question), and one lock (`picChain` + `hasCallbacks`) keeps it to a single chain. `resting` became volatile (read on the loop's thread). |
| T4 | Medium | `PollPace.java:21-56` (Home), `CallWatch.java:311-313`, `MiniTexts.java:440-444`, `TextsTab.java:617-621` | After the phone could not be reached the waits are long on purpose: Home asks every minute after ten misses and STOPS after five minutes over Bluetooth; the calls' listener waits up to two minutes, the texts' watches up to one. So when the phone's hotspot came back the tablet joined it at once, but the screens said "Not connected" for up to two minutes, and a stopped Home until "Ask again". Speed of reconnect, and the user tends to press things (more wake-ups) while it looks dead. | `WifiBack` (one `NetworkCallback` for the process, registered only while someone listens, dropped with the last one; networks already there when listening began and VPNs are not news; one telling per 800 ms) + `WifiBackRules` (pure, `tools/test/WifiBackRulesTest.java`, Home's chain simulated through Standby, a missing link, another network, a day of hotspot restarts). Home: one look over the HOTSPOT ONLY (never Bluetooth: the stop exists so a phone on Standby is not woken), and only if the phone answers there does the usual chain go on; otherwise nothing changes and a stopped Home stays stopped. `CallWatch`, `MiniTexts`, the Texts badge watch: a wait after failures (only that; a request open at the phone is left alone) ends early. Their sleeps became monitor waits so they can be ended. |
| T5 | Low | `HomeTab.java:510` | `DateFormat.getTimeInstance(MEDIUM)` built anew for every status (every 5 s while Home is open): reads the locale's patterns each time, garbage on a 2 GB tablet. | One cached format, rebuilt when the language changes; the time zone follows a change. UI thread only. |

## 1b. After the pre-release review (`docs/PRERELEASE_REVIEW_v0.2.323.md`)

T2's rest could fail to drop the call mode on Android 10, where every `startBluetoothSco()` needs its own stop (R1, fixed: at most one start
outstanding). T3: a real picture removes the black cover (R2). T1: when the floating phone lets go, the call picture reads as not heard until the
first answer (R3). T4: a Wi-Fi nudge is never lost and gives two 2 s retries (R4). T1: the screen state is read after the receiver (R5).

## 2. Checked and found sound (no change)

From the tablet worker's notes (each read in the code): `MainActivity` lifecycle (polls stop in `onHide`/`onPause`), `BootReceiver`, `FastVpn`
pause gate, `ActivityVpn` (blocks in `poll`, only when the user starts it), `SenderService` on the tablet (file sharing only), `BtLink`,
`Reach`/`Client`/`Call`/`Net`, `PollPace`, `ScreenPace` rest, the Speed, Signal, Phone (Control), Calls, Settings and Files tabs, `AppStream`
(beat, auto pause), `VideoStream` (decoder, drain), `VideoWifi`, `PocketJob` and `TikLiveWakeJob` (bounded, end themselves), the Fast card's tick.

## 3. Not changed, with the reason

- The Texts badge refetches up to 100 threads at every resume: round 51's sync area, where a missed text was the bug; risk larger than gain.
- `VideoStream`'s 20 ms dequeue timeout (idle wake-ups while video is shown): the decoder release timing on this MediaTek tablet depends on it.
- `AppStream` pauses 30 s after focus loss also for screen off: short screen-offs keep the stream, which is what the user sees as "fast".
- The Texts tab's own poll back-off while the tab is on screen (`TextsTab.startPolling`, 2 s doubling): visible, and the user is looking.

## 4. Trade-offs written down

- T1: a call that rings while the tablet's screen is off is not shown until the screen comes on (it could not be seen anyway; on screen on the
  phone is asked at once). The phone itself still rings.
- T2: the first dictation after the screen comes back can take a second or two while Android reconnects the call mode. An app that records
  with the screen off keeps the mic. Headsets that announce their own call-mode drop are ignored while resting (that drop is the rest).
- T3: a phone woken by hand (its power button) is seen by pictures mode within 3 s (15 s at rest) instead of 1.2 s.
- T4: none for the user; a non-phone Wi-Fi network costs one failed hotspot-only look.

## 5. Battery picture of the tablet side (estimates, NOT MEASURED)

- Floating phone on, tablet asleep all night: about 180 long requests an hour (each waking both devices) gone, plus the texting card's.
- Headset mic switch on, screen off: the SCO link (estimated several mA on each side, and the headset's battery) gone after two minutes.
- Screen tab left in pictures mode with the phone asleep: about 50 requests a minute down to 20 (4 at rest).
- Reconnect after the hotspot comes back: seen in about a second instead of up to two minutes (or never for a stopped Home).

## 6. What Tj should check on the devices

1. Floating phone on, tablet screen off for a while, then a call to the phone: when the tablet's screen comes on, does the call card show at once?
2. Headset mic on: screen off for 3+ minutes, then on: does dictation work again within a few seconds? Does the switch's line say "resting" while off?
3. Screen tab in pictures mode, phone asleep: press Wake: does the picture come at once?
4. Turn the phone's hotspot off for 5+ minutes, then on: does Home show the phone again within a few seconds without pressing Ask again?

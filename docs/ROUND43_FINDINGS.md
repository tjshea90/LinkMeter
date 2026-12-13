# Round 43: drop-outs, Run app keyboard and switching (findings and what was built)

Brief (Tj, 2026-12-12): review four documents against v0.2.293 (9e62a6d) and assume nothing is correct; ship what holds up and costs no
speed or function. The four are Mica's comprehensive audit of v0.2.293, Claude's own audit of v0.2.293, Gemini's v0.2.293 release review
and Tj's phone probe; they are kept in `docs/review-inputs/v0.2.293/`. Tj added seven of his own reports while the round was running
(below, "Tj 1" to "Tj 7"). Every verdict here comes from reading today's code. Nothing was run on a device.

Verdicts: REAL (the code does what the claim says), PARTLY (true in part, or the fix proposed was wrong), NOT A BUG, NEEDS A DEVICE (cannot
be judged from code), DEFERRED (real or likely, but larger than this round or not checked closely enough to change code safely).

## Tj's own reports

| Report | Verdict | Cause found in code | What was done |
|---|---|---|---|
| Tj 1: screen sharing is slow and drops out, "couldn't connect", drops to pictures only | REAL | (a) `ScreenTab.videoEnded` fell back to still pictures for good after one failed reconnect when the first picture never came (Gemini C1, Mica D2, Claude S1); (b) `VideoStream` read with no time limit, so a link that died quietly froze the picture until TCP gave up, minutes later (Gemini C4, Mica D1, Claude S2); (c) a second mirror request could run beside a stale one and hold its helper and threads (Mica D4); (d) the tablet's Wi-Fi was free to doze between beacons while video played (Mica D7, Claude S4) | `VideoRetry` (pure, tested): waits 0.6, 1.2, 2.4, 5 s with jitter, never gives up while the stream had worked, comes back to video by itself after pictures (20 s doubling to 2 min; at most three times while video never showed a picture). The phone sends a 4-byte heartbeat after 1 s of quiet (`VideoBeat`, advertised as `X-Caps: beat`); a tablet that sees it ends a read silent for 8 s and reconnects. Newest mirror wins (`LIVE_MIRROR`). `VideoWifi` keeps the tablet radio awake (low-latency lock) only while a video stream is open |
| Tj 2: the tablet keyboard hides the prompt at the very bottom (Claude Duet) | REAL | `AppStream.repan` lifted the picture only by how far the caret was under the keyboard, with a margin. A prompt bar at the bottom of an app reports a caret a few pixels high, so the bar's own buttons and the rest of the field stayed under the keyboard | `RemoteField.panBottomAware`: a field in the bottom sixth of the app lifts by the whole keyboard; the caret gets 12 dp more room everywhere. Tested |
| Tj 3: the keyboard opens only sometimes | REAL | once the tablet's keyboard was closed (Back, its hide key) while the phone's field kept focus, the phone did not ask again: it still thought its keyboard was shown. Tapping the same field sent nothing new | A tap on the focused field (within 64 dp of its caret, or of where the tap that opened it was) opens the keyboard after 350 ms when the phone has not asked by then |
| Tj 4: the app list thinks the wrong app is shown; switch or close says it couldn't load an app that is the one on screen | REAL | (a) a switch overtaken by a newer one cleared the phone's "shown" record (Mica C1); (b) `switchTo` returned early when the tablet already believed the target was shown, so a wrong belief could never be corrected; (c) a failed launch did not say which app was really on the display, so the tablet kept its wrong label | The superseded switch keeps the record (Mica C1). `switchTo` always asks the phone. On failure the phone answers `"shown"` with the one app it finds resumed on that display; the tablet counts the switch as done when that is the app asked for, and otherwise follows the app that is really there (label, recents). The package name is URL-encoded (Gemini A1) |
| Tj 5: autocorrect is wrong and the keyboard glitches | REAL | (a) the phone sent Delete and Forward-delete as key events while text went through `commitText`; the two take different paths, so a correction (delete then the corrected word) could land in the wrong order; (b) a phone field that shows its own completions made the tablet keyboard hold back its suggestions and corrections, and those completions never reach the tablet | Deletes without a selection go through `deleteSurroundingTextInCodePoints` on the same path as text. The tablet field no longer passes on "the app shows its own completions" (which the tablet never shows) and asks for the keyboard's corrections in their place; other fields keep the phone field's own choice. Tested |
| Tj 6: Run app video looks smoother than the Screen tab | REAL (cause), FIXED in v0.2.299 after Tj said yes | Run app draws the app on its own 60 Hz display, at the tablet's size, with the phone's animations off. The Screen tab copies the phone's own screen, which the probe shows running at 90 Hz even in Battery Saver (`renderFrameRate 90.0`). 90 pictures a second shown on a 60 Hz tablet means one in three is dropped, so motion steps unevenly (11 then 22 ms). The phone's animations are never changed for its own screen, on purpose | Wi-Fi lock (above) and the heartbeat help both views equally. The cadence itself only goes away if the phone's screen runs at 60 Hz while it is shared. Tj said yes (2026-12-13). Built as `MirrorRate` + `MirrorRatePlan` (tested): while the Screen tab shares the phone's own screen, `peak_refresh_rate` 60, then the user-preferred display mode 60 Hz only if the panel still runs faster, each written down first and put back 15 s after the last share ends, also after a drop, a crash or a phone restart; a change Tj makes meanwhile is kept. Options switch "Phone's screen at 60 Hz while it is shared" (on). Used with no cap or at 60 or 20 fps, not with the panel off. Probe line "Screen tab 60 Hz". Review: `docs/PRERELEASE_REVIEW_v0.2.299.md` (1 Medium, 10 Low, all fixed). NOT tried on the phone: Samsung may ignore both settings, and then nothing stays changed |
| Tj 7: the bottom navigation bar disappears in Run app; keep it always | REAL | `immersive()` set `SYSTEM_UI_FLAG_HIDE_NAVIGATION` | The flag is gone; the status bar stays hidden. The Run app window pads itself by the bar's height (stable insets), and the keyboard's height on Android 11+ is counted without it |

## Gemini v0.2.293 release review

| Claim | Verdict | Evidence | Done |
|---|---|---|---|
| C1 permanent fall back to pictures | REAL | `videoEnded` `!gotFrame` branch | `VideoRetry` |
| C2 3 s connect / 15 s read too tight | PARTLY | connect is a local hotspot (3 s is enough; slower only hides a dead phone); the 15 s head wait does not cover an H.265 try that fails then H.264 on a phone in Battery Saver | head wait 25 s; connect unchanged |
| C3 15 s phone screen timeout ends a watched video; no `holdScreen` on the plain tab | REAL | only `appMode` took the hold | `&hold=1` when the tab keeps the phone's screen on |
| C4 infinite freeze on a half-open link | REAL | `SO_TIMEOUT 0` | heartbeat + 8 s limit (only when the phone advertises it, so an older phone is not cut off) |
| C5 `AppStream.ended` stops after one failed retry | REAL | `failures` gate | same `VideoRetry` while it had worked; a never-started stream still shows "Tap here to try again" |
| B1 failed drawer fetch skips `drawerClosed()` | REAL | `openDrawer` failure path | added |
| B2 Close all spawns N parallel force-stops, buttons stay live | PARTLY | at most 7 threads, each short; the two-tap guard exists | DEFERRED (not a drop or speed issue) |
| B3 letter icon before every cached bitmap | REAL (cosmetic) | `bindIcon` | DEFERRED |
| B4 `Thumbs.waiting` holds ImageViews | PARTLY | held only until the job runs; worst case a few hundred KB for seconds | DEFERRED |
| B5 icon binder calls before the cache | REAL | `appIcon` called `getPackageInfo` + `getLaunchIntentForPackage` on every request | a package checked in the last 60 s skips both (`ICON_CHECKED`); WebP rejected (PNG decodes faster on the tablet, sizes are small) |
| V1 90 Hz encoded uncapped | REAL | no `max-fps-to-encoder` when fps was 0 | capped at 60. `KEY_OPERATING_RATE` left at its maximum: lowering it adds encode delay |
| V2 synthetic PTS drift | NOT A BUG | the tablet releases each output at once; PTS only orders frames | none |
| V3 `ERR refused: d on display 0` | NEEDS A DEVICE | a refused touch is answered and logged; cause is the phone's input policy | none |
| G1 instant search | DEFERRED | larger GUI work | none |
| G2 one-tap recovery banner | PARTLY | `VideoRetry` now returns to video by itself, which removes the need | none |
| G3 Close app vs. multi-app clarity, G4 panel polish | DEFERRED | GUI work | none |
| E1 `LinkMeter:fastwifi` wake lock holds the phone awake | NOT A BUG | `FastRelay` takes it per traffic burst and lets go when quiet | none |
| E2 | = V1 | | |
| E3 | = B3, B4, B5 | | |
| A1 package name not encoded in `launch` | REAL (Low) | `switchTo` | `Http.enc` |
| A2 | DEFERRED | not checked closely | none |

## Mica, comprehensive audit of v0.2.293

| Claim | Verdict | Done |
|---|---|---|
| D1 no stall watchdog | REAL | heartbeat + 8 s limit |
| D2 couldn't connect / pictures only | REAL | `VideoRetry` |
| D3 reconnect start cost | NEEDS A DEVICE | newest-wins removes the overlap part; the rest needs timing on the phone |
| D4 zombie mirror streams | REAL | `LIVE_MIRROR` newest-wins, old one ended and waited for (5 s) |
| D5 decoder stall ends the stream | PARTLY | the feeder already gives up and reconnects; a cap on the decoder was rejected (would drop pictures the tablet can show) |
| D6 helper stall, no watchdog | PARTLY | the heartbeat now ends the tablet's side within 8 s; a phone-side helper watchdog DEFERRED |
| D7 power and radio sleep | REAL (tablet side) | `VideoWifi`. Phone-side Battery Saver is Tj's setting and is left alone |
| S1 governor never adapts fps or size | REAL | DEFERRED: adaptive fps changes picture behaviour and needs a device A/B |
| S2 send queue hides seconds of old video | PARTLY | the governor already slows on a full queue; a smaller socket buffer was rejected in round 41 (settled) |
| S3 settle keyframe bursts vs. governor | NEEDS A DEVICE | count kept; no change |
| S4 competing traffic (still JPEG) | PARTLY | the still comes only after about 1.45 s of quiet; no change |
| S5 control line head-of-line | DEFERRED | not checked closely |
| S6 thread priorities | PARTLY | tablet threads already at display priority; the phone pump DEFERRED (needs a device to show a gain) |
| G1 switch in flight not modal | DEFERRED | GUI |
| G2 taps lost before the display is published | DEFERRED | needs phone-side queueing |
| G3 "opened from the tablet" not proven running | DEFERRED | |
| G4 icon fetches compete with video | PARTLY | B5 cache halves the phone's work per icon |
| G5, G6, G8 to G17 | DEFERRED | GUI and feature work beyond this round; G8 = Gemini B2 area; G12 text-field family partly covered by Tj 2, 3, 5 |
| G7 first `app=` launch lacks `mayClose` guard | DEFERRED | not checked closely |
| N1 2 to 3 binder calls per icon | REAL | = Gemini B5 |
| N2 `apps()` adds a binder call per app | DEFERRED | |
| N3 icons share the picture cache | NOT A BUG | bounded LRU, pruned disk pool |
| N4 video keeps running behind the opaque drawer | DEFERRED | pausing video changes the switch timing; needs a device |
| N5, N6, N7, N8 | DEFERRED | small memory items; N6 = Gemini B4, N7 = B3, N8 = B2 |
| C1 (round 42) superseded switch clears `APP_SHOWN` | REAL | fixed (`seen[0] || seen[1]`) |
| C2 restore before real screen resets a newer session | DEFERRED | not checked closely enough to change |
| C3 `DisplayTop` HANDED_OFF after a launcher crash | DEFERRED | |
| C4 journal writes "null" for an empty read, restore deletes the user's value | REAL | `fontLocked` and `motionLocked` ask once more on an empty or garbled read, and change nothing when the value still cannot be read |
| C5 Home after a failed first connect restarts the app | DEFERRED | |

## Claude, audit of v0.2.293

| Claim | Verdict | Done |
|---|---|---|
| S1 one failed reconnect ends live video | REAL | = Gemini C1 |
| S2 dead stream freezes the picture | REAL | = Gemini C4 |
| S3 extra process start on every video start | PARTLY | `pm path` is one shell call, not a JVM; `Cells.classPath` now uses the app's `sourceDir` when it is a plain path |
| S4 no tablet Wi-Fi lock | REAL | `VideoWifi` |
| S5 a Run app drop restarts the app | DEFERRED | needs the session kept across a reconnect |
| S6 the sharp still on every pause | NOT A BUG | the still is sharper than the video's last picture, which is why it is there |
| P1 probe findings | used above | 90 Hz panel (Tj 6), Battery Saver, phone Wi-Fi power save |
| L1 `stillTick` every 200 ms | DEFERRED | cheap; tied to S6 which stays |
| L2 phone pump priority | DEFERRED | = Mica S6 |
| L3 `KEY_FRAME_RATE` 60 when uncapped | NOT A BUG now | V1 caps at 60, so the two agree |
| L4 settle keyframes | NEEDS A DEVICE | = Mica S3 |
| L5 an error after `LMSTREAM` misread | DEFERRED | not seen in the probe |
| L6 drop log on both sides | DEFERRED | useful for the next round |

## Settled decisions kept

No band locks, no 5 GHz swap, Novig untouched, socket buffer shrink rejected, Route 1 deferred.

## Pre-release review

`docs/PRERELEASE_REVIEW_v0.2.297.md`: 5 Medium and 8 Low, all fixed (what was done is in that file).

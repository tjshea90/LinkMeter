# Review of eight reports on v0.2.267 (round 35, 2026-12-11)

The user's words: "Review each of the attached audits and reports for linkmeter upgrades and fixes. Do not assume accuracy or that
anything is correct. Review each claim and verify. Implement and build all good claims into linkmeter and build a new release."

Every claim below was read against the code of v0.2.267 (a1f18b3) before anything was changed. Where a claim rests on Android's
behaviour, the Android source was read (AOSP `android10-release`, the tablet's version) or the claim is marked as needing a device.
NOTHING HERE WAS RUN ON A DEVICE. Verdicts: TRUE, PARTLY, WRONG, NEEDS A DEVICE, OWNER (a choice for the user, not a defect).

The reports (uploads of the session): Muse/Mica audit G1-G8; ClaudeCode review SS-1..SS-4, WF-1 and its supplement SS-F1, SS-F2,
SS-B1..SS-B4; Gemini review WF-1..WF-6, SS-1..SS-8 and its supplement SS-9, SS-10; Mica review WF-1..WF-7, SS-1..SS-9 and its
supplement SS-10..SS-17; "round 35 baseline" LM-01..LM-12.

The two things the user sees, named in the reports: (1) the shared screen often looks blurred, with artifacts; (2) a phone app's
file picker, shown on the tablet, opens but a tap on a file does nothing.

## The two symptoms

**File picker (ClaudeCode SS-F1, Gemini SS-10, Mica SS-16): TRUE, fixed.** The touch helper (`ShellMain.inject`) built every touch
with the short `MotionEvent.obtain(down, now, action, x, y, meta)`, which leaves the pointer's tool type UNKNOWN. Ordinary views do
not look at it, but the system file picker (DocumentsUI) hands touches to AndroidX's selection library, whose gesture router only
handles FINGER and MOUSE tool types: a tap of any other kind goes to a handler that does nothing. That matches the report exactly
(the picker opens and scrolls, a tap on a file is ignored). Now every touch is a FINGER on a touchscreen, pressure 1 (0 on the
lift), as Android's own `input tap` and scrcpy make it; the pointer arrays are reused. The reflective `setDisplayId` lookup is cached
(Gemini SS-6). Not done: a 0 ms tap / device id / synchronous injection mode (not needed: `input tap` itself works this way).

**Blur.** Several causes were claimed; these were found true and fixed:

- **ClaudeCode SS-B1 / Mica SS-7, SS-17: TRUE, fixed.** The encoder repeated the last picture after 0.5 s of stillness. Android 10's
  `GraphicBufferSource` repeats at most `kRepeatLastFrameCount = 10` times per still period (read in AOSP), so the repeats that
  sharpen a still screen took 5 s; worse, a repeat every 0.5 s kept the tablet's sharp still picture from ever showing (it waits for
  450 ms without a packet and drops a still overtaken by a newer packet). Now 0.1 s: the same ten repeats in 1 s, and the sharp still
  follows about 1.5 s after the screen stops moving.
- **ClaudeCode SS-2 / SS-B2, Mica SS-10, Gemini SS-3 (part): TRUE, fixed.** The tablet (600 x 1024 portrait, two 56 dp button
  columns) shows a portrait phone's picture about 470 px wide, but the phone encoded the preset's width (720 on Balanced, 1080 on
  Sharp): 2.5 to 5 times the pixels the tablet can show, at the same bitrate, so each shown pixel got far fewer bits (text blurs in
  motion) and the tablet's scaler shrank it. ClaudeCode's geometry was wrong (it assumed a 1024 px wide landscape tablet and a 255 px
  picture), the conclusion right. New pure `MirrorSizing` (+ `MirrorSizingTest`, 266 checks): the tablet sends where it can show the
  picture held either way (`st=480x1024,904x600`), and the phone encodes at most 1.25 times the largest shown width (a portrait
  phone: 592 px), never wider than asked. A landscape phone keeps its width. Older tablet apps send no `st` and get the old size.
  The Screen tab and Run app's "phone's own screen" path both send it; the Information box says when the width was capped.
- **B-frames (ClaudeCode SS-3, Gemini SS-1, Mica SS-4): TRUE as armour, done.** `KEY_MAX_B_FRAMES = 0` is now asked for in the first
  encoder attempt (Android 10+). The encoders used do not make B-frames for this profile, so this changes nothing today, but a
  B-frame would hold every picture back by one.
- **Encoder size not passed on (Mica SS-8, SS-13): TRUE, fixed.** When the phone's encoder refused the first size, it tried 3/4 of
  it, but the tablet was still told the asked size (X-Video), and for an app on its own display taps were scaled to the wrong size
  (off by 4/3). The helper now reports the size it took, which settings attempt and which display flags were accepted; X-Video and
  the app's X-Size carry the real size and X-Engine says what was given up.
- **Mica SS-12, Gemini SS-9 (part): TRUE, done.** After one failure the built-in engine was not tried again for 10 minutes, and the
  fall-back to screenrecord (softer, no keyframe on request) was only visible in Information. Now 1, then 3, then 10 minutes, reset
  by a picture; the Screen tab's status line says "old recorder (built-in engine failed, see Information)".
- **Mica SS-1: TRUE, fixed.** The screenrecord path's queue held 256 reads of up to 64 KB (seconds of video behind a slow link, all
  shown late). Now 32, and the socket's send buffer is 128 KB as on the built-in path.
- **Gemini SS-2, ClaudeCode SS-B3 (part): TRUE, fixed.** Every Android 10 has Google's software H.265 decoder; the tablet counted it
  as "has H.265". H.265 is now offered only with a hardware decoder, and Information says whether the decoder is hardware or software.
- **Gemini SS-7 (priority): TRUE, done.** The tablet's video read/feed and drain threads run at display priority.
- **Mica SS-3, Gemini SS-6 (WMM): TRUE, done.** The touch connection's moves are merged while they wait (a stalled link used to
  replay a burst of moves in a few milliseconds, a fling the finger never made), and it uses Wi-Fi's voice class (0xB8). File
  uploads use best effort (0), so they no longer take the video's turns. Gemini WF-1's other classes: left as they are.

Claimed blur causes NOT changed:

- **ClaudeCode SS-1, Gemini SS-4 (smaller SO_SNDBUF): the mechanism is TRUE, the change is NOT SAFE without a device.** A smaller
  send buffer would make `BitrateGovernor` see congestion sooner, but a keyframe (100-200 KB) would then block for more than its 400 ms
  stall limit on a 2.4 GHz link and cut the rate when nothing is wrong: more blur, not less. Needs an A/B on the devices.
- **Gemini SS-9 / Mica SS-11 (30 fps default, shorter GOP, keyframe after a scroll or at the governor floor, VBR): OWNER / NEEDS A
  DEVICE.** Round 33 already sends a keyframe when the rate recovers; a keyframe at the floor fights the floor (each keyframe is big).
  The 0.1 s repeat and the width cap above remove most of the measured cause. Left for an A/B with the Probe's bitrate block.
- **Mica SS-2 (harder cuts, Run app floors): OWNER.** The governor's numbers are a speed/sharpness choice.
- **Gemini SS-8 (fewer stills when the built-in engine is healthy): WRONG for this tablet.** With the capped width the still (720-1080
  px JPEG) is sharper than any video picture; it is fetched only after 450 ms of stillness.
- **Gemini SS-5, Mica SS-5 (bypass the Annex-B framer): TRUE, NEGLIGIBLE.** One scan and copy of each picture; not worth the risk.
- **Gemini SS-7 (PTS from the clock): NOT DONE.** The decoder shows pictures as they come (low-latency); the PTS does not time them.
- **ClaudeCode SS-4 (1 MB decoder input buffers): NOT DONE.** A keyframe can exceed a smaller buffer and the stream then restarts in a
  loop (the code says so); the RAM is the codec's, a few MB at most.
- **ClaudeCode SS-B4: TRUE, BY DESIGN.** An app kept on the phone's own screen (Novig) uses screenrecord on purpose (round 26: no
  virtual display). It gets the width cap now; it cannot get the built-in engine.
- **ClaudeCode SS-F2, Mica SS-14, SS-15: NEEDS A DEVICE.** If the picker opens on the phone's own screen instead of the app's display,
  taps go to the app's display; round 33's Probe prints which activity is resumed on which display, and the display flags accepted are
  now in X-Engine. Multi-select / edge strip (SS-15): only after the FINGER fix is tried on the device.
- **Mica SS-16: PARTLY, done.** The events were minimally formed (fixed above) AND a refused injection was invisible: `injectInputEvent`'s
  false was ignored and the phone discarded the helper's later ERR lines. The Probe's video block now says how many touches/keys were
  refused and the last reason.
- **Mica SS-6, ClaudeCode SS-3 (codec capabilities, 60 fps limits): PARTLY.** The decoder line in Information now says hardware or
  software; a full capability dump needs the devices.
- **Mica SS-9, WF-7, Gemini WF-6 (Battery Saver): PARTLY.** Battery Saver ("psm") is already shown on Home and Control; the relay runs
  in a foreground service with its own wake lock and exemption check. Nothing to fight; nothing changed.

## Robustness and resource claims

| Claim | Verdict | What was done |
|---|---|---|
| G1, Gemini WF-2: shared notification ids (FastVpn / FloatingPhone 7, ActivityVpn / HeadsetMic 9) | TRUE | FloatingPhone 8, HeadsetMic 10 |
| G2: isolation clean-up can throw; drainInbox may reset the wrong connection | PARTLY (the `interestOps` CancelledKey part is WRONG: `isValid` is checked) | a reset/close that throws no longer escapes the isolation (TunStack, ActivityStack, relay); the packet header is cleared before each packet |
| G3: seven rounds without device evidence | TRUE | still true: the device checks below |
| G4, LM-03: FastDirect pause/resume/on/remake races | TRUE | one group change at a time (`OPS`) + a generation bumped by on/end/resume/pause; a stale remake or resume does nothing; `watch` refuses a stale generation. Quitting the HandlerThread: not done (one idle thread) |
| G5: SenderService.onDestroy chain unguarded | TRUE | each step on its own |
| G6: Wake overtaken while the PIN is typed; late sleep result ignored | TRUE (narrow) | looks again after the PIN; the late Sleep's real result is reported |
| G7: relay `failed` / `big` invisible on the tablet | TRUE | on the Fast Wi-Fi card, with the tablet's budget hold-backs |
| G8: ActivityVpn foreground() uncaught; STOP via startService | first TRUE, second WRONG (an app with a foreground service may start services) | startForeground refused = no crash (ActivityVpn and FastVpn) |
| LM-01: ActivityStack spins at the 24 MB budget, no isolation | TRUE (P0 overstated: needs 24 MB held) | TunStack's round 34 fix ported: no OP_READ while the budget is out, looked at again when a connection closes; one failing connection reset, ErrorBudget 20 / 10 s |
| LM-02: ActivityVpn attempt/up replaces a live VPN; late "stopped" races | TRUE | a running engine is not started again; a dead one is torn down first; each engine's events carry its generation (ActivityVpn and FastVpn) |
| LM-04: FloatingPhoneController NPE after a refused window | TRUE | checked after show() and in the tick |
| LM-05: decoder/track started after stop() during the request | TRUE (small) | checked after the request returns |
| LM-06: stray lift on display 0 after the app's display went | TRUE (harmless in practice) | not sent then |
| LM-07: Thumbs prune under the lock the UI thread takes | TRUE | pruned outside the lock; each file's time read once |
| LM-08: ThumbMaker leaves a scaled copy unrecycled | TRUE | drawn scaled straight onto the result |
| LM-09: ActivityTitleAccess never recycles node trees | PARTLY (not a leak: recycle only feeds a pool) | not done (recycling a node still in use is worse) |
| LM-10: FilesTab cleans its cache on the UI thread; a FileIcon per bind | TRUE | off the UI thread, once an hour; a row with the same icon keeps it |
| LM-11: Client.put waits 30 s on a short file | TRUE | fails at once with the reason |
| LM-12: Priv lists Shizuku's methods for every command | TRUE (tiny) | looked up once |
| Mica WF-3: relay pairs never time out, no keepalive | PARTLY | SO_KEEPALIVE on the tablet's sockets (the kernel reclaims a vanished tablet's connections); no idle bound (long-lived connections are legitimate) |
| Mica WF-1: idle rings pin the budget | TRUE but rare | the card now counts budget hold-backs; no ring reclaim (measure first) |
| Mica WF-2, Gemini WF-3: DNS binder calls / validated network | NEGLIGIBLE / Android validates | not done |
| Mica WF-4: UDP reopen on the engine thread | TRUE, rare | not done |
| Mica WF-5: advertised window vs budget | count first | not done |
| Mica WF-6, Gemini WF-6: 2.4 GHz width / channel | OWNER | the manual channel exists since round 28 |
| Gemini WF-4: release the high-performance Wi-Fi lock when idle | WRONG for the user's priority (speed first); the lock is only held while the VPN is up with the screen on | not done |
| Gemini WF-5: compact() on partial writes | TRUE, micro | not done (hot path, nothing to measure) |
| ClaudeCode WF-1: an HTTP proxy through the VPN | NEEDS MEASUREMENT | not done |

Also: `app/build.gradle`'s comment said the phone is Android 16; it is Android 17.

## Checks run

`./gradlew --no-daemon --offline assembleRelease` OK (it works in this sandbox again); `tools/test.sh` green (new
`MirrorSizingTest`); `tools/fast_e2e.sh` 30 checks 0 failed, same speed (2763 / 2010 Mbit/s); `tools/activity_e2e.sh` 18 checks
0 failed (new: no connection isolated; the script now compiles `ErrorBudget`).

## Ask the user (after installing on BOTH devices)

1. Open a phone app's file picker in Run app and tap a file: is it picked now? If not, run Control > More > "Probe phone" right
   after and send the video block ("Touch helper: ... refused") and the resumed-activity lines.
2. Screen tab, Balanced: scroll text, then stop. Does it get sharp within about a second (and the sharp still a moment later)?
   The Information box should say "... wide for the tablet's screen (720 asked)".
3. If the status line ever says "old recorder (built-in engine failed ...)", send the Information box text.

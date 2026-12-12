# LinkMeter v0.2.293 audit (December 2026)

Build audited: tag v0.2.293 (commit 9e62a6d, released 2026-12-12 22:33 UTC, "Round 42 release: the Run app GUI round"). Line numbers are for that tag. Code reading only: nothing was run on a device, and nothing in the repository was changed.

Inputs: the source at the tag, the release's own review (docs/PRERELEASE_REVIEW_v0.2.293.md, R1-R16, not repeated here), docs/ROUND42_FINDINGS.md, and Tj's phone probe of 2026-12-12 (copied to linkmeter-reviews/inputs/Phprobe_2026-12-12.txt).

Tj's symptoms: screen sharing connects slowly and drops often; sometimes it says it couldn't connect to the phone, sometimes it drops to pictures only.

What changed in v0.2.293 since the last audited code: the Run app drawer, panel and edge-swipe fixes (AppDrawer, AppStream, EdgeSwipe, Thumbs) and the phone's app-icon endpoint (Screen.appIcon). None of it touches the video connection, so every screen-sharing finding below applies to this release.

## Summary, ranked by impact

| # | Impact | Finding | Fix size |
|---|---|---|---|
| S1 | High | One failed reconnect after a working stream drops the Screen tab to pictures only and leaves it there; the Run app shows "Tap here to try again" | Small |
| S2 | High | The tablet's video socket never times out and has no keepalive, so a stream that died during a Wi-Fi blip can sit frozen forever | Small |
| S3 | Medium-high | Every video start spends an extra process start (`pm path`) before the encoder helper can start | Small |
| S4 | Medium (device check) | No Wi-Fi lock on the tablet while video is shown, so the tablet's radio can doze between packets | Small |
| S5 | Medium | A Run app drop restarts the whole app session on the phone (the app relaunches) | Medium |
| S6 | Medium (efficiency) | The "sharp still" fetch runs on every pause in motion, costing a full-screen capture on the phone and a JPEG on the tablet | Small |
| P1 | Medium (device) | Battery Saver is on and sticky on the phone; it slows the CPU-bound start steps and may lengthen the hotspot's power-save naps | Settings / log |
| L1-L6 | Low | Smaller efficiency and robustness items | Small |

Device checks needed are marked (device).

## Screen sharing: why it drops and what to do

### S1 (High): one failed reconnect ends live video

ScreenTab.java:815 sets `gotFrame = false` at the start of every attempt, including reconnects. videoEnded (ScreenTab.java:950) then says, at line 983:

```java
if (!gotFrame) {
    fallBack(why);
    return;
}
```

So the sequence on a Wi-Fi blip is: the stream ends, the tab waits 600 ms and reconnects (line 998), and if that one reconnect fails before its first frame (the link is still down, the phone's helper is still shutting down, or the phone is slower than 8-12 s because it went to sleep), `fallBack` (line 1039) sets `fellBack = true` and switches to pictures mode. `fellBack` is cleared only by rebuilding the tab (line 187), toggling the mode by hand (line 357) or closing Advanced (line 1693). The picture fetches then show "Couldn't reach the phone: ..." (line 1222) while the link is still down.

That matches both of Tj's symptoms: "couldn't connect to phone" is the picture fetch failing while the link is down, and "drops to pictures only" is fallBack after the first failed reconnect.

The Run app has the same shape: AppStream.java:662 resets `gotFrame`, and ended() at AppStream.java:751 shows "Tap here to try again." when `!gotFrame || failures >= 3`.

Fix:
- Add a `workedThisSession` flag, set on the first frame and cleared only when the tab or Run app window is closed.
- In videoEnded and ended(): when it has worked this session, never fall back. Keep the last frame up with "Reconnecting…", and retry with a growing gap (0.6, 1, 2, 4, 4, 4 s …) for up to about 60 s while the tablet is still on the phone's hotspot. Then show a "Tap to reconnect" note, still in video mode.
- Keep `fallBack` only for "never worked" (a phone that can't make video at all).
- If a fallback does happen, try video again by itself every 30 s while the tab is open, instead of staying in pictures until Tj changes modes.

### S2 (High): a dead stream can freeze the picture forever

VideoStream.java:301 sets the socket read timeout to 0 (wait forever) once the head arrives. Client.java (connect, about line 118) never turns on SO_KEEPALIVE, and the tablet never writes on this socket. The phone side has a guard (StreamGuard: keepalive and a 45 s TCP user timeout, plus the 4-minute lease), but that only frees the phone.

If the link drops for a few seconds and the phone side gives up, the tablet may never hear the close (a FIN lost during the outage). The tablet then waits on `read()` with no timeout and shows the last picture indefinitely. The no-picture checks at 8 s and 12 s (ScreenTab.java:933, 1002) only cover the start of a stream, not a stream that stalls later.

The tablet already skips zero-length packets (VideoStream.java:326, `if (len == 0) continue;`), so a heartbeat needs no protocol change:
- Phone (Screen.pumpBuiltIn, Screen.java:1584, and the screenrecord loop in video()): when nothing was written for about 1 s, write a 4-byte `len = 0`.
- Tablet (VideoStream.java:301): use a read timeout of about 4-5 s instead of 0, and turn on keepalive in Client. A timeout then ends the stream as "the link stalled", which S1's reconnect handles.

This is also what makes S1 fast: today a frozen stream can't be detected, so it can't be reconnected.

### S3 (Medium-high): an extra process start on every video start

Cells.java:40 and :50 build the helper's command as `export CLASSPATH=$(pm path <pkg> | head -1 | cut -d: -f2); exec app_process ...`. `pm path` starts its own Java process on the phone before app_process does. On the A15 with Battery Saver on, that is plausibly several hundred ms to a second or more of each start (device: time it), and every reconnect pays it again.

Fix: pass the APK path from the app (`getApplicationInfo().sourceDir`, read once) into the command instead of `$(pm path …)`. Keep `pm path` as a fallback only if the file is missing (after an update).

### S4 (Medium, device): no Wi-Fi lock on the tablet during screen sharing

The only Wi-Fi lock in the app is in FastVpn.java:576 ("LinkMeter:fastwifi"), held while the fast VPN is up. Nothing holds one while the Screen tab or the Run app shows video. A tablet without a lock lets its Wi-Fi radio doze between packets (power-save polling), which shows as stutter and, on a weak link, as stalls that end the stream.

Fix: take `WIFI_MODE_FULL_HIGH_PERF` (or `FULL_LOW_LATENCY` on Android 10+, which the tablet supports, with a foreground window) while video is on screen, and release it when the video stops or the screen goes off. Device check: compare drops and smoothness with and without it over a 20-minute session.

### S5 (Medium): a Run app drop restarts the app on the phone

Screen.serve's finally (around Screen.java:88) ends the app session (AppSession.end, AppDark.stop) when /screen/video closes, so the Run app's reconnect starts a new virtual display and launches the app again. Keeping the session alive across a dropped link was planned and deferred (RUN_APP_HUB_PLAN.md, Route 1). A narrower version: when the socket drops without the tablet asking to stop, keep the virtual display and the app for a grace period (10-15 s) so a reconnect within it reattaches instead of relaunching. This turns each Wi-Fi blip from "the app restarts" into "a short freeze".

### S6 (Medium, efficiency): the sharp still on every pause

ScreenTab.maybeStill (ScreenTab.java:1096) runs after 450 ms without packets (STILL_IDLE_MS, line 52) and fetches a 720-1080-wide JPEG from the phone. On the phone each one is a full screencap through rawCapture (Screen.java:1901), about 10 MB raw plus a bitmap, then a JPEG encode; on the tablet a decode to RGB_565 (line 1210). With the built-in engine, SettleKeyframe already sends a fresh keyframe when the screen settles, so the still mostly repeats what the video already shows, while competing with the video for bandwidth just as motion starts again.

Fix: skip the still for the built-in engine (or only when the encoder's bitrate is below a threshold, where a keyframe is soft), and keep it for screenrecord. Saves phone CPU and battery, tablet RAM, and a burst on the link at each pause. Device check: compare sharpness at rest with it off.

### P1: what the phone probe shows

From Phprobe_2026-12-12.txt (Galaxy A15 5G, Android 17):
- Battery Saver is on and set to stay on (low_power=1, low_power_sticky=1), with Samsung's 5G and background-data savings on. Battery Saver slows the CPU, which slows the start steps that are CPU-bound (S3's extra process, the helper's start, the encoder's first frame). It cannot by itself make the link "couldn't connect", and the background-data limit should not apply to the local hotspot (inferred, not proven).
- wifi_power_save=120 is a Samsung setting whose meaning isn't documented; it may be the hotspot's power-save timer. (device: compare drops with the hotspot's power saving off, if the phone offers it.)
- Waking the phone took 3.0-4.1 s in the probe's wake test. A stream started after the phone has slept pays that on top of the helper start, which is close to the 8 s no-picture check and is one more way S1's single reconnect fails.
- Smart bitrate chose 4,000 kbps and made no cuts. That points away from the link being too slow and toward short interruptions, which S1 and S2 turn into drops (inferred).
- The probe has no hotspot link statistics and no record of drops, so it can't say what ends each stream. See L6.

## Low

- L1: ScreenTab's stillTick runs every 200 ms while video is shown (S6's trigger). After S6, it can run only when the still is wanted.
- L2: Screen.pumpBuiltIn's thread keeps the default priority while the tablet's threads use DISPLAY priority. Raise it to `THREAD_PRIORITY_URGENT_DISPLAY` or at least DISPLAY on the phone so the sender isn't starved by Battery Saver.
- L3: ScreenEncoder sets KEY_FRAME_RATE to 60 when fps is 0 (no cap). With `max-fps-to-encoder` also set, that's fine, but the encoder's rate control assumes 60 fps; the A15's screen usually runs at 60/90 Hz. Leave as is unless an A/B shows a difference (the owner has deferred this before).
- L4: SettleKeyframe can ask for up to one keyframe a second on a screen that moves in bursts. Each is several times a normal frame. Keep, but count them in the drop log (L6) to see whether they line up with stalls.
- L5: BuiltInVideo.open (around line 113) treats any first line that isn't "LMSTREAM ..." as failure, but an error line printed after LMSTREAM would be read as video data. A length check on the first packet would catch it.
- L6: Add a drop log on both sides: for each stream, when it started, the first-frame time, how it ended (EOF, timeout, decoder stall, phone said "screen off", helper exit code), the bitrate at the end, and the reconnect outcome. Keep the last 50 in a file and add it to the probe. This turns the next round from guessing into reading.

## Rechecked, no new finding

- The file-picker tap bug stays fixed: ShellMain.java (about lines 396-440) injects full MotionEvents with TOOL_TYPE_FINGER and SOURCE_TOUCHSCREEN, as fixed in round 35.
- The tablet decoder setup is already tuned (VideoStream.java:224-230: low latency, real-time priority, maximum operating rate; output threads at DISPLAY priority).
- The phone's send buffer stays at 128 KB (Screen.java:1139, 1600); smaller buffers were tried and rejected before (false bitrate cuts), so not suggested again.
- The release's own review (R1-R16) covers the drawer, icons, panel and edge swipe; nothing to add there from code.

## Suggested order

1. S1 and S2 together (they are one fix: detect a stall fast, then keep retrying while it worked). These two should remove most "pictures only" drops.
2. S3 and S6 (small, and both cut start time and battery).
3. L6 drop log, then S4 as a device A/B.
4. S5 when the Run app's drops are the main complaint.

## Device checks

- Time a video start with and without `pm path` (S3).
- 20-minute Screen tab session with and without a tablet Wi-Fi lock (S4).
- Sharpness at rest with the still off on the built-in engine (S6).
- Drops with Battery Saver off, and with the hotspot's power saving off if offered (P1).

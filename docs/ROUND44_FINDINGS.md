# Round 44: own audit, then every claim of two v0.2.297 reviews checked against the code

Tj (2026-12-13): "Pull the latest linkmeter and review the attached reports. Never assume any claim is correct. Review each claim
independently and implement all claims which you agree with. First do your own audit and see what can be improved."

Inputs (saved in the project's files, linkmeter-reviews/inputs/): the Gemini release review of v0.2.297 (B1-B4, E1-E7, A1-A3) and
Mica's v0.2.297 audit (F1-F12, K1-K11). Code checked: v0.2.299 (e707bcb), which already has the 60 Hz phone screen (Gemini A3).
Speed and function first: a claim that would cost either was not done, even when it was right.

## Own audit (before the reports)

| # | Finding | Done |
|---|---|---|
| O1 | The heartbeat comes from the phone app, not from the built-in helper, so a helper that hung after its first picture looked like a still screen to the tablet forever (agrees with Mica F1; Mica's cure does not work, see F1). | The helper sends its own sign of life (length 0) every 2 s on a still screen (ScreenEncoder.ALIVE_MS); the phone ends a video whose helper sent nothing for 10 s (VideoBeat.HELPER_SILENT_MS); the tablet starts again. |
| O2 | A heartbeat that could not be written was ignored: on a still screen nothing else ever wrote, so the phone held the encoder, display and screen lock until the lease ran out. | The video ends at once (VideoBeat.end). |
| O3 | A newer request of the phone's screen that ended this one while it waited for the old one still went on to open an encoder beside the newer one. | `gone` checked after the wait (Screen.video). Same as Mica F3's chain race. |
| O4 | The built-in helper's start could not be stopped by a newer request: it waited its full 9 s head and 6 s first picture. | BuiltInVideo.open takes `gone` and stops within 0.1 s (Gemini B2, Mica F3). |
| O5 | One video's end said little about "drops out often". | The Probe lists the last 20 videos (VideoRing); the Screen tab's Information counts restarts and returns. Mica F12. |
| O6 | The still-picture check woke the tablet's UI thread 5 times a second for the whole video. | It now sleeps until the moment the picture could count as still (Gemini E5). |

## Gemini, v0.2.297 release review

| Claim | Verdict | Done |
|---|---|---|
| B1 keyboardClosed clears the cursor line, so reopen-on-field could not see it; reopenOnField not cancelled on end/drawer/pause | Right | The last cursor line is kept for the reopen check (closedCaret); the reopen is cancelled on drawer, pause, end, close and switch. |
| B2 BuiltInVideo.open ignores `gone` | Right | O4. |
| B3 the 30 s no-picture check falls back to pictures directly | Right | It goes through VideoRetry like every other end (retryOrFall). Also Mica F2c. |
| B4 first app= request has no mayClose check | Right, and worse than said: the newest-wins step ended the app being shown before the request was found unusable | Refused before newest-wins (400). |
| E1 a new thread per tablet call | Right; a bounded pool would be wrong (a slow call must never hold up a quick one) | Threads kept 30 s and reused; no queue, no limit. |
| E2 beat thread wakes twice a second, 1 s beats | Right | Beat after 2 s idle (still 4x inside the tablet's 8 s limit); the thread sleeps until a beat is due. |
| E3 letter icon drawn before a cached icon | Right | A cached icon is shown at once, no letter first. |
| E4 Fast Wi-Fi wake lock tied to the 120 s flow table | Not a bug: FastRelay's busy flag already follows the last byte (8 s short, 30 s long), not the flow table. The 5 h in the probe is real use. | Nothing. |
| E5 stillTick 5 times a second | Right | O6. |
| E6 120 getPackageInfo calls on a cold app list | Correct count, no real gain: the list is kept for 10 minutes while the same apps are there, and one getInstalledPackages call carries every package across one binder call (it can hit the transaction limit on a phone with many apps). | Nothing. |
| E7 Thumbs.waiting holds views; Close all fires parallel force-stops | Partly right, small: the views are held only until their icon arrives (seconds); the force-stops are each refused safely by the phone when not allowed. | Deferred. |
| A1 no TCP keepalive on tablet calls | No effect: Android sends the first keepalive after 2 hours idle; calls last seconds. | Nothing. |
| A2 AppStream.end does not encode the package | Right (harmless for real package names, wrong in principle) | Http.enc(pkg). |
| A3 60 Hz phone screen while sharing | Right | Already shipped in v0.2.299 (Tj said yes). |

## Mica, v0.2.297 audit

| Claim | Verdict | Done |
|---|---|---|
| F1 heartbeat hides a hung helper | Right. The cure is wrong: on a still screen the encoder makes NO picture for a keyframe request (it repeats only after a change), so "no answer to a keyframe" would reconnect every still screen. | O1, a different way. |
| F2a no host: no retry, stranded | Right | Both views say "waiting" and look again every 3 s. |
| F2b Run app never-worked stops at one failure | Right | The same 3 starts as the Screen tab before it asks for a tap. |
| F2c 30 s no-picture check bypasses retry | Right | Gemini B3. |
| F2d/e/f a few frames then still image; decoder-no-picture fallback; damaged restart | By design: a still image after real frames is a still screen; a decoder that shows nothing falls back on purpose (it would show nothing again) and returns by the timed return; a damaged-picture restart is immediate and cheap. | Nothing. |
| F3 newest-wins residuals | Right for the open and the chain race (O3, O4). One slot across the phone screen and Run app: not done, the two hand over to each other and the tablet already ends one before the other. "Phone off" answer after ending the old mirror: harmless (an off screen shows nothing). | O3, O4. |
| F4 start can outlast the tablet's head wait | Right in the worst case | An H.265 encoder that failed is not tried again for 10 minutes (counted only when H.264 then worked, or open failed); the newer-request stop cuts the old start's wait. |
| F5 picture-mode return limits | Right | Returns grow (20, 40, 80 s, then every 2 min five times, then every 5 min) unless the last video ran 30 s; reset only by a stable video; two starts per return; a return after Run app's overlay is no longer lost. Auto-wake of a sleeping phone: rejected (the phone would turn its own screen on unasked). |
| F6 restart churn, a busy answer counts toward giving up | Partly right; not done: telling busy from refused needs the phone to say which, and a flap damper slows recovery on a weak but working link (speed first). The newest-wins fixes remove most of the busy answers. | Nothing. |
| F7 keep-on choice now holds the screen for the whole video | Right, unlabelled | Said under the choice in Options. |
| F8 beat false positives, wake-ups, write failure silent | Wake-ups and silent failure right (E2, O2); the 8 s limit stays (past TCP's own 6.2 s resend). | E2, O2. |
| F9 Wi-Fi lock let go at once between reconnects | Right | Let go 10 s after the last video. |
| F10 "no frame-rate cap" text is stale | Right | "no frame-rate cap (at most 60 fps with the built-in engine)". |
| F11 X-Caps fallback | Correct as is | Nothing. |
| F12 nothing to judge drops from | Right | O5. |
| K1 tapping the app already shown starts it again | Right | The phone opens it as the launcher does (MAIN + LAUNCHER), which brings an open app forward as it was. The safety test still holds every start to a named screen. |
| K2 a successful switch writes the asked app as shown, not the real one | Right | The one app the last look saw wins; a dialog or an overtaken switch leaves it unknown (AppShown, tested). |
| K3 the window stays live during a switch | Right, not done: blocking touches for up to 4 s makes Run app feel frozen; taps already go to the display, which shows the new app as soon as it is up. | Nothing. |
| K4 keyboard reopen: cancel counts as a tap, band too wide, stale field | Right | A cancelled touch is not a tap; 40 dp band; the line kept as in B1; switching clears it. |
| K5 typing before the first picture can be lost | Right | Held until the first picture, then sent in order. |
| K6 bottom-prompt lift too big and jumps | Right | Measured from the picture's own bottom, never past it, and grows smoothly over the zone's top third (tested). |
| K7 delete and selection edge cases | Needs the device to judge; rare | Nothing. |
| K8 text-size read accepts nonsense, no second read | Right | A strict number check, and a second read whenever the first is garbled. |
| K9, K10, K11 icon cache first open, sourceDir, bottom bar rotation | Small or needs the device | Nothing. |
| tools/test.sh can run an old class after a failed compile | True but harmless: the failed compile already fails the run. | Nothing. |

Pre-release review: `docs/PRERELEASE_REVIEW_v0.2.302.md` (3 Medium, 8 Low; the fixes are listed there).

Not tested on the phone or tablet: everything above is checked by the offline tests and CI only.

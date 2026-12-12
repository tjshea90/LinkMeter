# Run app "Phone Hub": the merged plan (round 39, 2026-12-12)

Tj asked for one design built from the best of five documents about the Run app (an app of the phone shown full screen on the
tablet), plus four fixes. This file is the plan that was built, what came from where, and what was left out and why.
Every idea was checked against the code of v0.2.275 (commit 280415e) before it was taken. Branch `claude/runapp-phone-hub`.

The five documents (the user's uploads, read as data):

| Short name | Document |
| --- | --- |
| **Deck** | Claude, "Run app Phone Deck" plan (also in this repo: `docs/RUN_APP_LAUNCHER_PLAN.md`) |
| **Shell** | Mica, "Run Shell GUI" plan |
| **MicaRev** | Mica, review of the Run app at v0.2.274 (F1-F15) |
| **Hub** | Gemini, "Linkmeter Run app Phone Hub" plan |
| **GemRev** | Gemini, Run app review 2026-12-12 (F1-F12) |

## Milestones

| # | What | Where it came from | State |
| --- | --- | --- | --- |
| M1 | Bottom-edge text fields stay above the tablet keyboard | Tj; GemRev F2 (ADJUST_NOTHING), MicaRev F1 | built |
| M2 | Enter on the tablet keyboard = a new line on the phone (Screen tab and Run app fallback) | Tj | built |
| M3 | Texts sent through LinkMeter never count as new | Tj | built |
| M4 | Novig (phone's own screen): biggest picture the tablet can give, Run app controls, nothing changed on the phone | Tj; MicaRev F12 notes | built (tablet side only); full fill = Tj's decision |
| M5 | Phone Hub: Home opens the phone's apps over the running one (search, recent apps first), Recents lists the apps shown lately; the chosen app opens on the SAME phone display (`POST /screen/launch`), nothing force-stopped | Deck M3-M5, Shell phase 2, Hub "PhoneHubView", GemRev F3, Muse Phase 1 | built as a list; icon grid and Flip deferred |
| M10 | Panel: Home, Recents, Volume up, Volume down (Sound keeps mute) | Muse Phase 1, Shell | built (Lock left out, see below) |
| M11 | Old/new mix works both ways: the phone's touch line says what it understands (`X-Caps: se,launch`); a new tablet with an older phone sends a plain Enter and uses the old Apps restart | Muse Phase 1 | built |
| M6 | The edge strip no longer eats taps at the right edge | GemRev F1, MicaRev F3 | built |
| M7 | Taps made while the touch connection reconnects are kept and sent, not lost | MicaRev F3, GemRev F2 | built |
| M8 | Phone animations off while an app is shown on its own display (put back after, recovered after a cut-off); Options: As they are / All off / Off, apps fast (animator 0.1, the default); read back after writing; shown in AppSession status | Deck M1 (MotionOff), Shell, Hub (AnimScaleRules), Muse Phase 1 | built |
| M9 | Quicker start: no fixed waits after font/density settings that were not changed | GemRev F4, Hub | built |

## The keyboard fix (M1): the real cause

The Run app window is a Dialog with the `_Fullscreen` theme (window flag FLAG_FULLSCREEN) and `SOFT_INPUT_ADJUST_NOTHING`. Round 38
measured the keyboard with KeyboardWatch, a small popup window riding on the dialog. On Android 10 (the tablet) such a child window is
given its parent's visible area, and with ADJUST_NOTHING that area never loses the keyboard, so the watch saw no keyboard and the
picture moved by a guess of 2/5 of the screen, capped at the guess. Held sideways (600 px high) the tablet keyboard is about half of
the screen, so a field at the very bottom (Claude Duet's message box) stayed under it while fields higher up looked fine.
Fix: no FLAG_FULLSCREEN (the status bar is still hidden by the immersive flags), `ADJUST_RESIZE` below Android 11, the keyboard read
from the window's own bottom inset (minus the inset with no keyboard), the insets used up at the top so the picture never resizes;
a sideways guess of 11/20 and a height measured before for the first pan; the move may be the keyboard plus the 16 dp margin. A
window that shrank by itself anyway is detected and not moved twice.

## Taken, and from which document

- **Deck**: MotionOff as a journaled phone-setting change (saved before written, put back when the app closes, recovered at service
  start); the launcher shown over the running app; switching apps on one display; recent apps first.
- **Shell**: one session that outlives the app inside it (here: the display stays, only the app on it changes); the dock idea
  (recents along the hub's top row); handling Home and Recents on the tablet because keys 3 and 187 do nothing useful on a
  private display; the edge-gesture idea.
- **MicaRev**: F3 silent tap loss (taps during reconnect are queued); F15 never launch onto a display that is being closed; F6 make
  flag fallbacks visible (the hub says when a switch failed and why).
- **Hub**: switching as a separate route instead of a new stream (`/screen/launch`, Muse's name); the MRU rules as a pure, tested
  class (RecentApps).
- **GemRev**: F1 edge strip; F2 the bottom-field cause list (ADJUST_NOTHING confirmed as part of the cause); F4 fixed sleeps.

## Muse's Phase 1 follow-up (round 39, later the same day)

Muse sent a paste-ready "Phase 1 only" prompt for the Shell plan. Its scope limit ("no tablet GUI yet") was not taken: Tj asked for one
final update. Its guardrails were checked against this round:

- Baseline: the plan's citations are for 280415e (round 38); this branch adds only round 39's own commits on top, so they still hold
  except where this file says round 39 changed the code.
- Rounds 34-38 device pass (round-38 keyboard, Information displayTry/format, Probe clean picture during blur): nothing in the repo
  records it as done; it is in the device check list. Round 39 replaces the round-38 keyboard measurement on Android 10 (see M1).
- Settled rules kept: no libraries, targetSdk 34, no band locks, no automatic 5 GHz swap, no keeper helper, no shell endpoint for the
  tablet (`/screen/launch` is a named action: one launchable app, only while a display is shown, only a `mayClose` app).
- In-stream switching: taken (M5). Close app still force-stops the app shown (as before); switching never does. `removeTask` for
  Close needs the task id from the shell, whose command differs across Android versions: deferred until it can be tried on the A15.
- Tap loss: taken (M6, M7); a failed switch or launch is said on screen, never dropped silently.
- Panel buttons: Home, Recents, Volume taken. **Lock left out**: on a display of its own the shown app stops when the phone's screen
  goes off, so Lock would end the session it is pressed in.
- Animations lease: taken inside AppSession (journal first, unset deleted again, already-off stays off, a change the user made
  meanwhile is left, recover at service start, a failed write never stops the session, refcount by AppSession's own user count),
  with the three-way option and read-back. Not for the Screen tab's mirror (that is the phone's own screen as Tj uses it).
- Compatibility: M11. An older phone ignores `mo=` (nothing changes); the option is not hidden, it simply does nothing there.
- **Persistent session (Route 1) not built**, timeboxed out: the display, its encoder and the app on it belong to one `/screen/video`
  request (`Screen.serve` ends AppSession, AppDark and the BuiltInVideo helper in its `finally`; the helper's only output is the
  video on its stdout, with no command input), and the display is made with DESTROY_CONTENT_ON_REMOVAL. Keeping them across a
  dropped link means a session registry with an owner token and grace timer, a stdin command channel in the helper, re-attaching the
  encoder to a new socket and deferring every restore by the grace time. That is a round of its own that needs the A15 to test; the
  Route 1 / Route 2 choice is open (Shell plan section 11).

## Left out, and why

- **SHOW_SYSTEM_DECORATIONS** on the app display (a phone launcher and bars on it): Samsung DeX and scrcpy reports of crashes and
  stuck displays; the tablet hub does the job without it.
- **Persistent session across a dropped link** (Shell, MicaRev F2, Muse Route 1): see the Muse section; its own round with a device.
- **Icon grid, `/screen/appicon`, Flip button**: the switch itself is the speed win; the picker is a searchable list with the recent
  apps first. Icons are a later, visual step.
- **Rotation resize, pinch / multi-touch, notifications listener, audio rework**: each needs device testing or a user grant;
  multi-touch also needs a new touch protocol and helper.
- **Quality presets, HEVC default, KEY_FRAME_RATE, intra refresh, 600x1024 exact size** (GemRev F6, F9, F10, MicaRev F4): the
  owner's earlier A/B decisions stand (`docs/AUDIT_REVIEW_*.md`); no new evidence.
- **Changing the phone's screen size or density for Novig** (to fill the tablet): Novig would see a different screen. That is Tj's
  decision; not done. **Tj decided 2026-12-12: keep it as is (no resize).**
- **The phone's LinkMeter keyboard for Novig**: changing the phone's keyboard while Novig runs changes what it can see; not done.
- **Animations off for Novig**: animation scales at 0 are a phone setting apps can read (and some fraud checks look at); the
  phone-screen path keeps its rule "no phone setting changed".

## Device checks (after installing on BOTH devices)

None of these has been run on a device; only the offline tests and the GitHub build have.

1. Tablet sideways and upright, Run app, Claude Duet: tap the message box at the very bottom. The keyboard opens and the box sits
   just above it; it closes and the picture comes back down.
2. Screen tab and Run app: in a chat app, Enter on the tablet keyboard starts a new line; the bar's Enter key still sends.
3. Send a text from LinkMeter: no new-text count appears. When a reply comes in, the count shows 1.
4. Run app: tap a button at the very right edge of an app (it works); swipe in from the right edge (the panel comes out).
5. Turn the phone's Wi-Fi hotspot link off and on mid-app, tap during the reconnect: the tap lands once, not twice, not never.
6. Home, pick another app, then Recents, pick the first: it is where you left it, the picture never goes black for long
   (aim: under half a second), and no "Starting" screen.
7. Volume up and down change the phone's volume.
8. Animations: Developer options on the phone before, during (window/transition 0, animator 0.1) and after closing the app (back as
   they were). Also after LinkMeter is force-stopped mid-app and after a phone restart (back at the next service start).
9. Novig: opens on the phone's own screen as before (location accepted), the tablet turns upright and the picture fills its height;
   after closing, the tablet turns freely again.
10. A new tablet with the old phone app (or the reverse): Enter still works (as a plain Enter on the old phone), Apps still opens.
11. Rounds 34-38 pass, still open: round-38 keyboard, Information displayTry/format, Probe clean picture during blur.

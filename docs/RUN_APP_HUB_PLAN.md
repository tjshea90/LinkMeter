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
| M5 | Phone Hub: Home opens a launcher over the app (icons, search, recents, Flip), switching apps on the SAME phone display | Deck M3-M5, Shell phase 2, Hub "PhoneHubView", GemRev F3 | built |
| M6 | The edge strip no longer eats taps at the right edge | GemRev F1, MicaRev F3 | built |
| M7 | Taps made while the touch connection reconnects are kept and sent, not lost | MicaRev F3, GemRev F2 | built |
| M8 | Phone animations off while an app is shown on its own display (put back after, recovered after a cut-off) | Deck M1 (MotionOff), Shell, Hub (AnimScaleRules) | built |
| M9 | Quicker start: no fixed waits after font/density settings that were not changed | GemRev F4, Hub | built if the code shows the waits are unconditional |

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
  start); the launcher shown over the running app; switching apps on one display; "Flip" to the previous app; letter tiles when an
  icon is missing.
- **Shell**: one session that outlives the app inside it (here: the display stays, only the app on it changes); the dock idea
  (recents along the hub's top row); handling Home and Recents on the tablet because keys 3 and 187 do nothing useful on a
  private display; the edge-gesture idea.
- **MicaRev**: F3 silent tap loss (taps during reconnect are queued); F15 never launch onto a display that is being closed; F6 make
  flag fallbacks visible (the hub says when a switch failed and why).
- **Hub**: `/screen/appswitch` as a separate route instead of a new stream; an icon route that returns small PNGs; the MRU/"previous
  app" rules as a pure, tested class; the icon cache bounded in memory.
- **GemRev**: F1 edge strip; F2 the bottom-field cause list (ADJUST_NOTHING confirmed as part of the cause); F4 fixed sleeps.

## Left out, and why

- **SHOW_SYSTEM_DECORATIONS** on the app display (a phone launcher and bars on it): Samsung DeX and scrcpy reports of crashes and
  stuck displays; the tablet hub does the job without it.
- **Persistent session across a dropped link** (Shell, MicaRev F2): large (the display, the encoder and the app must survive the
  stream's end); worth its own round with a device.
- **Rotation resize, pinch / multi-touch, notifications listener, audio rework**: each needs device testing or a user grant;
  multi-touch also needs a new touch protocol and helper.
- **Quality presets, HEVC default, KEY_FRAME_RATE, intra refresh, 600x1024 exact size** (GemRev F6, F9, F10, MicaRev F4): the
  owner's earlier A/B decisions stand (`docs/AUDIT_REVIEW_*.md`); no new evidence.
- **Changing the phone's screen size or density for Novig** (to fill the tablet): Novig would see a different screen. That is Tj's
  decision; not done.
- **The phone's LinkMeter keyboard for Novig**: changing the phone's keyboard while Novig runs changes what it can see; not done.
- **Animations off for Novig**: animation scales at 0 are a phone setting apps can read (and some fraud checks look at); the
  phone-screen path keeps its rule "no phone setting changed".

## Device checks (after installing on BOTH devices)

Listed in HANDOFF.md, round 39, and in the release report.

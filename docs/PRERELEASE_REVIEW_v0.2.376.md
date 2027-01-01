# Review before the release after v0.2.373 (round 77, Polymarket, ProphetX and Kalshi on the phone's own screen as Novig)

One separate reader that did not write the code read the full diff since v0.2.373 (`git diff 168bc75 -- app tools`, at 5c92bf5) with the code around it,
the user's words and `docs/OWN_SCREEN_R77.md`. Its own paper, as it wrote it: `docs/plan/progress/r77-review.md`. Result: **no High, 1 Medium, 7 Low**.
Each finding was read again in the code before anything was changed.

- **1 (Medium) REPAIRED** (`Screen.videoRun`). Real: Run app switches the phone's panel off and keeps it off while the tablet is in use; Kalshi opened by
  hand on the shared screen after that was used on a dark panel. The panel is now switched on for every such app, as `?launch=` always did.
- **2 (Low) REPAIRED** (`Menus.openOnScreen`). Real: opened by its bare name, an app that is open already can get a second first screen on top, and Run app
  opens it again at every reconnect. Novig had this; the three others would have got it by moving to this way. Opened as its icon does now, like
  every other app of Run app since round 44. `tools/test/test_dial_paths.py` guards the form (by name, no other action).
- **3 (Low) REPAIRED** (`FrontWatch.GONE_MS`). Real: after 4 s in the mail app the usual picture came back in the middle of a sign-in. 30 s now.
- **4 (Low) REPAIRED** (`AdvancedPanel`). Real: a word added in Options counted in the Screen tab only after its next start. The video under the options
  starts again when they are closed, as for the other options there, and only when the list really changed.
- **5 (Low) REPAIRED** (`AppDrawer.model`, `RealScreenRules.staysBy`). Real: the list was read again for every app of the drawer (four words instead of
  one). It is read once for the whole drawer: less work than in v0.2.373.
- **6 (Low) REPAIRED** (`OwnScreen.Watch`, `FrontWatch.untilLeft`). Real: an app that waits for the tablet was closed even when the recorder only began because
  of the 10 s memory. The small helper now says when it sees one of the four in front, and only then the waiting app is closed.
- **7 (Low) REPAIRED** (`ScreenEncoder.letMirror`). Real, very rare: a display let go twice at the same moment could count as a failed engine.
- **8 (Low) LEFT, with the reason**: the 60 Hz option (on by default) goes on while such an app is in front of the shared screen. As in v0.2.373; switching
  the phone's refresh rate back and forth at every change would be worse, and an app may see any phone at 60 Hz.

To know (from the same paper, checked): the mirror display of the Screen tab was already private on Android 14 and 17, so an app could not list it; the change still does what the user asked (nothing of
LinkMeter's runs beside the app but the phone's own recorder and the touches). Nothing is hidden from the apps.

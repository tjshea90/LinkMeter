# Round 75: the AI Hub audit of 2026-12-29 (F1-F46)

Started from fc25157 (v0.2.367 + docs). Every item was checked in the code before it was built. "Not tested on a device" holds for all of it.
State: [x] built, [ ] open.
Reviewed 2026-12-29 (`docs/PRERELEASE_REVIEW_v0.2.369.md`, a verdict on each item): built, but not complete: F2 (R6), F4 (R2), F5 (R3, R4), F11 (R7), F15 (R5); F10 opened a way into an old data loss (R1). ALL REPAIRED since, the same day
(top of the review file: "What was done about each finding"), each with a test that failed before.

A: [x] F1 a move removes only empty folders of the original · [x] F2 folders of 12,000 or more are refused, not cut · [x] F3 a file that
changed while it was moved keeps its original · [x] F4 Calls > Message with no list built · [x] F5 New message keeps the typed text, the
draft comes back after · [x] F6 taps in Contacts · [x] F7 log password asks again · [x] F8 Cancel in password dialogs · [x] F9 Restore
everything once · [x] F10 rename to other capitals · [x] F11 keyboard goes with the dialog (`TypeDialog`) · [x] F12 copy/paste menu in Run app ·
[x] F13 drawer over the paused card · [x] F14 real-screen apps do not time out · [x] F15 sound after the picture gave up · [x] F16 HeldApp timer ·
[x] F17 phoneAwake · [x] F18 pipe leak · [x] F19 VPN off while starting · [x] F20 early-answered relay failure · [x] F21 UDP sockets ·
[x] F22 two stay-awake owners · [x] F23 headset call mode · [x] F24 title rows wake the viewer · [x] F25 message picture after a failed fetch ·
[x] F26 long attachment names · [x] F27 cache/attach swept · [x] F28 speed test poll · [x] F29 fast extra · [x] F30 shares survive ·
[x] F31 MiniTexts closed · [x] F32 floating text card · [x] F33 touch line after Run app · [x] F34 commit() for safety notes
B: [x] F35 idle rings under pressure · [x] F36 UDP sweep once a second · [x] F37 tall PDF page · [x] F38 video thumbnail · [x] F39 unseen
pictures let go · [x] F40 Contacts rows reused · [x] F41 badge background · [x] F42 one Wi-Fi check per burst
C: [x] F43 long values wrap (`Ui.Fact`) · [x] F44 RCS wording · [x] F45 `tgFast` only when changed
E: [x] F46 tests

Built otherwise than the report said, on purpose:
- F23: `scoConnected` is not reset before the ask. Android announces the call mode only when it changes, so with another app already holding it nothing would
  come; the check reads what Android last announced (`callModeUp`).
- F29: the button allows the extra traffic for 60 s, not 10: the tablet may have to be unlocked first.
- F38: the box given to `getScaledFrameAtTime` is square (as Android's own `ThumbnailUtils` does), so a turned video needs no swapped sides.
- F30: written on a thread of its own, so a tap on "open with" does no disk work on the screen's thread.
- F1 found more: a folder moved on one device into its own parent's place (`/d1/d1` to `/` with a `/d1/d1/d1` in it) lost the files that had just been
  moved (`TransferEngineTest` even expected that, stories 33 and 118). They are kept now.

Tests (F46): `TransferEngineTest.nothingLost` (F1, F2, F3, F10), `FsProtocolTest` (rm of a full and an empty folder), `ActivityLockTest` (F7),
`SmsProtocolTest` (F26), `FastE2E.emptyBuffersGivenBack` (F35; on the old code a new download gets 0 of 2,000,000 bytes), `RunAppPausePreviewTest.ownMenuAndTheDrawer`
(F12, F13). No test of its own: F20 (the early answer that then fails is in `FastE2E.earlyThenFails`; the word "relay trouble" is not looked at there).

Run `tools/fast_e2e.sh` and `tools/activity_e2e.sh` one after the other, never together: both use the network 198.18.0.0/15.

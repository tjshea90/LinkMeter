# Round 75: the AI Hub audit of 2026-12-29 (F1-F46)

Started from fc25157 (v0.2.367 + docs). Every item was checked in the code before it was built. "Not tested on a device" holds for all of it.
State: [x] built, [ ] open.

A: [x] F1 a move removes only empty folders of the original · [x] F2 folders of 12,000 or more are refused, not cut · [x] F3 a file that
changed while it was moved keeps its original · [x] F4 Calls > Message with no list built · [x] F5 New message keeps the typed text, the
draft comes back after · [x] F6 taps in Contacts · [ ] F7 log password asks again · [ ] F8 Cancel in password dialogs · [ ] F9 Restore
everything once · [x] F10 rename to other capitals · [x] F11 keyboard goes with the dialog (`TypeDialog`) · [ ] F12 copy/paste menu in Run app ·
[ ] F13 drawer over the paused card · [ ] F14 real-screen apps do not time out · [ ] F15 sound after the picture gave up · [ ] F16 HeldApp timer ·
[ ] F17 phoneAwake · [ ] F18 pipe leak · [ ] F19 VPN off while starting · [ ] F20 early-answered relay failure · [ ] F21 UDP sockets ·
[ ] F22 two stay-awake owners · [ ] F23 headset call mode · [ ] F24 title rows wake the viewer · [ ] F25 message picture after a failed fetch ·
[ ] F26 long attachment names · [ ] F27 cache/attach swept · [ ] F28 speed test poll · [ ] F29 fast extra · [ ] F30 shares survive ·
[ ] F31 MiniTexts closed · [ ] F32 floating text card · [ ] F33 touch line after Run app · [ ] F34 commit() for safety notes
B: [ ] F35 idle rings under pressure · [ ] F36 UDP sweep once a second · [ ] F37 tall PDF page · [ ] F38 video thumbnail · [ ] F39 unseen
pictures let go · [x] F40 Contacts rows reused · [x] F41 badge background · [ ] F42 one Wi-Fi check per burst
C: [x] F43 long values wrap (`Ui.Fact`) · [x] F44 RCS wording · [x] F45 `tgFast` only when changed
E: [ ] F46 tests

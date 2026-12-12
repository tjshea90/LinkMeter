# LinkMeter round 42 = the GUI round (task thread, 2026-12-12)
- Repo tjshea90/LinkMeter, clone /home/claude/linkmeter, branch claude/linkmeter-round42 from main 6ae42bb (v0.2.290) + round41 notes.
- Progress notes name: round42 (tools/progress.sh --show round42).
- Sources (claims, verify in code): ROUND40/41_FINDINGS deferred rows; REVIEW_v0.2.279 L7 L9 L10; Gemini v0.2.279 G2 G3 G4 B5; Mica v0.2.279 A5 A9; Mica v0.2.285 B5 B10.
- Rules: Novig untouched; every release reviewed first (one fresh Agent reviewer); no 3rd-party libs; no subagents otherwise.
- Leave unchanged: Screen tab tap ending Run app (waiting on Tj); Texts badge; keep-alive through dropped link (Route 1).

## Verdicts (code read 2026-12-12 ~22:00)
- REAL: G2 Home/Recents are AlertDialogs over the Run app window -> window loses focus -> autoPause after 30 s; plain text rows.
- REAL: icon grid never built (deferred feature). G3/A9/B5 Flip: RecentApps.previous() has no caller (only its test).
- REAL: L7/A9/M B5 Close force-stops only current pkg; other session apps keep running (OpenedApps/PhoneTidy only at "rest").
- REAL: L9/B10 10 buttons in a 64 dp column; sideways 600 px -> 60 px each; long labels.
- REAL: A5/B10 every right-edge touch at ANY height held up to 220 ms (atEdge checks x only); handle faint 4 dp 0x44.
- REAL (A10): on the phone's own screen Home/Recents send phone keys with the same labels.
- NOT A BUG: Novig SENSOR_PORTRAIT (both upright ways = native); orientBefore overlap handled by round 40 L1 post.
- KEEP: EdgeSwipe.ended / MotionPlan.isOff are tested and harmless.
- OUT (needs device): G4 pan snap, L10 KeyboardWatch on Android 10.
## Plan
Drawer (AppDrawer + pure DrawerModel) in-window, icons via phone GET /screen/appicon?p=&px= (PNG) + Thumbs disk/mem cache, apps list gets "u" + "ic":1;
first pick uses the drawer too; Recents opens drawer; "Open from the tablet" row with x per app + Close others; Last app panel button;
panel 2 columns when sideways (PanelFit pure); labels shorter; real-mode labels "Phone home"; edge band 15-85% height, hold 160 ms, handle brighter.
Local type check: /tmp/lmc/compile.sh (javac vs Robolectric android-all-14 jar in /home/user/sdk; only Shizuku files error = baseline 16).
## Progress
- d48d65e wip part 1 (pure pieces + handoff file, after Tj's stop; Tj then took the stop back).
- 22a564f wip part 2: phone appicon, Thumbs.bytes, AppDrawer, AppStream wiring, Last app, panel columns, labels, edge band.
- Next: NO_RELEASE save (CI build), pre-release review (one fresh Agent), fix, release, report.
- 11c9beb NO_RELEASE = CI run 291 FAILED (uncaught NameNotFoundException in Screen.appIcon; review R1). Local check now -XDshould-stop.ifError=FLOW.
- Review (one fresh Agent): 1 High, 1 Medium, 14 Low -> docs/PRERELEASE_REVIEW_v0.2.293.md; fixed R1-R5,R7-R9,R11-R13,R16(220 ms kept); accepted R6,R10,R14,R15.
- Next: NO_RELEASE save (run 292) must be green, then closing release (run 293), check, note:, report to Tj.
- RELEASED v0.2.293 (run 293, main 9e62a6d); note commit pushed. Report to Tj next.

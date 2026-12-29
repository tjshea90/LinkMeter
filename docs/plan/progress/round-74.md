# Round 74 (2026-12-28): wrong start errors, app switching, pause an app

THE USER SAID (2026-12-28 21:26Z): "For Linkmeter app, it works well, but a lot of time I get errors when screen or app sharing first starts, such as an error that the touch doesn't work or that app is already started, but the apps open and work fine anyway, so it d send the error is wrong. Also when I try to switch between apps, linkmeter thinks a different app is open on screen than the app which is actually open, which makes me not able to actually switch apps. Finally, I need a way to keep the app open at certain screens and waiting temporarily even if I switch tabs on my tablet. For example, if I open an app which needs email verification code, then switch tabs on my tablet to check the outlook email app for the verification, then go back to linkmeter, the app has closed and I can't enter my verification code. Figure out a way I can temporarily pause apps on screen exactly as they are for this reason, but it must have safeguards that it automatically closes after some time so that it doesn't waste the phone or tablet battery if I forget to close the app"

Branch: claude/runapp-pause-r74 from main = e4c2aae (v0.2.365 + docs).
Real devices: tablet Android 10 Go 2 GB (MT8168, armv7); phone Galaxy A15 SM-S156V, Android 17, One UI 9.
Sandbox: dl.google.com 403 (no Google Maven), no /dev/kvm; Maven Central works. Previews without Gradle: /mnt/project-files/linkmeter/local-preview/.

## Findings from reading the code (not yet proven on an emulator)
1. FALSE TOUCH ERROR. AppStream.connectCtl(): the very first failed connect of the touch line toasts "Touch is not available: ..." at once, with no
   quiet retry; the next finger down reconnects and works. ScreenTab.connectCtl(): same, "Touch is in slower mode", 5 s back-off, no retry by itself.
   Real triggers on the A15: video helper, touch helper (injectorReady waits max 10 s: 409 "no answer in 10 seconds"), density/font change and app
   start all at the same moment; 3 s connect limit on a waking Wi-Fi link; 409 while the phone's rest window is on.
2. "ALREADY OPEN" ERROR. Screen.FAIL_ELSEWHERE ("That app opened on the phone's own screen (it was already open there)...") after only 1 s of
   DisplayTop.where()==ELSEWHERE; also "ended by a newer request" 409s on a first video. VideoRetry: a 4xx on a first start stops at once.
3. WRONG APP BELIEVED OPEN. Tablet AppStream.pkg and phone Screen.APP_SHOWN only change on switches made through LinkMeter. Back out of an app, or an
   app that opens another app, is never noticed. AppDrawer: the chip/tile of the app that LinkMeter believes is shown ("X (shown now)") only
   closes the drawer, so when the belief is wrong that app can never be reached. Last app, Close app, reconnect then use the wrong app too.
4. PAUSE. AppStream.autoPause after 30 s without focus: stops video -> phone helper ScreenEncoder ends -> virtual display removed
   (DESTROY_CONTENT_ON_REMOVAL) -> the app's screen is destroyed. This is why the code screen was gone.
5. RemoteKeyboard/AppSession/AppDark all hang on the app video being open (users counters), so a paused app needs its own holder.

## THE LIKELY SINGLE CAUSE of "already open" + "wrong app" (being proven by the check branch, job causes)
The real A15 dump (docs/review-inputs/v0.2.293/Phprobe_2026-12-12.txt line 458) has per-display lines "    topResumedActivity=" (4 spaces) and ONE
global line "  ResumedActivity:" (2 spaces) after the last display. DisplayTop does the opposite: it skips topResumedActivity and gives the global line
to the display printed last. When the phone's own display is printed last, the app that opened fine on the tablet's display is read as "on
display 0": after 1 s the false error "That app opened on the phone's own screen (it was already open there)", no "shown", so the tablet keeps the
OLD app as shown -> its chip "(shown now)" only closes the drawer -> no way to switch to it. All of Tj's switching complaints from one parser.

## PROVEN (check run 52390818420, job causes, released 0.2.365 on Android 17 emulator, stock image CE4A)
- EVERY switch (/screen/launch) to an app that opened fine on the app's display answers after 1.0-1.4 s: err "That app opened on the phone's own
  screen (it was already open there)..." with no "shown". Dump order: "Display #4" first, "Display #0" last, then the global "  ResumedActivity:".
- An app open on the phone's own screen IS moved to the app's display by am start --display (stock Android 17).
- Picture lost and asked again: the app's screen is destroyed and made new, typed code gone (Main#3 destroyed, Main#4 created).
- First picture 4.4 s (first ever), 0.7-2 s later, 8.2 s from an asleep phone; touch line up in 0.25-0.96 s there (the A15 is much slower).
- Second run app of the rig: check/phone.py + check/tab.py (python tablet through adb forward) + check/apps (lab.one, two, slow, hop).

## DESIGN (decided 2026-12-28, build after the emulator says yes)
- Phone keeps the app's display after the picture ends ("hold"): new request word keep=<seconds> on /screen/video?app=. Picture ended without Close ->
  helper told "h": encoder released, vd.setSurface(null) (display off = app stopped as when a phone's screen goes off), lock let go. The next
  /screen/video?app= with the same shape adopts it ("r ..."): new encoder, setSurface(new). Closes by itself: alarm on the phone + the helper's own
  deadline + Shizuku/app death (stdin EOF). Close app (appclose&end=1), Novig (launch=), hotspot off/rest, service stop end it at once.
  The app is NOT force-stopped when the time is over (a messaging app would lose its notifications): its screens close with the display.
- Wait length: 10 minutes. Tablet: leaving the window pauses after 30 s as today, coming back continues by itself (no tap); a Pause button in the
  side panel does it at once; the text says until when it waits. Tablet app killed meanwhile: the window opens again by itself when LinkMeter returns.
- Which app is shown: the helper (owns the display) listens to Android's task changes (ITaskStackListener, own Binder) and tells phone -> tablet
  (new X-Cap "top", line "app <pkg>"); corrected dump parser as the fallback and for confirming a switch.
- Touch line: a failed first try is retried quietly; the user is told only when it stays down or a touch cannot be delivered.

## Ideas
- Start failures: retry quietly in the background, tell only when touch really stays away; error stays for a true failure.
- Truth about the shown app from the phone after each switch / when the drawer opens / on Close / Last app; the chip of the "shown now" app must reopen it.
- Pause: phone keeps the display + app alive (no encoder, no video, no sound, no touch), closes by itself after N minutes on the PHONE's clock.
- Test rig: branch *-r74-check with Android 17 phone emulator (check/shell_priv.py, warp_phone.py of branch hotspot-warp-r72-check) and tablet emulator.

## Done
- (start) branch made, no other branch has unmerged LinkMeter work newer than main.
- causes proven on the emulator (above); check branch claude/runapp-pause-r74-check (worktree /home/claude/lm-check).

## In the middle of
- building: DisplayTop parser fix, task listener in the stream helper, hold, tablet side.


## State 2026-12-28 22:15Z (built, being tried)
- DONE in code (branch claude/runapp-pause-r74): DisplayTop fix + owner(); /screen/top; HeldApp + HoldRules (phone keeps the display, "&keep=600", X-Caps hold/kept);
  ScreenEncoder "h N"/"r ..." lines and notes HELD/RESUMED_*; BuiltInVideo.hold/resume; AppStream pause card, Pause button, return goes on by itself, save/restore through
  MainActivity.onSaveInstanceState; TouchLineRules (quiet touch line) in AppStream and ScreenTab; CtlChannel.whenLost; tests HoldRulesTest, TouchLineRulesTest,
  DisplayTopTest (real Android 17 dumps), preview RunAppPausePreviewTest. TopWatch (ITaskStackListener) idea DROPPED: asking /screen/top when the drawer opens is enough.
- Check branch claude/runapp-pause-r74-check: check/hold.py PART (basic|over|mixed|switches) on the Android 17 emulator, judged; run 52395853604 is the first one.
- NEXT: read that run, fix, tablet emulator (Android 10) with the real AppStream against the phone emulator, old/new version mixes, battery/CPU numbers old vs new,
  full tools/test.sh, HANDOFF.md + docs, one fresh reviewer, docs/PRERELEASE_REVIEW, release.

## CI run 52395853604 (hold.py on simulated phone, Android 17), read 2026-12-28 22:50Z
- mixed: all ok. basic: all ok but "a key reaches it (Back)" (test's own fault or a true fault: now split into touch/key before and after the wait). over: ok but the phone stayed "Awake" up to one screen timeout after the hold: the app display's own power group (mWakefulness=1) stays awake -> FIXED: DisplayAwake.sleep() (goToSleepWithDisplayId, only when displayGroupId > 0), called on hold.
- switches: 2 "fails" are the test's: /screen/top answers "" while an app is still starting (fine: tablet keeps what it has); lab.hop case landed in the wrong task. Test changed.
- helper memory while waiting ~50 MB PSS, 0 CPU, no wake lock.
- OPEN: app opened by its icon ON THE PHONE while it waits: must come up on the phone (am start without a display stays on the waiting display).

## 2026-12-28 23:45Z state
- The one fresh reviewer is DONE (docs/PRERELEASE_REVIEW_v0.2.367.md: 2 Medium, 8 Low, all fixed in 5aaf..; do not start another one).
- Pair run 52406145908 (code before the fixes): old/old reproduces the user's report exactly (every switch "already open on the phone's own screen", Last app says "No other app was shown yet"); new/new "use" 35 of 35 ok (12 s and 50 s away, Pause/Continue, tablet dark 45 s, LinkMeter killed on the tablet, hotspot held 14 s and gone 20 s: same screen, code still typed); new phone + old tablet ok; old phone + new tablet not run (the emulator's launcher hung: dialog; now hidden).
- "switch" new/new: 1 fail: after lab.one opened lab.two by itself the drawer said "Lab Slow (shown now)". OPEN: run 52408106686 prints the dump.
- cost.py: same processor time and memory as 0.2.365, a switch answers in 0.17 s instead of 1.15 s.
- OPEN: a start or a return on a phone asleep longer than its lock delay (5 s) takes 7 to 9 s instead of 1.3; seen with both a new start and a waiting app; run 52408363711 (dark.py) prints the timeline, old and new.
- check/png.sh idea: pictures are printed as base64 in the log (artifacts cannot be downloaded from the sandbox): /home/claude/notes/png.sh LOG.

## 2026-12-29 00:05Z state
- The 7 to 9 s return on a sleeping phone was the TEST'S own fault: its stand-in for Shizuku never told the app that a finished command had ended, so AppDark.panelOnLocked waited its whole 6 s. Fixed in check/shell_priv.py (a reader of its own). Real Shizuku says it at once.
- But found on the way, a REAL fault of the pause: Android kept the waiting app's display as the one in use, so `input keyevent 0` hung 30 s ("Waiting because no window has focus but ActivityRecord{lab.one}"), and Android could have taken the waiting app for one that hangs. FIXED: ScreenEncoder.focusOn (IActivityTaskManager.focusTopTask(0) when the wait begins, the app's display when it is shown again).
- "Lab Slow (shown now)" was RIGHT: the test app had crashed while opening another one, and the tablet followed what was really in front. Test app fixed.
- Runs to read: 52411613647 (hold, pair, cost; harness still with the 6 s), then the newest one (same, harness fixed). If both are clean: full tools/test.sh, HANDOFF.md, plain tools/checkpoint.sh (release), check the APK.

## 2026-12-29 00:45Z state
- Run 52412954183 (code = 0f35e1b, harness fixed): hold basic/over/switches, pair switch/mix/mix2 all pass. Two things left:
  1. pair "use": after "14 s without a word" (hotspot silent, then every held request arrives at once) the app was opened NEW (code lost, toast "was no longer waiting"). It had passed in two runs before. New check part "drops" (check/pair.py, 3 copies, 14 drops each, prints every request through the air and the phone's words on a failure).
  2. hold "mixed": the home screen's app list does not open by a swipe while an app waits (icon not found, 3 runs in a row; passed once with a shorter swipe). New check/touch.py: does the phone's own screen take touches while an app waits? MUST be known before a release.
- want.txt = "drops touch", run 52415265559.
- Full tools/test.sh passed (0) on 0f35e1b's code (PacketCutterTest has one timing check that can fail on a busy machine; untouched by this round).

## 2026-12-29 01:40Z state
- touch.py: the phone's own screen takes touches while an app waits (0.03 s); its icon opens it on the phone. The swipe that opens the app list fails on the simulated home screen with or without LinkMeter: the harness's own (search in hold.py made longer).
- The one lost app (pair "use", run 52412954183, first picture 7.0 s after the drop ended) did not come back in 42 drops, 36 kills+drops and 5 whole "use" rounds. By the time it is either hold() giving up after its 5 s, or the first picture missing for 6 s after "r". many.py (6 seeds x 17 min, run after 01:40Z) looks for both with the phone's own notes (tag lmnote).
- If it shows: fix; if not: make both cases survivable anyway (a late HELD is still taken; no first picture with the app there: hold and show once more before the app is opened new).

## 2026-12-29 02:00Z state
- FOUND the lost app (many.py, about 1 in 60 quick returns): resume is answered, but the encoder gives no picture for 6 s when the app stands still (nothing draws again after the new surface), so Screen.showAgain gave up and the app was opened new. FIX in ScreenEncoder: no picture 0.9 s after "r" -> a new encoder surface (again after 1.8 s more). Being proven by many.py (6 seeds x 12 min); its line "about N new surfaces" says how often the fix was used, "lost" must be 0.

## 2026-12-29 02:25Z state
- The new-surface fix was NOT enough (4 of 1334, then 8 of 1757 lost). REAL cause, seen in every one of the 8 (dumpsys while no picture): SurfaceFlinger "powerMode=Off, isEnabled=false" for LinkMeter's display while DisplayManager, power and window manager all say ON/awake: the tablet was back before DisplayPowerController[2] had switched the display off ("Blocking screen off" then at once "Blocking screen on"), so no "Requesting power mode ... to 2" was ever sent.
- Fix now (branch): 1.2 s without a picture after a return -> the display is put to sleep, 0.5 s (second time 1.5 s), woken again: DisplayManager then sends off and on. Phone sends "p 0"/"p 1" around opening an app there, so an app that starts slowly is not disturbed.
- Two check runs on f07eb97's code: "many" (8 seeds, must show 0 lost and some "off and on"), and "hold pair cost".
- Then: ptest.sh, previews, HANDOFF.md, plain checkpoint = release.

## 2026-12-29 02:40Z state
- PROVEN: many.py on the off-and-on fix: 1795 returns on 8 simulated phones, 0 lost; 6 of them needed the fix (picture after 2.2 to 2.5 s instead of never). hold basic/mixed/switches, pair use/switch/over/mix/mix2 and cost pass on the same code.
- hold "over" had one fail "the app's screen was closed" (the message "destroyed" had not come 1.5 s after the time was over; the app did open anew right after). Run 52433799765 looks 3 times how long it takes.
- After that: HANDOFF.md, plain checkpoint = release v0.2.367.

## 2026-12-29 02:55Z state
- "the app's screen was closed" is right: Android's own list has it gone; the lab app is only FROZEN in the background and hears of it later (check now asks Android's list).
- The off-and-on could also hit a return to a SLEEPING phone, whose display Android is still switching on (3.7 s instead of 2.7): the 1.2 s now count only while Display.getState() is ON (ScreenEncoder). check/sleepy.py: run 52435200247 before, 52435219552 after that trim. If the after is not slower than about 2.7 s: many.py once more (its proof must hold with the trim), then release v0.2.367.

## 2026-12-29 03:05Z state
- Final code proven: many.py again 1795 returns, 0 lost; hold basic/over/mixed/switches pass; tools/test.sh passes; return to a sleeping phone about 3 s.
- NOW: plain checkpoint = release v0.2.367 (build.yml run 367). Then check the APK (signature, version, permissions) and close the round in HANDOFF.md.

## 2026-12-29 03:15Z state
- RELEASED v0.2.367 (run 367 green, main = 6fab995). Published APK: same certificate 78857f0b..., same permissions, same manifest but the version. The end-of-wait check passes 3 of 3 with Android's own list. Left: the install-over check on two simulated devices, the closing docs save, the report.

## 2026-12-29 03:20Z state
- ALL DONE. The published v0.2.367 installs over v0.2.365 and starts without a crash on Android 17 and Android 10 (simulated). Main = 6bea7bc (docs). Nothing open but the user's look on the real phone and tablet.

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

## Ideas
- Start failures: retry quietly in the background, tell only when touch really stays away; error stays for a true failure.
- Truth about the shown app from the phone after each switch / when the drawer opens / on Close / Last app; the chip of the "shown now" app must reopen it.
- Pause: phone keeps the display + app alive (no encoder, no video, no sound, no touch), closes by itself after N minutes on the PHONE's clock.
- Test rig: branch *-r74-check with Android 17 phone emulator (check/shell_priv.py, warp_phone.py of branch hotspot-warp-r72-check) and tablet emulator.

## Done
- (start) branch made, no other branch has unmerged LinkMeter work newer than main.

## In the middle of
- causes found by reading (above); next: read the last files, then reproduce on emulators, then design.

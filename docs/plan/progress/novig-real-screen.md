# novig-real-screen (round 26), session branch claude/high-effort-task-44c3uv

THE USER SAID: Run app (app sharing) made Novig reject the phone's geolocation (spoofing / remote detection). The regular phone-screen
control from the tablet did NOT. "Make novig always open on the phone using the phone screen, nothing that could trigger spoofing or remote
detection, but other apps keep using Run app."

CAUSE (read, not proven on a device): Run app puts the app on a PUBLIC virtual display named "LinkMeter" (`ScreenEncoder.newDisplay`,
DisplayManager.createVirtualDisplay, TRUSTED/OWN_DISPLAY_GROUP flags): the app runs ON a non-default display that Android lists to it. It also
changes the phone's system font_scale (default "as on this tablet"), maybe density, location, panel off, REMOTE_SUBMIX audio capture.
Even the built-in MIRROR engine makes a DisplayManager virtual display ("LinkMeter", PUBLIC|AUTO_MIRROR); only the old `screenrecord` path
registers no display with Android.

PLAN: apps whose package/label contains a word of a user list (default "novig") are "real screen apps":
- tablet `AppStream` (flag `real`): asks `/screen/video?launch=<pkg>&eng=0...` (the Screen tab's own request + launch), touch over `/screen/ctl`
  WITHOUT app=1 (display 0), sound off until the Sound button, no density/font/panel/black options, no toast.
- phone `Screen.video`: `launch` -> wake, unlock (saved PIN), loc session only, `am start -n` on the phone's own display
  (`Menus.openOnScreen`), NEVER the built-in engine (screenrecord = no DisplayManager display); screen kept awake by the dim lock.
- pure `RealScreenRules` + `RealScreenRulesTest` (tools/test.sh); Options text field "Apps that stay on the phone's own screen" (default novig); picker marks them.
- docs: HANDOFF round 26, docs/APP_REFERENCE.md.

STATUS: (update below)
- [ ] RealScreenRules + test
- [ ] Menus.openOnScreen, Screen.video launch
- [ ] ScreenPrefs + AdvancedPanel + AppStream
- [ ] docs + tools/test.sh + assembleRelease + plain checkpoint

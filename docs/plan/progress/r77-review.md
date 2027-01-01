# Round 77 review (fresh reviewer, copy /home/claude/lmreview at 5c92bf5, diff against 168bc75)

State: DONE. No High, one Medium, seven Low, four things to know. No code was changed by the reviewer.

## FINDINGS (each read in the code)
1. MEDIUM - Screen.java 1662-1666: the phone's panel may stay dark while one of these apps is used in the Screen tab. AppDark.restore runs only when the request has panel=1 (the Screen tab's own option,
   off by default). But Run app switches the panel off by default (ScreenPrefs.appPanelOff 321 = true, AppStream 958) and after Run app was left AppDark keeps it off for as long as the tablet is in use
   (PANEL_CHECK 133-138). Steps: Screen tab, Run app with any ordinary app, Back (not Close app), open Kalshi on the shared screen. ?launch= calls AppDark.restore always (1320), and
   docs/APP_REFERENCE.md names "panel off" as not wanted beside these apps ("alters the display power; unproven"). Nothing breaks, an app cannot read it. Repair: else { AppDark.restore(c); } (returns at once
   when nothing is held).
2. LOW - Menus.openOnScreen 65: Polymarket, ProphetX and Kalshi move from openOnDisplay (MAIN + LAUNCHER, round 44 K1: an open app comes forward as it was) to openOnScreen (bare am start -n). Android 17
   (ActivityStarter.complyActivityFlags, Task.isSameIntentFilter): an app opened by hand before and then by a bare -n gets a NEW copy of its first screen on top, unless that screen is singleTop/singleTask. Each
   reconnect of Run app starts it again. Not known for the three apps (no APK here); React Native and Flutter apps are not touched by it. Repair: the same -a MAIN -c LAUNCHER as openOnDisplay.
3. LOW - FrontWatch.GONE_MS 27 = 4 s, its comment says "a sign-in page or a look at another app is no leaving": reading a code in the mail app takes longer, so LinkMeter's display comes back in the middle of a
   sign-in, with two short stops. Repair: a longer time (30 s?) or another comment.
4. LOW - AdvancedPanel 279-281: a changed word does not set dirtyVideo; the video goes on under the options with the old list: "Applies the next time an app is opened" is not true in the Screen tab.
5. LOW - AppDrawer.model 205 (tablet, main thread, at least twice per opening of the drawer): the list is read again for every app, 4 words now, 1 before (5 regular expressions an app, 2 before). 150 apps, Java
   interpreter on this server: 6.8 -> 17 ms. Repair: read the words once before the loop.
6. LOW - OwnScreen.Watch.run 69-70: HeldApp.end before the look at closed; and also when the recorder only began because of the 10 s memory and no such app is in front: a waiting app is closed for nothing.
7. LOW - ScreenEncoder 170-171: vd.release() without the try/catch of the two others; Android throws for a display already let go at exactly that moment, and that counts as a failed engine for a minute.
8. LOW, leave it - Screen.serve 169-172: the 60 Hz option (on by default) still changes the phone's refresh setting then; MirrorRate says "never" for such apps. Old behaviour; switching it back and forth is worse.

## TO KNOW
A. The Screen tab's mirror display was never readable for other apps on Android 14 and 17: DisplayManager.createVirtualDisplay(name,w,h,displayIdToMirror,surface) uses flags 16 (no PUBLIC), so VirtualDisplayDevice
   sets FLAG_PRIVATE and DisplayInfo.hasAccess hides it. Only the second way (PUBLIC) and Run app's own display are listed. So the moments in which it still exists do no harm; the change still does what was asked.
B. Simulated runs of 5c92bf5: "the app finds no display of LinkMeter's when it starts" cannot fail with the released version either (A). own (more): the 14 "wrong" are the turns that began inside the 10 s memory
   (the test expects the usual engine); then the script stopped with an IndexError for the same reason, so "no files pile up" and "LinkMeter is killed while it watches" NEVER RAN. Repair of the test: wait 11 s first.
C. Not covered, old behaviour, said in APP_REFERENCE: a link tapped inside Run app (a sign-in link in the mail app) opens one of the four on LinkMeter's display. The user should be told.
D. The automatic location switch of Run app is for Novig and Kalshi only (AppStream 200). Not asked for.

## CHECKED AND RIGHT
- ownCame against the display being made (volatile both ways), against the picture loop, EOS, the note packet, a second release; reader -> queue.close -> ownScreen; awaitFirst; H.265; old failure counters.
- OwnScreen count and time, LIVE_MIRROR, no endless back and forth (both sides use the same look), watcher ends with its video, spawn against close.
- FrontWatch on Android 14 and 17 (javap): calls, fields, order of the tasks; shell has MANAGE_ACTIVITY_TASKS and REAL_GET_TASKS (AOSP Shell manifest); unread transactions close their files (Parcel.cpp).
- LinkMeter killed: Shizuku's server destroys the helper (RemoteProcessHolder.linkToDeath); Shizuku killed: the helper's input ends. screenrecord makes no display that DisplayManager knows.
- List: limits, old lists, empty list, only [a-z0-9,] reaches the shell; request line at most about 4000 of 8192 bytes. Mixed versions (code, and the writer's pair runs). R8: nothing of ours is looked up by name.
- Type check exit 0; RealScreenRulesTest 152 checks ok. Cost run: first picture 0.29 s both, helper and Android's own process the same.

## NOT CHECKED
- A real phone or tablet, the four real apps, the real Shizuku (the simulated phone replaces it), the tablet's real speed.

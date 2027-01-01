# Round 77 review (fresh reviewer, copy /home/claude/lmreview at 5c92bf5, diff against 168bc75)

State: IN PROGRESS. How to resume: read this file, then go on with "STILL TO CHECK".

## FINDINGS SO FAR (each read in the code; ratings may still change)
1. MEDIUM (purpose of the change) - Screen.java 1662-1666: with such an app in front the phone's panel is only switched on again when the request has panel=1 (the Screen tab's
   own option, off by default). Run app's "panel off" is ON by default (ScreenPrefs.appPanelOff) and AppDark keeps the panel off for up to 10 minutes after Run app was left
   while the tablet is in use (PANEL_GRACE_MS). So: Run app with any app, back to the Screen tab, open Kalshi there: the phone's panel stays dark. ?launch= (Novig from Run app)
   calls AppDark.restore always (1320). Repair: drop the condition (else { AppDark.restore(c); }): it returns at once when nothing is held.
2. MEDIUM or LOW - FrontWatch.GONE_MS = 4000: its own comment says "a sign-in page or a look at another app is no leaving", but 4 s is over long before a code is read in the
   mail app: LinkMeter's display is made again beside the betting app that waits at its sign-in, and is still there for a moment when the app comes back. Two short stops each time.
   Novig from Run app stays with the recorder all the time. Repair: a longer time (30-60 s).
3. LOW - Screen tab at 60 Hz (mirror60, ON by default): MirrorRate.begin in serve() still changes the phone's refresh setting while such an app is in front; the class says "never for
   an app kept on the phone's own screen". Not seen as screen sharing by an app. Old behaviour, not a regression.
4. LOW - OwnScreen.Watch.run line 67-77: HeldApp.end() runs 1.5 s after the start even when this video was closed meanwhile (closed is only looked at after it).
5. LOW - ScreenEncoder 170-173: vd.release() without try/catch (the two others have one); DisplayManagerService.releaseVirtualDisplay(null) throws when the two releases meet
   exactly; then "ERR NullPointerException" counts as a failed engine for a minute. Needs a coincidence of nanoseconds.

## CHECKED AND RIGHT
- ScreenEncoder.ownCame against the display being made: both fields volatile, mirrorShown written before ownInFront is read and the other way round: released by at least one of them.
- Note packet: only the picture loop writes the pipe; -6 is no "waiting" note; reader sets ownScreen before queue.close.
- Android 14 and 17 (javap): registerTaskStackListener, ITaskStackListener$Stub.asInterface, TaskInfo.displayId / isVisible (public) are all there; needs MANAGE_ACTIVITY_TASKS and REAL_GET_TASKS.
  A plain Binder becomes a remote listener (Stub.Proxy is no Binder), oneway. Order of getTasks: focused and visible first, then the other visible ones, then the rest: "top" is right.
- Request line: limit 8192 bytes, the list can take at most about 4000.

## STILL TO CHECK
- AppDrawer.model on the tablet's main thread reads the words of the list for every app (4 words now, 1 before): measure.
- PhoneTidy, mixed versions, words on the screen, R8, type check, rule test, writer's simulated runs.

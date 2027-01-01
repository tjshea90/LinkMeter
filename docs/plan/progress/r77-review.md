# Round 77 review (fresh reviewer, copy /home/claude/lmreview at 5c92bf5, diff against 168bc75)

State: IN PROGRESS. How to resume: read this file, then go on with "STILL TO CHECK".

## FINDINGS SO FAR (each read in the code; ratings may still change)
1. MEDIUM (parity with Novig from Run app; nothing breaks) - Screen.java 1662-1666: with such an app in front the phone's panel is only switched on again when the request has panel=1 (the
   Screen tab's own option, off by default). Run app's "panel off" is ON by default (ScreenPrefs 321) and AppDark keeps the panel off for up to 10 minutes after Run app was left while the
   tablet is in use (PANEL_CHECK 133-138). So: Run app with any app, back to the Screen tab (not by Close app), open Kalshi there: the phone's panel stays dark. ?launch= calls
   AppDark.restore always (1320). Repair: drop the condition: else { AppDark.restore(c); }. It returns at once when nothing is held.
2. LOW-MEDIUM - FrontWatch.GONE_MS = 4000 (line 27-28): "a sign-in page or a look at another app is no leaving" is not true at 4 s: reading a code in the mail app takes longer. LinkMeter's display is
   then made beside the betting app that waits in the middle of its sign-in, and two short stops come with it. Novig from Run app stays with the recorder all the time. Repair: a longer time.
3. LOW - AdvancedPanel 279-281: a word typed there does not set dirtyVideo, so the video that runs under the options keeps the old list: "Applies the next time an app is opened" is not true for
   the Screen tab until its next video. Only for the user's own words. Repair: dirtyVideo = true when prefs.realScreenWords() really changed.
4. LOW - AppDrawer.model 205 (tablet, main thread, every opening of the drawer, twice): RealScreenRules.stays reads the list again for every app: 1 word before, 4 now: 2 regular expressions an
   app before, 5 now (150 apps: 300 -> 750). Estimate for the tablet: some tens of ms more. Repair: read the words once before the loop.
5. LOW - OwnScreen.Watch.run 67-77: HeldApp.end() runs 1.5 s after the start without a look at closed, and also when the recorder only began because of the 10 s memory (OwnScreen.now).
6. LOW - ScreenEncoder 170-173: vd.release() without try/catch (the two others have one); releaseVirtualDisplay(null) throws in Android when the two releases meet exactly.
7. LOW, leave it - the 60 Hz option (ON by default) still changes the phone's refresh setting while such an app is in front (serve() 169-172); MirrorRate says "never" for such apps.
8. TO TELL THE USER - a link tapped inside Run app (a sign-in link in the mail app) that opens one of the four still opens it on LinkMeter's display. Said in APP_REFERENCE, old behaviour.

## CHECKED AND RIGHT
- ScreenEncoder.ownCame against the display being made: both fields volatile, mirrorShown written before ownInFront is read and the other way round: released by at least one of them.
- Note packet: only the picture loop writes the pipe; -6 is no "waiting" note; reader sets ownScreen before queue.close.
- Android 14 and 17 (javap): registerTaskStackListener, ITaskStackListener$Stub.asInterface, TaskInfo.displayId / isVisible (public) are all there; needs MANAGE_ACTIVITY_TASKS and REAL_GET_TASKS.
  A plain Binder becomes a remote listener (Stub.Proxy is no Binder), oneway. Order of getTasks: focused and visible first, then the other visible ones, then the rest: "top" is right.
- Request line: limit 8192 bytes, the list can take at most about 4000.
- Type check exit 0, RealScreenRulesTest 152 checks ok. Writer's simulated Android 17 runs for 5c92bf5: own (basic) 113 checks, 0 failed, listener accepted for uid 2000 (0 looks by the clock).

## STILL TO CHECK
- PhoneTidy, rest of the simulated runs (more, cost, use), docs that still say the old default.

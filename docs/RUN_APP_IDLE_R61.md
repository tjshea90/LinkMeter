# Round 61: an idle app in Run app stays visible, and Close app switches the phone's screen off

THE USER SAID (Tj, 2026-12-22): "For linkmeter app, sometimes if I leave an app idle for a few moments such as claude duet, the screen turns
black and I have to reopen the app. Also, make it so when I close an app in the run app feature, It closes the app and also turns off the
screen of both the phone and the screen sharing inside linkmeter. When I press close app, I'm done using the phone screen and app so it
should turn off."

NOT RUN ON A DEVICE. The cause below was read in Android's own code (Android 14, 15 and 16 sources, and the compiled framework of Android 17
taken apart), not seen on the phone.

## A. The black screen: cause

- Run app gives the app a display of its own (`ScreenEncoder.newDisplay`), and that display has a sleep of its own: Android puts it in its own
  display group, and every group has its own screen timeout, counted from the last touch IN THAT GROUP.
- LinkMeter keeps screens on with a wake lock made the ordinary way (`StreamGuard.holdScreen`, `newWakeLock(level, tag)`). Up to Android 15 such
  a lock held every group. From Android 16 (behind a flag) and always on Android 17 it holds only the display of the app that made it: the
  phone's own screen. The phone was updated to Android 17, so the app's display was no longer held.
- So one screen timeout after the last touch (2 minutes when the Screen tab had raised it, else the phone's own setting) the app's display
  fell asleep: black. Android also throws away touches on a sleeping display, so nothing but opening the app again helped. A video app asks
  for its own display to stay on, so it never showed there; a chat waiting for an answer does not.
- scrcpy had the same report (issue 6787, "Virtual displays go black after being idle") and answered it with `--keep-active`.

## A. The fix

- The helper that owns the display now holds a lock for exactly THAT display (`DisplayAwake`, the hidden `newWakeLock(level, tag, displayId)`
  Android's own window manager uses). It ends with the helper process, and the helper ends with the video: nothing to let go of, nothing left
  behind when the tablet goes away.
- `DisplayAwakeRules` (pure, tested): on a still picture the helper looks every 4 s whether the display is awake (one question to Android, no
  shell command, no new thread; nothing at all while pictures are moving). Found asleep while the phone itself is awake, it is woken, and
  from then on also told "in use" every 4 s, scrcpy's way. The same telling is the whole method if the phone refuses the lock. A phone that
  was put to sleep on purpose is left alone. At most 20 wakes per video.
- Said in the app: Information box "display kept awake without a lock" (only when refused); Probe, "Last videos": "display woken 3x".
- Battery: the display was already meant to be on all the time a Run app video runs (that is what the old lock was for); the phone's own
  screen is held exactly as before. Novig and the other apps that stay on the phone's own screen have no display of their own and are not
  touched.

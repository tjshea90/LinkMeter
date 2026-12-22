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
- FIXED AFTER v0.2.333: the lock was only written to a static field. R8 removes a field that is never read (seen by taking the released APK
  apart), so nothing held the lock object, and Android lets go of a lock whose object is garbage collected. The app's display could then
  still fall asleep once, until the look below woke it (about 4 s), and the "in use" signals kept it awake from there. Now the video loop's end
  reads and releases it (`DisplayAwake.stop`), so it stays held for as long as the video runs.
- `DisplayAwakeRules` (pure, tested): on a still picture the helper looks every 4 s whether the display is awake (one question to Android, no
  shell command, no new thread; nothing at all while pictures are moving). Found asleep while the phone itself is awake, it is woken, and
  from then on also told "in use" every 4 s, scrcpy's way. The same telling is the whole method if the phone refuses the lock. A phone that
  was put to sleep on purpose is left alone. At most 20 wakes per video.
- Said in the app: Information box "display kept awake without a lock" (only when refused); Probe, "Last videos": "display woken 3x".
- Battery: the display was already meant to be on all the time a Run app video runs (that is what the old lock was for); the phone's own
  screen is held exactly as before. Novig and the other apps that stay on the phone's own screen have no display of their own and are not
  touched.

## B. Close app

- Before: Close app closed the app on the phone; the phone's screen was only switched off when the tablet had woken it for the app (and the
  option "Turn the phone's screen off when I leave" was on), and the Screen tab started its picture of the phone again at once.
- Now (`AppStream.end`, `PhonePower.sleepAfterApp`): Close app always does three things: closes the app on the phone, ends the picture, and
  sends the phone the Sleep button's own order, whoever woke the phone.
- The Screen tab stays off after it (`ScreenTab.sharingOff`): black, "Screen sharing is off. Tap Wake to see the phone again.", no video, no
  pictures, no questions to the phone every 3 s, the phone's own timeout and brightness put back, and the tablet no longer held awake. It
  comes back with Wake, a tap on the black picture (the option for that is on by default), another app, or when the tab is opened again
  (opening the tab never wakes the phone).
- IF CLOSING THE APP FAILS: the phone's screen and the sharing go off all the same, and a message says the app could not be closed. If the
  phone's screen does not go off (no link: tried over the hotspot, then Bluetooth), a message says so.
- "Another app" (Home, Recents, Last app, the list of an app on the phone's own screen) is not Close app: the phone stays awake for the next one.
  A window that ends in another way (the tablet away for half a minute) keeps its old rule.
- Fast Wi-Fi, texts, calls: the Sleep is the same order the Sleep button has always sent; the hotspot, the Fast Wi-Fi relay, texts and calls run
  in the phone's foreground service with the screen off, as with Sleep. Nothing about them was changed.
- Also from the Texts tab's "Messages app" (the same window and button). The Texts tab itself goes on as before.
- The phone's text size, keyboard and animations go back 5 s after the app's video ends, as before; the phone's processor is now kept awake for
  that moment (`AppSession.end`), since the phone goes to sleep at the same time.
- `turningOff`: an app picked in the second or two before that Sleep has landed counts as one the phone was woken for (so Cancel puts it back to sleep).

## Check on the devices (nobody has yet)

Install on BOTH: the black screen is fixed on the phone, Close app on the tablet.
1. Tablet: Run app, open Claude Duet, touch nothing for 5 minutes: still visible, and the first touch works.
2. Close app: the phone's screen goes dark within a few seconds, the tablet's Screen tab is black with "Screen sharing is off".
3. Wake: the phone's picture comes back. Do 2 once more with the phone already awake and in the hand before Run app.
4. With Fast Wi-Fi on, after Close app: a page still loads on the tablet; a text still arrives.
If an app still goes black: tablet, Phone tab > More > "Probe phone", the lines under "Last videos" (does one say "display woken"?).

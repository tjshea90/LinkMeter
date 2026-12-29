# Round 74: Run app's false errors, switching between apps, and an app that waits

THE USER SAID (Tj, 2026-12-28): "For Linkmeter app, it works well, but a lot of time I get errors when screen or app sharing first starts, such
as an error that the touch doesn't work or that app is already started, but the apps open and work fine anyway, so it d send the error is wrong.
Also when I try to switch between apps, linkmeter thinks a different app is open on screen than the app which is actually open, which makes me not
able to actually switch apps. Finally, I need a way to keep the app open at certain screens and waiting temporarily even if I switch tabs on my
tablet. For example, if I open an app which needs email verification code, then switch tabs on my tablet to check the outlook email app for the
verification, then go back to linkmeter, the app has closed and I can't enter my verification code. Figure out a way I can temporarily pause apps
on screen exactly as they are for this reason, but it must have safeguards that it automatically closes after some time so that it doesn't waste
the phone or tablet battery if I forget to close the app"

## 1. "That app is already open", and the wrong app taken as shown: one cause

Proof: released v0.2.365 on a simulated Android 17 phone (branch `claude/runapp-pause-r74-check`, `check/causes.py`). EVERY switch to an app that
had opened fine was answered after 1.0 to 1.4 s with "That app opened on the phone's own screen (it was already open there). Close it on the phone,
then try again."

`DisplayTop` reads `dumpsys activity activities` to see where the app came up. That text has one block per display, and after ALL blocks one last
line about the whole phone, "  ResumedActivity: ..." (two spaces). Android 17 prints the display made last first and the phone's own screen last,
so the last line, which names the app just opened on the tablet's display, was counted as the phone's own screen. Because the switch "failed", the
tablet went on taking the OLD app as shown; and its drawer's "(shown now)" entry only closed the drawer. So there was no way to that app any more.

Now: the last line is left out (by its two spaces; Android 10 and 11's shapes are in the test). An app really on the phone's own screen gets 3 s
(was 1) to come over before it is an error, one that does not come up at all 6 s (was 4).

Second cause of the same thing: an app opens ANOTHER app by itself (a link), and nothing told the tablet. `GET /screen/top` answers which app is in
front on the shown display: the app whose task it is (`DisplayTop.owner`), as in Android's list of recent apps. The tablet asks when it matters (the
drawer opens, Last app, Recents), never on a clock, and follows the answer. X-Caps `top` on the touch line says the phone can. A tap on "(shown
now)" only closes the drawer once the phone has confirmed it; else it brings that app to the front.

## 2. "Touch is not available"

The very first failed try of the touch line was shown at once, and the next try came only with the next touch. At a start the phone wakes, unlocks
and starts three helpers at the same moment, and gave the touch helper 10 s before it ENDED it and began from nothing. Now (`TouchLineRules`, used by
Run app and the Screen tab): quiet tries by itself after 0.5, 1, 2, 3, 5, 10, 20, 30 s, then only on a touch; said once per outage when 4 tries over
6 s (or 15 s of slow ones) failed while the picture is there; the phone waits 17 s for its helper (the tablet waits 20). A line that ends by itself
is brought back at once (`CtlChannel.whenLost`), not at the next touch. True failures are still said, with the phone's reason.

## 3. An app that waits (the pause)

What killed the app: it lives on a display that the video's shell helper made; the helper ended with the picture, and the picture ended the moment the
tablet's window went out of sight (or the Wi-Fi dropped). Android then destroys the screens of the apps on it.

Now the picture ends and the display stays:

| Who | What |
|---|---|
| tablet, `AppStream` | asks for the video with `&keep=600`. Leaving Run app for another app, the tablet's screen going off, a lost hotspot: nothing to press. **Pause** in the side panel does the same by hand. |
| phone, `Screen.waitOrClose` | when the picture ends and Close app was not pressed: hands the helper to `HeldApp` |
| helper, `ScreenEncoder` | line `h SECONDS`: display without a surface, encoder and display lock let go, note `HELD`. Android switches such a display off and STOPS the app, as when a phone's screen goes off. Line `r KBPS FPS CODEC VBR`: a new encoder on the same display, the display woken, note `RESUMED_*`. |
| phone, `HeldApp` | keeps at most one; an exact alarm at the end of the time (it wakes a sleeping phone once), and the helper's own clock a minute later should LinkMeter be gone |

- **Coming back:** by itself, no tap, within the 10 minutes (`HoldRules.KEEP_S`; mail codes last about that long). After that the window says the app
  was closed and offers to open it again. X-Caps on the video: `hold` (this phone can), `kept` (this is the app that waited). An app that ended
  meanwhile (or that Android removed) is opened new, and said.
- **What ends the wait:** the time; Close app (`/screen/appclose?...&end=1`, also when it arrives together with the picture's end); an app that must
  have the phone's own screen (Novig: no display of ours may exist then); the phone put to rest, Hotspot off, Standby, the service stopped
  (`StreamGuard.releaseAll`); another app started from the list; LinkMeter or Shizuku ending. NOT the phone or the tablet being locked or asleep.
- **What runs while it waits:** nothing. No wake lock, no encoder, no sound, no touch line; the phone's text size, keyboard and so on are put back 5 s
  after the picture as ever (the stopped app does not notice: Android tells it only when it is shown, and they are set again before that).
- **The phone's keys:** Android gives the keys to the display used last. An app that waits on a dark display kept them: a key (also LinkMeter's own wake
  key) then waited up to 30 s for a window that could not come, a return to a sleeping phone took 8 s, and Android may take the waiting app for one that
  hangs. So the helper gives the role back to the phone's own screen (`focusTopTask(0)`) when the wait begins, and to the app's display when it is shown.
- **A very quick return:** Android needs a moment to switch the waiting display off (8 ms, 0.3 s and more on a busy phone). A tablet that is back before that
  got no picture at all (one quick return in 150 on the simulated phone): Android 17 took the display for one that had been on all the time and never told its
  picture maker to switch it on (`dumpsys SurfaceFlinger`: "powerMode=Off" for LinkMeter's display while power, display and window manager say ON), and after
  6 s the app was opened anew, its code lost. So an app that is shown again and gives no picture for 1.2 s has its display put to sleep for 0.5 s (the second
  time 1.5 s) and woken: then both agree. Not while an app is being opened there (line `p 0`, then `p 1`). A new surface does NOT help (tried).
- **The app is not force-stopped when the time is over:** its screens close; a messaging app must still get its messages.
- **The tablet's LinkMeter ended by Android meanwhile** (2 GB tablet): `MainActivity.onSaveInstanceState` keeps which app it was; the window comes back.
- **A dropped hotspot:** the tablet's next picture request takes the display over from the old one, so an app no longer starts again after a drop.
- **The app opened on the phone by hand meanwhile** (its icon, a notification): it comes up on the phone's own screen, as Android moves it there; the return
  opens it on the tablet again and says that it was no longer waiting.
- **Turned tablet, a few pixels more or less:** the app keeps its display as it is (`HoldRules.fits`); another "App size" or picture size chosen
  in the options starts it new.
- **Older LinkMeter on one side:** nothing is kept, everything as before (the tablet's Pause button says that the phone needs the newest LinkMeter).
- Apps on the phone's own screen (Novig) are not touched by any of this: they stay open there, as before; the window goes on by itself too.

## Where it is tested
`tools/test`: `DisplayTopTest` (the real lines of Android 17), `HoldRulesTest`, `TouchLineRulesTest`. Preview checks: `RunAppPausePreviewTest`.
Simulated devices (branch `claude/runapp-pause-r74-check`, never merged): `check/hold.py` (phone, Android 17), `check/pair.py` (phone and tablet
together, with a hotspot that can drop), `check/many.py` (left and shown again hundreds of times, on a quiet and a busy phone), `check/touch.py` (the
phone's own screen while an app waits), `check/cost.py` (against v0.2.365). Not testable there: Samsung's own changes to Android 17, Shizuku itself, the A15's encoder.

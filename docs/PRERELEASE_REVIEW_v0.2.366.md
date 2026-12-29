# Pre-release review of round 74 (one fresh-context reviewer, 2026-12-28, diff `origin/main..fc193ef`)

No High, 2 Medium, 8 Low. Each was read again in the code before it was fixed. State of each: see "Now" (kept true while the fixes are made).

| # | Severity | Finding | Now |
|---|---|---|---|
| 1 | Medium | `BuiltInVideo`: a reader that was given up (`awaitFirst` after `gone`, or the pump's reader) could swallow the helper's "picture again" note; the waiting app was then closed and opened new. Seen once on the simulated phone in 14 very quick returns, reproduced on a desktop JVM | FIXED: only the newest wait may read (`readTurn`), a note is kept whoever reads it, the pump's reader stops once its video is over; 4600 rounds with a stand-in helper, none lost |
| 2 | Medium | `AppStream.cameBack` on ACTION_SCREEN_ON: on a tablet without a lock screen a charger plugged in or a bumped key lit both devices until somebody acted | FIXED: after the tablet's screen went off its keep-on flag comes back only with the first touch, or when a lock screen was opened (`nobodyYet`; preview test `nobodyIsThere`) |
| 3 | Low | the time could run out during the few seconds of the return | FIXED: `HeldApp.comingBack` gives 30 s more, once; the helper's own clock is 60 s behind |
| 4 | Low | a late Close app of A could mark the window of B that was just starting ("must not wait") | FIXED: `DISPLAY_APPS` is cleared when a new app request takes its turn |
| 5 | Low | leaving right after a switch: the new app was not recorded on the waiting display | FIXED: recorded as soon as Android has opened it, also on a display that waits already (`HeldApp.opened`) |
| 6 | Low | an encoder that took a smaller size than asked never "fits" again | FIXED: the asked size is compared (`askedWidth`, `askedHeight`) |
| 7 | Low | "had closed on the phone, so it was opened again" could be false when Android's list could not be read or the app was slow | FIXED: said only when Android's list names the display and nothing is open on it (`DisplayTop.empty`, tested) |
| 8 | Low | new tablet with a v0.2.365 phone: a tap on "(shown now)" asked the old phone, which answers with its false error | FIXED: only a phone that can say what is in front is asked (`phoneKnowsTop`) |
| 9 | Low | `StreamGuard.releaseAll` ended the wait before it closed the live video, whose app then waited | FIXED: `Screen.nothingMayWait` marks the live video first |
| 10 | Low | the waits of one return (8 + 5 s) were longer than the newer request's (10 s) | FIXED: 15 s; and a late answer to a question that was given up is skipped |

Risks named, not proven: One UI may refuse the call that puts the app's display to sleep (then the phone counts as in use for one more screen timeout; the tablet's Sleep then goes by the phone's own
screen, `Screen.powerLocked`, so it never ends with the power key); Novig opened by hand on the phone while another app waits (a LinkMeter display exists then).

## Found by the simulated devices after the review, fixed and run again
- An app that waited kept Android's "display in use": keys on the phone (and LinkMeter's own) waited up to 30 s for it, and Android could have taken it for an app that hangs. Now the
  phone's own screen gets the role back when the wait begins (`ScreenEncoder.focusOn`), the app's display when it is shown.
- A switch to an app that opens a page of the very app shown before (a sign-in page in the browser) was called failed after 6 s (4 s before this round). Now the task's owner counts (`DisplayTop.where`).
- A return to an app that had been opened on the phone by hand meanwhile waited 2.5 s for nothing. Now an empty display is seen at once (`DisplayTop.empty`).
- About one very quick return in 150 (more on a busy phone) gave no picture for 6 s, and the app was then opened anew, its half-typed code lost. Cause: the tablet was back before Android had switched
  the waiting display off; Android 17 then sends no "on", while its picture maker (SurfaceFlinger, "powerMode=Off") has the display off with the new surface. Now a shown-again app without a picture
  after 1.2 s has its display switched off and on once properly (`ScreenEncoder`, twice at most; "p 0"/"p 1" while an app is being opened there). Proof: `check/many.py` on the check branch.

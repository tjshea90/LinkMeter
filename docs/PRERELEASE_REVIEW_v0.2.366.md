# Pre-release review of round 74 (one fresh-context reviewer, 2026-12-28, diff `origin/main..fc193ef`)

No High, 2 Medium, 8 Low. Each was read again in the code before it was fixed. State of each: see "Now" (kept true while the fixes are made).

| # | Severity | Finding | Now |
|---|---|---|---|
| 1 | Medium | `BuiltInVideo`: a reader that was given up (`awaitFirst` after `gone`, or the pump's reader) could swallow the helper's "picture again" note; the waiting app was then closed and opened new. Seen once on the simulated phone in 14 very quick returns, reproduced on a desktop JVM | to fix |
| 2 | Medium | `AppStream.cameBack` on ACTION_SCREEN_ON: on a tablet without a lock screen a charger plugged in or a bumped key lit both devices until somebody acted | to fix |
| 3 | Low | the time could run out during the few seconds of the return | to fix |
| 4 | Low | a late Close app of A could mark the window of B that was just starting ("must not wait") | to fix |
| 5 | Low | leaving right after a switch: the new app was not recorded on the waiting display | to fix |
| 6 | Low | an encoder that took a smaller size than asked never "fits" again | to fix |
| 7 | Low | "had closed on the phone, so it was opened again" could be false when Android's list could not be read or the app was slow | to fix |
| 8 | Low | new tablet with a v0.2.365 phone: a tap on "(shown now)" asked the old phone, which answers with its false error | to fix |
| 9 | Low | `StreamGuard.releaseAll` ended the wait before it closed the live video, whose app then waited | to fix |
| 10 | Low | the waits of one return (8 + 5 s) were longer than the newer request's (10 s) | to fix |

Risks named, not proven: One UI may refuse the call that puts the app's display to sleep (then the phone counts as in use for one more screen timeout, and the tablet's Sleep could end with the
power key); Novig opened by hand on the phone while another app waits (a LinkMeter display exists then).

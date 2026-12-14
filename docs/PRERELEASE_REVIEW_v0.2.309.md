# Pre-release review, v0.2.309 (round 47: Run app lag on a slow hotspot, Run app Numbers)

Reviewer: one fresh-context reviewer (Agent tool) that got only the diff since v0.2.305 (5eeb716..d42b95e), the repo and Tj's two
messages ("Sometimes the run app feature in linkmeter is really fast and smooth, right now it is laggy. Investigate and fix if possible";
"The hotspot itself got really weak and slow ... Does anything in linkmeter cause or allow the hotspot signal or speed to weaken or slow
down?"). Every finding was checked in the code before anything was changed (Tj: "Do not assume correctness").

| Id | Severity | Finding (short) | Checked in code | Done |
|----|----------|-----------------|-----------------|------|
| R1 | High | Numbers overlay called `available()` on the video's BufferedInputStream from the UI thread; `read()` and `available()` share its lock, so the UI thread waited up to the read timeout (8 s) | TRUE: `Client.head()` is a BufferedInputStream, the video thread reads it through DataInputStream | Fixed: the video thread records the waiting bytes after each picture (`VideoStream.waitingBytes`); the UI only reads the number |
| R2 | Medium | Fixed 64 KB tablet receive buffer turns off autotuning and caps TCP's window: on a high-delay weak hotspot it caps the video below what the link carries; it also applied to the Screen tab and the screenrecord path | TRUE (SO_RCVBUF set before connect fixes the window) | Fixed: 256 KB (12 Mbit/s up to ~170 ms round trip) and only for Run app built-in streams (`app=`); Screen tab and `launch=` keep the system's own |
| R3 | Medium | A late keyframe at the head was sent without starting the skip gap, so the P-frames behind it were dropped at once (two keyframes and an extra rate cut) | TRUE (skips==0 also bypassed the gap) | Fixed: `noSkipUntil` replaces `lastSkipAt`; set by a skip, a fresh start and a late keyframe sent; test R3 |
| R4 | Medium | With no keyframe waiting, dropping after the screen stopped asks for a keyframe the encoder never makes (it repeats a still picture at most ~10 times): the tablet keeps an old picture | TRUE (ScreenEncoder repeat-previous-frame-after; "k" needs an input frame) | Fixed: a drop without a keyframe only while the newest picture is under 150 ms old (`FRESH_MS`); otherwise the late pictures are sent; test R4 |
| R5 | Low | Over 4 MB with a keyframe at the head nothing was dropped; the last run's queue kept its pictures in the static | TRUE | Fixed: over 4 MB everything goes and a keyframe is awaited; the writer's end calls `release()` (clears); test R5 |
| R6 | Low | Numbers timer could run as two chains after a toggle or reopen during a request | TRUE | Fixed: `removeCallbacks` before re-posting in the answer |
| R7 | Low | "link busy" not measured with Smart bitrate off; reason line wrong then; vstat reported a Screen tab built-in mirror as the Run app | TRUE | Fixed: `BitrateGovernor.measureBusy` called with Smart off too; reason worded by `smart`; vstat `run` only for an app-mode stream (`lastApp`). Left: busy is the last whole second's value on a still screen (cosmetic) |
| R8 | Low | With Smart bitrate off a link slower than the rate gives a skip (keyframe) about once a second | TRUE (design point) | Changed: the gap between skips is 5 s with Smart bitrate off (`SKIP_GAP_FIXED_MS`); test R8 |
| R9 | Low | pumpBuiltIn also serves the Screen tab's built-in mirror | TRUE | Noted: the queue and the bitrate-sized send buffer help the mirror the same way; device check added for the Screen tab; HANDOFF wording corrected |
| R10 | Low | Network interface list read on the UI thread every 2 s; a javadoc above the wrong constant | TRUE | Fixed: read on a small thread at most every 10 s; comment moved back |

Re-checked after the fixes: VideoQueueTest 37/37, BitrateGovernorTest 53/53, RunStatsTextTest 27/27, screen routes test ok; CI build of
the fix commit before the release save.

Device checks for Tj (not run on a device): Run app on the weak hotspot (lag should stay under about a quarter second; a short jump instead
of a long lag); the Numbers button (panel) on and off, taps stay quick with it on; a still app screen after scrolling ends sharp and
current; the Screen tab still smooth; Novig (phone's own screen) unchanged.

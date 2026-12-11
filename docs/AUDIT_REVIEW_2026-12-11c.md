# Review of the THIRD pair of audits (Gemini follow-up on v0.2.259, Muse "audit 3" C1-C5), 2026-12-11 (round 31)

The user pasted two more audits of round 30 (`4ed491a`, v0.2.259) and said: "Do not assume they are correct. Implement good findings."
Every finding was checked by reading the cited code, and where a claim could be tried here it was tried. TRUE = the code does what the
report says; WRONG = it does not. Nothing here was run on a device. Checks run: `tools/test.sh` (new `PoolsTest`, more `FastRulesTest`
checks), `./gradlew assembleRelease`, `tools/fast_e2e.sh` (28 checks, 0 failed; 2772 down / 1900 up Mbit/s on the sandbox loopback, the
same as before within its noise), Robolectric `PreviewTest` + `FastPreviewTest`.

Both audits agree that round 30's changes landed correctly; what is left of them is small.

| # | Finding | Verdict | What was done |
|---|---|---|---|
| Gemini 1 | `AppStream.pick`: the `/screen/apps` callback does not check `PICK_GEN`; pressing "Run app" twice, a stale list stacks a second picker or a stale failure runs `pickEnded` over the newer pick | TRUE (older than round 30 for the double picker; the stale `pickEnded` is round 30's) | The callback returns at once when its pick is no longer the current one. |
| Gemini 2 | `HeadsetLink.onServiceConnected`: `stop()` then `ensure()` before the first proxy answers leaves two answers for one profile; the second overwrites the first without closing it | TRUE (needs a fast off-on of Calls; harmless but a leak) | The replaced proxy is closed. |
| Gemini 3 | `knownKey`: `off + len` can overflow | TRUE, unreachable (callers pass 0..a few and 8/16) | `off > b.length - len`. |
| Muse C1 | A Wake already being carried out on the phone races the Sleep of a Cancel (two pool threads, no lock): the Wake can finish last | TRUE (`Screen.power` had no ordering; `UNLOCK_LOCK` covers only the PIN) | Phone side, not the tablet's: `Screen.power` and `powerNow` take one `ReentrantLock` (wait at most 20 s, then go ahead as before), the PIN included. A Sleep that comes while a Wake is in progress now runs after it. Still possible, much narrower: a Sleep that overtakes a Wake still on the wire (they leave the tablet milliseconds apart). Muse's tablet-side option was not used: it would hold the Sleep up behind a Wake that may take its full 30 s timeout, and it would not order the Screen tab's own on/off buttons. |
| Muse C2 | The UDP bind has no retry like the TCP one | WRONG, tried: on Linux a second UDP socket with `SO_REUSEADDR` set on both binds the same port without error; the second TCP bind fails (which is why the TCP retry exists) | Only a comment. The retry's wait under the `FastRelay` class lock (about 200 ms at most, only in that rare case) is now said in a comment too. |
| Muse C3 | Single-thread pools can nap if built as `ThreadPoolExecutor(1,1,...)` | TRUE (the right form of last round's B5; small: five idle thread stacks) | `Pools.single(factory)` (same queue, same order, one worker, ends after 30 idle seconds) for the texts tab (2), the mini texts (2) and the translator. Left: `ActivityVpn` sink worker, `AttachPreview` (ended with its preview), `FastVpn` pool helper (ended with the pool). New `PoolsTest` (order, never two at once, a throwing job, the idle end, and that `napping` leaves a wrapper alone). |
| Muse C4 (= B6, A2-3) | The tablet cannot see whether the phone is exempt from battery limits | TRUE; the check is the standard `isIgnoringBatteryOptimizations` (what Prepare phone sets). Whether it is also what predicts slowness on the A15 needs the device | `FastRelay.status` has `exempt` (checked at most every 30 s; a phone that cannot say counts as exempt); the Fast Wi-Fi card, while ON, turns amber and adds one sentence only when the phone says false ("press Prepare phone on the Control tab"). An older phone app that sends nothing: no sentence. Tests in `FastRulesTest`. |
| Muse C5 | The SMS watch thread made for a failed `ensureWatching` lives until the service stops | TRUE but by design: it is made once so that each request does not make a thread | Left (one idle thread, only without the Texts permission). |
| Muse B4, A1-1, A6-1, A2-4, A4-3, A2-3 | Carried over | Device measurements / owner decisions | Not changed. |

## To check on the devices (after installing)

1. Run app, sleeping phone: open the picker, wait 1-2 seconds, press Cancel: the phone should end asleep (the Wake it was carrying out finishes first, then the Sleep). Repeat 5 times.
2. Press "Run app" twice quickly: one picker, not two.
3. Home > Fast Wi-Fi on, after the phone's battery limits are lifted ("Prepare phone"): green. With them on again (phone Settings > Apps > LinkMeter > Battery): the card turns amber and says so within about half a minute (the phone looks at most every 30 s; corrected in round 32).

# Review of two FOLLOW-UP audits (Muse Spark B0-B7, Gemini R1-R6), 2026-12-11 (round 30)

The user pasted two follow-up audits of the twenty-ninth round (see `docs/AUDIT_REVIEW_2026-12-11.md`) and said: "Here are follow up
audits. Only implement good findings. Do not assume they are correct." Every finding was checked by reading the cited code, not the
report's quotation of it. TRUE = the code does what the report says; WRONG = it does not (or the proposed fix would do harm).
Nothing here was run on a device. Checks run: `tools/test.sh` (30 cases, 0 failed), `./gradlew assembleRelease`, `tools/fast_e2e.sh`
(28 checks, 0 failed; 2644 Mbit/s down, 2025 up: the same as before), Robolectric `PreviewTest` + `FastPreviewTest`.

| # | Finding | Verdict | What was done |
|---|---|---|---|
| Muse B1 = Gemini R1 | `AppStream.pick`: the wake steps (look at the screen, PIN, POST wake) finish after Cancel / a failed list and wake a phone that was just put to sleep | TRUE | `PICK_GEN` counter: every step checks it still belongs to the current pick; `sleepIfWoken` and `end()` move it on. |
| Gemini R2 | The Apps button ends an app with `onCloseHook` -> `ScreenTab.resumeAfterApp()` restarts the Screen tab's video behind the app list | TRUE (older than round 29) | `closeOwed`: with `keepAwake` the close is held back; if the next app is shown it never runs (the Screen tab stays paused), if the list is cancelled / fails it runs then (`pickEnded`). |
| Gemini R3 = Muse B7 | `TunStack` timers use the wall clock (11 sites): a clock step (network time right after joining the hotspot) fires or freezes every timer | TRUE | All 11 sites use `mono()` (nanoTime/1e6); one clock everywhere in the engine (the known-servers table takes the time as a parameter, so it follows). The e2e harness needs no change (Muse said it did: WRONG). |
| Gemini R4 | `FastProto.knownKey`: no bounds check; a length of 0 matched any key | TRUE (not reachable today: callers pass 8 or 16) | Guard for an empty / out-of-range window and for stored keys shorter than the window; 8 new checks in `FastCodecTest`. |
| Gemini R5 | quick stop -> start can fail to bind (`BindException`) | TRUE, very unlikely | `FastRelayCore.start()` retries the TCP bind 5 times, 40 ms apart (only after a failure; the first try is the normal path). No join inside the class lock (it would deadlock against `busy`). |
| Gemini R6 | `SmsStore` observers and its HandlerThread outlive Stop | TRUE (small) | `SmsStore.stopWatching()` (unregisters the observers, quits the thread, marks the scans stale, forgets the contact book and its pending refresh) called from `SenderService.onDestroy` via `SmsService.sleep()`; the next request starts everything again (lazy `ensureWatching`). Also: a half-failed `ensureWatching` now unregisters what it did register (before, a second set was added on the next try). Not hooked to the Texts switch: Calls shares the store for contact names. |
| Muse B0 | `FastRelay.start()` vs `busy()` race on `core` | WRONG (both are class-synchronized) | One comment says why. |
| Muse B2 | Wrap the rest of the loop in the error budget; show `failed` | PARTLY | The other loop methods catch inside already (nothing to wrap); `failed` is now in the status JSON when > 0 (no reader on the tablet yet). |
| Muse B3a | `HeadsetLink.ensure()` partial start leaves a registered receiver | TRUE | `registered = true` before the proxies are asked for; any failure calls `stop()` (receiver unregistered, proxies closed). |
| Muse B3b | A proxy that connects after `stop()` is never closed | TRUE | `onServiceConnected` checks `registered` under the lock and closes the late proxy. |
| Muse B3c | `CallBackend.start()` sets `started` before registering | Left (changing the order could make every request throw for no gain) | - |
| Muse B4 | Park-poll at FOREGROUND priority steals CPU | WRONG / negligible | Not changed. |
| Muse B5 | Single-thread pools can use `Pools.napping` | WRONG (`newSingleThreadExecutor()` returns a wrapper, not a `ThreadPoolExecutor`; checked by running it) | Not changed. |
| Muse B6 | `RUN_ANY_IN_BACKGROUND` setup step should not fail the whole "Prepare phone" | TRUE | Third entry "optional": a refusal is reported in a note, not as "Not done". The `exempt` flag idea needs the tablet UI and a device: not done. |
| Muse A7-2 | Channel "Auto" should restore the original hotspot band | WRONG (`Saved.hotspotBand` is the band before LinkMeter's FIRST change: it would undo a later explicit choice of the user) | Not changed. |
| Muse A1-1, A6-1, A2-4 | 5 s poll, Calls listeners while hotspot off, TunStack numbers | Owner decisions / need device measurements | Not changed (as in round 29). |

## To check on the devices (after installing)

1. Run app: open the picker on a sleeping phone, press Cancel at once, repeat 5 times: the phone must stay asleep (no late wake).
2. Screen tab playing, press Run app -> pick -> press "Apps" inside the app -> Cancel: the Screen tab's picture must not start behind the list; after Cancel it comes back.
3. Phone Stop then Start in the app: Texts and Contacts still work (the observers start again on the first request); contact names are right.

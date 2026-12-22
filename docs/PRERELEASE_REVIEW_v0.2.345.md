# Pre-release review, round 65 (Fast Wi-Fi's relay asleep: `SelectorRest`)

Guards the first release after v0.2.343 (expected v0.2.345). One fresh-context reviewer read the full diff `git diff v0.2.343 39ac481`, ran every test and wrote its own (random soaks of
both engines and the relay on Java 8's poll selector, which is Android's own source). The fixes below were made after it and checked as said.

| | Severity | Finding | What was done |
| :- | :- | :- | :- |
| R1 | **Medium** | `TunStack.closeAll` / `ActivityStack.closeAll`: an engine stopped in the very turn that took unused keys out, while its 24 MB budget was used up, asked for a socket again (`close` -> `interest` -> `want`) before any `select()`: `CancelledKeyException` outside every catch, LinkMeter would have died (3 of 60 stops made under exactly those conditions; never in v0.2.343) | **Fixed**: `closeAll()` clears `starved` first, so closing asks for nothing. New end-to-end check in `tools/fast_e2e.sh` and `tools/activity_e2e.sh` (130 apps that do not read, stopped in that moment): passes; without the line both fail with 129 connections left open |
| R2 | Low (wording) | "up to two hours", "for hours", "the tablet sleeps" claimed more than was shown: a kept-open connection spins about 33 s, a paused reader as long as it is paused; a sleeping tablet holds no connections | Reworded in `docs/FAST_WIFI.md` and `SelectorRest`; the doc now says what is proven and what is inferred |
| R3 | Low | The emulator results were announced but not there yet | Done after the review: Android 17, 16 and 10 emulators, `docs/FAST_WIFI.md`, "On real Android" |
| R4 | Low, **older than this round** (in v0.2.343 and before) | `unsent()` in both engines counts the FIN once more after the app acknowledged it: one stray byte after the FIN, repeated 10 times, and the connection reset about 33 s later; rarely the tail of an upload is lost (Activity Log engine: 2 of 2,124 connections in a soak made to provoke it) | **Left open on purpose**: the correction would let such connections live up to `IDLE_MS` (2 h) instead of 33 s, so it needs its own round with its own tests. Written in HANDOFF |

**Checked and found right by the reviewer:** no other `want()` between `turn()` and the next `select()`; every living pair keeps one key in the selector, so stopping the relay closes everything; `did` in all three
loops with timeouts and rounding; no byte, end or reset lost in 13,862 random relay connections and 11,222 through the tablet's engine (0 hung, 0 wrong, nothing left open, 0 % of a core at the end; the same soak cost the old relay
30.8 s of processor time and the new one 3.2 s); 27 relay restarts; old and new sides mixed; cost per MB and per message unchanged; `FastQuietTest` stable under heavy load (60 busy threads on 4 cores).
**Looked for and not found:** another way to spin. `accept()` failing because the process has no file descriptors left still would, but the phone was opening files and answering requests, so that is not the report.

# Round 32 (audit 4 = Muse D1-D3, Gemini follow-up LOW+NIT on v0.2.260 / 1b9e76e)

## Verdicts (read against the code)
- Gemini LOW Screen.power double tryLock (40 s): TRUE -> power() calls powerLocked directly.
- Gemini NIT exempt 30 s cache vs "within a few seconds": TRUE (doc wording) -> doc says ~30 s; cache kept.
- Muse D1a Sleep overtaking a Wake on the wire: TRUE (narrow) -> PowerOrder: tablet AppStream sends o=<epoch>&g=<PICK_GEN>; phone skips a Wake older than the last Sleep of the same origin. Backward compatible both ways; the app launch wakes/unlocks by itself anyway.
- Muse D1b 20 s tryLock fallthrough: TRUE -> kept (phone pool max 16 threads, SynchronousQueue: unbounded wait could starve the server), but said in the answer's "how" and in a power log the Probe prints.
- Muse D2a exemption sentence in WAITING too: implement for the plain WAITING branch only.
- Muse D2b bucket/appop: AOSP AppStateTracker exempts allow-listed apps from both -> left (device question).
- Muse D3 ActivityVpn sinkWorker leak: TRUE (one thread per service instance, never shut down) -> Pools.single.

## Status
- [x] code  - [x] tests (34 new PowerOrder checks, FastRules more)  - [x] build  - [x] docs/HANDOFF  - [x] closing checkpoint 65c3ecf: CI green, merged into main, released as v0.2.261

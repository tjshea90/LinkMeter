# round35 (audit-v0267-review) notes

Branch: ccr-c9477d33-2ppvu2 (from origin/claude/audit-v0262-review e7e69b4 = main a1f18b3 + note).
Task: Tj's 8 reports on v0.2.267 (a1f18b3), uploaded to /root/.claude/uploads/1b474864-691c-5160-9ed3-0ad3499bec92/:
 7dcb0b48 Muse/Mica audit G1-G8; 8e03d02a ClaudeCode review SS-1..4, WF-1; 1149a429 ClaudeCode supplement SS-F1/F2, SS-B1..B4;
 e91e524a Gemini WF-1..6, SS-1..8; 67944b97 Mica review WF-1..7, SS-1..9; 3b0f5c1a Gemini supplement SS-9, SS-10;
 b82e7ef2 Mica supplement SS-10..17; b88d256d "Round 35 baseline" LM-01..LM-12.
User: "Do not assume accuracy. Review each claim and verify. Implement and build all good claims, build a new release."
Verdict doc (to write): docs/AUDIT_REVIEW_2026-12-11f.md.
Commit trailer: COMMIT_TRAILER="Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"

## Status
- [ ] verify claims against code
- [ ] implement agreed (steps, NO_RELEASE checkpoints)
- [ ] tests/build/e2e
- [ ] doc + HANDOFF
- [ ] closing checkpoint + CI + release

## Verdicts so far (I = implement)
- SS-F1 / Gemini SS-10 / Mica SS-16 picker: TRUE (6-arg obtain = TOOL_TYPE_UNKNOWN; AndroidX selection routes FINGER/MOUSE only) -> I: full obtain, FINGER, pressure 1 (0 on UP), size 1, reused arrays; cache setDisplayId Method (Gemini SS-6). 0 ms tap / deviceId / WAIT mode: not needed (input tap itself uses one `now`; scrcpy uses deviceId 0 + async).
- SS-B1 repeat 0.5 s: TRUE and verified in AOSP android10 GraphicBufferSource: kRepeatLastFrameCount = 10 -> 10 repeats per stop either way; 0.1 s = same frames, sharp in 1 s not 5 s. ALSO FOUND: repeats every 0.5 s keep ScreenTab's sharp still from ever showing for ~5 s (idle 450 ms < 500 ms, a fetch overtaken by the next repeat is dropped). -> I: 100 ms.
- B-frames (Claude SS-3, Gemini SS-1, Mica SS-4): armour, harmless -> I: KEY_MAX_B_FRAMES 0 attempt 0, API 29+.
- Mirror size (Claude SS-2, Mica SS-10, Gemini SS-3 part): TRUE (tablet 600x973 portrait: picture shown ~415-450 wide, Balanced encodes 720). Claude's geometry (1024 landscape, 255 px) WRONG, conclusion right. -> I: tablet sends stage size, phone caps mirror width to fit x1.25 (16-rounded).
- G1/WF-2 notif ids TRUE -> I: FloatingPhone 8, HeadsetMic 10.
- LM-01 TRUE (P0 overstated) -> I: port canFill/starved + isolate/ErrorBudget to ActivityStack.
- LM-02 TRUE -> I: attempt() running check + tearDown; per-engine generation in both VPN services.
- LM-03/G4 TRUE races -> I: OPS lock + gen in FastDirect; watch refuses stale gen. HandlerThread quit: REJECT (one idle thread).
- LM-04 TRUE -> I: null check after show() and in tickText.
- LM-05 TRUE small -> I: !run check after Client.get (VideoStream, PhoneSound).
- LM-06 TRUE (harmless in practice) -> I.
- LM-07 TRUE -> I: prune outside lock, lastModified cached.
- LM-08 TRUE -> I: draw raw scaled directly.
- LM-09 PARTLY (not a leak; pool is an optimisation) -> NOT done (negligible, use-after-recycle risk).
- LM-11 TRUE -> I. LM-12 TRUE tiny -> I.
- G2: interestOps CancelledKey WRONG (isValid checked); abort/finish throwing theoretical -> I: guard cleanup in TunStack.isolate + relay catch; drainInbox proto reset.
- G5 TRUE -> I: part() per teardown step.
- G6 (a)(c) TRUE narrow -> I: recheck after unlock, report late sleep result.
- G7 TRUE -> I: phone failed/big on Fast card.
- G8: foreground guard I (cheap); STOP via startService WRONG (app with FGS is foreground).
- Gemini WF-1/Mica SS-3 WMM: I: ctl socket 0xB8, put (uploads) 0x00; rest unchanged.
- SS-5 framer bypass: REJECT negligible. SS-7 Gemini: thread prio I (DISPLAY on video threads); PTS REJECT. SS-4 input size: REJECT (restart-loop risk).
- SS-8/SS-13/SS-14 Mica: encoder shrink not propagated (touch mapping in app mode off by 4/3 when shrunk) -> I: LMSTREAM actual size + attempt + display try into X-Video/X-Size/X-Engine.

## 2026-12-11 progress (after context summary)
- DONE (uncommitted): ShellMain finger tool type + cached setDisplayId; ScreenEncoder repeat 100 ms, B-frames 0, LMSTREAM extended;
  BuiltInVideo width/height/formatTry/displayTry + setupNote; MirrorSizing.java + tools/test/MirrorSizingTest.java (in test.sh, passes).
- NOW: Screen.video wiring (st cap, actual size headers, setupNote, backoff ladder, screenrecord q 32 + sndbuf, LM-06, G6),
  then ScreenTab/AppStream `&st=`, then build + test + NO_RELEASE checkpoint "round 35 step A".

## 2026-12-11 closing
- Steps A (a13337e), B (2bad4f4), C (cc6281b) built green (runs 268-270), merged into main. Closing checkpoint ea6ce3b pushed
  (publishes the release); verdict doc docs/AUDIT_REVIEW_2026-12-11f.md; HANDOFF RESUME HERE updated.
- NEXT if cut off: check the CI run of ea6ce3b and that a release v0.2.N exists; then a `note:` commit with the number in HANDOFF.

# round34 (audit-v0262-review) notes

Branch: claude/audit-v0262-review (from origin/claude/vigilant-pasteur-3ch7hu a7c918d = main 9d41f8b + note).
Task: Tj's two audits of v0.2.262: /mnt/user-data/uploads/b4295b16-Linkmeter_V0_2_262_Audit.md (F-01..F-13),
/mnt/user-data/uploads/576bde06-LinkMeter_fresh_audit.md (E1..E18). Verdict doc: docs/AUDIT_REVIEW_2026-12-11e.md.
Commit trailer: COMMIT_TRAILER="Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"

## Status
- [x] read F-01..F-13, E1..E14 against code (E15..E18 next)
- [ ] implement agreed
- [ ] tests/build/e2e
- [ ] doc + HANDOFF
- [ ] closing checkpoint + CI + release

## Verdicts so far (implement = I)
F-01 PARTLY (happy path calls startForeground from worker; the early stopSelf after startForegroundService crashes) -> I: foreground() sync at START, stopForeground before early stopSelf
F-02 PARTLY (release while drain in dequeue -> one caught ISE; no AOSP crash) -> I: run=false, close st, join drain (bounded), then stop/release
F-03 PARTLY (no caller destroys FastVpn/ActivityVpn while wanted; normal stop tears down on worker) -> I: volatile wanted + recheck after probe
F-04 TRUE (AppStream connectCtl: no in-flight guard, old dead channel never closed, publish off UI) -> I: mirror ScreenTab; CtlChannel write() closes on IOException; send() catches RejectedExecution
F-05 PARTLY (once per navigation, opt-in) -> I: label cache + append on Pools.single
F-06 TRUE -> I: mono(), slotBB for UDP, close ch on register fail
F-07 TRUE -> I: mirror HeadsetLink (late proxy closed, replaced closed, rollback)
F-08 TRUE -> I: beat posted in startVideo
F-09 PARTLY (framework caches label strings) -> I: uid->label cache, cached cm/local addr
F-10 PARTLY/REJECT (bounded <=20 s; phone wait ignores socket close)
F-11 PARTLY, needs device (keystore crypto on UI per tap; refactor risk) -> left
F-12 TRUE small -> I: BufferedInputStream + one write
F-13 TRUE tiny -> I: reuse buffer
E1 TRUE (rare: 24 MB budget) -> I: interest() arms OP_READ only if ring can take bytes
E2 TRUE (no known thrower) -> I: per-key / per-packet isolation with ErrorBudget
E3 PARTLY -> I: isolate deadlines/dnsReplies/sweep; busy lock = ms, left; failed on tablet left
E4 TRUE -> I: clear LOCKS/SOCKETS in releaseAll + doomed
E5 PARTLY (bind all = by design) -> I: head deadline, refuseBusy cap, accept backoff
E6 TRUE narrow -> I: recheck overtaken before unlock (re-sleep)
E7 PARTLY, needs a device: mechanism true but self-limited (ACKs only go after the drain, so each TCP connection can push one window); a 64/pass cap measured 1513 vs 1572 Mbit/s upload (5 runs each, noise +-15%) -> NOT changed (speed first)
E8 REJECT (= B4/A2-4, rejected rounds 29/30, no new evidence)
E9 REJECT (micro, relay hot path)
E10 TRUE -> I: pause group on service stop (async), keep Cfg
E11 TRUE -> I: per-subsystem try/catch + journal note
E12 REJECT (cap could slow pages; mismatched reply not possible from DnsResolver)
E13 TRUE tiny -> I: drop > MTU-28 at relay, count
E14 PARTLY (poll stops in onPause already) -> I: cache isWifiApEnabled Method only
E15 REJECT (= D2b, round 32 verdict stands)
E16 WRONG/PARTLY: caps <=571 kbit/s are not presets (min 800); degraded steady state already gets 20 s keyframes; screenrecord takes no keyframe asks; encoder repeats a frame every 0.5 s so takeKeyframe is polled -> no change
E17 PARTLY -> I: PICK_GEN++ in sleepPhoneWhileAway; resume-wake token REJECT (Sleep sent before the tap, phone orders by arrival)
E18: SO_RCVBUF needs device; Speed label WRONG (already says mobile data); exported receivers REJECT (Bluetooth uid needs EXPORTED); Blackout consume REJECT (font_scale recreation); pair check-and-close -> I synchronized; HeadsetMicService REJECT (API 29 SCO path); boxing/CallWatch no change

## Done
- Step A (Fast Wi-Fi): E1 canFill + starved re-arm in close; E2 per-key/per-packet/timer/ack isolation (ErrorBudget 20/10 s, engine.failed, shown on the Fast card when > 0); E3 relay deadlines/dns/sweep isolated; E13 relay drops UDP answers > 9972 bytes (status "big"); FastE2E checks engine.failed == 0 and relay.failed == 0 (30 checks). fast_e2e: 30/30, speeds same as baseline within noise. tools/test.sh 30/30.
- NOTE: local Gradle cannot build here (dl.google.com refused by the sandbox network policy) -> CI is the compile check; check every NO_RELEASE run.
- Step A CI run 48858021888: build/test/release success, merged into main (ff7e75e).
- Step B (phone service): E4 StreamGuard forgets locks and sockets it let go; E5 Http.read head deadline 15 s (HeadClock, body untouched; new tools/test/HttpHeadTest.java, mutation-checked), busy replies capped at 4 threads with a total 1.5 s/64 KB drain, accept() failure pauses 200 ms; E6 Sleep marks PowerOrder before waiting for the lock, Wake rechecks after powerLocked (no PIN, back to sleep, answer skipped); E10 FastDirect.pause on service destroy (mode kept, resume brings it back; paused flag stops the again-timer); E11 each subsystem start isolated (journal note); E14 isWifiApEnabled Method cached; pair check-and-close synchronized; F-13 AAC packet buffer reused.
- Step B CI run 48859273318: success (compiles, merged).
- Step C (tablet app): F-02 VideoStream joins the drain thread (300 ms) before stop/release; F-04 AppStream.connectCtl one try at a time, published on the UI thread, replaced/late channels closed, 5 s after a failure; CtlChannel closes itself on a write failure and send() survives a closed executor; F-08 sign of life posted by every startVideo (reconnects too); E17 sleepPhoneWhileAway takes a new pick number; F-07 TabletHeadset late/replaced proxies closed, registered set before asking, rollback on failure.
- Step C CI run 48860047309: success.
- Step D (Activity Log): F-01 ActivityVpn calls startForeground at once on a START (stopForeground before an early stop); F-03 volatile wanted in both VPN services, FastVpn looks again after its probe; F-05 title rows written on their own thread, labels cached; F-06 ActivityStack on the steady clock (11 places), UDP through the slot's own buffer, channel closed when register fails; F-09 appFor keeps ConnectivityManager, the VPN address and uid labels (64, 10 min); F-12 buffered reads, one write per append, buffered trim. activity_e2e 17/17, ActivityRecordFileTest 15/15, ActivityLogTest 13/13, test.sh 30/30.
- NEXT: docs/AUDIT_REVIEW_2026-12-11e.md, HANDOFF thirty-fourth round, closing checkpoint, CI, release.
- Step D CI run 48860916930: success.
- Verdict doc docs/AUDIT_REVIEW_2026-12-11e.md and HANDOFF thirty-fourth round written. Closing plain checkpoint next (the release).
- RELEASED: v0.2.267, CI run 48861737771 (test/build/release success), merged into main at a1f18b3.

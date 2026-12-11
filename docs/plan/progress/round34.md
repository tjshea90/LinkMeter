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
E7 TRUE mechanism, self-limited by windows -> I: cap drain at 64/pass (check fast_e2e speed)
E8 REJECT (= B4/A2-4, rejected rounds 29/30, no new evidence)
E9 REJECT (micro, relay hot path)
E10 TRUE -> I: pause group on service stop (async), keep Cfg
E11 TRUE -> I: per-subsystem try/catch + journal note
E12 REJECT (cap could slow pages; mismatched reply not possible from DnsResolver)
E13 TRUE tiny -> I: drop > MTU-28 at relay, count
E14 PARTLY (poll stops in onPause already) -> I: cache isWifiApEnabled Method only

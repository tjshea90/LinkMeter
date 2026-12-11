# Round 30 (follow-up audits Muse B0-B7, Gemini R1-R6) - IN PROGRESS
Done in working tree (not yet built/tested at time of this note):
- AppStream: PICK_GEN + closeOwed (B1/R1 wake/cancel race, R2 Apps button resumes Screen tab behind picker)
- TunStack: all 11 currentTimeMillis -> mono() (R3/B7)
- FastProto.knownKey bounds guard + FastCodecTest checks (R4)
- HeadsetLink: registered=true before proxies, catch -> stop() rollback, onServiceConnected guard (B3a/b)
- Actions.setup: RUN_ANY_IN_BACKGROUND step optional (B6)
- FastRelayCore.start: bind retry 5x40ms on BindException (R5); FastRelay.status "failed" when >0 (B2); B0 comment
- SmsStore.stopWatching + SmsBackend.sleep + SmsService.sleep + SenderService.onDestroy hook (R6)
Skipped as wrong/negligible: B5 (wrapper executor), A7-2 band restore (would undo user choice), B4, A1-1, A6-1, A2-4.
TODO: tools/test.sh, assembleRelease, tools/fast_e2e.sh, Robolectric PreviewTest/FastPreviewTest, docs verdicts (docs/AUDIT_REVIEW_2026-12-11.md append), HANDOFF.md thirtieth round, checkpoints (plain one last), check CI + release.

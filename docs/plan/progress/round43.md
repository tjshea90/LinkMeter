# Round 43 notes (branch claude/linkmeter-round43, from main 9e62a6d = v0.2.293)
Tj 2026-12-12 23:03Z: "Review All the attached documents thoroughly. Do not assume anything is correct. Implement all good findings and recommendations into a new release"
Inputs: docs/review-inputs/v0.2.293/ (Mica comprehensive audit, Gemini release review, Claude audit, phone probe).
Plan: verify each claim in code -> docs/ROUND43_FINDINGS.md verdicts; implement screen-sharing reliability first
(never-give-up retry, heartbeat+timeout gated by header, mirror newest-wins, screen hold, pm path, wifi lock), then small
correctness/efficiency fixes; tests; assembleRelease; ONE pre-release reviewer -> docs/PRERELEASE_REVIEW_v0.2.N.md; release.
## Status
- inputs copied. Nothing coded yet.
- 23:07Z Tj added (via main chat): Run app pop-up tablet keyboard still covers the text field in some apps (Claude Duet), field at the very bottom. Fix in this release (RemoteField.pan / AppStream keyboard).
- Decided so far: C3 accepted as `&hold=1` (keepIndex>0) -> phone SCREEN_DIM lease for mirror stream (profile keep=2 min, probe 15 s timeout -> passive watching ends with "screen off").
- My S6 (skip sharp still for built-in) REJECTED: the still is 720-1080 wide, sharper than the 592-wide video; keep it, only suppress while reconnecting (Mica S4).

## 2026-12-12 late
- a1e42ec CI failed: AppStream reopenOnField lambda read blank finals; fixed as method ref in 42a7662 (CI green, run 49040660858).
- Added VideoWifi (tablet low-latency Wi-Fi lock, counted, per VideoStream loop).
- Mica C4 fixed in AppSession fontLocked/motionLocked (reread, change nothing if unreadable).
- docs/ROUND43_FINDINGS.md written; HANDOFF RESUME HERE updated.
- Item 4 (Screen tab smoothness): cause = phone 90 Hz panel -> 60 cap keeps 2 of 3 (11/22 ms cadence). Fix would set phone refresh to 60 while sharing = phone setting: ask Tj, not built.
- NEXT: pre-release review (one Agent) -> docs/PRERELEASE_REVIEW_v0.2.N.md -> fix High/Medium -> plain checkpoint release.
- RELEASED v0.2.297 (run 49043863347 green, main at 1f1a999). Review file docs/PRERELEASE_REVIEW_v0.2.297.md. Left for Tj: 60 Hz phone screen while sharing.

## 2026-12-13 round 43b (60 Hz)
- Tj said yes. MirrorRate + MirrorRatePlan built; run 298 (1cc3522) green NO_RELEASE.
- Review docs/PRERELEASE_REVIEW_v0.2.299.md: 1 Medium + 10 Low, all fixed (stub-compiled, 29 plan checks pass).
- Next: plain checkpoint = release 299; check CI; report to Tj.

## 2026-12-13 round 44 (Tj 00:51Z: own audit + Gemini v0.2.297 + Mica v0.2.297, implement agreed claims)
- Inputs saved: /mnt/project-files/linkmeter-reviews/inputs/Linkmeter_Release_Review_V0_2_297_Gemini_2026_12_12.md, LinkMeter_v0.2.297_audit_Mica.md
- Release 299 (60 Hz) CI run 49047972139 in progress when round 44 began.
- Plan: verdicts in docs/ROUND44_FINDINGS.md; build on branch claude/linkmeter-round43 (CI merges to main).

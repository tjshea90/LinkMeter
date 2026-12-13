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
### Round 44 verdict plan (decided; implement in this order, tick as done)
- [ ] G-B1/M-K4 keyboard reopen: keep caret through close (closedCaret), clear on show/hide/switch/end; remove reopenOnField in end/openDrawer/closeKeyboard/autoPause; cancel touch no reopen; fallback 64->40 dp; switch clears fieldWanted/fieldTapY
- [ ] G-B2/M-F3 BuiltInVideo.open(gone): head wait polls gone, awaitFirst(gone); mirror path returns if gone after endAndWait. Cross-slot NOT done
- [ ] G-B3/M-F2c 30 s no-video check through VideoRetry
- [ ] G-B4 mayClose guard on app= before newest-wins
- [ ] G-E1 Call: cached pool (no queue), not bounded queue
- [ ] G-E2/M-F8 VideoBeat dynamic sleep, IDLE 2000, beat write fail -> gone+close
- [ ] M-F1 helper alive tick: ScreenEncoder writes len 0 every 2 s idle after first picture; readers skip 0; VideoBeat stops beating + closes when helper silent 10 s (built-in only). Mica's keyframe probe REJECTED (still surface gives no frame)
- [ ] G-E3 Thumbs.peek + bindIcon skip letter on hit
- [ ] G-E5 adaptive stillTick
- [ ] G-A2 Http.enc in AppStream end()
- [ ] M-F2a no-host retry every 3 s both views; M-F2b Run app never-worked gets VideoRetry 3 starts
- [ ] M-F4 HEVC fail remembered 10 min
- [ ] M-F5 tryVideoAgain repost when appShown; returns reset after 30 s stable; 2 starts per return; ever-worked returns after 5 at 2 min -> 5 min
- [ ] M-F7 keep note text; M-F9 VideoWifi 10 s tail; M-F10 info text
- [ ] M-F12 phone ring last 20 video starts/ends in Probe; tablet counters in Information
- [ ] M-K1 am start -a MAIN -c LAUNCHER for display launches (openOnDisplay only; openOnScreen/Novig untouched)
- [ ] M-K2 APP_SHOWN from sole resumed app on success
- [ ] M-K5 Run app holds lines until first picture of a start
- [ ] M-K6 zone/full lift from picture bottom
- [ ] M-K8 font strict number + retry
- Not done (reasons): G-E4 not a bug (WakeTail 8/30 s); G-E6 no gain; G-E7/M-B2 deferred; G-A1 no effect; M-F6, K3, K7, K9, K10, K11, F11, F2d/e/f, cross-slot, auto-wake

## Round 44 status (2026-12-13)
- All planned code done; tools/test.sh rc 0; docs/ROUND44_FINDINGS.md written; HANDOFF updated.
- Run 300 (80343f3) = NO_RELEASE build check. Then pre-release review (fresh Agent) on git diff e707bcb..HEAD -> docs/PRERELEASE_REVIEW_v0.2.N.md; fix High/Medium; release; report.
- RELEASED v0.2.302 (run 302, b302e0d, main = b302e0d, 2026-12-13T01:41Z). Report sent next.

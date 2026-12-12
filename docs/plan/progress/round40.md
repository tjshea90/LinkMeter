# LinkMeter round 40 (task thread, 2026-12-12)
- Repo tjshea90/LinkMeter, clone /home/claude/linkmeter, branch claude/linkmeter-round40 from main 85d1faa. Progress notes name: round40.
- Sources (claims, verify in code): Claude REVIEW_v0.2.279.md (H1, M1-M5, L1-L10, Q1-Q6), Gemini release review (B1-B7, S1-S3, G1-G4, P1-P3, C1-C3), Mica audit (A1-A12). Uploads at /mnt/user-data/uploads/ (may vanish; copy into docs/review-inputs/).
- Tj approved (own words, Dec 12): "Yes, add review step" = separate fresh review session before every LinkMeter release; rule goes in CLAUDE.md; follow it this round with one fresh-context Agent reviewer (CLAUDE.md otherwise forbids subagents: this is the approved exception).
- Settled: no 3rd-party libs, targetSdk 34, Novig stays on phone's own screen, no phone screen resize, no phone setting changes beyond what LinkMeter already restores.
- Plan in scope: phone H1 newest-wins; Novig switch restores VD session first; M2 recover retry; M5/S1 batch shell + A3.2 journal after read-back + A3.3 isolated restore; M4 shifted Enter; M3 brought-to-front = failure + L5; C2 target==0 guard; B6 RemoteKeyboard; B7 sms cap. Tablet: B1 kb rotation; B4 dedupe + RECENT.closed; A11/L4 ctl-down not old phone; A1 switch generation; G1 sound icon; A4 retry; B5 detach; javadocs Q1-Q3.
- Deferred: G2 hub drawer, icon grid, Route 1, rotation resize, pinch, task cap, default anim mode, P2 wake lock, A5 hold time A/B, A7 badge redesign.

## Status 2026-12-12 (later)
- All planned fixes done; pushed as NO_RELEASE checkpoints 80fc97f (CI run 283 green) and de7c247 (pre-release R1-R7 fixes).
- Pre-release review by one fresh-context reviewer: docs/PRERELEASE_REVIEW_v0.2.285.md (R1,R2 Medium; R3-R7 Low; all fixed).
- HANDOFF.md RESUME block updated. Findings table docs/ROUND40_FINDINGS.md.
- Next: wait for CI on de7c247 green, then closing plain tools/checkpoint.sh (release), verify release, report to Tj.

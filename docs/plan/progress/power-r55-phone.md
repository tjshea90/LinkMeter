# power-r55-phone (phone side power/speed review, round 55) - notes

## State: DONE (WIP-saved on claude/power-r55-phone; parent integrates, runs the pre-release review, releases)
Report: docs/POWER_REVIEW_R55_PHONE.md (findings F1-F3, R1 with file:line evidence; checked-and-sound list; not built N1-N5;
trade-offs; battery estimates NOT MEASURED; what Tj should check; notes for the parent/tablet worker).

## Built
- F1 (Medium) CellRead + CellReadTest: status no longer runs a "dumpsys telephony.registry" Shizuku shell when Android answered
  (no service) or in airplane mode (deep sleep): 9 shells per deep-sleep BT visit -> 0; answers faster.
- F2 (Low) ReadAgain + ReadAgainTest; Updater: version kept per process, install log read once a minute + at once after an install.
- F3 (Low) ProfilePlan.checkAfterMs + ProfilePlanTest section 12; RemoteProfile CHECK: one end at a time, RuntimeException caught
  (no crash loop), backoff 30 s..5 min after failed ends.
- R1 (Low) Priv.run reader + Screen inject-out reader catch RuntimeException (Shizuku dead binder would have crashed the app).

## Checks
- /home/claude/lmcheck/check.sh -> exit 0; bash tools/test.sh -> exit 0; mutation checks of each new test caught.
- Not edited: HANDOFF.md (parent writes RESUME HERE). Shared code touched: Updater.versionCode/versionName (memoized; neutral on tablet).

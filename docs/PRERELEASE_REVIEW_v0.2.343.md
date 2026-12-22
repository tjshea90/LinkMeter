# Pre-release review for v0.2.343 (round 64)

Diff reviewed: `b2d12a5..0e9d0a7` (v0.2.339 to the round's work), by one fresh-context reviewer that got only the diff, the repo and
the task's sources. 2026-12-22. It ran `tools/test.sh`, `assembleRelease` and `HoldAwakePreviewTest` (passes; fails on the
v0.2.339 `ScreenTab` / `AppStream`). Verdict: **ready to release; no High or Medium.** Nothing was run on a device.

| Id | Sev | Finding | Done |
| :- | :- | :- | :- |
| R1 | Low | After a given-up "try again" screen the tablet now times out; "continue" kept the used-up retry count, so one busy answer gave up again at once. | FIXED: `AppStream.gaveUp`; the next `startVideo` counts from nothing. Checked in `HoldAwakePreviewTest`. |
| n1 | note | A log locked or switched off DURING a held `/activity/log` ask answered `locked:false` with no rows (v0.2.339: `locked:true`). | FIXED: `ActivityApi.rows` also reads again when the log is gone. Checked in `ActivityCursorTest`. |
| n2 | note | A video restarted by itself after a give-up screen (surface made anew) left the screen free until its first picture. | FIXED: `startVideo` takes the screen (`keepScreenOn(true)`); every caller already refuses while paused. |
| n3 | note | Older: a Screen tab touch line still connecting when Run app covers the tab was adopted under it. | FIXED: `connectCtl` also drops it when `appShown`. |
| n4 | note | Older, reading only: tapping "Messages app" on Texts while the Run app list from the Screen tab is still loading (after Home/Recents) replaces the hooks, so the Screen tab stays blank until the app is restarted. | OPEN on purpose: not from this round, a very narrow window, and it is in the hook hand-over that had its own High finding before. |

The fixes (made after the review) were checked with `tools/test.sh` (exit 0), `assembleRelease` (exit 0) and `HoldAwakePreviewTest`
(2 tests, pass); they were not sent to a second reviewer (the project allows one).

Also noted by the reviewer, no change: after Home and back, a PAUSED Run app window no longer receives the phone's clipboard copies
until "continue" (the Screen tab's duplicate line under it used to); tablet-to-phone copy is as before.

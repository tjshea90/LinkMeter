# Pre-release review, v0.2.303 (round 45: the 2026-12-13 merged audit of v0.2.302)

Reviewer: one fresh-context reviewer (the Agent tool), given only the diff, the repo and the audit's claims. The writing session
could not run Gradle (no Android SDK in this sandbox: CI builds it); `tools/test.sh` passes here. Nothing was run on a device.

| # | Sev | Where | Finding | What was done |
|---|---|---|---|---|
| 1 | High | `MainActivity.java:694` | My first change of `REQ_VPN` from 11 to 12 collided with `REQ_ACTIVITY_VPN` (12): `onActivityResult` would send the Activity Log's VPN answer into the Fast Wi-Fi branch. | Fixed: back to 11. The audit's "two request codes are both 11" (`REQ_CALLS` and `REQ_VPN`) was never a clash: one is answered in `onRequestPermissionsResult`, the other in `onActivityResult`. Item 24 is closed as not a bug. |
| 2 | Medium | `FastDirect.rollback` | A start that timed out may still be creating the group; with the mode already off, `end()` removes nothing and the group appears next to the restored hotspot. | Fixed: `rollback` calls `remove(5000L)` first (OPS is held, the monitor is reentrant). |
| 3 | Low | `FastDirect.on` | An hotspot state of "unknown" (null) counted as on, so a failed switch could turn on a hotspot that was off. | Fixed: only a state known to be on (`Boolean.TRUE`) is switched back on. The stop still happens for "unknown", as before. |
| 4 | Low | `FastDirect.rollback` | `hotspot_on` (DeepSleep.wake) can take seconds while OPS is held; `end`/`pause`/`resume` wait behind it. No deadlock (reentrant, no calls back). | Accepted: the same lock order as `off()`. |
| 5 | Low | `Http.readHead` | Only `Screen.body` was clamped; other handlers still saw a negative `r.length`. | Fixed at the source: `Http` parses `Content-Length` as `max(0, n)`; `Screen.body` keeps its own clamp. |
| 6 | Low | `SmsApi.java` | A duplicate arriving during `outbox.add` (a short disk write, before the id exists) still gets `ok:true id:""`. | Left open on purpose: the window is the length of one small file write; the tablet treats `ok:true` as recorded and the next list shows the one copy. Closing it needs a "busy" reply and an old/new protocol decision. |
| 7 | Low | `SmsOutbox.add` | When `save()` fails, `prune()` already dropped older entries from memory. | Accepted: the failure is itself a full disk; the next successful save rewrites the log. |
| 8 | Low | `TextThread.cidOf` | Entries stay when a temp is dropped by other paths (a few bytes each, one per sent bubble, gone with the thread). | Accepted. |
| 9 | Low | `AppStream.ended` | `stopSound()` on every reconnect cuts a healthy sound for the length of the reconnect. | Accepted: that is the price of not leaving a dead socket (audit item 10). |
| 10 | Low | `MainActivity` | The same-tab guard removes any "tap the tab again to reset it". | Accepted: nothing relied on it; `openTab` and permission results still rebuild. |

Reviewer's categories with no finding: item 1 (no race: `surfaceReady`, `paused` and `gen` cover it), item 3 (both callbacks come from
the one `loop()` thread), item 11 (`close()` from the reader thread: idempotent, no deadlock, `setSoTimeout(0)` so a quiet line does
not end the read), item 12 (closing the stream ends the read; the loop reports the decoder's reason), items 9, 14, 15, 22, compile
errors by reading, old/new phone-tablet mixes (the cid is ignored by an older phone).

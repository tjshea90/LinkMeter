# Pre-release review for v0.2.316 (round 51: new texts that never showed on the tablet)

Reviewer: one fresh-context reviewer (the Agent tool) that did not write the code. It got the diff `origin/main...claude/texts-sync-r51`
(one commit, 590636c, on top of v0.2.314), the repo and the user's words; not the writer's reasoning.
The user's words: "Fix the glitch in my linkmeter app that doesn't properly update text messages. When i looked at the phone, i had a new
text message from a contact, but on linkmeter on the tablet, it didn't show any new text messages, and it never showed up at all."

Every finding below was checked in the code before anything was changed (the user's rule, 2026-12-12: "Do not assume correctness").

Result: no High; 1 Medium; 4 Low; all fixed.

| # | Sev | Finding | Checked in code | Done |
|---|-----|---------|-----------------|------|
| R1 | Medium | An answer left over from an earlier visit (a failed read can take 90 s: `RemoteSms.READ_MS` 45 s, asked twice) is still counted busy, so the new visit's first stamp answer fetched nothing (`due()` false), and when that old answer ended it removed the new visit's waiting retry: only the saved copy for up to 25 s. Same pattern in `TextThread.afterFetch`. | True: `onNews(first)` gated on `listDue.due()`; `afterList` removed `listRetry` for any answer. | The first stamp answer always fetches the list; `afterList`/`afterFetch` touch the waiting retry only for an answer of the current visit. |
| R2 | Low | The poll's own look (`listDue.due()` in the loop, `onNews` on `!changed`) fetched at once, skipping the 3 to 30 s wait: on an old (v1) phone every 3 s while failing. | True. | `listRetryPending` / `retryPending` (UI thread): while a retry waits, the poll's look leaves it alone. |
| R3 | Low | The next stamp answer cleared the "could not be reached" line while the list was still behind: an old list that looks current, the very symptom. | True (`onNews` cleared `problem` unconditionally). | The line is cleared by the stamp only when the list is not behind; a shown list clears it (`loadThreads`, `renderList` redraws the banner). |
| R4 | Low | A newly opened conversation whose FIRST load failed was never asked again (`FetchDue` starts with nothing due). | True (`want == have == 0`). | `TextThread` constructor calls `due.stale()`. |
| R5 | Low, older than this round | The polling and badge-watch threads caught only `Off`, `IOException`, `InterruptedException`: a RuntimeException ended the only source of news until the tab was entered again (a real "never showed up" path, no concrete trigger found). | True (`startPolling`, `watchLoop`). | Both loops treat a RuntimeException like an IOException (wait, ask again). |
| R6 | Info | On the old code the phone's 30 s safety look usually causes a second stamp change, so "never" fits an RCS chat (not in Android's SMS database) at least as well. Phone side checked and correct. | Agreed: `SmsStore.stamp` safety look, `SmsApi.stamp` re-looks every second. | Said plainly to the user; question kept in HANDOFF. |

Accepted (not changed): an answer of an earlier visit that fails still counts as a failure for the wait before the next try (it can
double the first wait of the new visit once, 3 s to 6 s). Harmless; left as is.

Checks after the fixes: `tools/test.sh` green (FetchDueTest 2021/2021 checks); the whole app type-checked with javac against Robolectric's
android-all 14 (only BootAssist and Priv fail, the Shizuku jars could not be downloaded: Maven Central answered 429; the usual baseline);
CI run 315 built the pre-fix step green. The reviewer's points R1 to R5 were read again against the fixes.

# Pre-release review of round 41, guarding v0.2.290 (`git diff v0.2.285..HEAD`, branch `claude/linkmeter-round41`)

The number is the CI run that publishes the release (run 287 built the round's code without a release, run 288 failed to compile the fixes (a
parameter named like a local in confirmOnDisplay), run 289 built them green, run 290 is the closing release); if it differs, the `note:` commit after the closing save says which.

Reviewer: ONE separate, fresh-context session that did not write the code (CLAUDE.md "REVIEW BEFORE EVERY RELEASE"). It got the diff since
v0.2.285, both outside reviews (`docs/review-inputs/v0.2.285/`), `docs/ROUND41_FINDINGS.md` and the repo, and was told to check every
claimed fix and every "wrong / partly / deferred" verdict independently. Nothing was run on a device. `bash tools/test.sh`: 30 cases, 0
failed. GitHub compiled the reviewed commit 537751c (run 287, green, merged without a release).

## Its summary

Most rows of ROUND41_FINDINGS.md do what they say; no lock-order problem (AppDark and AppSession only take LOCK inside WORK, LAUNCH_LOCK
takes no other lock); AppStream's new fields are touched on the UI thread only and `homeAsking` is always reset; older tablet (no `rw=`)
and older phone (ignores `rw=`) both stay safe. Two Medium findings, the rest Low. One verdict in the table was wrong (M B7 "motionBack is
not a bug"), corrected below and in ROUND41_FINDINGS.md.

## Findings and what was done

| ID | Severity | Where | What the reviewer found | Done |
|---|---|---|---|---|
| R1 | Medium | Screen.java, the Novig refusal path | The new 1.5 s wait and second `restoreBeforeRealScreen` had no `gone` check, nor did `AppSession.begin`; an old Novig request on a slow Shizuku could reset a newer request's session count, and the location could then be switched off under a running Novig (inferred). | **Fixed.** `gone` is checked after the first restore, after the 1.5 s wait, and an ended request begins no session. |
| R2 | Medium | AppSession.motionBack, keyboardBack | `Priv.run` does not throw for a slow or empty shell answer. motionBack then saw every scale as "changed by the user", cleared its journal and said "animations back" with the scales still 0; keyboardBack disabled the tablet's keyboard and cleared its journal without setting the user's own. `holding()` then read empty, so the new Novig guard let Novig open on a changed phone. | **Fixed.** motionBack returns "animations NOT back: could not read them" (journal kept, retries go on) when the read timed out or any scale is missing or empty; keyboardBack returns "keyboard NOT back: could not read…" and disables nothing unless the read gave a real keyboard id. ROUND41_FINDINGS.md row corrected. |
| R3 | Low | AppDark | (a) `active()` is the global count, not this video's; (b) `restore()` cancelled PANEL_CHECK even when the panel did not come back on; (c) the Novig guard ignores a panel still held off. | (b) **Fixed**: when the panel is still off after `restore()`, PANEL_CHECK is posted again (the behaviour before round 41). (c) **Journaled** ("could not be undone yet"); the panel does not change Novig's settings, so it does not refuse Novig. (a) **Left**: needs a Run app video ending exactly while a Screen-tab mirror with panel off starts; a per-start token is a bigger change for an edge the mirror's own end undoes. |
| R4 | Low | AppStream.connectCtl | (a) With held lines and the line down, a retry every 5 s for as long as the view is open; (b) a 3 s connect timeout means the 1 s retry saves a tap only when the failure is fast. | (a) **Fixed**: `HeldLines.hasFresh(now)` (tested); a retry is scheduled only while a held line can still be sent. (b) **Noted** in the device checks: a refused connect (helper restarting) is helped, a silent phone is not. |
| R5 | Low | Screen.launchHere | Default words and the tablet's words joined could be cut at RealScreenRules' 400-character / 30-word limit. | **Fixed**: each list is checked on its own. |
| R6 | Low | Screen.launchHere / confirmOnDisplay | (a) An unconfirmed switch (superseded or taken as done) became the next switch's "before", which can make HANDED_OFF wrong; (b) a refused request raised LAUNCH_SEQ and cut short a running switch's check. | **Fixed**: `APP_SHOWN` is the app only when the switch was seen on the display, else "" (HANDED_OFF off for the next switch); the refusals run before LAUNCH_SEQ is raised and again under the lock, and display 0 is never used. |
| R7 | Low | AppSession.begin | The single settle wait also moves the keyboard, location and animation writes before the re-layout; if One UI drops one during the density change it reads back "NOT used" (fails safe). | **Device check** added: cold Run app start with text size, density, keyboard and animations: Probe "Run app settings:" should show all four set. |

The reviewer also agreed, from the code, with every other row of ROUND41_FINDINGS.md (fixed rows and the reasons for "partly", "wrong",
"not in scope" and "deferred"), and noted that G B1's "wrong as written" reason matches the round-40 code but the Android internals were
not confirmable here (inferred); the new 4 s window makes it not matter.

After the fixes: `bash tools/test.sh` 30 cases, 0 failed (HeldLinesTest has the new `hasFresh` checks); the fixes were read again against
each finding; GitHub compiled them in run 289 (green) before the release.

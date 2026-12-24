# Pre-release review for v0.2.355 (round 70, automatic improvement run)

Diff reviewed: `v0.2.353..3205667` without the notes, by one fresh-context reviewer that got only the diff, a copy of the repo, `CLAUDE.md` and one sentence on what the
change is for. 2026-12-24. In the copy it ran `tools/test.sh` (exit 0), compared both builds (one manifest value differs, all 925 compiled classes and all resources are
identical), and read and drew the screens on Android's own Android 10 and 17 images, day and night.
Verdict: **release; no High, no Medium.** Nothing was run on a device.

| Id | Sev | Finding | Done |
| :- | :- | :- | :- |
| R1 | Low | The phone's black screen (option "Black screen on the phone while an app is shown", off by default) has the same weakness, in v0.2.353 too: `BlackoutActivity` has no `uiMode` in the manifest, is rebuilt when the phone's dark theme switches, and closes because `allow()` lasts 20 s. | LEFT, checked in the code and true: older than this round and another part of the app; this round is one change. Cure for a later round: `uiMode` in that entry too; the reviewer tried it, the black screen stays. |
| N1 | note | When the tablet's Battery saver came on by itself, an unattended Run app was cut off by accident and the tablet could sleep. Now it plays on and holds the screen on, as Run app is meant to. | No change needed; said in the release's message to the owner. |
| N2 | note | Two hidden shades of Android 17's own theme differ by night (a progress bar's grey track, the background of Android's text popups); an open tab keeps the old shade until it is opened again. | Not worth a rebuild. |

Only the real devices can tell: Samsung's own theme; live video or an open keyboard in Run app at the moment of the switch; whether the tablet also changes its text
size with Battery saver (that would still rebuild the screen, in order).

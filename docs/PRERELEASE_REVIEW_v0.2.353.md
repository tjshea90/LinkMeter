# Pre-release review for v0.2.353 (round 69, AI Hub merged audit)

Diff reviewed: `v0.2.351..fb1afeb`, by one fresh-context reviewer that got only the diff, the repo and the list of audit items.
2026-12-23. In a copy it ran `tools/test.sh`, `tools/fast_e2e.sh` (41 checks) and `tools/activity_e2e.sh` (26 checks): all pass.
Verdict: **ready to release; no High, no Medium.** Nothing was run on a device.

| Id | Sev | Finding | Done |
| :- | :- | :- | :- |
| R1 | Low | With two copies of the main screen (one opened from a notification) the second copy's Run app replaced the first one's hooks without telling its Screen tab, which stayed blank. Older than this round. | FIXED: `AppStream.pick` also pays the debt when the hooks belong to another copy. Checked in `AuditR69PreviewTest`. |
| R2 | Low | Raw Java errors left in `Reach` (a cut-off answer: "null"), `BootDriver`, `PhoneSound` and the file transfers. | FIXED in the first three (`Client.say`). LEFT in `Transfers` / `TransferEngine` with this reason: that code runs on both devices and has no Android in it, so "the phone" would be wrong on the phone, and it reads the original message for "no space"; a transfer still says which file failed and that it failed. |
| R3 | Low | "Turn off and erase the log" while the engine is just being put back: a few unreadable rows (sealed with the erased key) could bring the file back. | FIXED: the service's STOP step erases again when there is no password any more. By reading only. |
| N1 | note | Half-closed connections now live until the app closes them (F1): at most 1024, 2 h without a packet, download buffer freed; the phone's relay keeps two 64 KB buffers per pair, as for any idle open connection. | No change needed. |
| N2 | note | If the hotspot drops during Run app and the tablet times out, the window pauses and needs "Tap here to continue". | Follows from F8; said in the release text. |

The fixes were made after the review and checked with `tools/test.sh`, `assembleRelease`, `AuditR69PreviewTest` and
`HoldAwakePreviewTest`; they were not sent to a second reviewer (the project allows one).

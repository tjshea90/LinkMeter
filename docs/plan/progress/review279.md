# Review of v0.2.279 (round 39) - report task, branch claude/review-v0279 (from 06b7baf)
Task: Tj asked for a full review (bugs, speed, code, GUI, battery/CPU/GPU, feature ideas) as a report file. NO app code changes.
Output: docs/REVIEW_v0.2.279.md + copy to /mnt/project-files/linkmeter/.
Findings so far (code-confirmed unless said):
- H1 Screen.appDisplay is one static; old stream's finally sets 0 unconditionally (line ~1031) and a Screen-tab stream sets 0 at start (1025): after a reconnect overlap touches (ctl target) and /screen/launch stop working. Fix: CAS per display id.
- M launchHere: am start of an app whose task lives on display 0 -> "brought to the front" counted as started (MenuScan.started); no awaitFirst-like check.
- M Shift+Enter dropped when RemoteKeyboard canType (Screen.ctl: keyOf only), so Run app with kb=1 gets plain Enter (field decides).
- M recover() only at SenderService start; Shizuku down at boot -> animations/density stay changed until next service start.
- L switchTo RealScreen path: old end() runs after new show() (dismiss listener is posted): closeOwed set true after new show.
- L DESTROY_CONTENT_ON_REMOVAL: apps stacked on the display die with it; recents after reconnect start cold (plan says "as it was").
- L HeldLines: silent socket loss not covered (send() only holds when ctl dead).
- L launchHere no phone-side RealScreenRules check.
Next: TypingMirror, SmsStore/ThreadListRules diff, RemoteField, ScreenPrefs/AdvancedPanel, then whole-app perf pass.

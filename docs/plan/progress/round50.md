# Round 50: shared copy and paste (LinkMeter) - working notes
Ask (Tj, Dec 16): share copy/paste phone<->tablet; example: copy a link inside Run app, paste on tablet. Both ways.
Repo tjshea90/LinkMeter, branch claude/clipboard-share-r50 from main 66f9bd4 (v0.2.312). Clone /home/claude/linkmeter.
Design (checked in code + AOSP ClipboardService):
- Phone reads clipboard through the shell touch helper (ShellMain inject, uid 2000). Shell has READ_CLIPBOARD_IN_BACKGROUND (AOSP Shell manifest), so it can read and watch the clipboard while Run app shows. Direct IClipboard binder (not ClipboardManager: Samsung's SemClipboard wrapper crashes as shell, scrcpy #6224).
- Helper: "c w" watch (listener), "c g" read, "c s <b64>" set; prints "CLIP flag b64" / "CLIPSET OK|ERR".
- Phone app Screen: ctl line "c 1" subscribes, X-Caps "clip"; phone writes "clip <seq>" line to the tablet; GET/POST /screen/clip.
- Tablet: on "clip" line -> GET /screen/clip -> set tablet clipboard + toast. On Run app window focus -> tablet clip newer (timestamp) and not ours -> POST to phone.
- Option "Share copy and paste" (on), panel button "Clipboard" manual both ways.
- Known: phone shows "Shell pasted from your clipboard" toast once per copy (shell lacks SUPPRESS_CLIPBOARD_ACCESS_NOTIFICATION). Locked phone: reads return nothing.
Next: code ShellMain, Screen, ClipRules (pure + test), tablet ClipShare, AppStream, ScreenTab.

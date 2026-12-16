# Shared copy and paste between the phone and the tablet (round 50)

Tj asked: "make a way for me to share copy and paste between phone and tablet, for example, i want to copy a link from the run app
feature which is showing me the phone screen, but paste it into the tablet". Built both ways, text only.

## What the user does

- **Phone to tablet (by itself).** While Run app or the Screen tab shows the phone, copy something in the phone app (press and hold,
  Copy, or the app's own Copy link / Share > Copy). A moment later the tablet shows "Copied from the phone: ..." and the text is on the
  tablet's clipboard: paste it in any tablet app.
- **Tablet to phone (by itself).** Copy something in a tablet app, then go back to Run app or the Screen tab. When LinkMeter's window
  comes back to the front, the copy goes to the phone ("Copied to the phone: ..."): press and hold in the phone app and Paste.
- **By hand.** Run app's side panel (swipe in from the right edge) has a **Copy paste** button: "Paste the phone's copy here (on the
  tablet)", "Send the tablet's copy to the phone", and a switch for the automatic sharing ("Stop sharing copy and paste by itself" /
  "Share copy and paste by itself"; `ScreenPrefs.clipShare`, default on). A change of the switch counts from the next Run app or Screen
  tab connection.

## How it works

Android 10 and newer let an app read the clipboard only while it has the focus (or is the keyboard). On the phone LinkMeter never has
the focus while the tablet shows a phone app, so the phone side goes through the shell helper that already injects touches
(`ShellMain inject`, started by Shizuku, uid 2000). Android's own Shell package holds `READ_CLIPBOARD_IN_BACKGROUND`, which
`ClipboardService.clipboardAccessAllowed` lets read and watch the clipboard whatever has the focus.

- `ShellClip` (in the helper) talks to the clipboard binder directly (`ServiceManager.getService("clipboard")`,
  `IClipboard$Stub.asInterface`) in the name of `com.android.shell`, NOT through ClipboardManager: Samsung's ClipboardManager goes through
  SemClipboardManager, which fails for the shell user (scrcpy issue 6224). Methods are found by name and their arguments filled by type
  (package, attribution tag, user, device id), so the Android 10 to 16 shapes all work. Helper lines: `c w` (start watching), `c g`
  (read now), `c s <base64>` (set). Answers: `CLIP <kind> <base64|->`, `CLIPSET OK|ERR ...`, `CLIPGET ERR ...`, `CLIPWATCH ERR ...`.
  Kinds: `t` text, `s` text the copying app marked sensitive (Android 13 `EXTRA_IS_SENSITIVE`), `n` nothing (a picture, or the phone
  locked), `b` too long (over 100,000 characters; sent without its text). A link copied as a URI (http, https, mailto, tel) counts as
  text. The helper's own set is not reported back as a change (`ClipRules.isEcho`).
- `PhoneClip` (phone app) keeps the newest text the helper reported and tells every touch line that asked (`c 1`) with a one-word line
  `clip`. The text itself never goes down the touch line (its lines are ASCII and at most 200 characters).
- `GET /screen/clip` answers `{"ok":true,"k":"t","t":"..."}` (the newest text, or with `?fresh=1` a read now). `POST /screen/clip` with
  the UTF-8 text as the body puts it on the phone's clipboard. Both need the pairing token like every other request, both use the touch
  helper (started for the request and stopped after when no touch line keeps it running), one at a time. The touch line's `X-Caps` now
  says `clip`, so a newer tablet never sends `c 1` to an older phone (and an older tablet, which never sends it, is unchanged).
- Tablet (`ClipShare`): on `clip` it asks `GET /screen/clip` and puts the text on the tablet's clipboard unless it is there already. On
  window focus (Run app's dialog, and the Screen tab through `Tab.onFocus`) it reads its own clipboard and sends it when
  `ClipRules.shouldSend` says so: the copy's own time (`ClipDescription.getTimestamp`) is newer than the newest one already handled
  (`ScreenPrefs.clipSeenTs`, a time only; taking the phone's copy moves it past the tablet's own set). Only when Android gives no time does
  the text decide (not the text that last went across, `lastShared`, in memory only). So a copy is sent once, the same text copied again
  later goes again, and what came from the phone never goes back.

## What stays private

The text goes only between the two devices over the hotspot link, like every other LinkMeter request, behind the pairing token. It is
never written to a log, the Probe, a file or a setting: the phone keeps the newest text in memory only (it is gone when the phone app's
service or the helper stops), and the tablet keeps in memory only the last text it shared. The messages show a 40-character preview; a
copy the phone's app marked sensitive (password managers, one-time codes) is shown as "hidden text" and is NEVER brought to the tablet by
itself: the automatic fetch gets only its kind (the phone leaves the text out unless the request is the button's `?fresh=1`), and only
the Copy paste button brings it. A tablet copy has no such mark on Android 10, so the "Copied to the phone" message shows its first 40
characters whatever it is.

## Limits (what Android does, not LinkMeter)

- **Android's message on the phone.** Android 12 and newer may show "Shell pasted from your clipboard" (or Samsung's wording) once for
  each new copy the helper reads, because the Shell package is not among those that skip it. It shows on the phone's own screen (in the
  Screen tab you see it; for an app on LinkMeter's own display in Run app you may not). The helper reads only while a tablet listens:
  once the last Run app or Screen tab connection closes it stops reading (`c u`). Turning the automatic sharing off counts from the next
  connection (the button still works).
- **A locked phone reads as empty.** Android gives nothing while the device is locked.
- **Text only.** Pictures and files are not shared (the Files tab moves files).
- **Tablet to phone needs the window to come back.** Android 10 lets the tablet read its clipboard only while LinkMeter has the focus,
  so a copy goes when you come back to Run app or the Screen tab, or with the button. A copy made without leaving Run app (in its own
  typing box) goes with the button.
- Up to 100,000 characters.

## Not verified (no device here)

All of this was compiled and its rules tested offline (`tools/test/ClipRulesTest.java`), but not run on the Galaxy A15 or the tablet:
whether Samsung's clipboard service accepts the shell's direct calls and reports changes to the shell's listener, the exact phone
message, and how quickly the tablet shows the copy.

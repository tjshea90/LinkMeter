# Pre-release review for v0.2.296 (round 43)

Reviewed: the full diff `git diff v0.2.293..HEAD -- app tools` on branch `claude/linkmeter-round43`, HEAD `47f5e38`, read against the
surrounding code, the four review inputs in `docs/review-inputs/v0.2.293/`, Tj's seven reports and `docs/ROUND43_FINDINGS.md`. A fresh
reviewer that did not write the code. `tools/test.sh` passes here (every suite 0 failed). The app could not be compiled in this sandbox
(the Android Gradle plugin cannot be downloaded), so compile errors rest on CI; nothing suspicious was seen in the new code.

## Findings

### R1. A failed switch can be reported as opened, or follow the wrong app, from a stale "shown"
- Severity: Medium
- Where: `Screen.java:1789-1798` (reads `ONLY_ON_DISPLAY`), `Screen.java:1863-1864` (the only place it is set),
  `AppStream.java:1419-1428`
- What is wrong: `ONLY_ON_DISPLAY` is set only inside `confirmOnDisplay`. When `launchOnDisplay` fails (an `am start` error, Shizuku
  restarting, so `Priv.run` throws), `confirmOnDisplay` is not run, and `launchHereLocked` still reads `ONLY_ON_DISPLAY`. It then holds the
  value from the previous switch, possibly on an earlier display of an earlier Run app session, since it is one static that is never
  cleared. That stale value is written into `APP_SHOWN` and sent as `"shown"`.
  The tablet's `really.equals(newPkg)` branch, "it came up after the phone's last look", can in fact only be reached with a stale value.
  When `confirmOnDisplay` itself fails, the verdict and `ONLY_ON_DISPLAY` come from the same `out`. If that look showed `newPkg` alone on
  the display, `where()` would have returned HERE and there would be no error. So whenever this branch fires, the launch really failed.
- Scenario: Tj switches to A (confirmed, so `ONLY_ON_DISPLAY = A`). Inside A he taps a link that opens B on the same display. He opens the
  drawer and taps A to go back, and `am start` fails (Shizuku busy). The phone answers `{"err":..., "shown":"A"}`, and the tablet sets
  `opened = true`. No toast appears, and B stays on screen: a tap is lost silently. A failure that names another app C makes the tablet
  "follow" the stale A in the same way (label, Close, Last app all wrong), which is Tj 4 again.
- Fix: set `ONLY_ON_DISPLAY` to `""` at the start of `launchHereLocked`, before `launchOnDisplay`. Better still, return the value from
  `confirmOnDisplay` in a local array instead of a static, and send `"shown"` only when `confirmOnDisplay` ran on this switch. On the
  tablet, drop the `really.equals(newPkg) -> opened` shortcut: it cannot be true with a fresh look.

### R2. Held sideways, the right-edge swipe to the side panel falls under the tablet's navigation bar
- Severity: Medium (High if Tj uses Run app sideways; Android 10 places the bar on the side on this 565 dp screen)
- Where: `AppStream.java:486-489` (the root padded by the stable insets), `AppStream.java:1499` (`EdgeSwipe.atEdge(e.getX(), e.getY(),
  getWidth(), getHeight(), edgePx)`)
- What is wrong: the navigation bar is now always shown. On Android 10 the bar moves to the right side in landscape when the shortest
  side is under 600 dp, and this tablet is 600 px at 170 dpi, about 565 dp. The window is laid out under the bar
  (`LAYOUT_HIDE_NAVIGATION`), and the root pads itself by `getStableInsetRight()`. But `EdgeRoot` still measures the edge zone from
  `getWidth()`, which includes that padding. The zone is the last 22 dp, entirely inside the roughly 48 dp under the bar, where this window
  never receives a touch.
- Scenario: Run app with an app on its own display, tablet held sideways (the app display follows the stage shape). Swiping in from the
  right edge never opens the side panel. That panel holds Close, the apps drawer, the keyboard and Location, and `showPanel()` has no other
  caller (`AppStream.java:1528`). Before this round the bar was hidden, so the zone was reachable.
- Fix: measure the edge from the content edge: `EdgeSwipe.atEdge(e.getX(), e.getY(), getWidth() - getPaddingRight(), getHeight() -
  getPaddingBottom(), edgePx)`, and the same for the band check. Test with the tablet turned both ways.

### R3. A tap on a button next to the field, or a scroll that starts near it, reopens the keyboard
- Severity: Medium
- Where: `AppStream.java:521-527` (posted on every touch-up), `AppStream.java:1155-1172` (`reopenIfOnField`)
- What is wrong: every finger lift posts `reopenOnField` while the phone's field keeps focus. Whether the touch was on the field is judged
  by its down Y alone, within 64 dp of the caret line (or of the tap that first opened the keyboard). It does not check X, and it does not
  check whether the touch was a tap or a drag.
- Scenario: Claude Duet, with the prompt at the very bottom (Tj 2's app). Tj types and closes the keyboard with Back, and the field keeps
  focus, as chat apps do. He taps the Send button or the attach button on the same row, or he scrolls the conversation with a swipe that
  starts just above the prompt. 350 ms later the keyboard opens again, and `panBottomAware` lifts the whole picture by the keyboard,
  covering the answer he wanted to read.
- Fix: only for a tap (down to up under the touch slop and under about 300 ms; the listener already gets d/m/u), and only within the
  caret's line band (about ±16 dp). When the caret's X is known, also check the tap's X against the field's side of the screen. Otherwise
  keep the "where the opening tap was" test, with a tighter 24 dp.

### R4. Backspace no longer reaches apps that act on the key itself
- Severity: Medium
- Where: `RemoteKeyboard.java:159-172`
- What is wrong: with no selection, Backspace and Delete now go through `deleteSurroundingTextInCodePoints`. This keeps the order of a
  correction, but it removes what the key press did in two kinds of field:
  - Fields that are empty, or whose caret is at the start: the delete does nothing, while the key event used to reach the app's own
    `onKeyListener` or JavaScript `keydown`. Examples are code boxes split one digit per box, which move back to the previous box on
    Backspace in an empty box (sign-in and 2FA screens), chip and recipient fields that remove the last chip, and mention pickers.
  - Views that use a "dummy" `InputConnection` (`BaseInputConnection(view, false)`: terminals, games, remote-desktop and canvas apps).
    There `deleteSurroundingText` edits a private buffer the app never sees, so Backspace stops working in them entirely. `commitText`
    still works, because dummy mode turns text into key events.
- Scenario: an app's six-box sign-in code screen. Tj mistypes the third digit, so the fourth box has focus and is empty. Backspace on the
  tablet does nothing; before, it went back a box.
- Fix: send the key as before when the field type is `TYPE_NULL` (`(fieldType & 0xf) == 0`), or when
  `ic.getTextBeforeCursor(1, 0)` (or `getTextAfterCursor` for Delete) comes back null or empty. Use the in-field delete only when there is a
  character to delete. That keeps the correction fix, which only ever deletes characters that are there.

### R5. A refusal that cannot pass is now retried three times, then retried every 2 minutes for ever
- Severity: Medium
- Where: `ScreenTab.java:1005-1008` (`retry.ended`, then `fallBack(why, true)`), `ScreenTab.java:1065-1078`, `ScreenTab.java:1081-1096`
- What is wrong: every end before the first picture now counts as a soft failure: a phone message (`len < 0`, for example the phone's
  "screenrecord does not run here" `sendError`), a non-200 refusal, or a connect error. Before, `!gotFrame` went to pictures at once.
  - A phone whose recorder cannot run now spends three full starts first, about 3 × 5 s of screenrecord tries on the phone plus 0.6, 1.2
    and 2.4 s of waits, before pictures. Before it was one start.
  - After that, `tryVideoAgain` switches pictures off every 20 s, 40 s, 80 s and then every 2 minutes for as long as the tab is open.
    Each time the `SurfaceView` comes back empty, and the phone runs its recorder twice again before the next fall to pictures.
  This also costs speed, and the still pictures stop for several seconds each round.
- Scenario: built-in engine off and screenrecord refused on the phone (Battery Saver, or a vendor block). The Screen tab blanks for about
  5 to 8 s every 2 minutes, indefinitely.
- Fix: carry "the phone said why" through `onEnd`: a `len < 0` message, or a refusal status from the head. Treat it as hard: go to pictures
  at once with `soft = false`, as before, or at least with no automatic return after the first one. Keep the soft path for ends with no
  answer: a timeout, a reset, a closed socket.

### R6. Auto-correct is forced on plain and web text fields that chose to leave it off
- Severity: Low
- Where: `RemoteField.java:109-120`
- What is wrong: dropping `AUTO_COMPLETE` is the real fix for Tj 5. But adding `FLAG_AUTO_CORRECT` to every variation 0 (plain) or
  0xa0 (web edit text) field overrides the one way an app or a page says "no corrections". A plain `TYPE_CLASS_TEXT` field is how most apps
  ask for no auto-correct, and Chromium leaves the flag out exactly when the page set `autocorrect="off"`, which login forms do on the user
  name.
- Scenario: a website's sign-in user name field (`autocorrect=off`), or a promo-code or handle field in an app. The tablet keyboard now
  replaces "tjshea" with a dictionary word on the space or the next tap, and the wrong text goes to the phone.
- Fix: add `FLAG_AUTO_CORRECT` only when the phone field had `AUTO_CORRECT` or `AUTO_COMPLETE` (the app wanted help and was only showing
  its own completions), or limit it to the message variations (0x30, 0x40, 0x50) and multi-line fields. Leave plain and web fields as the
  app sent them.

### R7. The new 25 s head wait is cut at 20 s by `noPictureCheck`, which also skips VideoRetry
- Severity: Low
- Where: `VideoStream.java:292` (25 s), `ScreenTab.java:1040-1047` (8 s, then 12 s, then `stopVideo` and `fallBack(..., fed == 0)`)
- What is wrong: a start that is still waiting for the phone's head (an H.265 try that fails, then H.264, which is Gemini C2's case) is
  ended by `noPictureCheck` at 20 s, before the 25 s limit. It goes straight to pictures through `fallBack` and never through
  `retry.ended`. So a reconnect after a stream that had worked falls to pictures after one slow try, not after six, which contradicts
  "never gives up while the stream had worked".
- Fix: in `noPictureCheck`, when `fed == 0` and the head has not come yet, let `VideoStream` time it out. Or make the second check run at
  26 s or later, and pass it through the same `retry.ended(false, …)` path as any other no-picture end.

### R8. Connect and head timeouts are reported as "Nothing came from the phone for 6 s"
- Severity: Low
- Where: `VideoStream.java:369`
- What is wrong: the new `catch (SocketTimeoutException)` also catches the 3 s connect timeout and the 25 s or 45 s head read from
  `Client.get`, and names every one "6 s". The words go to the status line and to the "Tap here" note, which misleads diagnosis.
- Fix: keep a flag that is set after `setSoTimeout(BEAT_TIMEOUT_MS)`, and use the 6 s words only then. Otherwise keep the exception's own
  message.

### R9. 6 s with nothing may be too eager on a hotspot in Battery Saver
- Severity: Low
- Where: `VideoStream.java:37`, `VideoBeat.java:57-76`
- What is wrong: beats come every 1.0 to 1.5 s, but after a radio blip TCP retransmits with a doubling wait (0.2, 0.4, 0.8, 1.6, 3.2 s).
  A blip of about 3 s means the next byte arrives after about 6.2 s, so the tablet tears down a stream that TCP was about to recover,
  then pays a full restart. The phone probe shows Battery Saver with phone Wi-Fi power save.
- Fix: 8 to 10 s still ends a dead link far sooner than before, and stays clear of the backoff. Optionally count the reconnects that
  come from this timeout in the Probe, so a device run can tune it.

### R10. `tryVideoAgain` is never removed when the tab is left, and re-posts itself for ever
- Severity: Low
- Where: `ScreenTab.java:1081-1096`, `onHide` at `ScreenTab.java:608-631`, `build()` at `ScreenTab.java:188-203`
- What is wrong: while the tab is hidden it re-posts every 2 minutes, holding the tab. Each re-post also advances `returns`, so the first
  try after coming back waits the longest. `build()` resets the state but leaves the callback posted.
- Fix: `act.ui.removeCallbacks(tryVideoAgain)` in `onHide()` and `build()`. Post it again in `onShow()` when `fellBack && softFall`.

### R11. Android 11+: the navigation bar is still counted in the keyboard height through KeyboardWatch
- Severity: Low (the tablet is API 29; only a newer client is affected)
- Where: `KeyboardWatch.java:63` and `:129` (`fromInsets = ime().bottom`), `AppStream.java:1121` (`max(watchKb, insetKb)`)
- What is wrong: `insetsChanged` now subtracts `navBottom`, but `KeyboardWatch` reports `ime().bottom` with the bar in it, and
  `keyboardNow` takes the larger of the two. On API 30 and newer the picture is lifted by the bar's height too much, so the claim "counted
  without it on Android 11+" holds for only one of the two sources.
- Fix: pass `navBottom` to the watch, or subtract it in `keyboardHeight(px)` before `keyboardNow()`.

### R12. The tablet may "follow" a package that is not an app
- Severity: Low
- Where: `AppStream.java:1422-1428`
- What is wrong: `really` is taken as the shown app whatever it is. With `FAIL_ELSEWHERE` the display can show a permission dialog
  (`com.google.android.permissioncontroller`), a chooser (`android`) or another non-launcher activity alone. `pkg` then becomes that
  package. The next reconnect asks `app=<that>`, `launchOnDisplay` answers "That app has no screen to open", and after the retries the
  window stops at "Tap here", which repeats the same failure. Close and Last app point at it as well.
- Fix: follow `really` only when it is in `lastApps` (the phone's list of launchable apps) or in `RECENT`. Otherwise keep `pkg`, and say
  in the toast what the display shows.

### R13. Newest-wins waits only 5 s; an old mirror request still inside `BuiltInVideo.open` runs on beside the new one
- Severity: Low
- Where: `Screen.java:873-883`, with `BuiltInVideo.open` at `Screen.java:1006-1026`
- What is wrong: `endAndWait` sets `gone`, destroys `cur` and closes the socket. An old request that is still inside
  `BuiltInVideo.open` (eng=1, waiting for a first picture, possibly the H.265 try and then H.264) has no `cur` yet and does not look at
  `gone` until `own()` after `open` returns. On a Battery Saver phone that can take more than 5 s. The new request then opens a second
  mirror helper and encoder alongside it, both writing the same `ERR_FILE`. If the second encoder is refused, `builtInFails` moves the
  engine to screenrecord for a minute or more.
- Fix: wait 10 s as the app path does, or pass `gone` into `BuiltInVideo.open`, so its first-picture wait and the H.265-to-H.264 step
  give up at once.

## Checked and found fine

- Heartbeat framing: every write of the video (`pumpBuiltIn`'s first and later pictures, the screenrecord path's `PacketCutter` packets,
  `sendError`) holds `beat.lock`, and the beat writes only under it, so no beat lands inside a picture. The beat starts after the head
  and stops in both paths' `finally`.
- Old tablet with a new phone: v0.2.293's `VideoStream` already skips `len == 0` before `onPacket`/`bytes` (it is still there now). It
  already parses `X-Caps` and uses it only on `/screen/ctl` streams. An old tablet ignores the new `"shown"` field and the new `hold`. The
  beats never touch `lastPacketAt`, so the sharp still picture still comes after about 1.45 s of quiet.
- New tablet with an old phone: no `X-Caps: beat`, so `SO_TIMEOUT` stays 0 as before; no `"shown"`, so `switchTo` behaves as before.
- `VideoWifi`: `hold()` comes right before the `try` and `letGo()` is in the `finally` of `VideoStream.loop()`, once each, and the count
  is synchronized. `WIFI_MODE_FULL_LOW_LATENCY` is API 29, which matches minSdk 29. `WAKE_LOCK` is in the manifest.
- `VideoRetry` logic and its test (verified by hand: the jitter, 30 s stable reset, 3 or 6 starts with no picture, the returns). `stopVideo`
  bumps the generation in both views, so a deliberate stop never counts as a drop.
- API levels: `getStableInset*`, `consumeStableInsets` (API 20 and 21), `WindowInsets.Type.ime()` guarded at 30 and above,
  `deleteSurroundingTextInCodePoints` guarded at 24 and above (phone).
- Keyboard height on API 29 with the bar shown: the resting inset is now the bar's height, so `fromInsets` gives the keyboard above the
  bar, and `KeyboardWatch`'s "tallest frame" baseline also excludes the bar. Both agree with the stage, which ends at the bar's top.
- `AppSession` font and animation journal (Mica C4): an unreadable value now changes nothing and writes nothing; "null" (never set) is
  still accepted.
- `Cells.classPath`: the regex and quoting are safe for `/data/app/~~…==/…/base.apk`, and `pm path` remains the fallback.
- `ICON_CHECKED` is bounded (256 entries) and taken under the `ICONS` lock. `Http.enc` on the `launch` package is correct.
- `drawerClosed()` after a failed drawer fetch: `AppDrawer.hide()` does not call `dismissed()` itself, so it runs once.
- Mirror newest-wins: only `ScreenTab` asks for `/screen/video` without `app=` or `launch=` (checked across `app/` and `tools/`).
  `letGoLive` clears `LIVE_MIRROR` with compare-and-set. `AppDark` counts its users, so an old mirror's late `AppDark.stop` does not undo a
  newer one's panel-off.
- `hold=1` takes the same leased screen-dim lock as the app paths. It renews only while the tablet is heard (GuardRules), so a vanished
  tablet still lets it go within 90 s. Note on behaviour, not a bug: with "keep the phone's screen on for at least N min" above 0, the
  phone's screen now stays on, dimmed, for as long as the Screen tab shows video, not just N minutes.

## What was done about each


| Finding | Severity | What was done |
|---|---|---|
| R1 stale `"shown"` after a failed launch | Medium | `ONLY_ON_DISPLAY` is cleared at the start of each switch, so only that switch's own look on the display can be reported |
| R2 edge swipe under the sideways bar | Medium | `EdgeRoot` measures the edge and band from inside its padding (the bar's room) |
| R3 keyboard reopens on scroll or a nearby button | Medium | only a tap reopens it (finger moved at most 10 dp, up within 400 ms); with a known caret the band is the caret's line plus 32 dp (was 64 dp). A tap on a button on the very same line as the caret can still reopen it (residual, Low: the field still wants a keyboard) |
| R4 Backspace in empty, terminal and game fields | Medium | the field delete is used only for a text field with a character on that side of the cursor; otherwise the key press, as before |
| R5 refusals retried, pictures blanked every 2 min for ever | Medium | `VideoRetry.mayReturn`: while video never showed a picture, pictures go back to video by themselves at most 3 times (20, 40, 80 s); once video worked, always. Tested. The three quick tries before pictures on a stated refusal stay (about 4 s in all), since most of the phone's 409 answers pass ("going to rest", "interrupted") |
| R6 auto-correct forced on | Low | the phone field's own choice is kept; auto-correct is added only in place of the app's own completions (which the tablet never shows). Tests updated |
| R7 20 s no-picture check cuts the 25 s start | Low | with nothing at all at 20 s, one more look at 30 s; a start that does not come ends by itself and goes through VideoRetry |
| R8 time-out wording | Low | "The phone did not answer in time" before the video head; "Nothing came from the phone for 8 s" after |
| R9 6 s limit inside TCP's resend | Low | 8 s |
| R10 `tryVideoAgain` posted for ever | Low | removed in `onHide` and `build()`, posted again on `onShow` when it still applies; a wait while the tab is away uses up no try |
| R11 keyboard height includes the bar on Android 11+ | Low | the watch's height minus the bar's on Android 11+ (the tablet, Android 10, is unchanged) |
| R12 following a non-app (permission dialog) | Low | the phone reports `"shown"` only for a package with a launcher entry (or the one asked for) |
| R13 mirror newest-wins waits 5 s; a refused second encoder pauses the engine | Low | waits 10 s like Run app; when the old one has not ended, a failed start does not pause the built-in engine |

Re-checked: `tools/test.sh` exit 0 (VideoRetryTest and RemoteFieldTest extended); the build is the pipeline's (Android plugin not reachable here).

# LinkMeter v0.2.279 review (round 39 "Run app phone hub")

Date: 2026-12-12. Reviewed commit: `06b7baf` (v0.2.279, main `2cec1c2` plus the release note). Reviewer: Claude (one session, no device).
This is a report only. No app code was changed.

## The short version

One finding is severe enough to fix before more Run app work is built on top of it:

**H1. After a Wi-Fi drop, the Run app can stop taking taps and app switches part-way through the next session, and the phone can
keep a second display and encoder running.** The phone keeps one shared number for "the display the Run app is on"
(`Screen.appDisplay`). Every video request that ends sets it back to 0, even when a newer request has already set it to its own
display. The phone's video socket has no read timeout, so an old request that lost its tablet during a Wi-Fi drop can live on (a still
screen writes nothing, so nothing fails) until the picture changes. When it finally ends, it wipes the newer session's number: from
then on taps, keys and Home/Recents switches are dropped silently, because the touch line drops everything while the number is 0.
Confirmed in the code; how often it happens needs the devices. Fix below (about 15 lines, phone side only).

Five medium findings, in short:

- **M1** Screen share: every Enter from the tablet's on-screen keyboard is now Shift+Enter, so search boxes, address bars and log-in
  forms on the phone may no longer submit (the bar's Enter button still does).
- **M2** If the phone restarts while an app is shown and Shizuku is not running yet when LinkMeter starts, the phone's density, text
  size and animations are not put back until the next LinkMeter service start.
- **M3** Home/Recents can report "opened" when Android actually brought the app up on the phone's own screen (an app already open
  there); the tablet picture does not change.
- **M4** In the Run app with the tablet keyboard mode on (the default), the new "Shift+Enter = new line" never reaches the field: a
  chat box with a Send action sends instead of starting a new line.
- **M5** Every Run app start and every reconnect now runs about seven extra phone shell commands for the animations lease, adding
  roughly half a second (needs a device to time).

Everything else is low severity, code quality, or an idea. The round-39 pure classes (EdgeSwipe, HeldLines, RecentApps, MotionPlan,
TypingMirror additions, ThreadListRules.newCount) read correctly and their tests cover the cases that matter.

## How this review was done

- Read `CLAUDE.md`, `HANDOFF.md`, `docs/RUN_APP_HUB_PLAN.md`, and the whole round-39 diff (`280415e..2cec1c2`, 34 files, +1951/-81).
- Followed each round-39 feature end to end: tablet button -> request -> `Api.handle` route -> phone handler -> reply -> tablet parse.
- Read around it where round 39 depends on older code: the video request lifecycle in `Screen.video` and `Screen.ctl`, `AppSession`
  begin/end/restore/recover, `AppDark.recover`, `RemoteProfile`, `RemoteKeyboard.key`, `TypingView` input connection, `VideoStream`
  decode loop, `SmsStore` unread paths, `MenuScan.started`, `ScreenEncoder` display flags, `BarColumn`.
- Scanned the whole app for timers, wake locks and Wi-Fi locks (battery), since seven audits on 2026-12-11 already went through the
  rest of the code line by line (`docs/AUDIT_REVIEW_2026-12-11*.md`). Findings those audits already settled are not repeated.
- **Not done:** no device run, no build. "Confirmed in the code" means the code path was traced; "needs a device" means the effect
  depends on Android or app behaviour that only the A15 and the tablet can show.

Devices assumed (from the project notes): tablet Android 10 Go, MT8168, armv7, 2 GB RAM, 600x1024 at about 170 dpi, no Play
services; phone Samsung Galaxy A15 5G (SM-S156V, Dimensity 6100+), Android 17, Shizuku (not rooted).

## Findings, ranked

| # | Severity | Area | Short title | Status |
| --- | --- | --- | --- | --- |
| H1 | High | Run app, phone | Old video request wipes the live display number; lingering second encoder | Code confirmed; frequency needs device |
| M1 | Medium | Screen share | Tablet Enter is always Shift+Enter: single-line fields may not submit | Code confirmed; app effect needs device |
| M2 | Medium | Phone settings | `AppSession.recover` gives up when Shizuku is not ready at service start | Code confirmed |
| M3 | Medium | Run app hub | `/screen/launch` trusts `am start` output; app may open on the phone's own screen | Code confirmed; Android effect needs device |
| M4 | Medium | Run app typing | "k 66 s" loses its Shift on the RemoteKeyboard path | Code confirmed |
| M5 | Medium | Speed | Animations lease adds ~7 shell spawns per start/reconnect | Code confirmed; timing needs device |
| L1 | Low | Run app hub | Switching to a phone-screen app (Novig) from Home: old window's close runs after the new one opens | Code confirmed |
| L2 | Low | Run app hub | Apps stacked on the display die with it; Recents after a reconnect starts them cold | Code confirmed (display flag) |
| L3 | Low | Run app touch | HeldLines only covers a line the tablet already knows is dead | Code confirmed |
| L4 | Low | Run app hub | Home pressed while the touch line reconnects tears the app down (old restart path) | Code confirmed |
| L5 | Low | Phone safety | `/screen/launch` has no phone-side Novig/RealScreen check | Code confirmed |
| L6 | Low | Battery | Tablet decoder asked to run at maximum clock (`KEY_OPERATING_RATE`) | Code confirmed; cost needs device |
| L7 | Low | Battery | Apps opened with Home keep running on the phone after Close | Code confirmed |
| L8 | Low | Texts | Sent texts stay "unread" in the phone's own database | Code read; phone app effect needs device |
| L9 | Low | GUI | Panel has 10 buttons in 600 px when the tablet is sideways | Code confirmed |
| L10 | Low | Typing | KeyboardWatch still runs on Android 10 where it is known not to work | Code confirmed |
| Q1-Q5 | Code quality | various | See "Code quality" | Code confirmed |

---

## High

### H1. Old video request wipes the live Run app display; a second encoder can linger

**Where:** `app/src/main/java/com/tj/linkmeter/Screen.java`
- line 1167: `private static volatile int appDisplay;` (one value for the whole phone)
- line 1025: `appDisplay = appMode ? built.displayId : 0;` (set by every video request, also a Screen tab request, which sets 0)
- line 1031: `appDisplay = 0;` in the `finally` of every built-in video request, without checking whose display it is
- line 839: `r.sock.setSoTimeout(0);` on the video socket
- lines 726 and 756: the touch line takes its target from `appDisplay`; with an app line and target 0 every touch and key is dropped
- line 1392: `launchHere` refuses with "No app is being shown" when it reads 0

**What happens:**
1. The Run app is showing, the hotspot link drops for a moment, the tablet gives up on the old video and asks for a new one.
2. The phone serves the new request: new display, `appDisplay = new id`. Touches work.
3. The old request on the phone never learned that its tablet left. Its watcher thread blocks in `read()` with no timeout, and with a
   still picture the encoder stops writing after its repeats, so no write fails either. The old display, its encoder and the app copy
   on it keep running.
4. Minutes later something changes on the old display (or TCP finally gives up), a write fails, the old request ends, and its
   `finally` sets `appDisplay = 0`.
5. From that moment the new session silently drops every tap and key (`appCtl && target == 0 -> continue`), and Home/Recents say
   "No app is being shown on the tablet now." The picture still moves, so it looks like the phone froze for touch.

The same reset happens if a Screen tab video (or the floating phone, if it uses this path) starts or ends on the phone while a Run app
is shown: line 1025 writes 0 at its start.

A second effect of step 3: until the old request dies, the phone runs two virtual displays and two encoders (CPU, heat, battery), and
`Screen.openStreams()` stays above 0, which keeps `RemoteProfile`'s screen lease alive.

A third, which needs the phone to confirm: when the new request opens the same app on the new display while the app's task still
lives on the old display, `am start --display` may bring the old task to the front where it is instead of opening it on the new
display. The new request then waits 12 s for a first picture and fails, so a reconnect can fail until the old request dies.

**Why it matters:** this is the "taps randomly stop working" kind of bug that is very hard to report. Round 39's M7 (held taps during
a reconnect) makes reconnects feel seamless, so users will keep using the session the bug later breaks.

**Fix (phone only, no protocol change):**
1. Make the number per display: `AtomicInteger APP_DISPLAY`. Set it only in app mode (`if (appMode) APP_DISPLAY.set(id)`), and in the
   `finally` clear it only if it is still ours: `APP_DISPLAY.compareAndSet(built.displayId, 0)`. Display ids are never reused while the
   phone is up, so this is exact. A Screen tab request then never touches it.
2. Newest app stream wins: keep a reference to the live app request (its `gone` flag and `cur` process). When a new app request
   starts, mark the old one gone and destroy its helper, the same way the watcher does when the tablet hangs up. Then old displays and
   encoders end at once instead of after minutes.
3. Optional belt and braces: give the video watcher a read timeout tied to the tablet's once-a-minute `/screen/state` beat (for
   example 3 minutes, as the touch line already has).

**Device check:** Run app on a still screen (a settings page), switch the tablet's Wi-Fi off for 10 s and on, let it reconnect, then
scroll the app for two minutes and use Home. With the bug, taps stop at some point; Probe's open stream count stays at 2.

---

## Medium

### M1. Screen share: the tablet's Enter is now always Shift+Enter

**Where:** `TypingView.java` lines 194-212 and 429-432, `TypingMirror.java` lines 101-109 (`typeRest`).

In the Screen tab the tablet field is a plain single-line text field with `IME_ACTION_NONE` (the phone's field type is unknown
there). The tablet keyboard's Enter key arrives as `performEditorAction`, which commits `"\n"`; `TypingMirror.typeRest` turns every
line break into `NEW_LINE`, which goes to the phone as `k 66 s`, and the phone injects Shift+Enter.

That fixes what Tj asked for (chat boxes get a new line). But Android's own text fields run their action (Search, Go, Done, Next,
log in) only for an Enter with no modifier keys: with Shift held they skip it. So in screen share, Enter in the phone's search boxes,
address bars, log-in forms and similar single-line fields is likely to do nothing now. Web pages mostly still submit a single-line
form on Shift+Enter; native apps mostly do not. The bar's Enter button still sends a plain Enter, which is the workaround.

**Fix options (pick one):**
- Simplest: a small toggle next to the bar's Enter ("Enter: new line / send"), remembered per app package.
- Better: the phone knows the focused field. For the phone's own screen, `dumpsys input_method` (through Shizuku) shows the focused
  field's `inputType` and `imeOptions`. On focus change, the phone could tell the tablet on the touch line (`ime f <type> <options>`,
  like the Run app's `ime s`), and the tablet sends Shift+Enter only for a multi-line field, a plain Enter for anything else. That
  reuses `RemoteField.enter` exactly as the Run app does.
- Cheap middle ground: Shift+Enter only when the line before it was text in the same burst (a message being written), a plain Enter
  when Enter is pressed on its own (submitting what is in the field). Less exact; not recommended alone.

**Device check:** screen share, Chrome address bar and the Play Store search box: type and press the tablet keyboard's Enter.

### M2. Phone settings stay changed after a restart while Shizuku is off

**Where:** `AppSession.java` line 159 (`recover`), called once from `SenderService.java` line 88. Compare `AppDark.java` line 265
(retries every 15 s for about five minutes) and `RemoteProfile.java` (waits for Shizuku with `WAIT_FOR_SHIZUKU_MS`).

`AppSession.recover` starts one thread that calls `restore` once. If Shizuku is not running (normal right after a phone restart on a
non-rooted A15), `Priv.run` throws, `restore` notes "restore failed" in the status, and nothing tries again until the next LinkMeter
service start. Round 39 adds the animation scales to what this covers, so after a restart in the middle of a Run app session the
phone can keep: animations off, LinkMeter's density, LinkMeter's text size. (The keyboard is safe: `RemoteKeyboard.leave()` switches
back by itself.)

**Fix:** copy `AppDark.recover`'s loop (wait for `Priv.ready()`, try, sleep 15 s, up to about 20 tries, stop if `users > 0`), or
better, hook `Shizuku.addBinderReceivedListener` once in the service and run every `recover` (AppSession, AppDark, RemoteProfile,
Guard) when Shizuku arrives. `BootAssist` already registers such a listener, but only when Boot assist is switched on.

### M3. `/screen/launch` can report success when the app opened on the phone's own screen

**Where:** `Screen.java` line 1400 (`launchHere` -> `launchOnDisplay`), `Menus.openOnDisplay` (`am start -n ... --display N`),
`MenuScan.java` line 54 (`started`).

`MenuScan.started` accepts any `am start` output with "Starting:" and no "Error"/"Exception". When the chosen app already has a task on
another display (for example it is open on the phone's own screen), Android may bring that task to the front where it is and print
"Warning: Activity not started, its current task has been brought to the front". That still counts as started, the tablet says
nothing, and the tablet picture does not change while the app shows up on the phone itself. The first launch of a session is safe
from this because `Screen.video` waits for a first picture (`awaitFirst`); `launchHere` does not wait for anything.

scrcpy users meet the same thing and work around it by stopping the app first. Force-stopping is what round 39 wants to avoid, so:

**Fix:**
- Treat "brought to the front" (and "Activity not started") in the `am start` output as a failure with words ("That app is open on
  the phone's own screen. Close it there or use Close app first.").
- Better: after `am start`, read where the app's top task is (`dumpsys activity activities` lists tasks per display; one Shizuku call)
  and, on Android 10+, move it if it is on display 0 and the user agrees (`am task` / `cmd activity` move commands differ by version,
  so this needs the A15).

**Device check:** open Chrome on the phone itself, then in the Run app use Home and choose Chrome.

### M4. Run app with the tablet keyboard mode: Shift+Enter loses its Shift

**Where:** `Screen.java` line 737: `RemoteKeyboard.key(TypingMirror.keyOf(line))`. `RemoteKeyboard.key` (line 130) then decides by
`RemoteField.enter(fieldType, fieldOptions)`.

With "open the tablet's keyboard by itself" on (the default since round 38), typed keys go through LinkMeter's phone keyboard, and the
`s` of `k 66 s` is thrown away. The field then decides: a multi-line field without an action gets a new line (good); a field that
declares an action (Send) gets that action. Many chat boxes are multi-line with a Send action and do not set "no enter action", so
pressing Enter to start a new line sends the message instead. That is the same complaint as Tj's (b), in the Run app instead of the
Screen tab. The comment calls this intended ("the field decides"), but the tablet's Enter was explicitly made a "new line" key.

**Fix:** pass the shift through: `RemoteKeyboard.key(code, TypingMirror.shifted(line))`, and in `RemoteKeyboard.key`, for Enter with
shift on a multi-line field, `commitText("\n", 1)` regardless of the action. A single-line field keeps doing its action.

**Device check:** Run app, Claude Duet or Google Messages, type two lines with the tablet keyboard's Enter.

### M5. The animations lease adds about seven phone shell commands to every start and reconnect

**Where:** `AppSession.java` lines 348-380 (`motionLocked`): three `settings get` (originals, only the first time), one batched
`settings put`, and three `settings get` read-backs, each a separate `Priv.run` (a new shell process through Shizuku). `fontLocked`
and `densityLocked` now also run their `get` every time (lines 318-326 and the density block), which is right for the "already"
skip but is another spawn each.

`AppSession.begin` runs before the display is made, so this time is added to every Run app start and every reconnect, and the user
looks at "Reconnecting..." meanwhile. On the A15 each `settings` call is typically tens of milliseconds and a Shizuku process spawn
adds more; seven of them is plausibly 0.3 to 0.8 s.

**Fix:** one shell call for everything: `settings get global a; settings get global b; settings get global c` and parse three lines;
skip the `put` entirely when all three already have the wanted values (a reconnect within the same session: `motionOn` is true and the
read-back of the previous begin matched); read back in the same call as the put (`settings put ...; settings get ...`). That is one or
two spawns instead of seven. The same trick fits `fontLocked`, `densityLocked` and `keyboardLocked`.

---

## Low

### L1. Switching from Home to a phone-screen app: the old window closes after the new one opens

`AppStream.java` line 1199: `keepAwake = true; dlg.dismiss(); new AppStream(act, newPkg, newLabel).show();`. `Dialog.dismiss()` posts
the dismiss listener, so the old stream's `end()` (line 438 -> line 1401) runs after the new stream's `show()`. `end()` then sets the
static `closeOwed = true` (line 1410) after the new `show()` set it to false (line 478). Today the only effect is a stale `closeOwed`
that the next `pick()` clears, but the order is fragile (orientation restore, sleep, `onCloseHook` all live in `end()`).
**Fix:** start the new stream from the old dialog's dismiss listener (`dlg.setOnDismissListener` chain) or post it after `dismiss()`.

### L2. Recents after a reconnect: the stacked apps were destroyed with the display

The app display is made with `F_DESTROY_CONTENT_ON_REMOVAL` (`ScreenEncoder.java` line 471). Apps opened with Home are stacked on
that display; when the video request ends (a reconnect, a pause after 30 s away, Close) the display goes and their activities with it.
The plan's promise "going back to it finds it as it was" holds only within one unbroken session. Processes usually survive, so a
second open is warm, not cold, but the screen state is lost. This is what the deferred "Route 1" is about; worth saying in the
user guide until then, and a good argument for doing Route 1 next (see ideas).

### L3. Held taps only cover a line the tablet already knows is dead

`AppStream.java` line 843: lines are held only when `ctl` is null or dead. During a Wi-Fi drop the socket usually still looks alive,
`CtlChannel.send` writes into the socket buffer, and those taps are lost when the socket is later found dead. M7 fixes the second and
later taps, not the ones made before the drop was noticed. **Fix idea:** keep the last ~2.5 s of sent lines in a ring inside
`CtlChannel`; when the channel dies with unacknowledged lines, hand them to `HeldLines`. The phone would need to say which line it got
last (a tiny ack every N lines) to avoid sending a tap twice; without acks, only replay lines sent after the last successful read of
an `ime` or keep-alive line.

### L4. Home pressed while the touch line is reconnecting tears the app down

`AppStream.java` line 1094: if `ctl` is null or dead, Home/Recents fall back to `restartWithPicker()`, which closes the app on the
phone (`closeOnPhone = true`, force-stop) and restarts. During a short reconnect that is the opposite of what round 39 wanted.
**Fix:** when the channel is only reconnecting (`ctlTrying`), wait for it (up to ~3 s) and then use the switch path; remember the
phone's `X-Caps` from the last good channel instead of reading them only from the live one.

### L5. No phone-side check that the app may go on a display of its own

`Screen.launchHere` (line 1392) checks `mayClose` but not `RealScreenRules`; the comment says the tablet never sends those. An older
or newer tablet, or a picker bug, could put Novig on a virtual display, which is exactly what Novig rejected before. The words live in
the tablet's prefs, but the built-in rules (`RealScreenRules.stays` with no user words) are available on the phone. **Fix:** refuse
in `launchHere` when `RealScreenRules.stays(pkg, label, "")`.

### L6. Tablet decoder asked for its maximum clock

`VideoStream.java` line 230: `KEY_OPERATING_RATE = Short.MAX_VALUE` (with `KEY_PRIORITY 0` and the MediaTek `vdec-lowlatency`).
That tells the MT8168's decoder to run as fast as it can, which helps latency but keeps the video block at a high clock for the whole
session. On a 2 GB Go tablet this is probably the largest single battery and heat cost LinkMeter controls on the tablet side.
**Fix idea:** an option (or tie it to "Low delay"): `KEY_OPERATING_RATE = fps` (30 or 60) in a "battery" mode. Measure with
`dumpsys batterystats` or a 30-minute drain test before changing the default.

### L7. Apps opened with Home keep running on the phone

Close app force-stops only the app shown at that moment (`AppStream.end`, `/screen/appclose?app=pkg`). Apps opened earlier in the
session with Home/Recents stay in the phone's memory until "put the phone to rest" (`OpenedApps` / `PhoneTidy`) closes them. On the
A15 that is RAM and background CPU for apps nobody sees. **Fix idea:** a second button in Close's place when more than one app was
opened ("Close all"), or close the session's apps (`RecentApps` for this session) when the session ends, unless the user opened them
on the phone before.

### L8. Sent texts stay "unread" in the phone's own database

Round 39 fixes LinkMeter's own count (`SmsStore.incomingOnly`, `ThreadListRules.newCount`), which is right. The cause is still there:
messages sent through LinkMeter can be written with `read=0`. The phone's own Messages app or launcher badge may count them too.
**Fix idea:** after a send succeeds, mark the user's own unread messages read in that thread
(`content update --uri content://sms --bind read:i:1 --where 'thread_id=N AND type!=1 AND read=0'`), the same shell path
`SmsStore` already uses at line 1275 for marking read. Needs a device to confirm the phone's app shows them as new.

### L9. The Run app panel is full when the tablet is sideways

Ten buttons (Close, Back, Home, Recents, Type, Sound, Volume up, Volume down, Phone screen on, Location) in a 64 dp column. Sideways the
tablet is 600 px high; `BarColumn` shrinks each to fit, so each gets 60 px (about 56 dp) for an icon and a label. It fits, just, with no
spacing. **Ideas:** put Volume up and down as one rocker button (tap the top or bottom half), or make the panel two columns sideways
(128 dp), or move Location and Phone screen on into a "More" button.

### L10. KeyboardWatch still runs on Android 10

Round 39 found that the watch popup never sees the keyboard on Android 10 and replaced it with the window's own insets there, but
`AppStream.show()` still creates it (line 496) on every Android version. It is a zero-width window, so its cost is small, but it is a
second window with `INPUT_METHOD_NEEDED` that can only confuse the keyboard's target. **Fix:** create it only on Android 11+, or
drop it when `insetsWork` becomes true.

---

## Code quality

- **Q1** `ScreenPrefs.java`: an orphan javadoc ("Round 39: the phone's animations are off ... On by default.") sits above
  `realUpright()` and describes a different setting. Delete it; the `appMotionMode()` javadoc already says the same.
- **Q2** `CtlChannel.java` lines 126-140: the old `send` javadoc now sits above `can()`, and `send()` has none. Move it back.
- **Q3** `ThreadListRules.java` line 38: the new `newCount` was inserted between `build`'s javadoc and `build` itself, so `build`'s
  parameters are now documented on `newCount`. Move `newCount` below `build`.
- **Q4** `RecentApps.closed()` and `RecentApps.previous()` are never called. `closed` should be called from Close app (so a closed app
  leaves Recents) and `previous` is ready for the deferred Flip button; otherwise delete them.
- **Q5** `AppStream.java` is now about 1,500 lines with six concerns (window, keyboard pan, touch line, picker, edge root, panel).
  The picker (`switchPicker`/`switchTo`, about 130 lines) and `EdgeRoot` (about 90 lines) are self-contained and would read better
  as their own classes (`RunAppPicker`, `EdgeRoot`), which also makes them easier to preview in `tools/uipreview`.
- **Q6** `MotionPlan.offCommand(String)` and `restoreCommand(key, original, now)` (the 3-argument forms) are only used by tests now.
  Fine to keep, but say so in the javadoc.

## Battery, CPU, GPU and memory

What round 39 changes, device by device:

**Phone (A15):**
- Animations off (default "apps fast") is a real saving while the Run app is shown: a page change becomes one picture for the encoder
  instead of a dozen half-drawn frames, which is less GPU work, less encoder work and fewer bits. Good change.
- In-stream switching avoids a full display + encoder teardown and rebuild per app change: less CPU and much less waiting.
- Costs added: M5 (shell spawns per start), L7 (apps left running), and H1's lingering second encoder after a drop, which is the
  largest possible waste here (a whole extra 60 fps encode until the old request dies).
- "Apps fast" runs app animations at 10x speed, not slower: a spinner still redraws every frame. If a still app with a spinner is
  common, "All off" saves more (the spinner stops and the encoder goes quiet).

**Tablet (MT8168, 2 GB):**
- L6 (decoder at maximum clock) is the main ongoing cost the app controls.
- The decode loop (`VideoStream` drain) wakes every 20 ms when no picture comes; small, but a 50 ms wait when the stream is still
  would halve those wake-ups with no visible effect (the next picture still releases it at once).
- `EdgeRoot` copies at most a few `MotionEvent`s per edge touch and recycles them: no concern.
- The new orientation lock for Novig re-lays out the whole MainActivity once when the tablet turns. On a 2 GB device that is a visible
  pause the first time; acceptable.
- The picker's `AlertDialog` with a `ListView` of all apps (`simple_list_item_1`, filtered in memory) is light; it is fine for a few
  hundred apps.

**Memory:** nothing in round 39 holds large buffers. `RecentApps` is capped at 8 entries, `HeldLines` at 120 lines.

## GUI

- **Picker:** the list is 360 dp tall; on the sideways tablet with the keyboard up for the search box, most of the list is under the
  keyboard. Use `SOFT_INPUT_ADJUST_RESIZE` on that dialog, or make the list height `match_parent` inside a resizing dialog.
- **Picker search:** pressing the keyboard's Enter in the search box does nothing; it could open the first match (one line:
  `filter.setOnEditorActionListener`).
- **Recents list** shows names only. The app icons are on the phone; a small `/screen/appicon?app=` (48 px PNG, cached on the tablet by
  package and version) would make both lists much faster to scan. Already on the deferred list; worth doing next for the GUI.
- **Panel:** see L9. Also the Sound button now uses the mute icon while it toggles both ways; showing the current state (muted icon
  when muted, speaker when not) would be clearer.
- **Errors:** "Could not open X: ..." toasts are long; with M3's fix they will be more common. A short message in the picture
  (`say()`) that fades after 3 s reads better than a toast over a full-screen app.

## Ideas to make each feature better

- **Run app switching (M5):** a Flip button (previous app, `RecentApps.previous` is already written), recents along the top of the
  picker as icons, and persist `RecentApps` in prefs so the list survives a tablet restart.
- **Persistent session (Route 1):** the plan's analysis is right that it is a round of its own. H1's "newest wins" registry is the
  first half of it (a registry of app sessions with an owner); doing H1's fix that way makes Route 1 smaller later.
- **Edge swipe:** a short haptic tick when the panel opens; and let a swipe from the left edge send Back (the phone's own gesture),
  using the same `EdgeSwipe` rules mirrored.
- **Held taps:** show a small "reconnecting, your taps are kept" hint while lines are held, so the user does not tap again.
- **Animations:** in the Probe, show the three scales before/during/after (the read-back is already there); add a one-tap "put my
  animations back now" in Advanced for the case M2 describes.
- **Keyboard pan:** remember the measured keyboard height in prefs (`measuredKb` is static only), so the very first pan after a tablet
  restart does not guess.
- **Novig upright:** offer the opposite too: when the tablet is docked sideways, a letterboxed phone picture with the panel shown
  permanently on the side, so the extra width is used for controls.
- **Texts:** with `nin` (received unread count) now sent, the tablet's notification could say "2 new from X" accurately.
- **Version mix (X-Caps):** show "phone app is older, some features are off" once when the caps lack `launch`, instead of the Home
  button silently doing the old restart.

## Device checks to add to the round-39 list

1. H1: Run app on a still screen, Wi-Fi off 10 s and on, use the app for two minutes: taps keep working; Probe shows one open stream.
2. M1: screen share, Chrome address bar and Play Store search: tablet keyboard Enter runs the search.
3. M2: start a Run app, restart the phone, start LinkMeter before Shizuku: are animations/density/text size back once Shizuku runs?
4. M3: an app open on the phone's own screen, then Run app Home -> that app: where does it open?
5. M4: Run app with the tablet keyboard mode on, a chat app: does Enter start a new line or send?
6. M5: time from tapping an app in the list to the first picture, with animations "As they are" vs "Off, apps fast".

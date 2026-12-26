# Run app "Phone Deck": a launcher-style GUI for LinkMeter's Run app, plus phone animations off while sharing

Written 2026-12-12 for a Claude Code session to read and build. Plan only: nothing here is built yet.
Base: `main` after round 38 (v0.2.275, commit `280415e`, "Run app keyboard feels native").

## 0. Read this first (resume protocol)

1. Follow `CLAUDE.md` exactly: no agent workflows (subagents are allowed since 2026-12-26), no third-party libraries, `minSdk 29` (tablet Android 10 Go, low RAM),
   `targetSdk 34` on purpose, phone is a Galaxy A15 on Android 17 with Shizuku. Save often:
   `tools/progress.sh deck <notes>` every ~15 min, `WIP=1 tools/checkpoint.sh "..."` for half-done work,
   `NO_RELEASE=1 tools/checkpoint.sh "..."` for a finished step, plain `tools/checkpoint.sh "..."` at the END of each milestone (that
   publishes a numbered release; releases are automatic, the user never has to say "merge").
2. Branch: `claude/run-app-deck` (a `claude/**` branch is built, tested, merged and released by the pipeline). If it already exists:
   `git fetch --all && git checkout claude/run-app-deck && git merge --ff-only origin/claude/run-app-deck`, then
   `tools/progress.sh --show deck` and the "Deck progress" table in section 12 of THIS file say where to continue. A newest non-`progress:`
   commit that starts with `wip:` is half-done work to finish, not to throw away.
3. Keep section 12's table and a `HANDOFF.md` RESUME HERE block true before every checkpoint. Tick a milestone only when its acceptance
   checks pass and its closing checkpoint released.
4. Nothing in this plan has been tried on a device. Every "VERIFY ON DEVICE" item must end up as a Probe line, so the user can send one
   block of text and the next session knows the answer.

## 1. What the user asked (verbatim, 2026-12-12)

> Figure out the best way to build a cool, lightweight gui for The run app feature. This will allow me to switch phone apps, and control
> the phone as much as possible, but also open apps in the full screen tablet viewer. Maybe a lightweight launcher type app. If possible,
> turn off all phone animations in apps and anywhere on the phone while I'm screen sharing or using the run app feature, because they are
> unnecessary. Make the gui intuitive and smooth and fast, with good style.

## 2. Recommendation in one page

- **Build it inside LinkMeter's tablet app, not as a new APK.** The link, pairing, video, touch and keyboard paths already live there; a
  second app would need its own connection and RAM on a Go tablet. Call the new screen the **Phone Deck**. Add a launcher shortcut and a
  `LauncherBridge` call so the user's own Launcher (`com.tj.launcher`) can open the Deck in one tap (M7).
- **The Deck is the Run app's home screen.** Today Run app is a plain list of names in an `AlertDialog` (`AppStream.showPicker`), every
  app is its own video stream, and the panel's "Apps" button force-stops the current app and starts over. The Deck replaces the list with an
  icon grid (search, favorites, recents, running apps) and lets the user switch apps WITHOUT tearing down the phone's virtual display or the
  video: the next app is launched onto the same display.
- **Home and Recents are LinkMeter's, not Android's.** The Run app display (`ScreenEncoder.newDisplay`) has no system decorations (no
  launcher, status bar, shade or recents on it), so KEYCODE_HOME (3) and APP_SWITCH (187) injected there do nothing useful. On the tablet,
  Home opens the Deck and Recents opens the Deck's Recents row; those two keys are never sent on the app's touch connection.
- **Phone control from the Deck:** Back, Home, Recents, volume, lock/screen, rotation, screenshot, a Quick Settings panel drawn natively on
  the tablet (Wi-Fi, location, DND, torch, brightness, media volume, ringer, battery saver, animations, keyboard swap) and, later, a
  notification shade fed by a phone-side NotificationListenerService.
- **Animations off while sharing (`MotionOff`, phone side):** set `Settings.Global` `window_animation_scale`, `transition_animation_scale`
  and `animator_duration_scale` to 0 while any Screen-tab or Run-app video is open, and put the user's own values back 5 s after the last one
  ends. This is exactly what Android's Accessibility > "Remove animations" switch writes (AOSP `DisableAnimationsPreferenceController`
  writes "0" to those three keys; One UI's switch is the same keys, VERIFY ON DEVICE in M0). It is written through Shizuku's shell
  (`settings put global ...`), which LinkMeter already needs for Run app, or directly when the phone app holds WRITE_SECURE_SETTINGS
  (`Boot.canWriteSecure`). **No new one-time step for the user** if Shizuku is set up. Originals are saved BEFORE anything is written, and
  put back by `recover()` at service start, so a crash or cut-off cannot leave the phone without animations.
  Bonus: fewer animated frames means fewer encoded pictures, less bitrate, and less blur on the tablet (ties in with `SettleKeyframe`).
- **Order of work:** M0 probe facts on the device, M1 MotionOff (small, valuable, ships first), M2 phone data endpoints, M3 Deck UI, M4 app
  switching inside one session, M5 controls + Quick panel, M6 notifications, M7 polish (tablet animations, shortcut, screenshot, rotation).

## 3. How it works today (read from the code, 2026-12-12)

Tablet:
- `ScreenTab` right bar "Run app" -> `AppStream.pick(act, pauseForApp, resumeAfterApp)`.
- `AppStream.pick`: GET `/screen/state` (was the phone asleep -> `wokeIt`), `PinSync.ensure` + `PhonePower.wake(RUN, gen)` (wake + PIN while
  choosing), GET `/screen/apps` -> `{"apps":[{"n":label,"p":package}]}` (names only, sorted, no icons) -> `showPicker` (AlertDialog with an
  EditText filter and a `ListView` of `simple_list_item_1`). `PICK_GEN` guards against late answers.
- `new AppStream(act, pkg, label).show()`: a full-screen `Dialog` (`Theme_Black_NoTitleBar_Fullscreen`, immersive sticky,
  `SOFT_INPUT_ADJUST_NOTHING`) with `stage` (`AspectSurfaceView vid` + `TypingView`), a right-edge swipe strip that opens a 64 dp `BarColumn`
  panel: Close app, Back (`k 4`), Type, Sound, Phone screen on, Apps (closeOnPhone + keepAwake + `pick(act, true)`), Location.
- Video: `VideoStream` on `/screen/video?app=<pkg>&w&h&dpi&dens&loc&fs&kb...`; touches/keys/text on `CtlChannel` to `/screen/ctl?app=1`
  (lines `d x y`, `m x y`, `u x y`, `k code`, `p`, `i 1`, `t <hex>`); the phone answers on the same connection with `ime s|h|c ...`
  lines (round 38, `AppStream.phoneLine`).
- `RealScreenRules` apps (Novig by default) are NOT given a display: `?launch=<pkg>`, the phone's own screen is recorded.

Phone:
- `Screen.serve` routes `/screen/*`; `/screen/video` wraps `video()` with `OPEN` counter, `StreamGuard`, screen lock, `AppDark`,
  `AppSession.begin/end` (density, font, location, keyboard swap: saved to prefs BEFORE change, restored 5 s after the last video, and by
  `AppSession.recover` from `SenderService` start).
- `video()` in app mode: `BuiltInVideo.open` -> `ScreenEncoder.newDisplay` (flags PUBLIC | OWN_CONTENT_ONLY | SUPPORTS_TOUCH |
  ROTATES_WITH_CONTENT | DESTROY_CONTENT_ON_REMOVAL, + TRUSTED | OWN_DISPLAY_GROUP | ALWAYS_UNLOCKED on 33+, + OWN_FOCUS |
  DEVICE_DISPLAY_GROUP on 34+; NO `SHOULD_SHOW_SYSTEM_DECORATIONS`), then `launchOnDisplay` = `Menus.openOnDisplay` =
  `am start -n <component> --display <id>`; `appDisplay` is a static volatile set while the stream lives.
- `/screen/key` allows `KEYS = {3,4,24,25,26,82,187,223,224,19..23,61,66,67,92,93,111,112,122,123}` with `input keyevent` (phone's own display).
- `closeApp` = `am force-stop` (only `mayClose` apps); `OpenedApps` records what LinkMeter opened so `PhoneTidy` closes it before rest.
- `Priv.run(cmd, timeoutS)` runs shell commands through Shizuku. `Boot` can `pm grant` WRITE_SECURE_SETTINGS to the phone app.
- `ShellMain` is the shell-user helper process (app_process) that injects touches with `InputEvent.setDisplayId` (hidden API allowed there).

Tablet screen facts for layout: `tools/uipreview` draws the tablet at 600 x 973 px, 170 dpi, font scale 1.2 (about 353 x 572 dp portrait,
572 x 353 dp landscape). Design for that size first; it must also look right larger.

## 4. Architecture

```
TABLET (LinkMeter, Android 10 Go)                                   PHONE (LinkMeter + Shizuku, Android 17)
+------------------------------------------------+                  +------------------------------------------------+
| DeckActivity-less overlay: DeckView (in a      |  GET /screen/apps?v=2        | Screen.apps v2 (labels, versions, list hash)  |
|   full-screen Dialog, like AppStream)          |  GET /screen/appicons        | DeckIcons: one binary bundle of PNGs          |
|  - DeckStore (cache, favorites, MRU)           |  GET /screen/recents         | DeckRecents: dumpsys activity recents parse   |
|  - IconCache (disk + small LRU in RAM)         |  GET /screen/appswitch       | TaskMover: put a package's task on appDisplay |
|  - ControlRail, QuickPanel, NotifShade         |  GET/POST /screen/quick      | QuickTiles: read/set toggles                  |
|                                                |  GET /screen/notifs (M6)     | NotifTap (NotificationListenerService)        |
| AppStream (viewer): one video + one ctl per    |  /screen/video?app=...&mo=1  | MotionOff.begin/end around every video        |
|   SESSION, not per app; Home/Recents -> Deck   |  /screen/ctl?app=1  <-> "fg <pkg>", "ime ..." | TaskWatch: top task on appDisplay changed  |
+------------------------------------------------+                  +------------------------------------------------+
```

Session model change (M4): today "one app = one `AppStream` = one video = one display". New: "one Run-app SESSION = one display + one video
+ one ctl"; apps come and go on that display. The session ends on Close-all, on leaving the Deck with nothing running, on the auto-pause, or
on a lost link (existing `end()` paths). `RealScreenRules` apps still need their own (non-display) stream: switching to or from one ends the
display session and starts the other kind; the Deck shows a small "phone screen" badge on those apps, as the picker does today.

All new phone endpoints answer only over the existing authenticated link (`Http`/`Api` as today), keep the "only apps with a launcher
icon, never LinkMeter, Shizuku or android" rule (`Screen.mayClose`), and sanitize package names with the same `[^0-9A-Za-z._]` filter.

## 5. The Deck: layout, interaction, style, budgets

### 5.1 Layout (landscape, 572 x 353 dp reference)

```
+--------------------------------------------------------------------------------------+
|  PHONE DECK  | (search the phone's apps...........)   93% ▮▮▮  4G  12:41   [phone] [x]|  <- top bar 44 dp
|--------------+------------------------------------------------------------------------|
| [Back ]      |  RUNNING     [■ Novig  x] [■ Chrome x] [■ Kalshi x]                    |  <- 64 dp row, only if any
| [Home ]      |  FAVORITES   (Ⓐ)(Ⓑ)(Ⓒ)(Ⓓ)(Ⓔ)(Ⓕ)(Ⓖ)                                |  <- 72 dp row, scrolls sideways
| [Recent]     |  ALL APPS                                                       A     |
| [Notif]      |  (●)(●)(●)(●)(●)(●)(●)                                          B     |  <- grid, cell 76 x 84 dp,
| [Quick]      |  label label label label label label label                      C     |     icon 44 dp, label 2 lines 11 sp
| [Vol- ]      |  (●)(●)(●)(●)(●)(●)(●)                                          ...   |  <- letter strip 20 dp
| [Vol+ ]      |                                                                  Z     |
| [Lock ]      |                                                                         |
+--------------+------------------------------------------------------------------------+
  rail 56 dp
```

Portrait (353 x 572 dp): the rail becomes a 52 dp bottom bar (Back, Home, Recents, Quick, More), the grid is 4 columns, Running and
Favorites rows stay at the top. Column count = `floor((width - rail - 20 dp strip - 16 dp padding) / 76 dp)`, minimum 4.

Top bar: the search field
(takes focus only when tapped: the tablet keyboard must not pop up on open); phone status chips from the existing status call (battery,
signal kind, time; no new phone request); "phone" = open the Screen tab mirror; "x" = close the Deck (back to the app if one is running,
else back to the Screen tab).

### 5.2 Interaction

- Tap an app: if it is the app shown now, just hide the Deck. Else switch to it on the session's display (M4) and hide the Deck at once;
  the viewer shows a centered spinner chip with the app's icon until the phone's "fg <pkg>" line or the first new picture arrives
  (timeout 8 s -> message with "Try again" / "Restart it here").
- Long-press an app: a small popup menu (`PopupMenu`, no animation): Add to / Remove from favorites, Open on the phone's own screen
  (`?launch=`), Close on the phone (force-stop, only for running ones), App info on the phone (opens Settings app info on the display).
- Favorites: long-press + drag inside the Favorites row to reorder (simple `View.OnDragListener`, no library); max 16.
- Running row: one chip per app LinkMeter opened on the display in this session (from `fg` lines + `/screen/recents` display field); "x"
  on a chip = force-stop that app; the chip of the app shown now is highlighted with `Ui.ACCENT`.
- Search: filters as you type (label and package, case-insensitive, accents folded); Enter opens the first hit; results ranked
  favorites > recently used > alphabetical. Typing a letter while the Deck has focus and a hardware keyboard is attached focuses search.
- Letter strip: touch/drag scrolls the grid to that letter (`GridView.setSelection`), shows a 48 dp letter bubble.
- Recents (rail or bottom bar): scrolls to and flashes the Running row; if the phone also reports recent tasks that are NOT on the display
  (the user used them on the phone itself), they show in a second "On the phone" row, tap = move/launch onto the display.
- Tablet Back key: Deck open -> close Deck (to the app if one runs). In the viewer it stays "the app's Back" (unchanged).
- Viewer: the right-edge panel keeps its swipe; its first button becomes **Deck** (replaces "Apps"), then Back, Type, Sound, Rotate,
  Phone screen on, Location, Close app. "Close app" closes only the current app; if others are still running, the Deck opens.
- Gestures in the viewer stay passed through to the phone (one finger now; two-finger pinch is a separate planned feature, see section 10).

### 5.3 Visual style ("cool but light")

- Palette: the app's own `Ui` colours (`BG 0xFF101216`, `CARD 0xFF1B1E24`, `CARD_HI 0xFF2A2F38`, `LINE`, `FG`, `DIM`, `ACCENT 0xFF4C8DFF`,
  `ON_ACCENT`). Deck background: `BG` at 94% alpha over a 1-step darkened, blurred-looking still of the current app (NOT a live blur: draw the
  last video frame once, scaled to 1/8 size and scaled back up with bilinear filtering = a free "frosted" look; skip on low memory).
- Shapes: 14 dp rounded cards (`GradientDrawable`), icons drawn as the phone sent them (adaptive icons are already masked by the phone's
  `loadIcon`), labels 11 sp, 2 lines, ellipsize end, `DIM` for system-ish apps is NOT needed: keep all labels `FG`.
- Rail: `Icons.Kind` vector icons already in the app (BACK, HOME, RECENTS, VOL_UP, VOL_DOWN, LOCK, POWER, SLIDERS, SEARCH, MORE ...);
  add BELL (notifications), ROTATE, CAMERA (screenshot), GRID (deck) to `Icons` in the same drawing style.
- Motion on the TABLET: only two, both ≤ 140 ms, `DecelerateInterpolator`, and skipped entirely when the tablet's own
  `animator_duration_scale` is 0: Deck fade+scale-in (0.98 -> 1.0), panel slide. No springy overscroll, no staggered item animations.
- Touch feedback: `RippleDrawable` with `CARD_HI` (cheap on Android 10), pressed scale none.
- Accessibility: every cell has a content description (app label), focusable with D-pad (the app already supports keys), 48 dp minimum
  targets, text scales with font scale 1.2 without clipping (check in uipreview).

### 5.4 Performance budgets (tablet is a low-RAM Go device)

| What | Budget | How |
| :- | :- | :- |
| Deck visible after tap | ≤ 120 ms with a cache, ≤ 600 ms cold | show cached list + disk icons at once; refresh from the phone in the background (stale-while-revalidate) |
| Grid scroll | 60 fps on the tablet, no allocations in `getView` | `GridView` (framework, no androidx) with a holder pattern; icons decoded off the UI thread, `inSampleSize` exact |
| Icon memory | ≤ 2 MB of bitmaps in RAM | 56 px ARGB_8888 (~12.5 KB each), LRU of 160 entries; disk cache `cacheDir/deck/icons/<pkg>.png` |
| Icon transfer | once per app version, ≤ 600 KB for 150 apps | one bundle request, PNG at 56 px, only changed packages |
| App switch to first new picture | ≤ 700 ms warm, ≤ 2.5 s cold app | same display + same video, no new encoder, no new ctl |
| Deck RAM total | ≤ 6 MB added | no WebView, no blur shaders, one `Dialog` reused per session |
| Phone CPU per Deck open | one `/screen/apps` (cached JSON on phone, rebuilt only on package change) | `PackageManager` scan only when `ACTION_PACKAGE_*` happened |

## 6. Animations off while sharing (MotionOff)

### 6.1 Options compared

| Way | What it turns off | Needs | Verdict |
| :- | :- | :- | :- |
| `Settings.Global` window / transition / animator scales = 0 | window open/close, activity transitions, every `ValueAnimator` (Views, most app UI, One UI launcher and system UI). Compose ≥ 1.2 and Chrome/WebView also read it as "reduce motion" (VERIFY: WebView `prefers-reduced-motion`) | WRITE_SECURE_SETTINGS (Shizuku shell has it; or `pm grant` once, `Boot`) | **Use this.** It is what Accessibility > Remove animations writes |
| Accessibility "Remove animations" switch | the same three keys | the user's hands | same effect; LinkMeter writes the keys itself |
| Samsung One UI extras ("Reduce transparency and blur", launcher/One UI motion) | blur behind panels, some One UI effects | unknown keys | **M0 discovers the keys on the A15** (`settings list global/secure/system` filtered), then decide; never write an unknown key blind |
| Android Battery saver | sometimes disables animations internally | — | not ours; do not rely on it, do not touch it here (`SystemSaver` owns it) |
| An accessibility service | nothing more than the above | user grant | no |
| Per-app / in-game / video animation | can't be stopped by any setting | — | **can't be done**: games, videos, CSS animations not tied to reduce-motion, Lottie files that ignore the scale keep moving |

Side effects to state in the option text: with `animator_duration_scale = 0`, some apps' loading spinners stop or vanish and progress
animations jump to the end (it is the accessibility mode, so apps are expected to cope). Offer a "Nearly off" level that keeps spinners.

### 6.2 Behaviour

- Levels (`ScreenPrefs.motionLevel`, tablet, sent as `&mo=<0|1|2>` on every `/screen/video`): **2 = Off** (default: window 0, transition 0,
  animator 0), **1 = Nearly off** (window 0, transition 0, animator 0.5), **0 = Leave alone**. Option row in Advanced > "While sharing" and a
  Quick tile.
- Applies to BOTH the Screen tab video and Run app video (the user said "screen sharing or using the run app"). Not to still pictures.
- `MotionOff.begin(c, level)` from `Screen.serve` `/screen/video` before `video()`; `MotionOff.end(c)` in the same `finally`. Reference
  counted like `AppSession` (`users`), restore delayed 5 s (`RESTORE_DELAY_MS`) so a video restart or an app switch does not flip it.
- Write order (crash-safe): (1) read the three current values as strings (`Settings.Global.getString`, `null` = unset); (2) if prefs
  `motion` has no `saved=true`, write `orig_w`, `orig_t`, `orig_a` (literal "null" for unset) and `saved=true` with `commit()` (not apply);
  (3) write the new values; (4) read back, set `status`. Restore: for each key, if the current value still equals what MotionOff wrote,
  put the original back (`settings delete global <key>` when the original was "null"); if the user changed it meanwhile, leave theirs. Then
  clear `saved` with `commit()`.
- Writing: `Settings.Global.putString` when `Boot.canWriteSecure(c)`, else `Priv.run("settings put global <key> <num>", 5)` (numbers
  formatted by code, never from input). If neither works, `status = "animations: no permission (Shizuku off)"` and nothing else happens.
- Recovery: `MotionOff.recover(c)` in `SenderService` start next to `AppSession.recover`; also restore when `Presence` says the tablet has
  been silent > 3 min while `saved=true` and no video is open (`StreamGuard` already ends dead streams; this is a backstop), in `PhoneTidy`
  (TidyRules gains an item "animations put back"), and in the existing restore path of `Screen.appdark?restore=1`.
- Phone apps opened on the virtual display get it too (the keys are global).
- Probe line: `Animations: off for sharing (was 1.0/1.0/1.0, now 0/0/0) | left alone | put back at 12:41 | no permission`.
- Tablet side (M7, optional): the same three keys on the TABLET while the Deck/viewer is open, only if the tablet app holds
  WRITE_SECURE_SETTINGS (`FloatAccessToggle.GRANT_COMMAND`, one adb command the user may already have run). Same save/restore code
  (`MotionOff` is pure enough to share; tablet calls it around `AppStream.show/end`).

## 7. Phone-side data and control endpoints (M2, M5, M6)

All under `Screen.serve` (add to `Api` route list `case "/screen/..."` like the others). JSON with `org.json`, no libraries.

1. `GET /screen/apps?v=2` -> `{"v":2,"hash":"<hex>","apps":[{"n":label,"p":pkg,"u":lastUpdateTime,"real":false}]}`. Cached in memory and
   rebuilt only after `ACTION_PACKAGE_ADDED/REMOVED/CHANGED/REPLACED` (register in `SenderService`) or every 10 min. `hash` = SHA-1 of
   the sorted `pkg:u` lines. v1 answer unchanged for older tablets.
2. `GET /screen/appicons?px=56&have=<hash>&pkgs=<comma list, optional>` -> `application/octet-stream`:
   `int32 count, then count x (utf8 pkg with int16 length, int32 u, int32 pngLen, png bytes)`. Icons from
   `PackageManager.getApplicationIcon(pkg)` drawn into a 56 px bitmap, PNG. Only the packages asked for (the tablet asks for those whose
   `u` changed). Cap 200 per answer; a pure `DeckIconBundle` class writes and reads the format (tested both ways).
3. `GET /screen/recents` -> `{"tasks":[{"p":pkg,"d":displayId,"id":taskId,"top":true}],"display":<appDisplay>}` from
   `Priv.run("dumpsys activity recents", 6)` parsed by pure `RecentsParse` (fixture text from the A15 in M0; keep the parser tolerant:
   look for `Recent #N: Task{... #<id> type=standard A=<uid>:<pkg> ...}` and `displayId=`). Only launcher-icon packages, max 12.
4. `GET /screen/appswitch?p=<pkg>` -> `{"ok":true,"how":"front|moved|launched|restarted"}` or `{"err":...}`. Works only while
   `appDisplay > 0`. Phone class `TaskMover`:
   1. task of `pkg` already on `appDisplay` -> `am start -n <component> --display <d>` brings it to front (task reuse);
   2. task on another display (usually 0) -> try moving it: in `ShellMain` (hidden API allowed) call
      `ActivityTaskManager.getService().moveRootTaskToDisplay(taskId, d)` (Android 12+ name; reflect and also try `moveStackToDisplay`),
      then `am start` to focus; read back with `RecentsParse`;
   3. not running -> `am start -n <component> --display <d>`;
   4. still not on `d` (an app that insists on display 0) -> answer `{"err":"stays on the phone","canRestart":true}`; the tablet offers
      "Restart it here" which sends `&restart=1` = force-stop + launch (state of that app is lost, so ONLY on the user's tap).
   Record `OpenedApps.app(c, pkg)` as `launchOnDisplay` does. Every step's outcome goes to the Probe ("Run app switch: ...").
   VERIFY ON DEVICE in M0: what `am start --display <d>` does for an app whose task lives on display 0.
5. ctl downstream line `fg <pkg>` (M4): phone tells the tablet which app is on top of `appDisplay`. Source, best first: a hidden
   `ITaskStackListener` registered in `ShellMain` (`onTaskMovedToFront` / `onTaskDisplayChanged`, shell has MANAGE_ACTIVITY_TASKS), else
   poll `dumpsys activity activities | grep -E "mResumedActivity|displayId"` every 1.5 s ONLY while the ctl is open. Add `fg` to the tablet's
   `phoneLine` switch; ignore unknown lines both ways (older apps).
6. `GET /screen/quick` and `GET /screen/quick?set=<tile>&v=<value>` (M5): tiles and how the phone does each (all through existing code or
   `Priv.run` with fixed command text):

   | tile | read | set | guard |
   | :- | :- | :- | :- |
   | wifi | `WifiManager` | existing `/act wifi_on/off` | warn when the link is over the phone's Wi-Fi |
   | location | existing | existing `location_on/off` | — |
   | dnd | `NotificationManager.getCurrentInterruptionFilter` | `cmd notification set_dnd on|off` | — |
   | torch | `CameraManager.TorchCallback` | `CameraManager.setTorchMode` | — |
   | brightness 0-255 | `settings get system screen_brightness` | `settings put system screen_brightness N` + mode 0 | numbers only |
   | media volume | `AudioManager` | `AudioManager.setStreamVolume(STREAM_MUSIC, n, 0)` | — |
   | ringer | `AudioManager.getRingerMode` | `setRingerMode` (needs DND access for silent: say so if refused) | — |
   | battery saver | existing `psm` | existing `eco_android_on/off` | — |
   | animations | MotionOff | level | — |
   | tablet keyboard swap | `ScreenPrefs.appAutoKeyboard` (tablet) | tablet pref | — |
   | hotspot, airplane | shown read-only | — | turning them off cuts the link: not offered here |

7. Keys from the Deck rail: Back -> ctl `k 4` (app display) or `/screen/key?code=4` (Screen tab); Volume -> `/screen/key?code=24|25`
   (volume is phone-global, display does not matter); Lock -> existing `/screen/off`; Phone screen on -> existing. Home/Recents -> Deck
   (never key 3/187 on the app display). On the Screen tab mirror (display 0) Home/Recents keep sending 3/187 as today.
8. Rotation (M7): for the app display, rotate by restarting the display with swapped width/height (existing `AppSizing`), or first try
   `wm user-rotation -d <d> lock 1` (Android 12+; VERIFY ON DEVICE, `F_ROTATES_WITH_CONTENT` is set). Screenshot (M7):
   `screencap -d <d> -p` -> PNG sent to the tablet over the existing files path, saved to Pictures/LinkMeter.
9. Notifications (M6): new phone `NotifTap extends NotificationListenerService` (manifest service with
   `BIND_NOTIFICATION_LISTENER_SERVICE`). Access is granted by `Priv.run("cmd notification allow_listener com.tj.linkmeter/.NotifTap")`
   ONLY after the user turns the option on in Advanced ("Show the phone's notifications in the Deck"), because it lets LinkMeter read every
   notification; `disallow_listener` when turned off. `GET /screen/notifs` -> list (key, app pkg, title, text ≤ 200 chars, time, ongoing,
   has contentIntent, up to 3 action titles); `POST /screen/notifs?open=<key>` -> `contentIntent.send(ctx, 0, null, null, null, null,
   ActivityOptions.makeBasic().setLaunchDisplayId(appDisplay).toBundle())` (VERIFY ON DEVICE: Android 14+ background-activity-start rules;
   fallback = launch the notification's package on the display); `?dismiss=<key>` -> `cancelNotification`. Nothing of the text is logged or
   stored. Tablet `NotifShade` = a list in the Deck (rail "Notif" button, badge with count).

## 8. Tablet-side classes

| Class (new unless noted) | Role |
| :- | :- |
| `DeckStore` (pure core + thin Android wrapper) | cached app list (JSON in `filesDir/deck/apps.json`), favorites (ordered), use counts + last-used times (SharedPreferences "deck"), ranking for search, running set |
| `DeckRank` (pure) | search match + rank (accent folding, favorites > recent > A-Z); tested |
| `DeckIconBundle` (pure, shared by both sides) | read/write the icon bundle format; tested |
| `IconCache` | disk cache + `LruCache<String,Bitmap>` (framework `android.util.LruCache`), decode on one background thread (`Pools.single`) |
| `DeckView` | the whole Deck layout (top bar, rail/bottom bar, Running row, Favorites row, `GridView`, letter strip); built in code like the rest of the app |
| `DeckGridAdapter` | `BaseAdapter`, holder pattern, no allocations in `getView` |
| `LetterStrip` | small custom View, draws A-Z, scrolls the grid |
| `QuickPanel` | the Quick tiles (M5) |
| `NotifShade` | notifications list (M6) |
| `DeckSession` | owns the session (display video + ctl) across app switches; most of today's `AppStream` lifecycle moves here or `AppStream` gains a `switchTo(pkg)` method; keep the existing `PICK_GEN`, `wokeIt`, `keepAwake`, auto-pause and sleep rules intact |
| `AppStream` (change) | `pick()` opens the Deck instead of `showPicker`; panel "Apps" -> "Deck"; Home/Recents interception; `phoneLine` handles `fg`; Close closes one app |
| `ScreenTab` (change) | "Run app" button opens the Deck; Screen tab's own Home/Recents unchanged |
| `ScreenPrefs` / `AdvancedPanel` (change) | `motionLevel`, `deckNotifs`, `tabletMotionOff` options |
| `Icons` (change) | BELL, ROTATE, CAMERA, GRID |
| `LauncherBridge` (change, M7) | call `deck_open` (same identity check as today) and a static shortcut "Phone apps" |

Phone side new: `MotionOff`, `MotionPlan` (pure decisions), `DeckIcons`, `RecentsParse` (pure), `TaskMover`, `QuickTiles`, `NotifTap`
(M6). Changed: `Screen` (routes, MotionOff hooks, appswitch), `Api` (route list), `ShellMain` (task move + task listener), `SenderService`
(recover + package receiver), `TidyRules`/`PhoneTidy` (animations item), Probe output.

## 9. Failure modes and what the user sees

| Failure | Behaviour |
| :- | :- |
| Phone app older than the tablet | v2 calls answer 404/"unknown": Deck falls back to names with letter-tile icons (first letter on a coloured circle derived from the package hash); switching falls back to today's end-and-restart |
| Shizuku off | Deck still lists apps (PackageManager needs no Shizuku); switching/recents/animations say "Shizuku is off on the phone" once, in the Deck's top bar |
| `appswitch` cannot move an app | "Chrome stays on the phone's own screen. Restart it here?" with a button; never auto force-stop |
| A RealScreenRules app tapped during a display session | the session's display ends (apps on it keep running in the background on the phone until Close or tidy), the real-screen stream starts |
| Link lost mid-Deck | Deck shows the cached list greyed with "Reconnecting…"; taps queue nothing |
| Animations restore fails | retried at next service start (`recover`); Probe says "animations still off: <why>"; option text tells the user Accessibility > Remove animations is the same switch |
| Icons bundle too big / slow | the tablet asks in pages of 40 packages; letter tiles until then |
| Low memory (`onTrimMemory`) | drop the RAM icon LRU and the frosted background; keep the list |

## 10. How this fits the keyboard work and other open items

- Round 38's keyboard swap (`RemoteKeyboard`, `AppSession` `kb`) is per display session; with app switching on one display the swap now
  lasts the whole session (good: no swap back and forth between apps). `ime s/h/c` lines keep flowing on the same ctl; on `fg` change the
  tablet closes its keyboard (`hideLater` logic) unless the new app immediately sends `ime s`.
- The Deck's search box uses the TABLET's own keyboard locally (it is a tablet EditText): no phone involvement.
- Not in this plan but planned elsewhere (from round 38's "NOT DONE"): two-finger pinch (needs multi-touch in the ctl protocol and
  `ShellMain`), phone-to-tablet clipboard, the keyboard in the Screen tab. Keep the ctl line grammar extensible: unknown lines are
  ignored, `CTL` regex gets new alternatives only.

## 11. Build plan (milestones)

Every milestone ends with: `tools/test.sh` green, `./gradlew --no-daemon assembleRelease` if the sandbox can (else the pipeline build is the
compile check, say so in HANDOFF), `tools/preview.sh` for any UI change (look at the PNGs), HANDOFF RESUME HERE block, then plain
`tools/checkpoint.sh "deck Mx: ..."` (release). Inside a milestone, `NO_RELEASE=1 tools/checkpoint.sh` after each numbered step.

### M0. Facts from the device (small release, Probe only)
Steps:
1. Probe block "Run app deck facts" (phone): `settings list global | grep -i -E "anim|motion"`, the same for `secure` and `system` plus
   `blur|transparen|reduce`; `Boot.canWriteSecure`; Shizuku state; first 60 lines of `dumpsys activity recents` with package names only
   (no titles); whether `appDisplay` is set.
2. Probe experiment button (Advanced > Run app > "Test app switching"), only while a Run app is open: launches the phone's Clock app
   (`com.sec.android.app.clockpackage`, or the first launcher app that is not the shown one) with `am start --display <appDisplay>` and
   reports where its task ended up (display id from recents). Nothing is force-stopped.
3. Save a parser fixture: if the user sends the Probe block, put the recents text (package names only) into
   `tools/test/fixtures/recents_a15.txt`.
Acceptance: Probe shows the block; no behaviour change. Ask the user to send the block after installing on both devices.

### M1. MotionOff (phone) + option (tablet)
Files: NEW `MotionPlan.java` (pure: given saved/current/target values, decide writes and restores; level -> values), NEW `MotionOff.java`
(Android: prefs "motion", writes via `Settings.Global` or `Priv`, refcount, 5 s delayed restore, `recover`, `status`); `Screen.java`
(`/screen/video` wrapper: begin/end; Probe line); `SenderService.java` (recover); `TidyRules.java` + `PhoneTidy.java` (item);
`ScreenPrefs.java` (`motionLevel`, default 2), `AdvancedPanel.java` (three-way choice "Phone animations while sharing: Off / Nearly off /
Leave alone"), tablet video request builders in `ScreenTab` and `AppStream` (append `&mo=`). NEW `tools/test/MotionPlanTest.java`, add to
`tools/test.sh`.
Tests (offline): originals saved before any write; unset original restored by delete; user change during session survives restore;
two overlapping videos restore once after the last; restore after simulated crash (saved=true, no session) at recover; level 0 writes
nothing; only digits and dots reach the shell command. Mutation check: break one rule, see the test fail.
Acceptance on device (ask the user): start Screen tab sharing, open the phone's app drawer on the mirror: no animation; stop sharing,
wait 10 s: animations back to what they were. Probe line reads right.

### M2. Phone data endpoints
Files: `Screen.java` (apps v2 cache + routes), `Api.java` (route list), NEW `DeckIcons.java`, NEW `DeckIconBundle.java` (shared, pure),
NEW `RecentsParse.java` (pure), NEW `TaskMover.java`, `ShellMain.java` (task move via hidden API, task stack listener emitting to the app
ctl as `fg <pkg>`), `SenderService.java` (package change receiver -> invalidate list). Tests: `DeckIconBundleTest` (round trip, caps,
bad lengths rejected), `RecentsParseTest` (fixture from M0 or a hand-written AOSP-format fixture), `TaskMoverRulesTest` (decision table:
on display / elsewhere / not running / refused -> step order and answers).
Acceptance: `curl`-free check from the tablet's Probe ("Deck endpoints: apps v2 N apps, icons N bytes, recents N tasks"); trace each
route request -> `Api.handle` -> handler -> reply -> parse (CLAUDE.md rule).

### M3. Deck UI (replaces the picker)
Files: NEW `DeckStore`, `DeckRank` (pure), `IconCache`, `DeckView`, `DeckGridAdapter`, `LetterStrip`; `AppStream.pick` opens the Deck
(keeps `PICK_GEN`, wake/PIN-while-choosing, `pickEnded` on cancel exactly as now); `ScreenTab` button; `Icons` additions;
`tools/uipreview/.../PreviewTest.java` states: Deck cold (letter tiles), Deck with icons, search "ka", portrait and landscape, font 1.2.
Tests: `DeckRankTest` (ranking, accents, empty query, favorites cap), `DeckStoreTest` (pure part: merge new phone list with favorites of
uninstalled apps -> dropped; MRU order).
Acceptance: previews look right at 600x973 and 973x600; on device: Run app opens the Deck in well under a second the second time, search
filters as you type, tapping opens the app full screen (still today's one-app path until M4).

### M4. One session, many apps (switching without teardown)
Files: `AppStream` (or NEW `DeckSession`): session-level display/video/ctl; `switchTo(pkg)` -> `/screen/appswitch`; panel "Deck" button;
Home/Recents interception (tablet keys and panel); `phoneLine` handles `fg`; Close closes one app; Running row fed by `fg` + recents;
RealScreenRules path switches session kind. Keep every existing safety rule: phone put back to sleep only if this tablet woke it,
`keepAwake` between apps, auto-pause, density/location/keyboard restore via `AppSession` at session end.
Tests: pure `DeckSessionRules` (what happens on: switch to same app, to another display app, to a real-screen app, close current with
others running, close last, link lost) with a test table.
Acceptance on device: open app A, Deck, open app B: no black gap longer than ~0.7 s, A still in Running; Deck -> A comes back where it was;
Close B -> Deck shows with A running; tablet Home key / panel Deck button opens the Deck.

### M5. Phone controls and Quick panel
Files: NEW `QuickTiles.java` (phone), `/screen/quick` route, NEW `QuickPanel.java` (tablet), Deck rail wiring (Back, Home, Recents, Vol±,
Lock, Quick). Tests: pure `QuickRules` (value ranges, guard words for link-cutting tiles, unknown tile refused).
Acceptance: each tile reads back the phone's real state after setting it; volume keys work from the Deck with no app open.

### M6. Notifications in the Deck (needs the user's yes in the app)
Files: NEW `NotifTap.java` (phone service + manifest + `res/xml` none needed), `/screen/notifs` route, Advanced option (off by default)
that grants/revokes listener access via Shizuku, NEW `NotifShade.java` (tablet), rail badge.
Tests: pure `NotifRules` (text cut to 200 chars, no text logged, list cap 30, key format check).
Acceptance: a new notification shows in the Deck within 2 s; tapping opens it on the tablet (or says why not); dismiss works.

### M7. Polish
Tablet animations off while the Deck/viewer is open (only with tablet WRITE_SECURE_SETTINGS, option off if not held, reuse `MotionPlan`);
rotation; screenshot to tablet; static shortcut "Phone apps" + `LauncherBridge` `deck_open`; frosted background; `onTrimMemory`.
Acceptance per item; update `docs/USER_GUIDE.md` (Deck section) and `docs/APP_REFERENCE.md` (feature table rows).

## 12. Deck progress (keep this table true; tick only after the milestone's closing release)

| Milestone | State | Release | Notes |
| :- | :- | :- | :- |
| M0 facts | not started | | |
| M1 MotionOff | not started | | |
| M2 phone endpoints | not started | | |
| M3 Deck UI | not started | | |
| M4 switching | not started | | |
| M5 controls | not started | | |
| M6 notifications | not started (needs the user's yes) | | |
| M7 polish | not started | | |

## 13. One-time steps for the user

- None for M0-M5 if Shizuku is running on the phone (Run app already needs it).
- M6: turning on "Show the phone's notifications in the Deck" in Advanced (LinkMeter then grants itself notification access through
  Shizuku; turning it off revokes it).
- M7 tablet animations: only if the tablet app does not hold WRITE_SECURE_SETTINGS yet, one adb command
  (`adb shell pm grant com.tj.linkmeter android.permission.WRITE_SECURE_SETTINGS`, the same as `FloatAccessToggle.GRANT_COMMAND`).
- After each release: install on BOTH devices and run the acceptance checks of that milestone; send the Probe block when asked.

## 14. Sources

- AOSP Settings, `DisableAnimationsPreferenceController` ("Remove animations" writes "0" to `WINDOW_ANIMATION_SCALE`,
  `TRANSITION_ANIMATION_SCALE`, `ANIMATOR_DURATION_SCALE`, "1" when off): https://git.replicant.us/replicant-next/packages_apps_Settings/plain/src/com/android/settings/accessibility/DisableAnimationsPreferenceController.java
- Remove animations and apps (Compose ≥ 1.2 honours it; apps read `ANIMATOR_DURATION_SCALE`): https://buttondown.com/inclusive-android-apps/archive/inclusive-android-apps-8-the-problem-of-animations/
- Samsung "Remove animations" location on Galaxy phones: https://www.att.com/device-support/article/139872/samsung/s25/
- LinkMeter code as cited (round 38, commit 280415e).

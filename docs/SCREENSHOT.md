# Screenshot button: a screenshot of the phone, taken from the tablet, saved on the phone (round 62)

THE USER SAID (Tj, 2026-12-22): "After the linkmeter build is released, build a screenshot button into both the screen share feature and the
run app feature, which allows me to take screenshots of the phone screen which are saved on the phone While I'm using it remotely from the
tablet , just as though I was using the phone itself and took a screenshot. That way I can send claude screenshots of what is happening on the
phone". And: "Make sure the screenshot update comes after the build currently running and doesn't lose the new progress from the newest
version building now" (that build was v0.2.333, round 61; this round starts from it).

NOT RUN ON A DEVICE. The calls below were checked in Android's own code (Android 14, 16 and 17 frameworks as compiled, taken apart).

## What it does

- **Screen tab:** the left bar, under the volume keys: **Screenshot**. The picture is the phone's own screen, at its full size.
- **Run app:** the side panel (swipe in from the right edge), under Copy paste: **Screenshot**. The picture is the app as the tablet shows it, at the
  full size of the app's own display (that display is made for the tablet, so the picture has the tablet's shape, not the phone's). An app that
  stays on the phone's own screen (Novig): the phone's screen.
- The button is lit until the phone has answered; then the tablet says "Screenshot saved in the phone's gallery." or "No screenshot: " and why.
- Saved on the phone where the phone keeps its own: the folder (`DCIM/Screenshots` on a Samsung, `Pictures/Screenshots` on others) and the kind of file
  (jpg or png) of its newest screenshot; the name is Samsung's way, `Screenshot_20261222_091530_Claude.jpg`. The gallery and every app's list of
  pictures to attach have it at once.
- **An app that does not allow screenshots** (a bank, a private browser tab): nothing is saved and the tablet says so, as on the phone. LinkMeter never
  tries to get round that. A small protected piece (under half of the picture) is black in the saved picture, and the message says so.
- Nothing appears on the phone's own screen (no flash, no preview): this is LinkMeter's picture, not the phone's screenshot key.

## How it works

- `POST /screen/shot` (`?app=1`: the app on a display of its own), `Screen.shot`. Behind the phone's "Let the tablet see and control this screen" like the
  picture itself, over the hotspot only, one at a time. `?app=1` with no app shown is refused: never the phone's own screen in its place.
- The touch helper, which runs while the tablet shows the phone, gets one line `s ID DISPLAY jpg|png` (`ShotRules.askLine`; the tablet's touch line cannot send
  it) and works on a thread of its own, so touches go on (`ShellShot`). It calls the window manager's `captureDisplay(display, null, listener)`: the call
  Android's own test tool (`UiAutomationConnection.takeScreenshot`) makes from the shell user, with any display's number. The class round the listener is
  `ScreenCapture` up to Android 16 and `ScreenCaptureInternal` on 17, so it is found from the method. Its answer says whether something on the display does
  not allow screenshots (`containsSecureLayers`); that content is black in the picture.
- The helper writes the file to `/data/local/tmp/linkmeter-shot-ID.*` (only the shell user reads that folder) and answers `SHOT ID OK w h bytes black secure how`,
  `SHOT ID BLOCKED` (nothing written) or `SHOT ID ERR why`. The phone app reads the file through a shell command straight into a new entry of Android's media
  database (`PhoneShot`), hidden (`IS_PENDING`) until it is whole; the shell command then removes the helper's file. A picture that could not be finished is
  removed, never left as half a file.
- **Second ways.** An app's own display: a mirror of it into a picture buffer for a moment (`ShellShot.mirrorShot`). The phone's own screen: `screencap`, as the
  Screen tab's pictures mode has always done; NEVER a mirror, because an app that must stay on the phone's own screen must not have a LinkMeter display
  next to it (`RealScreenRules`). These ways cannot tell about protected apps, so a picture that is nothing but black (96%) is not saved.
- **Cost:** nothing at all unless pressed: no new thread, no timer, no new permission. The video, its bitrate and the touches are not touched.
- **Versions:** the button is on the tablet, the work on the phone, so BOTH need this release. An older phone answers "unknown request" and the tablet says "The
  phone's LinkMeter is older ... Update it on the phone first." An older tablet has no button.
- **Probe:** "Last screenshot from the tablet: ..." (which way took it, size, how much is black, how long, or why not).

Files: `ShotRules` (pure, `tools/test/ShotRulesTest.java`), `ShellShot`, `PhoneShot`, `Screen.shot`/`takeShot`, `ShotButton`, `Icons.SCREENSHOT`.

## Check on the devices (nobody has yet)

Install on BOTH.
1. Screen tab, phone awake: press Screenshot. The tablet says it is saved; the phone's gallery has it under Screenshots, sharp and full size.
2. Run app, open Claude: swipe in from the right, Screenshot. Then attach a picture in Claude: the newest one is that screenshot.
3. In an app that does not allow screenshots (a bank): the tablet says so and nothing is saved.
4. Does the picture stay smooth and do taps still work while a screenshot is taken?
If it does not work: tablet, Phone tab > More > "Probe phone", the line "Last screenshot from the tablet".

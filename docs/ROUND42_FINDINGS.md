# Round 42: the Run app GUI round (findings and what was built)

Brief: build the GUI work rounds 40 and 41 deferred for Run app on the tablet (app drawer with an icon grid, a Last app button, the
panel's layout, closing apps left running, small edge and label items). Tj's rules: every finding is a claim checked in today's code
first; a separate fresh review before the release; Novig stays on the phone's own screen with its screen size unchanged; speed and
function first; no feature removed; no tap lost silently. The Screen-tab question (should tapping it end a running Run app) is still
Tj's and is unchanged. Not run on a device.

## Verdicts (code read 2026-12-12)

| Finding (source) | Verdict | Evidence | What was done |
|---|---|---|---|
| G2 (Gemini v0.2.279): Home/Recents are pop-ups over the Run app | REAL | `switchPicker` opened `AlertDialog`s; the Run app window lost focus, so `autoPause` could pause the app after 30 s; plain text rows | The app drawer is now a view inside the Run app window (no focus change); Home and Recents open it |
| Icon grid (deferred since round 39, `docs/RUN_APP_HUB_PLAN.md`) | REAL (never built) | only text lists (`AppList`) | `AppDrawer`: icons, search, grid; the phone serves icons (`GET /screen/appicon`) |
| G3 (Gemini), A9 (Mica v0.2.279), B5 (Mica v0.2.285): no Flip / last app | REAL | `RecentApps.previous()` had no caller but its test | Panel button "Last app" |
| L7 (`REVIEW_v0.2.279.md`), A9, B5: Close leaves other apps of the session running | REAL | `end()` force-stops only the current package; the rest wait for `PhoneTidy` at "rest" | Drawer row "Opened from the tablet": x per app, "Close all" (two taps). No automatic force-stop (it would silently lose what was open in them). Open question for Tj below |
| L9, B10: panel cramped sideways | REAL (labels) | the 10 buttons of v0.2.290 still fit at full size sideways (10 x 59 px = 590 px, pre-release R13); the labels ("Phone screen on", "Volume down") were too long; this round adds an 11th button (Last app), so two columns are needed now | Two columns when the buttons do not fit at full size (`PanelFit`, `BarColumn.setColumns`); shorter labels; labels shrink to fit |
| A5 (Mica v0.2.279), B10: every right-edge touch held | REAL | `EdgeSwipe.atEdge` checked x only, at any height, held 220 ms; handle 4 dp at 0x44 | Held only in the middle band (15 % to 85 % of the height); the hold stays 220 ms (pre-release R16: 160 ms risked slow swipes); handle 5 x 72 dp at 0x77 |
| A10 (Mica v0.2.279): Home/Recents labels on the phone's own screen | REAL | they send the phone's keys 3 / 187 but read like the tablet's actions | Labels "Phone home", "Phone recents" there |
| Novig SENSOR_PORTRAIT | NOT A BUG | both upright ways are native; the turn-back overlap is handled by round 40 L1 | none |
| `EdgeSwipe.ended`, `MotionPlan.isOff` | KEEP | tested and harmless | none |
| G4 pan snap; L10 KeyboardWatch on Android 10 | NEEDS A DEVICE | cannot be judged from code | left for the device checks |

## What was built

- Phone (`Screen.java`, `Api.java`): `/screen/apps` adds each app's update time `"u"` and `"ic":1`; new `GET /screen/appicon?p=&px=`
  (24 to 192 px PNG of the app's icon; last ~1.5 MB kept in memory; package name sanitised; 404 when the app is gone).
- Tablet:
  - `DrawerModel` (pure Java, tested): every app once, the "opened from the tablet" list, launcher search order, icon cache keys.
  - `AppDrawer`: dark full-screen drawer; search box (Done with one match opens it); the opened-apps row (tap to go back, x to close
    on the phone, two-tap Close all, the app shown now marked and not closable); a `GridView` that reuses its cells; icons through
    `Thumbs` (memory + disk, newest first, two workers), a letter in a circle until the icon comes or when the phone is too old;
    an app that stays on the phone's own screen is marked "phone's screen". A failed icon fetch is asked again next time (not
    remembered as missing).
  - First pick: the drawer full screen (replaces the searchable text list `AppList`, which is removed: the drawer searches, and shows
    the recent apps first in their own row; during a search the grid is alphabetical and the recent row stays above it, pre-release R6).
  - In the Run app: Home and Recents open the drawer inside the window, at once with the last list, then the fresh one. Back closes
    the drawer first; the edge swipe is off while it is open; the phone asking for its keyboard does not open it over the drawer;
    the drawer keeps its last row above the tablet's keyboard. An older phone (no `launch`) still uses the old way.
  - Panel: Last app (`RECENT.previous`, same guards as Home: the touch line coming back, an older phone), new icon `FLIP`; two
    columns sideways; labels "Close app", "Back", "Home", "Recents", "Last app", "Type", "Sound on/off", "Vol +", "Vol −",
    "Phone on", "Location".
  - `Thumbs.bytes(Fetch, ext, retryFailed)`; `remote()` uses it unchanged in behaviour.
- Tests: `DrawerModelTest`, `PanelFitTest`, `EdgeSwipeTest` (band).
- Pre-release review: `docs/PRERELEASE_REVIEW_v0.2.293.md` (1 High, 1 Medium, 14 Low; the High and Medium and ten Lows fixed, four Lows accepted with reasons).

## Left, with reasons

- Whether **Close app** should also close the other apps opened in the same Run app session: a question for Tj (closing them
  automatically can lose what was open in them, for example music or a form).
- Whether tapping the Screen tab should end a running Run app: Tj's open question, unchanged.
- G4 and L10: need a device.
- Texts badge count and keeping apps alive through a dropped link (Route 1): out of scope for this round.

# LinkMeter GUI round (round 42): handoff for a new session with no context

**UPDATE (later on 2026-12-12): Tj took the stop back ("If it didn't already stop, let it continue"), so the round went on. The
whole round is now DONE: built (`docs/ROUND42_FINDINGS.md`), reviewed and fixed (`docs/PRERELEASE_REVIEW_v0.2.293.md`) and released by
the closing save (expected v0.2.293; check the `note:` commit). Sections 2 and 7 below describe the state at the stop and are history.**

Written 2026-12-12 when Tj said: "Stop the job now and save progress and a handoff to github with full instructions and the
report files and instructions for a new claude session with no context". The round was STOPPED partway through building.
Nothing from this round is released. Read this whole file, then `CLAUDE.md` (project rules) and the top RESUME block of
`HANDOFF.md`, before touching code.

## 1. What LinkMeter is (one paragraph)

An Android app (Java, no third-party libraries except Shizuku, `targetSdk 34`) installed on two devices that talk over the
local network. The **tablet** is an armv7 Android 10 Go tablet (MediaTek MT8168, low-end, slow, little memory). The **phone**
is a Samsung Galaxy A15 5G on Android 16/17. One of its features is **Run app**: the tablet shows a phone app live, on a
virtual display the phone creates (`AppStream.java` on the tablet; `Screen.java` routes `/screen/...` on the phone), and the
tablet's touches go back over a control line (`CtlChannel`: `d/m/u x y` touches, `k <code>` keys). Some apps (the betting app
**Novig**, see `RealScreenRules`) must run on the phone's **own** screen instead; then the tablet mirrors that screen and its
Home/Recents buttons send the phone's own keys (3 / 187).

## 2. Where things stand

- Latest release: **v0.2.290** (round 41), on `main`. Releases: https://github.com/tjshea90/LinkMeter/releases
- This round's branch: **`claude/linkmeter-round42`** (made from main 6ae42bb = v0.2.290). Its top commit is a `wip:` save:
  GitHub does not build it and never merges it by itself. The next ordinary `tools/checkpoint.sh` builds, tests and merges.
- Progress notes: `tools/progress.sh --show round42`.
- Nothing from this round has been run on a device.

## 3. What this round set out to do (the brief)

Build the GUI work that rounds 40 and 41 deferred for Run app on the tablet:
1. an app drawer with an **icon grid** and search, used for the first pick, for Home and for Recents (replacing the plain text
   pop-up lists);
2. a **Last app** ("Flip") button that switches back to the previous app;
3. a better **side panel** layout (it is cramped when the tablet is held sideways);
4. a way to **close apps left running in the background** on the phone that the tablet opened;
5. small GUI items from round 41 (edge swipe, panel handle, labels).

## 4. Tj's standing rules (all still apply)

- **Do not assume correctness.** Every review finding or earlier note is a claim. Check it against today's code and write the
  verdict with evidence before fixing anything.
- **Review before every release.** Before the closing (releasing) save, ONE fresh-context reviewer (a
  subagent; others are allowed too since 2026-12-26) reviews the diff since v0.2.290. Findings go into `docs/PRERELEASE_REVIEW_v0.2.N.md`;
  every High and Medium is fixed (and rechecked) before release. See `CLAUDE.md`, "REVIEW BEFORE EVERY RELEASE".
- **Novig stays on the phone's own screen**, with its safeguards unchanged, and the phone's screen size and density are never
  changed.
- Do not weaken anything rounds 40 and 41 fixed.
- Priorities: **speed and function first**, then battery/CPU/GPU, then memory. **No feature removed. No tap lost silently.**
  The tablet UI should feel native and fast on the low-end armv7 tablet.
- **Still open for Tj, leave unchanged:** whether tapping the Screen tab should end a running Run app.
- Out of scope for this round: the Texts badge count; keeping apps alive through a dropped connection ("Route 1").
- Tj wants verbose, plain explanations of what was done and why, and frequent saves to GitHub so a cut-off session loses nothing.

## 5. Sources (the report files)

- `docs/ROUND41_FINDINGS.md` and `docs/ROUND40_FINDINGS.md`: the deferred rows this round picks up.
- `docs/PRERELEASE_REVIEW_v0.2.290.md`: the last pre-release review (the format to copy).
- `docs/reviews/REVIEW_v0.2.279.md` (L7, L9, L10), `docs/reviews/GEMINI_release_review_v0.2.279.md` (G2, G3, G4, B5),
  `docs/reviews/MICA_audit_v0.2.279.md` (A5, A9); and `docs/review-inputs/v0.2.285/MICA_audit.md` (B5, B10). See
  `docs/reviews/README.md`.
- Earlier plans for the drawer: `docs/RUN_APP_HUB_PLAN.md`, `docs/RUN_APP_LAUNCHER_PLAN.md` (ideas, not orders).

## 6. Verdicts so far (checked in the code on 2026-12-12; re-check quickly if main moved)

| Finding | Verdict | Evidence (today's code) |
|---|---|---|
| G2: Home/Recents are pop-ups | REAL | `AppStream.switchPicker` opens `AlertDialog`s over the Run app window; the window loses focus, so `autoPause` can pause the stream after 30 s; the rows are plain text. |
| Icon grid | REAL (never built) | Only text lists (`AppStream.AppList`) exist. |
| G3 / A9 / Mica B5: Flip / last app | REAL | `RecentApps.previous()` has no caller except its test. |
| L7 / A9 / Mica B5: Close leaves other apps running | REAL | `AppStream.end()` force-stops only the current package via `/screen/appclose`; apps switched to earlier keep running until `PhoneTidy` at "rest" (`OpenedApps`). |
| L9 / B10: panel cramped | REAL | 10 buttons in one 64 dp column (`BarColumn`); sideways (~600 px high) each is ~60 px; long labels. |
| A5 / B10: edge hold everywhere | REAL | `EdgeSwipe.atEdge(x, w, edge)` checks only x, so every right-edge touch at any height is held up to 220 ms; the handle is faint (4 dp, 0x44FFFFFF). |
| A10: real-screen Home/Recents labels | REAL | On the phone's own screen they send phone keys but carry the same labels as the tablet drawer actions. |
| Novig SENSOR_PORTRAIT | NOT A BUG | Both upright ways are native; the orientBefore overlap is handled by round 40's L1 fix. |
| `EdgeSwipe.ended` / `MotionPlan.isOff` | KEEP | Tested and harmless. |
| G4 pan snap; L10 KeyboardWatch on Android 10 | NEEDS A DEVICE | Cannot be judged from code; leave for a device check. |

Decision taken for background apps: **no automatic force-stop** (it would silently lose state, for example in a music app).
Instead give explicit controls: in the drawer, an "Opened from the tablet" row with an × per app and a "Close all" button.
Ask Tj in the report whether **Close app** should also close the other apps opened in the same Run app session.

## 7. Done, half done, not started

**Done (in the `wip:` commit; tests pass offline):**
- `app/src/main/java/com/tj/linkmeter/DrawerModel.java` (new, pure Java): the drawer's data. Every app once; the "opened from
  the tablet" list (recent apps still on the phone, newest first, not the current one); launcher search order (name starts
  with, then a word starts with, then contains, matching label or package); `iconKey(pkg, updated, px)`; `initial(label)`.
  Test `tools/test/DrawerModelTest.java` (37 checks).
- `app/src/main/java/com/tj/linkmeter/PanelFit.java` (new, pure): how many panel columns fit (`columns`, `rows`, `item`).
  Test `tools/test/PanelFitTest.java`.
- `EdgeSwipe.java`: (the hold time stays 220 ms after the review) new `atEdge(x, y, w, h, edgePx)` that only holds touches in the middle band
  (15 %–85 % of the height); the old `atEdge(x, w, edgePx)` is kept. `tools/test/EdgeSwipeTest.java` updated.
- `tools/test.sh`: runs DrawerModelTest and PanelFitTest.

**Half done:** nothing in the Android UI code uses `DrawerModel`, `PanelFit` or the new `atEdge` yet. They compile and are
tested, but the app behaves exactly like v0.2.290.

**Not started (in this order):**
1. Phone side: `/screen/apps` adds per-app `"u"` (`PackageInfo.lastUpdateTime`) and a top-level `"ic":1`. New route
   `GET /screen/appicon?p=<pkg>&px=<24..192>` returning a PNG of `pm.getApplicationIcon(pkg)` drawn to px×px (send with
   `Http.send(out, 200, "image/png", bytes)`); sanitise `p` to `[0-9A-Za-z._]`; add the route to the list in `Api.java` and to
   the switch in `Screen.serve`. Cache icons by key; keep it cheap on the phone.
2. `Thumbs.java`: add `interface Fetch { byte[] get(String path, int px) throws IOException; }` and `Loader bytes(Fetch f)`;
   make `remote()` use it. The drawer loads icons through Thumbs (memory + disk cache, 2 workers) with `DrawerModel.iconKey`.
3. New `AppDrawer` view (tablet): dark full-screen overlay inside the Run app window (NOT a dialog, so the window keeps focus
   and `autoPause` does not fire): search box + close button; "Opened from the tablet" chips (icon, label, × per app, current
   one highlighted without ×, "Close all" for the others); `GridView` auto-fit ~92 dp columns, holder pattern, 48 dp icons with
   a letter placeholder (`DrawerModel.initial`), phone-screen apps marked; fast scroll; bottom padding = keyboard height. The
   last app list is cached so the drawer opens instantly, then refreshes. × sends `POST /screen/appclose?app=<pkg>`; on OK call
   `RECENT.closed(pkg)` and refresh; errors are shown as a toast (no tap lost silently).
4. Use it in `AppStream`: added to `EdgeRoot` between the stage and the panel; Home and Recents open it; the first pick uses it
   too (full-screen `Dialog` `Theme_Black_NoTitleBar` + `ADJUST_RESIZE`, same `chosen`/`pickEnded` logic). Guards: edge swipe off
   while the drawer is open; Back closes the drawer first; a phone `ime s` line does not open the keyboard while the drawer is
   open; close the phone-typing keyboard when the drawer opens; an old phone without the `launch` capability falls back to
   `restartWithPicker`. Keep the existing switch guards ("touch line is coming back" toast etc.).
5. Panel: add a **Last app** button (`RECENT.previous(pkg)`, same in-place switch guards, toast if there is none or the phone
   is too old; hidden on the phone's own screen); new `Icons.Kind.FLIP` (two opposed arrows); `BarColumn` gets columns via
   `PanelFit` (two columns sideways, width = cols × 64 dp, recomputed on show/layout); shorter labels ("Close app", "Back",
   "Home", "Recents", "Last app", "Type", "Sound on/off", "Vol +", "Vol −", "Phone on", "Location"; on the phone's own screen
   "Phone home", "Phone recents"); `BarButton` shrinks its label to fit; `EdgeRoot` uses the new `atEdge(x, y, w, h, edge)`;
   handle about 5 dp × 72 dp, colour about 0x77FFFFFF.
6. Write `docs/ROUND42_FINDINGS.md` from the table in section 6 plus what was built.
7. Pre-release review → `docs/PRERELEASE_REVIEW_v0.2.N.md`, fix High/Medium, recheck.
8. Release, then report to Tj: version, what was built, verdicts, review results, what is left and why, numbered device
   checks for phone and tablet, and the question about Close closing the other session apps.

## 8. How to build, test and release

- Clone `tjshea90/LinkMeter`, `git checkout claude/linkmeter-round42`.
- Offline tests (pure Java, no Android SDK needed): `tools/test.sh`. A new test must be added to `tools/test.sh` (a `javac`
  line and a `java` line, like the round 42 block).
- There is usually no Android SDK in the cloud session, so the app itself is compiled by GitHub CI. Optional local type
  check used this round: download the Robolectric `android-all` 14 jar, make a stub `R` class with `drawable.ic_launcher` and
  `drawable.ic_fast`, run `javac` on `app/src/main/java/**/*.java` against it; only `BootAssist.java` and `Priv.java` fail
  (Shizuku is missing), which is the expected baseline.
- Saves (`tools/checkpoint.sh`, see its header):
  - `WIP=1 tools/checkpoint.sh "..."` half-done work: pushed, not built, not merged.
  - `NO_RELEASE=1 tools/checkpoint.sh "..."` a finished step: built, tested, merged into main, no release.
  - `tools/checkpoint.sh "..."` the last push of a task: built, merged, released as v0.2.<run number>.
  - Notes: `tools/progress.sh round42 <file>`.
- After the last push, check the GitHub Actions run and the releases page, and update the RESUME block in `HANDOFF.md`.

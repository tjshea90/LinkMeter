# LinkMeter round 57: fresh audit for battery, speed and bugs (PARTIAL, in progress)

Tj's ask (2026-12-20): "Now do a fresh audit for linkmeter battery and speed improvements for all features and look for bugs or
battery leaks". Then: "save the audit findings ... in a format that I can upload to another claude session" / "It needs to save asap".

**Status: DONE. Released as v0.2.331 (CI run 331, merged into main) on 2026-12-21; reviews in `docs/PRERELEASE_REVIEW_v0.2.331.md`.** (Was: PARTIAL.) Base: `main` = release v0.2.326 (commit `fd19e8c`). Work branch: `claude/audit-r57`. Line numbers are those of
`fd19e8c`. Nothing below is fixed yet. "Candidate" = seen in the code by an auditor but NOT yet re-checked by the session that fixes
(Tj's rule: never assume a finding is correct; read it in the code before fixing).

How this file is meant to be used by a fresh session with no other context: read CLAUDE.md and HANDOFF.md of the repo, check out
branch `claude/audit-r57`, then for each finding below: open the file at the line, confirm or rule it out, fix confirmed ones (with a
test in `tools/test/` where the logic can be made pure), type-check (see "How to check" at the end), run `tools/test.sh`, save with
`NO_RELEASE=1 tools/checkpoint.sh "..."`, and update the finding's line here (Verified: yes/no, Fixed: commit). Before the release a
separate fresh reviewer reads the full diff (CLAUDE.md rule) and its findings go to `docs/PRERELEASE_REVIEW_v0.2.N.md`.

Keep (Tj's decisions, never change): the hotspot stays on after TikLive closes and goes off only on the Launcher's pocket-return
gesture or when Tj turns it off; Android's Battery saver is switched off while the hotspot is on (HotspotSaverOff / SystemSaver).

Already done in earlier rounds (do not repeat): `docs/POWER_REVIEW_R55_PHONE.md`, `docs/POWER_REVIEW_R55_TABLET.md`,
`docs/TEXTS_CHATS_R56.md` and the `docs/PRERELEASE_REVIEW_v0.2.3*.md` files.

## Areas

| Area | Files | State |
| :- | :- | :- |
| phone-core | SenderService, BtServer, Status, Eco, Guard, HotspotSaverOff, Radios, Boot, FastRelay*, Priv, Actions, DeepSleep, Calls, Sms*/Chat* (round-56 chats), PhoneClip, TikLiveWake, Updater, FsApi | IN PROGRESS (round-56 Texts sleep re-read: sound) |
| phone-screen | Screen, ScreenEncoder, ShellMain, ShellClip, AudioHelper, MirrorRate, AppDark, AppSession, StreamGuard, PanelPower, ActivityStack, RemoteProfile | PARTLY AUDITED (candidates below) |
| tablet-ui | MainActivity and all tabs, views, floating phone, MiniTexts, Translation | AUDITED (sweeps), U1 fixed |
| tablet-net | Client, Call, Reach, Net, BtLink, FastVpn, TunStack, ActivityVpn, HeadsetMicService, AppStream, VideoStream, ClipShare, CallWatch, WifiBack, TikLive/Pocket jobs, Cfg | MOSTLY AUDITED (candidates below) |

## Findings so far (candidates, NOT yet verified by the fixing session)

### phone-screen

- **S1 (Medium) VERIFIED + FIXED** (javap of the Shizuku 13.1.5 api jar: `destroy()` wraps RemoteException in RuntimeException; the death handler `lambda$new$0` sets `remote` to null, so a later `destroy()` throws NPE). Fix: new `Priv.destroy(Process)` that never throws, used for every Shizuku process in `Screen`, `AppDark`, `BuiltInVideo`. Was: `Screen.java:691-694` (`injectorReady`) and `:778-782` (`ctlClose`) call `injector.destroy()` with no
  catch. Shizuku's `ShizukuRemoteProcess.destroy()` wraps `RemoteException` in `RuntimeException`, and its death recipient sets its
  `remote` to null (seen with javap in the Shizuku 13.1.5 api jar), so after the Shizuku server dies `destroy()` throws (NPE) every time.
  A touch line open when Shizuku dies leaves `injector` non-null, so every later `ctlOpen` throws and the touch helper never starts again
  until the phone app's process restarts. Fix: catch RuntimeException around every `destroy()` and always null the field.
- **S2 (Medium) VERIFIED + FIXED** (same evidence; the watcher threads' `destroy()` had no catch). Fix: `Priv.destroy`. Was: `Screen.java:1800-1809`: the sound stream's watch thread calls `p.destroy()` after its
  read loop with no catch; if Shizuku died during the sound stream the RuntimeException is uncaught on a daemon thread, `CrashNote`
  passes it on and the phone process dies (the service restarts; the tablet loses the link). Run app sound is on by default
  (`ScreenPrefs.appSound`). Same for the video watch thread `Screen.java:1360-1363` (narrower window). Same class as round 55's R1.
  Fix: catch RuntimeException.
- **S3 (Low, candidate)** `Screen.java:1975-1983` (`pumpBuiltIn` reader): a new `byte[]` and `Pic` per picture: garbage about equal
  to the bitrate per second on the phone. Fix: reuse a buffer if the consumer allows it.
- **S4 + S5 (Medium) FIXED after the review** (see `docs/PRERELEASE_REVIEW_v0.2.331.md`, end): every finished or stopped Shizuku process is now removed from the library's `CACHE` (`Priv.release`) and its pipes closed; `rawCapture` leaked one file descriptor per picture. Earlier note:: Shizuku's own `ShizukuRemoteProcess` adds every process it makes to a static `CACHE` set in its constructor and removes it ONLY in its binder-death handler (javap: no other method touches `CACHE`; `destroy()` and `waitFor()` do not). So every shell command LinkMeter runs (`Priv.run`/`Priv.spawn`) keeps one small object and one binder proxy (and a holder in the Shizuku server) until the Shizuku server restarts. A library behaviour, not LinkMeter's code. How many commands a day LinkMeter runs decides whether it matters (round 55 already cut the frequent ones). Not changed: a reflection hack into the library is riskier than the leak; worth measuring with the Probe first.
- Checked and sound (auditor's notes): StreamGuard/GuardRules, VideoBeat, BuiltInVideo, ScreenEncoder, AppDark, PanelPower, AppSession,
  MirrorRate, RemoteProfile, AudioHelper, PhoneSound, PhoneClip, ShellClip, VideoQueue, no streams over Bluetooth.

### tablet-net

- **N1 (Low) VERIFIED + FIXED**: `AppStream.end()` never clears the hooks; only the next `pick`/`open` does. Fix: `AppStream.activityGone()` (clears both hooks and `closeOwed`), called from `MainActivity.onDestroy`. Was: `AppStream.java:161-162` static `onOpenHook`/`onCloseHook` (set `:179-180`, cleared only by `open()`
  `:196-197`) capture `ScreenTab::pauseForApp`/`resumeAfterApp` (`ScreenTab.java:300`), which reach `MainActivity` and every tab and the
  last pictures. Back from Home finishes `MainActivity` (`MainActivity.onBackPressed :196-202`) while the Fast VPN, floating phone,
  headset or file sharing keep the process alive: the old activity stays in memory until the next Run app pick (128 MB heap). Fix:
  clear the hooks when the run ends / in the tab's destroy.
- **N2 (Low) VERIFIED + FIXED**: `FastVpn.attempt` read the gate only before the probe. Fix: `pauseNow` is read again right after the probe; a closed gate goes to `pauseFor` before `up()`. Was: `FastVpn.attempt` (`FastVpn.java:340-383`): the pause gate is read before the probe (up to 6 s,
  `:484-495`), not after; gate events queue on the same HandlerThread (`:424, :437-441`). Screen off / lock during the probe: the VPN
  is set up and then torn down at once (Tj's rule: the VPN never shows on the lock screen). Fix: check `pauseNow` again after the probe.
- **N3 (Low) VERIFIED + FIXED**: `eventsFor` posted `retry` after a fixed 2 s and `attempt`'s success reset `retryMs`, so nothing slowed the loop. Fix: `engineUpAt` + `quickRetryMs`: an engine that stopped less than a minute after its start is put back after 2, 4, 8 s ... up to 5 minutes; one that ran a minute or more after 2 s as before. Was: `ActivityVpn.java:417-424`: when its engine stops itself it retries every 2 s with no back-off (`up()` success
  resets `retryMs`, `:279`), also with the screen off. A persistent engine fault would set the VPN up every 2 s all night. FastVpn's
  same path backs off (`waitAgain`, 30 s doubling, `FastVpn.java:812-818`). Fix: same back-off.
- **N4 (Low) VERIFIED + FIXED**: `BtLink.close()` now counts its closes (`closes`, under LOCK); a call whose connection was closed on purpose under it neither asks again on a fresh RFCOMM link nor counts as a link failure (`failed(c)` is not called). Was: `BtLink`: `closeSoon` from `MainActivity.onPause` (`:145`) while a GET runs on a reused connection gives an IOException,
  the retry (`BtLink.java:350-352`) opens a FRESH RFCOMM link after the app has left, kept 30 s (`idleClose :331`).
- **N5 (ruled out, kept as is)**: the 3 s re-ask after a headset dropped a call mode that WAS up is what "Keep the headset mic on" is for (the switch's purpose is to keep it up); it only runs while the screen is on (round 55 rest) and the slow `waitForHeadset` back-off covers a headset that never connects. Was: `HeadsetMicService.java:127-129`: call mode (SCO) dropped after CONNECTED -> `again(3000)` with no back-off or cap;
  tries reset on CONNECTED (`:124`). A headset that keeps dropping SCO -> a 3 s loop while the screen is on. Device-dependent.
- Checked and sound (auditor's notes): VideoWifi low-latency lock, AppStream surface/auto-pause, statsTick, CallWatch long poll and
  back-off, Cfg writes (SharedPreferences skips unchanged writes), Client/Call/Net/Reach/SocketPool timeouts, TunStack, VideoStream,
  ClipShare, WifiBack, TikLive and Pocket jobs.

### tablet-ui (audited by the fixing session itself)

- **U1 (Low-Medium) VERIFIED + FIXED** `BatteryIconView.java:119-136` (`updateBeat`) and `MiniPhoneView.java:887-921` (`animate`):
  endless `ValueAnimator`s (the beat of a battery at 10 % or less; the ringing card's pulse and halo) were stopped only when the view
  left its window. A tab's views stay attached while the app is in the background (`MainActivity.showTab` swaps views only between tabs),
  and the floating phone's window stays while the tablet's screen is off, so the animation went on at the frame rate behind another app
  (and on Android 10's synthetic vsync while the screen was off and the CPU awake). The Calls tab shows the headset's battery with it,
  the floating phone the phone's. Android's own `ProgressBar` stops its endless animation in `onVisibilityAggregated` for this reason.
  Fix: both views override `onVisibilityAggregated` and run their endless animation only while they can be seen.
- Checked and sound: every repeating `postDelayed` of the tabs (Home poll, Speed run, Phone/Control install refresh, Texts tick,
  Screen tab `statePoll`/`stillTick`/`tryVideoAgain`, floating phone tick) is removed in `onHide` or stops itself when hidden; tabs build
  their views on show and drop them on leave (`MainActivity.showTab`); the Texts badge watch stops with `watchWhileHidden(false)` and asks
  a protocol-4 phone once a minute with `bg=1`; the remaining `onDraw` allocation (`BatteryIconView` gradient) is cached by colour and size.

### phone-core (audited by the fixing session itself)

- Round 56 Texts sleep re-read: `SmsService.serve` counts every `/sms/*` request except `bg=1` looks and `/sms/part`; `idleLook` puts
  the observers, their thread and the notification listener to sleep 90 s after the last one ended; `ChatListener.onListenerConnected`
  lets go at once when Texts is asleep (Android rebinds allowed listeners on its own); Calls only reads contact names (`nameFor`, no
  observers). No lock-order problem between `idleLook` (TextsIdle -> SmsService.class / ChatHub.buttons) and the listener's callbacks.
- See S4 above (Shizuku `CACHE`), which is phone-wide.

## How to check (no Android SDK in the cloud sandbox)

Gradle cannot reach Google's Maven here. Type-check the whole app with javac against Robolectric's `android-all-14-robolectric-10818077`
jar and the `classes.jar` of the Shizuku 13.1.5 aars (api, provider, shared, aidl) from Maven Central (Google mirror:
https://maven-central.storage-download.googleapis.com/maven2/...), plus a stub `R` (`drawable.ic_launcher`, `drawable.ic_fast`):
`javac -proc:none -encoding UTF-8 -cp <jars> -d out $(find app/src/main/java -name '*.java') R.java` (exit 0 at `fd19e8c`).
`tools/test.sh` passes at `fd19e8c`. CI (GitHub Actions) is the real build.

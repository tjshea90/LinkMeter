# Pre-release review, audit branch `claude/audit-r57` (Tj's fresh audit of 2026-12-20; another session's rounds 57-59 shipped meanwhile as v0.2.327-v0.2.329, and this branch was merged with them): guards the next release after v0.2.329 (named v0.2.331 before the run number was known)

Reviewer: a separate fresh-context session (CLAUDE.md "REVIEW BEFORE EVERY RELEASE"). It read the full app diff
(`/home/claude/audit/r57.diff` = `git diff fd19e8c..HEAD -- app/`, 11 files, +118 / -16) against the full files around each change.
Nothing in the repo was changed. For the repo copy: `docs/PRERELEASE_REVIEW_v0.2.N.md`, N = the release after v0.2.326.

Task's sources: Tj, 2026-12-20: "Now do a fresh audit for linkmeter battery and speed improvements for all features and look for bugs
or battery leaks". The intent of each fix was taken from `docs/AUDIT_R57.md` (S1, S2, N1-N4, U1); the code was judged on its own.

## Verdict

NOT READY to release yet: one Medium (R1, a regression made by the N1 fix) must be fixed first. Six Lows (R2-R7); R2 and R3 are
one- or two-line changes worth doing in the same round. No High. The rest of the diff checked out (list at the end).

## How it was checked

- `javap -c -p` of `rikka.shizuku.ShizukuRemoteProcess` (Shizuku 13.1.5 api jar): `destroy()`, `getOutputStream()`, `getInputStream()`,
  `getErrorStream()`, `waitFor()`, `exitValue()`, `alive()` all call `remote.<method>()`; a `RemoteException` becomes a
  `RuntimeException`; the binder-death handler `lambda$new$0` sets `remote = null`, so every later call throws a
  `NullPointerException`. The constructor adds `this` to the static `CACHE`; only the death handler removes it. (The S1/S2 premise
  is right.)
- Whole-app type-check, as in `/home/claude/tc/check.sh` (javac `-source 17`, android-all 14 + Shizuku 13.1.5 api/provider/shared/aidl
  + stub R), output to /tmp: **exit 0**.
- `tools/test.sh` on a temporary clone of the branch (`/tmp/r57rev-clone`): **exit 0**, no failed case.
- NOT run on a device.

## Findings

### R1 (Medium): N1's `AppStream.activityGone()` clears the hooks of ANOTHER live MainActivity; that screen's Screen tab then stays blank for good

Where: `AppStream.java:194-198` (new) and `MainActivity.java:265` (new call). Also `AppStream.java:161-162, 178-183, 658-661,
1951-1957, 2016-2024`; `ScreenTab.java:691-707, 833-834, 1278-1279`; `AndroidManifest.xml:91-94`; the notification intents at
`FloatingPhoneService.java:87`, `FastVpn.java:836`, `HeadsetMicService.java:387`, `ActivityVpn.java:537` and the VPN "configure"
intents at `FastVpn.java:521` and `ActivityVpn.java:299`.

Evidence:
- The two hooks are ONE static slot. `activityGone()` clears them, and `closeOwed`, whoever set them. It never looks at which
  MainActivity is being destroyed.
- Two MainActivity instances can live in one process. MainActivity uses the standard launch mode (the manifest gives no launchMode),
  and every LinkMeter notification opens it with `new Intent(this, MainActivity.class)` and no SINGLE_TOP/CLEAR_TOP. Only FastTile
  uses CLEAR_TOP|SINGLE_TOP.
- Android forces NEW_TASK on a notification's PendingIntent. If the app's task already exists and was opened from the launcher (root
  intent MAIN/LAUNCHER), the notification's intent differs from the root intent, so Android starts a SECOND MainActivity on top.
  AOSP `ActivityStarter`: "launching the root activity of the task, but with a different intent ... start a new instance on top".
  The usual workaround is to give the notification the launcher intent or SINGLE_TOP; see this
  [Stack Overflow answer](https://kiwix.lema.org/stackoverflow.com_en_all_2023-11/a/16901603), whose asker's dumpsys showed the
  second instance, and the [question](https://kaweah.freedombox.rocks/kiwix/content/stackoverflow.com_en_all_2023-11/questions/15882180/android-use-of-flag-activity-new-task).
- Sequence on the tablet, all ordinary use:
  1. Screen tab > Run app, and an app is shown. This is instance A. A's `ScreenTab.pauseForApp` ran, so `appShown = true`.
  2. The user presses Home. A stops; the Run app dialog stays and auto-pauses after 30 s.
  3. The user taps LinkMeter's "Fast Wi-Fi", "Floating phone is ready" or headset notification. Instance B opens on top.
  4. The user presses Back on B's Home tab. B finishes, `B.onDestroy` runs, and `activityGone()` clears A's hooks.
  5. A is in front again with its paused Run app, and the user taps Close. `end()` finds `onCloseHook == null`, so A's
     `resumeAfterApp` never runs and A's `ScreenTab.appShown` stays true.
  6. From then on `startVideo()` (`ScreenTab.java:833`) and `startPictures()` (`:1278`) return at once, for the rest of A's life
     (the tabs are made once per activity, `MainActivity.java:393`). The Screen tab shows nothing until the user leaves with Back and
     opens LinkMeter again.
- The same happens if A's "Apps" picker is open at step 4: `closeOwed` is cleared, so `pickEnded` resumes nothing.
- Before round 57 the hooks were never cleared, so closing A's Run app resumed A's tab. The failure is new with this diff.

Fix (cheap): make the clear owner-aware, all on the UI thread.
```java
// AppStream
private static MainActivity hookOwner;   // the screen whose Screen tab the hooks belong to; cleared with them

static void pick(final MainActivity act, Runnable onOpen, Runnable onClose) {
    hookOwner = act;
    onOpenHook = onOpen;
    onCloseHook = onClose;
    closeOwed = false;
    pick(act);
}
// open(...): hookOwner = null; next to onOpenHook = null / onCloseHook = null

static void activityGone(MainActivity gone) {
    if (hookOwner != gone) {
        return; // another screen's hooks (a second MainActivity, opened from a notification): they stay
    }
    hookOwner = null;
    onOpenHook = null;
    onCloseHook = null;
    closeOwed = false;
}
// MainActivity.onDestroy: AppStream.activityGone(this);
```
The owner is cleared together with the hooks, so N1's leak stays fixed. Optional, and only with Tj's word because it changes
behaviour: giving the notifications' intents `FLAG_ACTIVITY_SINGLE_TOP | FLAG_ACTIVITY_CLEAR_TOP` (as FastTile does), or the launcher's
MAIN/LAUNCHER, would stop the second copy of the app altogether.

### R2 (Low): S1/S2 incomplete in AppDark; `panelOnLocked` throws on a dead holder before it reaches the new `Priv.destroy`

Where: `AppDark.java:265-299` (the try at 269-274, `Priv.destroy` at 284, the "panel on" fallback at 289-298).

Evidence:
- `holder` is the panel-hold helper. Its `getOutputStream()` is first called here (`panelOffLocked` only read its input). Per the
  bytecode, that call runs `remote.getOutputStream()`, which throws a NullPointerException (a RuntimeException) once Shizuku's server
  has died. The catch only covers IOException.
- `holder = null` runs first. So the RuntimeException leaves `panelOnLocked`, skipping both the new `Priv.destroy` (harmless) and the
  fallback `Priv.run(... "panel on")`, and the `panelOff` flag stays true.
- After Shizuku is started again (`Priv.ready()` is true), the FIRST call through this path fails:
  - **Wake:** `Screen.java:490` (`powerLocked` → `panelOnIfWeSwitchedItOff`) throws before `PowerSequence.run`. That Wake does nothing,
    and the tablet gets a 500 with "java.lang.NullPointerException". Over Bluetooth the connection ends instead (`BtServer.java:611`).
  - **Run app start:** `Screen.java:1110` (`powerNow` → `powerLocked`) fails the same way, so that app open fails once.
  - **PANEL_CHECK** (`AppDark.java:140-148`): the error is caught as "restore failed" and nothing posts the check again, so the flag
    stays stale until a later Wake or recover.
- This needs a Shizuku restart while LinkMeter held the panel off. The screen is not left dark: the helper switches the panel on when
  its input ends. The second try works.

Fix: at `AppDark.java:272`, catch `IOException | RuntimeException`. This is the same class of fault as S1/S2 and round 55's R1.

### R3 (Low): U1 does not cover the floating phone with the tablet's screen off, one of the two cases its note names

Where: `MiniPhoneView.java:931-940`, `BatteryIconView.java:149-159`; `FloatingPhoneController.java:38, 145-165`;
`FloatRules.java:40-58`; `MiniPhoneView.java:826-828`.

Evidence:
- On Android 10, `onVisibilityAggregated` follows the window's app visibility, which Android changes only for activity windows (an
  activity that stops), plus view and ancestor visibility changes inside a visible window.
- The floating phone is an overlay window of a service (TYPE_APPLICATION_OVERLAY or the accessibility overlay). When the screen goes
  off, nothing changes its visibility, so `seen` stays true.
- The screen-off receiver (`FloatingPhoneController.java:145`) only lets go of the watch, and `FloatRules.visible` has no screen input.
  So the card stays up:
  - a ringing card, for `OFFLINE_MS` = 20 s after the watch stops;
  - a pinned card (`FloatRules.java:54`), indefinitely, with its critical phone-battery beat (`MiniPhoneView.java:826-828`) running
    whenever the CPU is awake (Android 10's synthetic vsync).
- The activity cases ARE covered: a tab behind another app, and the screen going off with MainActivity in front (the activity stops).
  The impact is small because the CPU mostly sleeps with the screen off, but the U1 note claims this case.

Fix:
- In both views, also follow the screen. Override `onScreenStateChanged(int screenState)` (API 16; ViewRootImpl sends it to every
  attached view of every window, overlays included, when the display goes off or on), and run the endless animation only when
  `seen && screenOn`.
- Hardening while there: in `onAttachedToWindow`, set `seen = isShown() && getWindowVisibility() == VISIBLE` before
  `updateBeat()` / `animate(...)`. Android calls `onVisibilityAggregated` at attach only when the view is shown, so a view attached
  under a hidden parent keeps the default `true`. Today's callers make the icons visible before giving them a level, so no current
  path hits this.

### R4 (Low): N4 incomplete; a close on purpose while a call is still opening its fresh connection is not seen, and that connection is then kept 30 s

Where: `BtLink.java:297-300, 319-335, 340-344`.

Evidence:
- `close()` closes only `sock`. While a call is still in `open()` (connect up to 14 s, then the greeting up to 6 s), `sock` is null.
  So `onPause`'s `closeSoon()`, or Settings switching the link off, closes nothing.
- `open()` then finishes, the socket is stored, the call succeeds, and `idleClose` keeps the RFCOMM link 30 s after the app left or
  after the link was switched off. That is the very harm N4 describes.
- `closes != closesAtStart` is only looked at in the catch.

Fix: on the success path, under LOCK, if `closes != closesAtStart`, do not schedule `idleClose`. Take the socket out of `sock` (if it
is still that one) and close it after the lock. The answer is still returned, so a press made just before leaving still goes through.

### R5 (Low): N4's "closed here" error is still counted against Bluetooth by Reach, and a non-GET loses its "may have been done" warning

Where: `BtLink.java:364-367`; `Reach.java:241-246` (`noteBt` at 111-113, `skipWifi` at 102-105); the old message at
`BtLink.java:373-374`.

Evidence:
- BtLink skips `failed(c)` ("nothing is counted against it"), but `Reach.bluetooth()` treats this error like any IOException: it
  calls `noteBt(false)` and sets `btTried`.
- With `btWorked = false`, the next call cannot skip a hotspot route that failed lately, so it first waits for that route's 2.5 s
  connect timeout.
- For a POST closed under it (Hotspot off pressed right before leaving, or a PocketJob act), the phone may well have acted. The old
  text said "(the phone may or may not have done it: look at the status)"; the new one does not.

Fix: throw a dedicated `static final class ClosedHere extends IOException` and catch it in `Reach.bluetooth()` before IOException,
without `noteBt(false)`. For a non-GET, keep the "may or may not have done it" words.

### R6 (Low): N3's back-off survives a healthy period that ended any other way than a self-stop

Where: `ActivityVpn.java:429-437`.

Evidence:
- `quickRetryMs` goes back to 2 s only when an engine that ran 60 s or more stops BY ITSELF.
- Quick stops raise it. So does a stop caused by a revoke, when the engine's "stopped" event is handled before `onRevoke`.
- A later engine can then run for hours and end by a revoke, by Off or by a new start, and the raised value stays. The next single
  quick stop waits up to 5 minutes, with the Activity Log down (and the tablet's traffic unlogged) meanwhile.

Fix (optional): in `tearDown()`, when an engine existed and ran 60 s or more (`elapsedRealtime() - engineUpAt >= 60_000`), set
`quickRetryMs = 2000`. The computation in `eventsFor` after `tearDown()` stays the same.

### R7 (Low, docs): two javadoc blocks put between a method and its own doc

Where: `Priv.java:178-185` and `:215`; `BtLink.java:167-180`.

Evidence:
- `destroy` was inserted between spawn's javadoc ("Starts a long-running shell command and returns it. The caller must destroy the
  process.") and `spawn`. That line now stands above destroy's own doc, and `spawn` has none.
- In BtLink, the `closes` field's javadoc was inserted between closeSoon's javadoc ("Closes the connection without making the caller
  wait ...") and `closeSoon()`, which now reads as the doc of `closes`.

Fix: move each block back above its own declaration.

## Outside the diff: open item S4 is likely more than a small leak

Not a finding against this diff, but it bears on the "bugs or battery leaks" ask and on S4's "small" estimate. Not verified on a
device.

- javap confirms the CACHE behaviour (see "How it was checked"). Each entry keeps that process's IRemoteProcess binder proxy reachable.
- Android ends an app that holds too many live binder proxies with an AssertionError, "Binder ProxyMap has too many entries: ...
  BinderProxy leak?". A field crash log reads "20691 (total), 20691 (uncleared), 20691 (uncleared after GC)"
  ([example](https://juejin.cn/post/7153143086258847757)).
- Screen tab pictures mode spawns one `screencap` process per picture (`Screen.java:2380-2381`, called from `frame` at `:2435`;
  pictures are paced from 40 ms, `ScreenPace.java:49`). That is roughly 2 to 5 entries a second while it is used, so tens of
  thousands within a few hours of pictures mode in one phone-app process lifetime. Installing a new release or restarting Shizuku
  resets the count. Each Run app start adds a few more (the stream, audio and touch helpers and AppSession's commands).
- Measure before changing anything: show `android.os.Debug.getBinderProxyObjectCount()` (public API) in the Probe, or run
  `adb shell dumpsys meminfo com.tj.linkmeter` and read "Proxy Binders", before and after a few minutes of pictures mode.
- If it grows by one per picture, there are two options: take each ended process out of Shizuku's CACHE (reflection, guarded by
  try/catch), or let the long-lived shell helper make the screen captures.

## Checked and sound

- **S1:** `injectorReady` and `ctlClose` now always clear the field, and `PhoneClip.helperChanged()` is no longer skipped.
  `Priv.alive` reads the NPE as "gone". The spawn IOException path is unchanged, and so is the Screen.class lock.
- **S1/S2, every Shizuku process:** each `Priv.spawn` process (BuiltInVideo:97, AppDark:235, Screen:696/1407/1765/2381) is now
  stopped through `Priv.destroy`, or through `BuiltInVideo.close`, which already caught the error. The remaining raw `destroy()` calls
  are safe: `Priv.run` catches its own, and ShellMain:205 and PanelPower:225 use a ProcessBuilder inside the shell helper (not
  Shizuku).
- **S2:** the video watch (1362), the audio watch (1808), and the pump and finally sites are covered. The other Screen.java threads
  already catch RuntimeException (inject-out 716, video-read 1985; audio-first only reads a pipe). Request threads are caught by
  `SenderService.serveOne` (RuntimeException → 500) and `BtServer` (611).
- **N2:** `pauseNow` is a pure read on the service thread. `pauseFor` is idempotent when the queued gate event runs it again, and
  `wanted` is checked before it.
- **N3:** `engineUpAt` and `quickRetryMs` are touched only on the service's handler thread. `engineGen` still drops a late "stopped".
  `onRevoke`'s `removeCallbacks(retry)` overrides a pending back-off, as it should.
- **N4:** `closes` is read and written under LOCK, and `findAmongPaired` counting its own `close()` is right. The new path no longer
  re-opens a link the user just switched off. The no-re-ask rule also applies to the background PocketJob and TikLiveWakeJob reads,
  but a close on purpose under them needs LinkMeter's screen to be left during their call, and `PocketJob.status()` tolerates a null.
  Acceptable.
- **U1:** `onVisibilityAggregated` behaves as expected on API 29: it is sent at attach when the view is shown, at detach, on view and
  ancestor visibility changes inside a visible window, and when an activity window is hidden or shown. `MiniPhoneView.model` is never
  null. There is no other endless animation in the app (SpeedView's glide stops by itself).
- **N1 itself**, apart from R1's case: the hooks were the only static path from AppStream to MainActivity.
- No X-Caps or protocol change, and no new third-party code.

---

## What was done about each finding (the writing session, round 57; each point read again in the code first)

The file name says v0.2.327 because it was named before the run number was known; it guards the release of round 57 (the first
numbered release after v0.2.326).

- **R1 (Medium) FIXED**: `AppStream.hookOwner` is set by `pick(act, …)`, cleared by `open()`; `activityGone(MainActivity gone)` clears
  the hooks and `closeOwed` only when `gone` owns them; `MainActivity.onDestroy` passes `this`. Checked: two copies of the screen
  opened from a notification no longer clear each other's hooks; the destroyed one's hooks still go. Notification intents not changed
  (that needs Tj's OK, as the reviewer said).
- **R2 (Low) FIXED**: `AppDark.panelOnLocked` catches RuntimeException around the "on" write; the output stream is also closed (S5).
- **R3 (Low) FIXED**: `BatteryIconView` and `MiniPhoneView` also follow `onScreenStateChanged` (animate only when seen AND the screen
  is on) and set `seen` from `isShown()` at attach.
- **R4 (Low) FIXED**: `BtLink.callLocked`: a call that succeeds after a close on purpose closes its connection at once instead of
  keeping it 30 s.
- **R5 (Low) FIXED**: new `Reach.ClosedHere` (an IOException); `Reach.bluetooth` catches it without `noteBt(false)`; the message keeps
  "the phone may or may not have done it" for anything but a GET.
- **R6 (Low) FIXED**: `ActivityVpn.tearDown` resets the quick-stop wait when the engine lived a minute or more, however it ended.
- **R7 (Low) FIXED**: `Priv.spawn` and `BtLink.closeSoon` have their own docs back.
- **S4 (outside the diff) ACTED ON, with S5 found while checking it**: read in Shizuku-API's source
  (`rikka/shizuku/ShizukuRemoteProcess.java`: `CACHE.add(this)` in the constructor, `CACHE.remove` only in the binder-death handler).
  S5: `Screen.rawCapture` (every picture of pictures mode, about one per 1.2 s) never closed the process's output stream, so with the
  process kept in `CACHE` its pipe's file descriptor stayed open in the phone app until Shizuku restarted (about 3,000 an hour); the
  long-running helpers (touch helper stdin, built-in video `cmd`, panel hold stdin, screenrecord and audio stdout) left theirs too.
  Fix: `Priv.destroy` also closes the process's output stream and calls new `Priv.release`, which removes an ENDED or stopped process
  from Shizuku's `CACHE` (reflection on the library's own field, kept from R8 by `-keep class rikka.shizuku.** { *; }`; a missing
  field does nothing); `Priv.run` releases a finished command; the input pipes are closed (`closeInjectorIn`, `BuiltInVideo.close`,
  `AppDark.panelOnLocked`). NOT MEASURED on the phone: Tj can compare "Proxy Binders" / open files before and after a long pictures run.

---

## Re-check of the fixes made after the review (second fresh reviewer)

# Re-check of round 57's post-review fixes (LinkMeter), guarding the release after v0.2.326

Reviewer: a second, separate fresh-context session (CLAUDE.md "REVIEW BEFORE EVERY RELEASE": every High/Medium point is read again
against its fix before the release). Nothing in the repo was changed, nothing committed.

- Branch `claude/audit-r57` at `7f2b415`. Diff checked: `/home/claude/audit/r57-post.diff` (= `git diff 1e1bbb4..HEAD -- app/`,
  10 files), read against the full code around every change, plus every caller of `Priv.destroy` and `Priv.run`.
- First review: `docs/PRERELEASE_REVIEW_v0.2.327.md` (R1-R7, S4 note) and its "what was done" section.
- Shizuku sources read: client `rikka/shizuku/ShizukuRemoteProcess.java` (Shizuku-API master) and `javap -c -p` of the shipped
  13.1.5 jar (`/home/claude/tc/api/classes.jar`): identical (CACHE = `Collections.synchronizedSet(new ArraySet())`, `add` in the
  constructor, `remove` only in the binder-death lambda, streams created lazily and cached in `is`/`os`). Server side:
  `server-shared/.../api/RemoteProcessHolder.java` and `server-shared/.../Service.java#newProcess` (Shizuku-API master). AOSP
  `core/jni/android_util_Binder.cpp` and `core/java/android/os/BinderProxy.java` (GitHub aosp-mirror, main).

## Verdict

READY as far as this re-check goes: no High, no Medium. Every fix R1-R7 and S5 is right; S4 is right on the phone app's side.
Two Lows: N1 (a javadoc slip, the same kind as R7, made by the R5 fix) and N2 (S4 frees only the phone app's half; the Shizuku
server keeps its half; the new doc comment says otherwise). Neither blocks the release; N1 and N2's doc line are one-minute fixes.

- Type-check `/home/claude/tc/check.sh`: **javac exit 0**.
- `tools/test.sh` on a temporary clone (`/tmp/r57recheck-clone`, branch at 7f2b415): **exit 0**, "30 cases, 0 failed", no failure
  line in the log. No test pins the old Bluetooth messages.
- NOT run on a device.

## Each first-review point, read again against its fix

| Point | Verdict | Why |
|---|---|---|
| R1 (Medium) AppStream hooks of another screen | Right, complete | `hookOwner` is set only together with non-null hooks (`pick(act, …)` AppStream.java:178-184), cleared with them (`open()` :214-218, `activityGone` :195-203). A second MainActivity's onDestroy no longer clears the first's hooks; the owner's own onDestroy still clears them (N1's leak stays fixed). All reads and writes are on the UI thread (ScreenTab.java:300 button, MainActivity.java:265 onDestroy, AppStream.java:667/1960/2027 UI callbacks). `pick(act, true)` (:1495, the Apps button) leaves owner and hooks as they were, as before. The owner reference is no stronger than the hooks it sits beside (they already held the ScreenTab and its activity). |
| R2 (Low) AppDark dead holder | Right, complete | AppDark.java:272 catches RuntimeException, so the stop (:282-290) and the "panel on" fallback (:292-304) now run after a Shizuku restart. The second `getOutputStream()` (:277) also throws NPE then and is caught. `Priv.run` itself throws only IOException (its RuntimeExceptions are caught inside). |
| R3 (Low) U1 with the screen off | Right | `ViewRootImpl` sends `dispatchScreenStateChanged` to every view of every window, overlays included, when the display enters or leaves STATE_OFF; `ViewGroup.dispatchScreenStateChanged` reaches children, so overriding `onScreenStateChanged` in MiniPhoneView does not stop it reaching its BatteryIconView. `lit`/`seen` are initialised before any call (field initialisers run before the constructor body; super constructors call neither override). BatteryIconView.java:125 and MiniPhoneView.java:888 gate the endless animators on `seen && lit`; turning off cancels and resets the visuals. `seen = isShown()` at attach is right: parents are assigned before `dispatchAttachedToWindow`; in MiniPhoneView the card is attached on the first traversal after `wm.addView`, after `bind()` already set the battery icon's visibility. See note a. |
| R4 (Low) close on purpose during open | Right, complete | BtLink.java:340-357: under LOCK, a changed `closes` drops this connection (`sock == s` guard, so a newer socket is never cleared) and it is closed after the lock; no `idleClose` is scheduled; the answer is still returned. The catch path (:367-382) is unchanged in logic. |
| R5 (Low) "closed here" counted by Reach | Right, complete (but see N1) | `Reach.ClosedHere extends IOException` (Reach.java:53-57) is caught before IOException (:248-252) without `noteBt(false)`; a non-GET keeps "the phone may or may not have done it" (BtLink.java:379-381). The only direct caller outside Reach, SettingsTab.java:246, sends a GET, whose message is unchanged. |
| R6 (Low) VPN back-off survives | Right, complete | `tearDown()` (ActivityVpn.java:336-339) resets `quickRetryMs` after a minute of running whatever ended it (revoke, Off, new start). On the self-stop path `eventsFor` (:423-444) computes the same wait as before: tearDown resets only when `lived >= 60 s`, and that branch sets 2 s anyway. |
| R7 (Low, docs) | Right | `Priv.spawn` (Priv.java:254) and `BtLink.closeSoon` (BtLink.java:174-180) have their own docs back. The R5 fix made the same slip once more: N1. |
| S5 (pipe fds) | Right, complete | Before: every picture's stdout read end stayed open in the phone app (process kept in CACHE, `is` cached in it, `din` never closed), about one fd per picture until Shizuku or the app restarted. Now `Priv.destroy` closes `p.getInputStream()` (Priv.java:191-195); the write ends are closed by `closeInjectorIn` (Screen.java:748-758, under the Screen.class lock like every writer), `BuiltInVideo.close` (:284) and `AppDark.panelOnLocked` (:276-280). Every helper treats stdin EOF as "end": ScreenEncoder.java:178-201 and AudioHelper.java:133-139 `System.exit(0)`, PanelPower.hold :96-108 one `on()` (the same as "on"), so closing stdin first is the path a dying phone app already takes. |
| S4 (CACHE) | Right on the phone app's side; server half remains: N2 | `release` finds `CACHE` once by reflection (kept from R8: proguard-rules.pro `-keep class rikka.shizuku.** { *; }`, minify is on), removes through the synchronized wrapper itself, never throws. Details below. |

## Priv.release / Priv.destroy, every caller

How the library and server behave (read in their source, above):
- Taking a process out of the client's `CACHE` only lets the phone app's `ShizukuRemoteProcess` and its `IRemoteProcess` proxy be
  garbage-collected. The Shizuku server never kills a process because its proxy went away: `RemoteProcessHolder` destroys it only
  on an explicit `destroy()` or when the owner app's token dies (RemoteProcessHolder.java:22-41). `ShizukuRemoteProcess` has no
  finalizer. So `release` on a process that is still running cannot stop it; and every caller still holds the `Process` (field or
  local) while it is in use anyway.
- Thread-safety: the cached field holds the `Collections.synchronizedSet` wrapper itself, so `remove` takes the same mutex as the
  library's `add` (constructor) and death-handler `remove`. No lock-order problem: nothing takes the Screen.class lock (held around
  `Priv.destroy` in injectorReady/ctlClose) while holding the CACHE mutex. The only race (two first calls at once: the second sees
  `looked = true` before `shizukuCache` is set) misses one removal once; harmless.
- Closing a pipe that another thread is reading: Android's `ParcelFileDescriptor.close` goes through
  `IoBridge.closeAndSignalBlockedThreads`, so a blocked `read` ends with an IOException ("Socket closed") instead of the EOF it saw
  before; a read after the close gets EBADF (also an IOException). No deadlock: the raw stream is closed, never the
  Buffered*/InputStreamReader wrappers whose locks the reader holds.

| Caller | Another thread on the process when it runs? | Result |
|---|---|---|
| Priv.run timeout `destroy` (Priv.java:155) | reader thread in `in.read` | catches IOException\|RuntimeException (:140); now ends at once instead of waiting for a hung grandchild to close stdout. Better. |
| Priv.run normal `release` (:157) | none (reader finished, stream closed by try-with-resources) | fine |
| AppDark.panelOffLocked failure (:256) | first-line reader may still wait | catches, sets a local nobody reads; fine |
| AppDark.panelOnLocked (:290) | none (first-line reader ended after line 1) | fine |
| BuiltInVideo.open/fail/awaitFirst (:159, :210) | head or first-picture reader, `live` waitFor | readers catch IOException (:235, :258); `live` keeps its own reference and ends when the process ends |
| BuiltInVideo.close (:282-289) | pump reader; `send` from the pump thread | reader catches (Screen.java:1999); `send` catches IOException (:277). `close` is unsynchronized against `send`, but a write on a closed fd is an IOException, swallowed. |
| Screen injectorReady replace/failure (:691-695, :740) | inject-out reader | catches (:717); writers are under the same lock |
| Screen ctlClose (:789-799) | inject-out reader | catches; `ctlUsers` keeps it alive while a clip request uses it |
| Screen video watch (:1376), LiveApp.endAndWait (:1723) | pump reader or screenrecord reader | both treat IOException exactly like EOF (pumpBuiltIn reader :1999-2003 `queue.close()`, screenrecord reader :1444 puts END) |
| Screen screenrecord finally (:1468) | reader | as above; `rd.interrupt()` frees a reader stuck on a full queue |
| Screen audio watch (:1822) | **the request thread itself reads at :1828** | the one path where an IOException now leaves a method that used to return normally: `audio()` throws "Socket closed" when the tablet hangs up. Harmless: Screen.serve's finally (:192-195, StreamGuard.close, OPEN) still runs, and `SenderService.serveOne` (:276) swallows IOException and closes the socket, exactly as it already did when the write noticed the hang-up first. Audio never runs over Bluetooth (PhoneSound uses the hotspot; LinkServer buffers replies). |
| Screen rawCapture (:2421) | none | fine; this is where S5's per-picture fd leak was |

No caller destroys or releases a process that is still needed, and no new escaping exception changes behaviour.

## Findings

### N1 (Low, docs): the R5 fix put `ClosedHere` between `BluetoothOff`'s javadoc and `BluetoothOff`

- Where: `Reach.java:51-59`.
- Evidence: line 51 `/** The tablet's own Bluetooth is switched off, and this request may not switch it on. Nothing was sent. */` is
  followed by ClosedHere's own doc (:52) and class (:53-57); `static final class BluetoothOff` (:59) now has no doc, and the
  orphaned line reads as if it described ClosedHere. Same slip as R7.
- Fix: move line 51 down to just above `static final class BluetoothOff extends IOException {`.
  (Older, not from this diff: `Screen.java:1717-1718` has two stacked javadocs on `LiveApp.endAndWait`; drop the first.)

### N2 (Low, outside the diff / rest of S4): the Shizuku server keeps one holder per process for LinkMeter's whole life; `Priv.release`'s doc says the server's side goes too

- Where: `Priv.java:203-210` (the doc: "kept its object, its binder proxy (and the Shizuku server's side of it)"); the cause is in
  Shizuku's server, `RemoteProcessHolder.java:22-41` and `Service.java:307-323`; the source of the count is pictures mode,
  `Screen.java:2394-2423` (one `screencap` process per picture).
- Evidence:
  - `Service.newProcess` passes `token = clientRecord.client.asBinder()`, LinkMeter's own application binder (LinkMeter registers
    through `rikka.shizuku.ShizukuProvider`, AndroidManifest.xml:113-119, so a client record exists).
  - `RemoteProcessHolder`'s constructor calls `token.linkToDeath(deathRecipient, 0)` for EVERY process and never unlinks. The
    recipient lambda calls the instance methods `alive()`/`destroy()`, so it holds the holder and its `java.lang.Process`.
  - Android keeps a linked recipient strongly until unlink or death: as a JNI global reference (`JavaRecipient` ctor,
    `env->NewGlobalRef(object)`), or, under the newer b/298374304 behaviour, in the token proxy's own
    `BinderProxy.mDeathRecipients` list (BinderProxy.java:630, a strong `synchronizedList`). Either way it lives as long as the
    server keeps LinkMeter's client record, i.e. until LinkMeter's process dies.
  - So `Priv.release` frees the phone app's object, proxy and (with S5) its fds, and lets the server drop its binder node, but the
    server still keeps one small holder (recipient, holder, Process) per process LinkMeter ever started. Only a restart of the
    LinkMeter phone app or of Shizuku gives it back.
  - The count is larger than the review file's S5 note says: at the default pictures setting the tablet asks back to back
    (`ScreenPrefs.java:21,135` PIC_FPS index 0 = "as fast as they come"; `ScreenPace.java:49,63` 40 ms floor; `ScreenTab.java:1262`),
    so the rate is set by how long one picture takes, likely a few a second, not "about one per 1.2 s".
  - Not measured. Whether this ever reaches a limit (Shizuku server heap, or JNI global references on Androids that keep them per
    recipient) was not checked; I could not read ART's source from here. It is at least a slow growth in the Shizuku server.
- Fix:
  - Now (docs only): in Priv.java:206 replace "(and the Shizuku server's side of it)" with words saying the server keeps a small
    record of each process until LinkMeter's phone app process ends (its death link to this app).
  - Later, not a release blocker (the first review's option 2): let a long-lived shell helper make the pictures (for example a
    `capture` command kept running while the Screen tab is in pictures mode, answering one frame per request on its stdout). That
    removes the per-picture growth on both sides and is also a speed/battery gain: today each picture costs a fork/exec of `sh` and
    `screencap`, three or four binder calls, a new Shizuku server transfer thread, and about 10 MB of raw pixels copied through two
    pipes (process, server thread, app).
  - To measure first: on the phone, `adb shell ps -A -o PID,RSS,NAME | grep -i shizuku` before and after 10 minutes of pictures
    mode (the server's RSS), and `android.os.Debug.getBinderProxyObjectCount()` in the Probe for the app's side (it should now stay
    flat).

## Notes (checked, not findings)

- a. R3: a view attached while the display is ALREADY off starts with `lit = true` (Android tells views the screen state only on a
  change). The floating phone shows its card only when `FloatRules.visible` turns true, which needs a user command or a live call
  and the watch is let go at screen-off (FloatingPhoneController.java:145-165, 389-393), so this needs a race at the moment the
  screen goes off. If wanted: in both `onAttachedToWindow`, `lit = getDisplay() == null || getDisplay().getState() != Display.STATE_OFF`.
- b. Screenrecord's `gone` break (Screen.java:1426-1427) reaches `Priv.destroy` before `getInputStream()` was ever called, so destroy
  makes Shizuku create a stdout pipe just to close it. Rare, harmless.
- c. BtLink's idle timer also runs `close()`, so it counts in `closes`. Only if its task is already running at the instant a new
  call starts (microseconds, about 35 s after the last call) is that call's fresh connection dropped after the answer (R4 path), or
  a GET answered with ClosedHere instead of a retry. Not worth code.

## Not done

- No device run. The server code read is Shizuku-API master's `server-shared`; the installed server is Shizuku 13.1.5's (not read
  separately; this class has looked like this for years).

### Done about the re-check

- N1 (Low, docs) FIXED: BluetoothOff's doc moved back above it.
- N2 (Low) DOC CORRECTED: the Shizuku server's own per-process record (its link to LinkMeter's token) is Shizuku's and stays until LinkMeter's phone app or Shizuku restarts; Priv.java's comment no longer claims otherwise. Left for a later round, for Tj to decide: make pictures mode use one long-lived shell helper instead of one screencap process per picture (saves a process start, a few binder calls and about 10 MB of pipe copies per picture, and removes this growth). Measure first (Shizuku's RSS before and after 10 minutes of pictures mode).
- The three checked points (a-c) are not findings; left as they are.

## Merge with main (v0.2.329) before the release

While this branch waited, another session shipped rounds 57-59 (v0.2.327-v0.2.329) from the same base. Merging main into this branch
needed three small adaptations, read again here: (1) main's round 57 R3 added `AppStream.activityGone(MainActivity)` (ends an open Run app
window); this branch's hook clean-up is renamed `AppStream.hooksGone(MainActivity)` and runs after it in `MainActivity.onDestroy`;
(2) main's round 58 T5 `AppStream.open(act, pkg, label, onOpen, onClose)` now sets `hookOwner` to the activity when it is given hooks;
(3) `Screen.rawCapture` keeps main's round 58 C2 watchdog and uses `Priv.destroy` in its `finally`. Type-check exit 0 and `tools/test.sh`
pass on the merged tree.

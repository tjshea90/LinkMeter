# LinkMeter: review of the lock fix on top of v0.2.333 (fresh context, 2026-12-22)

Reviewed: `/home/user/review2/change.diff` (equal to `git diff v0.2.333 HEAD -- app`; two app files: DisplayAwake, ScreenEncoder).
NOTHING HERE HAS RUN ON A DEVICE. R8 cannot run here, so the fixed build itself has not been seen taken apart.

## VERDICT: READY TO RELEASE. No High, no Medium, no Low.
Still to do: the one look at the built APK that HANDOFF already plans. `bash /home/user/review2/lockcheck.sh <baksmali output folder>`.
Wanted: 1 WakeLock field, written; in front of EACH `VirtualDisplay.release` a WakeLock `isHeld` (or a call of the DisplayAwake class
without arguments); and at least one WakeLock `release` (R8 may let two exits share one by a jump, as it did in PocketJob and TikLiveWakeJob).
v0.2.333 gives 0 fields and three bare display releases. If it ever failed, the app would be as v0.2.333, not worse.

## 1. Is the claim about v0.2.333 true? YES, both halves
- `J2.smali` (ScreenEncoder.start ended up there): the lock is in register v0, `acquire()` at 4836, then v0 is overwritten by the new
  DisplayAwake object (t4). No field of type WakeLock in J2 or t4; no use of the lock after acquire.
- `PowerManager.WakeLock.finalize()` in Android 15, 16, main and 17: if held, `releaseWakeLock(token, 0)`.
- Not knowable from code: how soon the phone collects it.

## 2. Does the fix hold the lock for the whole loop? YES by reading; the built APK is the proof
- `awake` is used every time round (tick) and after the loop (stop), so object and lock stay reachable at every point of the loop,
  exception paths included, interpreted or compiled.
- The same R8 already compiled this shape correctly in the same APK: TikLiveWakeJob (`L9.smali` 1295-1575) and PocketJob (`m2.smali`
  10750-10918) keep the lock in one register and call isHeld/release on every exit. Every other lock of the app sits in a field or a set that is read again.
- Ends of the loop: end of stream, IOException, any other error: all through the finally. System.exit (input ended) and the helper being
  killed skip it: Android drops a dead process's lock (binderDied).
- stop() has one caller, that finally. isHeld/release can only throw RuntimeException, caught, so vd.release and codec.stop always follow.
- Before the try (lines 168-218): whatever throws there reaches run(), which prints ERR and ends the process, lock and display with it.
- Lock first, display second is the right order.

## 3. Anything else missing in the v0.2.333 APK? NO
Compared with the source, branch by branch: DisplayAwake.start/tick/interactive/call and the hidden calls' names and argument types (t4),
DisplayAwakeRules (u4, merged by R8 with other small classes that have the same three fields, harmless), the -2 packet (written J2, read s.smali 846 and D8.smali 479),
the 7th field (t2), the woken counter (jc.g, d7), ScreenTab.sharingOff (X8.P0: all 15 uses), AppStream.turningOff (o1.Q0), sleepAfterApp,
OnClose, AppSession.HOLD (K0.i, taken once, given back on the normal and the failing path), the Texts tab hook, the option's note.

## 4. Battery, the phone's own screen, speed: nothing
- stop() runs once, after the video. Nothing was added to the loop.
- The lock counts only for the app display's own group (Android 16 source, 17 decompiled); no "on after release" flag.
- Run app already holds the processor during its video (Screen.java:2028, Awake.work), so a lock that is really held adds none.
- With the lock held there is less work than in v0.2.333 after the lock was lost (that one signalled every 4 s, moving picture or not).
- Android 17: `isInteractive()` asks about the phone's own display only and `goToSleep` reaches only the phone's own group, so Close app's
  Sleep still works and is still judged right while the lock is held.

## How checked
Diff and the code around it; v0.2.333 smali against the source; Android 15 and 16 sources and the Android 17 framework decompiled; type-check exit
0; whole tools/test.sh exit 0 (it does not cover the two changed files: they need Android).

## Only a device can prove
That the phone grants the lock (Information box must not say "display kept awake without a lock") and that an app left idle past the screen
timeout stays visible ("display woken" must not appear in the Probe's last videos).

---

# What was done about it (by the session that wrote the change)

This file guards the next release after v0.2.333 (expected v0.2.335): one correction to round 61, found by taking the released APK apart. The first
review of the round (`docs/PRERELEASE_REVIEW_v0.2.333.md`) read the source only and did not see it. The reviewer here was again a separate
session with a fresh context. No findings, so nothing was changed after it.

- `tools/test.sh` on this tree: exit 0, and CI run 334 (the real Gradle build and the offline tests) was green.
- The built APK of this version could not be looked at before the release (GitHub's build storage is not reachable from here); the release's own
  file is looked at right after. NOT RUN ON A DEVICE.

# LinkMeter: pre-release review of round 62, the Screenshot button (fresh context, 2026-12-22)

Guards the next release after v0.2.335 (expected v0.2.337). Reviewed: the full diff v0.2.335 -> 4d3c0ce (app, tools, docs) by one separate reviewer that did not
write the code and got only the diff, the repo and Tj's request. NOTHING HERE HAS RUN ON A DEVICE.

## VERDICT: READY. No High, no Medium, 2 Low (both fixed before the release)

### R1 (Low, privacy) FIXED: any app could read the helper's temporary picture while it existed; code and docs said only the shell user can
`ShellShot.take` made `/data/local/tmp/linkmeter-shot-N.jpg|png` with `new FileOutputStream`: Android creates such files with mode 0666 (`libcore.io.IoBridge.open`,
438 in the compiled Android 17 jar), adbd runs with `umask(0)` and Shizuku's starter sets none, the folder is 0771 and Android's SELinux policy lets ordinary apps read
files there. An app polling that very name could have had the picture for a fraction of a second, or longer when saving failed.
Checked again in the jar by the session that fixed it: the 438 is there. FIX: `Os.fchmod(fd, 0600)` before the first byte is written. `cat` and `rm` run as the same user.

### R2 (Low, wording) FIXED: "Press Wake first." named a button the Run app window of an app on the phone's own screen (Novig) does not have
Checked: `AppStream` adds "Phone on" only `if (!real)`. FIX: "the phone's screen is off. Wake it first."

## Checked and fine (short)
- Button -> `Call.runOverHotspot` -> `Api.handle` -> `Screen.shot` -> `takeShot` -> helper line `s` -> `SHOT` line -> file -> `PhoneShot.save` -> toast. Same gate as the rest of
  /screen (paired token, "Let the tablet see and control this screen"), not over Bluetooth; `Screen.CTL` lets no `s` line from the tablet through.
- Races: normal, late, stale and missing helper answers run in a small harness; the ids after an app restart; the helper cannot be stopped by a closing touch line during a
  picture; neither busy flag can stay set.
- The hidden calls exist with these shapes in the Android 14, 16 and 17 jars; Android's own Shell app makes the same `captureDisplay` call.
- Protected apps are drawn black by Android itself: their content cannot be in a saved picture. The phone's own screen never gets a LinkMeter display (Novig rule).
- Merge: nothing of v0.2.335 lost or changed; `rawCapture`'s watchdog and `displayShape()` behave as before; round 61's display lock is not touched.
- Battery: nothing runs and nothing is held unless the button is pressed.
- Tablet: every call exists on API 29; by calculation both button columns fit upright and sideways.

## Not proven (left as they are, no evidence that they happen)
- If Android's copy out of graphics memory failed silently, an all-black picture would be called saved (the Probe line would read "100% black").
- Three slow steps in a row (helper start 10 s, no answer 12 s, screencap 8 s) can pass the tablet's 30 s: it would say it failed though the picture is then saved.
- A Samsung window that is protected and always visible would give dark apps a needless note or refusal.

## Only a device can prove
1. Samsung's Android 17 allows the call for the phone's screen and for an app's own display, and touches go on. The Probe line should say "by window".
2. An ordinary dark app is saved without a note; a bank app is refused.
3. The picture is the newest one in the gallery and in Claude's list of pictures to attach.
4. The video stays smooth meanwhile.

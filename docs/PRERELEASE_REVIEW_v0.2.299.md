# Pre-release review for v0.2.299 (round 43b: the phone's screen at 60 Hz while the Screen tab shares it)

Reviewed: the full diff `git diff 1f1a999..HEAD` (1f1a999 = v0.2.297) on branch `claude/linkmeter-round43`, HEAD `1cc3522`, read
against the surrounding code (`Screen.java` /screen/video and `video()`, `Priv.java`, `SenderService.java`, `AppSession.recover`,
`ScreenPrefs.FPS`, `ScreenEncoder`) and the phone probe in `docs/review-inputs/v0.2.293/Phprobe_2026-12-12.txt` (line 439). A fresh
reviewer that did not write the code. The task: while the Screen tab shares the phone's own screen, the phone's display goes to 60 Hz,
and what was there before is put back when sharing stops, also after a drop, a crash or a reconnect. The phone must never be left at
60 Hz, and a change the user made meanwhile must not be overwritten.

`tools/test.sh` passes here (exit 0, MirrorRatePlan 24 checks, 0 failed). Gradle cannot build in this sandbox, so `MirrorRate.java` and
`MirrorRatePlan.java` were compiled with `javac -Xlint:all` against minimal stubs of `Context`, `SharedPreferences`, `HotspotJournal` and
`Priv` (same signatures as the real `Priv.Result`, `Priv.ready()` and `Priv.run(String, int) throws IOException`). They compile with no
warnings. The other edits use APIs that exist: `Cfg.getBool(c, key, def)`, `AdvancedPanel.check(...)` and `dirtyVideo`, and `pm`, `c`
and `r.q` in the `/screen/video` case. No compile errors were found.

What holds up (checked, not findings):
- Counting. `begin` comes before `video()`, which ends the older mirror request (`LIVE_MIRROR`, newest wins). An overlapping reconnect
  therefore goes 1 -> 2 -> 1 and keeps 60 Hz. `begin` and `end` are paired on the same `rate60` boolean, and `end` is in the `finally`.
- Ordering. All shell work runs on one thread (`ONE`), so restore and apply never interleave. A begin that comes while a restore is
  running queues its apply behind it, and the end state is correct (a short 90 -> 60 flip). The `gen` check makes a quick end/begin/end
  restore only once, 4 s after the last end.
- End racing apply. An end that comes while apply is starting is handled: apply checks `stillWanted()` before each write, and the
  delayed restore runs after apply on the same thread.
- Crash windows. The journal is committed before each write, and restore puts back only a value that still reads as 60 ("ours"). A
  kill between the journal and the write leaves nothing wrong: the next restore finds the original value and only clears the journal.
- A leftover journal (a restore that has not finished yet) is reused by the next share, so the true original is kept, not the 60.
- `rate60` is correct for the cases in the task. Run app (`app=`) and an app on the phone's own screen (`launch=`, Novig) are left out,
  and so is a phone that is not interactive, which `video()` answers with `{"off":true}` and no stream anyway. An older tablet sends no
  `hz`, and an older phone ignores it.
- Cost. A share start runs at most 3 `dumpsys display` reads (each cut by `grep -m 1`) and 1 or 2 writes. An end runs about 2 reads and
  2 writes. A retry while Shizuku is down is a binder ping with no shell process. 60 Hz uses less battery than 90 Hz. Negligible.

## Findings

### R1. When Shizuku is not ready for more than 5 minutes, the phone stays at 60 Hz until the next service start or the next share
- Severity: Medium
- Where: `MirrorRate.java:101-112` (`retry`: 20 tries, 15 s apart, then gives up with a journal note). `MirrorRate.recover` is called
  only from `SenderService.java:89`.
- What goes wrong: `settings system peak_refresh_rate` and the global user-preferred display mode are both persistent and survive a
  phone restart. After a restart (or a crash of the shell helper), Shizuku often comes back only when the user starts it through
  wireless debugging. BootAssist helps, but it can take longer than 5 minutes. When the 20 tries are used up, nothing tries again: the
  phone stays at 60 Hz until LinkMeter's service starts again (days, if it is never stopped) or until a later share ends. The owner's
  condition was "never stuck at 60 Hz", and unlike a changed density, the user is unlikely to notice 60 Hz, so it would stay unnoticed.
  AppSession and AppDark have the same 5-minute limit, but this one is the least visible of the three.
- Fix: do not give up while the journal says "on". After the first 5 minutes, keep trying every 2 to 5 minutes for as long as the
  process lives. While Shizuku is down this costs only a binder ping. Also start a restore when Shizuku comes back: add a
  `Shizuku.OnBinderReceivedListener` (BootAssist already registers one), or call `MirrorRate.recover` from the `/screen/state` handler
  when `idle()` and the journal is on (the tablet asks that often, and only when Shizuku is ready). Show the leftover in the probe line
  as well (see R8).

### R2. A kill between two commits in `restore` can leave peak_refresh_rate at 60 for good
- Severity: Low (narrow window, but it breaks "never stuck")
- Where: `MirrorRate.java:212` (`putBoolean("peakWrote", false).commit()`) and then `:216` (`clear().commit()`), together with
  `MirrorRate.java:135` (apply journals only when `on` is false)
- What goes wrong: if the process dies between the two commits, the journal holds `on=true, peakWrote=false, modeWrote=false`. When the
  next event is a new share, apply sees `on=true` and skips journaling. It then writes `peak_refresh_rate 60.0` while `peakWrote` is still
  false, so the end of that share never puts the peak back. It clears the journal, and the cap stays at 60.
- Fix: in `restore`, drop the separate `peakWrote=false` commit and go straight to `clear()` once the peak is back (one commit). In apply,
  when the journal is reused, set `peakWrote=true` before the peak write if it is false. If `peakOrig` is missing, read and save it first.

### R3. `restore` does not check its own result, and the peak cannot be put back while the mode cannot be read
- Severity: Low
- Where: `MirrorRate.java:190-214`
- What goes wrong:
  (a) Success is taken from the shell's exit code alone. Restore never reads `renderFrameRate` or `userPreferredModeId` again, though
  apply does verify its own writes.
  (b) When `modeRestore` returns null (a journal with an id but no fps or size, for example a damaged prefs file), `ok` stays true and
  `modeWrote` is cleared. Our 60 Hz user-preferred mode is then left in place for good.
  (c) The peak is restored only `if (ok)` after the mode step. A mode read that keeps failing (`userPreferredModeId == -2`, a dumpsys
  format change) holds back a peak restore that would work, and after R1's 5 minutes neither is put back.
- Fix: (a) after the restore commands, read the panel once more and keep the journal if it still shows our 60 Hz mode or the cap at 60.
  (b) when `cmd == null`, fall back to `clear-user-preferred-display-mode`, because a cleared preference is closer to the original than a
  60 Hz one. (c) run the peak step even when the mode step failed, and keep each step's flag separately.

### R4. `&hz=60` makes the video worse at the 45 fps cap, and is sent at caps where it does not help
- Severity: Low (the default is 60 fps, where it helps)
- Where: `ScreenTab.java:837`, `ScreenPrefs.FPS = {10, 15, 20, 30, 45, 60, 0}`
- What goes wrong: at a 45 fps cap, a 90 Hz panel gives an even 2:1 cadence. At 60 Hz, 45 fps keeps 3 of every 4 pictures, which is
  uneven. So the 60 Hz change brings in the judder it was meant to remove. At 10, 15 and 30 fps both rates are even, so the change does
  nothing but still flips the phone's display. At 20 fps, 60 Hz is better.
- Fix: send `&hz=60` only when `vidFps()` is 0, 60 or 20 (where 60 divides evenly and 90 does not). Say so in the Options note.

### R5. A 4 s delay is shorter than a normal drop-and-reconnect gap, so the panel flips 60 -> 90 -> 60 on every drop
- Severity: Low
- Where: `MirrorRate.java:78`
- What goes wrong: in a Wi-Fi drop the phone ends its stream (write error or StreamGuard). The tablet comes back only after its 8 s read
  limit and VideoRetry's 0.6 to 5 s wait. So the gap between the phone's end and the next `/screen/video` is usually more than 4 s, and
  each drop restores 90 Hz and then applies 60 Hz again. That means 4 to 5 shell calls and two display mode switches, and possibly a
  visible blink on the phone. The end state is still correct.
- Fix: about 15 s. 60 Hz for a few seconds after the tab closes costs nothing, since it saves battery.

### R6. A user's own change to 60 Hz while sharing cannot be told from ours, and is put back
- Severity: Low (an inherent limit, but there is a cheap guard)
- Where: `MirrorRatePlan.peakIsOurs` / `modeIsOurs`
- What goes wrong: if the user sets Samsung's Motion smoothness to Standard (60 Hz) during a share, and One UI writes
  `peak_refresh_rate 60`, the restore deletes the cap or writes 90. That overwrites the user's own choice, which the task says must not
  happen. The same goes for a power-saving mode that writes the cap itself.
- Fix: at the first write, also save Samsung's `settings get secure refresh_rate_mode` (and `system min_refresh_rate`). At restore, if
  either has changed since then, treat it as the user's change and leave the peak alone, only clearing the journal. Mention the limit in
  the Options note.

### R7. The mode is written as a fixed "60.0", and a global preference that matched no mode is never cleared
- Severity: Low
- Where: `MirrorRatePlan.java:117` (`modeWrite` uses `TARGET + ".0"`), `MirrorRate.java:188-200`
- What goes wrong: `set-user-preferred-display-mode W H R` stores a global preference (`Settings.Global user_preferred_*`), and the
  display uses it only when a mode matches W, H and R exactly. A panel whose 60 Hz mode reads as, for example, 60.000004 gets no match:
  the panel stays at 90, apply restores, and `modeIsOurs` is false (`userPreferredModeId` is still -1). So
  `clear-user-preferred-display-mode` is never run, and the stored global preference is left behind for good. It is harmless today but
  is garbage left on the phone.
  Also, with no display id the command sets the GLOBAL preference. If the original was a per-display preference (id >= 0), the restore
  writes a global one that was not there before.
- Fix: in `parse`, keep the exact fps text of the 60 Hz mode and write that. On restore with `modeOrigId == -1`, always run `clear`
  unless the current preference is a non-60 mode (the user's). Pass display id 0 if Android 17's `cmd display` takes it (check
  `cmd display help` in the probe).

### R8. The status can read wrong, and a rate the phone puts back by itself during a share goes unseen
- Severity: Low
- Where: `MirrorRate.java:131`, `:164`, the probe line `Screen.java:1626`
- What goes wrong: (a) A reconnect within the 4 s window runs apply again and shows "the phone's screen already runs at 60 Hz". That
  reads as if nothing was changed, while it is our own 60. (b) An `IOException` after the peak write (Shizuku died between the write and
  the read-back) shows "not changed: ..." although it was changed. (c) apply checks the rate only at the first begin. If One UI writes
  its own cap back during a long share, or a reconnect overlaps (users 2, so no apply), the panel goes back to 90 and the status still
  says "runs at 60 Hz while it is shared". (d) A leftover journal waiting for Shizuku (R1) is not shown anywhere.
- Fix: in the probe line, read the live `renderFrameRate` (one dumpsys) and show "held: peak/mode" while the journal is on and nothing
  is shared. When the journal is already on and the panel is at 60, say "still at 60 Hz from the share before". In the catch, say
  "changed, could not be checked: ...". Optionally re-check once at each begin, even when it is not the first.

### R9. One read 700 ms after the write decides whether the change "worked"
- Severity: Low
- Where: `MirrorRate.java:146-148`, `:153-155`
- What goes wrong: if the display mode switch takes longer than 700 ms (DisplayModeDirector runs on the display thread, and One UI may
  hold a touch boost), the first read still says 90. Apply then goes straight to the more intrusive user-preferred mode. After the second
  700 ms it may decide "the phone kept 90 Hz" and undo everything, so the feature does nothing on that share.
- Fix: poll up to about 2 s (for example 4 reads 500 ms apart) and stop at the first one that shows 60 or less, before the mode write
  and before giving up.

### R10. With "panel off while shared" (experimental), the mode switch and AppDark's panel-off run at the same time, untested
- Severity: Low (an experimental option, off by default)
- Where: `Screen.java:162` (`rate60` does not look at `panel=1`), apply runs on `ONE` while `video()` switches the panel off
- What goes wrong: SurfaceFlinger may hold off a mode change while the display's power mode is off. Then the read-back shows 90 and
  apply undoes the change: harmless, but the status says "kept 90 Hz". On some builds a mode switch may also power the panel on again.
  Neither has been run on the A15.
- Fix: run it once on the phone with both options on and read the status. If it misbehaves, leave `rate60` out when `panel=1`.

### R11. HANDOFF.md still says the 60 Hz phone screen is "NOT built"
- Severity: Low (docs)
- Where: `HANDOFF.md` RESUME HERE (round 43: "a 60 Hz phone screen while sharing is Tj's decision (a phone setting), NOT built ... Open
  for Tj: run the Screen tab with the phone's screen at 60 Hz"), `docs/ROUND43_FINDINGS.md` (Tj 6 "PARTLY fixed")
- What goes wrong: the next session reads the 60 Hz change as an open question and may build it again or ask Tj again.
- Fix: add a 43b entry (MirrorRate, the Options switch on by default, what to check on the phone: the probe line "Screen tab 60 Hz",
  `settings get system peak_refresh_rate` before, during and 15 s after a share).

## What was done about each

| Finding | Severity | What was done |
|---|---|---|
| R1 gives up after 5 min while Shizuku is down: stuck at 60 Hz | Medium || Fixed: after 20 tries 15 s apart it keeps trying every 5 minutes for as long as something is left to put back; the status says it waits. |
| R2 kill between two commits leaves the peak cap at 60 | Low || Fixed: one save at the end of a put-back; a journal kept from before is marked before the cap is written again. |
| R3 restore not verified; null command clears the journal; peak blocked by a mode read | Low || Fixed: the cap and the mode are put back each on its own; only the step that failed is tried again. |
| R4 `hz=60` hurts at 45 fps, useless at 10/15/30 | Low || Fixed: the tablet asks for 60 Hz only with no cap or at 60 or 20 fps (MirrorRatePlan.helpsAt, tested); the Information line says when it is not used. |
| R5 4 s delay shorter than a reconnect: flip-flop on every drop | Low || Fixed: 15 s before the panel goes back. |
| R6 user's own change to 60 Hz is overwritten | Low || Fixed: Samsung refresh_rate_mode and min_refresh_rate are written down at the first change; if either differs at the put-back, nothing is put back. Options note says so. |
| R7 fixed "60.0" mode string; an unmatched global preference left behind; global vs per-display | Low || Fixed: the mode is written with the 60 Hz mode own rate as Android prints it; with none chosen before and none now, the clear runs anyway. Global vs per-display: both write and clear use the global form, so they match. |
| R8 misleading status; a rate put back mid-share goes unseen | Low || Fixed: a reconnect at 60 Hz with the journal on reads "runs at 60 Hz while it is shared"; a waiting put-back shows in the probe. A rate the phone puts back by itself during a share still goes unseen (left, small). |
| R9 one 700 ms read decides | Low || Fixed: read every 0.4 s for up to 2 s after each change. |
| R10 panel-off option plus mode switch untested | Low || Fixed: not used together with the panel switched off. |
| R11 HANDOFF says not built | Low || Fixed: HANDOFF.md and ROUND43_FINDINGS.md updated. |

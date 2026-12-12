# LinkMeter audit — v0.2.279 (round 39) vs v0.2.275 — Mica, 2026-12-12

Read-only review for Claude Code. Upload this whole file. Priorities throughout:
SPEED and FUNCTION first, then battery/CPU/GPU/RAM. Never slower, never remove
a feature. No third-party libraries. Settled decisions are not re-proposed:
no band locks, no automatic 5 GHz swap, no keeper helper, `targetSdk 34`
deliberate (verified `app/build.gradle:17-23`, minSdk 29), tablet Android 10 Go
MT8168 2 GB, phone SM-S156V Dimensity 6100+ Android 17, Battery Saver often ON,
2.4 GHz link. RealScreenRules apps (Novig) must see an untouched phone.

## 0. Baseline, verified

- Latest GitHub release at claim and again before delivery: **v0.2.279**,
  published 2026-12-12T19:16:08Z, target `2cec1c26d85437bedd3d526a6b3f33b45707c76c`
  (GitHub releases API). Baseline v0.2.275 `280415e`. No v0.2.276-278 releases;
  round 39 steps A-C (`1860caa`, `4f84c7a`, `b7c6b9e`) shipped as one release.
- Diff v0.2.275...v0.2.279 (GitHub compare API): 34 files, +~2,100/-~80 in code
  and tests, plus two plan docs. New: `EdgeSwipe`, `HeldLines`, `MotionPlan`,
  `RecentApps` (all pure, all tested). Changed: `AppStream` (+394/-46),
  `AppSession`, `Screen`, `SmsStore`, `TypingMirror`, keyboard insets.
- Release-note claims checked in code, not trusted. Most are real (see §1).
  Three are overstated: "no lost taps on reconnect" (A4), "Enter = new line"
  in Run app (A2), "nothing on the phone changes" for Novig when switching
  *to* Novig from a VD app (A3).
- Not run on a device by me; HANDOFF says round 39 itself is NOT RUN ON A
  DEVICE. Everything below is **verified** (code read, path:line),
  **inferred**, or **needs-device**. No measurements invented.
- Conceded corrections to my earlier work: F1's ranked cause (IME policy) was
  superseded by round 38 RemoteKeyboard; F3's edge strip is now fixed as
  proposed; my GUI plan's Phase-1-only scope was rightly not taken — Tj asked
  for one release. The persistent-session (Route 1) deferral in
  `docs/RUN_APP_HUB_PLAN.md` is honestly argued; I do not re-demand it here,
  but A1/A4/A11 are the costs of not having it, priced.

## 1. What round 39 actually shipped (verified)

| Claim | Verdict |
|---|---|
| In-stream switching `POST /screen/launch`, same VD, nothing force-stopped | Real: `Screen.java:128,1392-1403`, `AppStream.java:1190-1219`. Guarded by `mayClose` + `appDisplay!=0`. But no foreground confirmation (A1). |
| Home/Recents/Volume panel buttons | Real: `AppStream.java:333-372`. Home/Recents are tablet pickers on VD, keys 3/187 on real screen. Lock correctly omitted. |
| Edge swipe lets right-edge taps through | Real: `EdgeRoot AppStream.java:1221-1312`, `EdgeSwipe.java:1-50`. Costs up to 220 ms on edge touches (A5). |
| Touches held while ctl reconnects | Partly: `HeldLines.java`, `AppStream.java:812-846`. Holes in A4. |
| Animations off / apps fast, journalled, read-back | Real: `MotionPlan.java`, `AppSession.java:348-402`, default mode 2 (`ScreenPrefs.java:374-385`). Lease bugs in A3. |
| Bottom fields above tablet keyboard | Plausibly real: insets + `ADJUST_RESIZE` <API30, no `_Fullscreen` theme, pan = kb+margin (`AppStream.java:277,420-430,964-1075`, `RemoteField.java:182-216`). Needs-device, edges in A6. |
| Enter = new line in screen share | Real in Screen tab and Run-app fallback; **lost in Run app when RemoteKeyboard is active** (A2). |
| Sent texts never count as new | Mostly real: `SmsStore.java:634-707`, `ThreadListRules.java:41-71`. Badge can still overcount (A7). |
| Novig turns tablet upright | Real, tablet-only: `AppStream.java:482-490,1404-1407`. Switch-to-Novig timing breaks the untouched-phone rule (A3). |
| X-Caps old/new compatibility | Real for Enter (`TypingMirror.forPhone`, `CtlChannel.java:129-140`) and launch fallback — except the fallback force-stops when ctl is merely down (A11). |
| Skip font/density waits when already set | Real: `AppSession.java:318-346,410-435`. Saves 0.8 s/1.2 s sleeps on re-entry. |

## 2. Findings, ranked

### A1. HIGH — Switch success is assumed, never confirmed; races corrupt `pkg`
Verified: `launchHere` returns ok when `am start --display` exits cleanly
(`Screen.java:1392-1420`); tablet then sets `pkg/label/RECENT` optimistically
(`AppStream.java:1204-1212`). Nothing checks the app actually came to the
front **on that display**. Failure modes, all silent: singleTask/singleInstance
app whose task lives on display 0 (brought forward on the phone's own screen,
panel-off — user sees the old app, Close now force-stops the *new* pkg,
reconnect re-asks for the new pkg); app that refuses secondary display;
crash-on-launch; permission/consent activity on display 0 (F10). Also no
generation guard: two quick switches race, responses can land out of order,
`pkg` ends as the older choice while the picture shows the newer.
Fix: phone returns ok only after confirming top task on `appDisplay` is the
requested pkg (poll `dumpsys activity activities` display section or
`am stack list` for ≤2 s, 100 ms steps, off the request thread budget), else
`{"err":...,"where":"phone-screen|not-running"}` and tablet keeps old pkg +
toasts. Tablet: `switchGen++`, ignore stale responses; disable picker rows
while a switch is in flight (or queue latest only). Add Probe line
"last switch: pkg, ms, confirmed". This is the single most important fix:
every other hub feature (Close, Recents, reconnect) trusts `pkg`.
Device test: switch to/from a singleTask app, a banking app, an app already
open on the phone screen; double-tap two different apps quickly.

### A2. HIGH — Enter=new-line is stripped in Run app with RemoteKeyboard
Verified: tablet sends `k 66 s` (`TypingMirror.java:23-41`,
`TypingView.java:139-142`), but phone routes any owned key to
`RemoteKeyboard.key(keyOf(line))` (`Screen.java:736-739`), discarding the
shift; `RemoteKeyboard.key` then does the field's editor action
(`RemoteKeyboard.java:137-146`, `RemoteField.enter:63-72`). So in exactly the
chat compose boxes Tj means, Run-app Enter still **sends** whenever round-38
auto-keyboard is on (default). Screen tab is correct (Shift+Enter injected,
`ShellMain.java:413-425`).
Fix: pass the flag through: `RemoteKeyboard.key(code, shifted)`; shifted
Enter = `commitText("\n")` when field is multiline, else fall through to
editor action (single-line search must still search). Plain Enter unchanged;
bar Enter unchanged. Test in `RemoteFieldTest`/`TypingMirrorTest` for the
decision table; device: Claude/Gemini compose in Run app (Enter=new line,
bar Enter or Ctrl+Enter sends), search box (Enter searches).

### A3. HIGH — Animations lease + switch-to-Novig breaks "untouched phone"
Three verified defects in one area:
1. **Switch VD app → Novig**: `switchTo` dismisses and immediately opens the
   real-screen stream (`AppStream.java:1195-1201`), but `AppSession` restore
   is delayed 5 s (`AppSession.java:129-141`) and itself takes seconds of
   shell calls. Novig therefore starts while animations are 0/0.1, font/
   density may be changed, and RemoteKeyboard may still be the phone IME —
   exactly what RealScreenRules exists to prevent, and a fraud-check-visible
   state. Fix: before launching a real-screen app after a VD session, call
   `AppSession.restoreNow()` (exists, `AppSession.java:171-181`) and only
   then `showOnScreen`; or gate `launch=` on restore completion phone-side.
   Same for restart-with-picker into Novig.
2. **Mode-change journal race**: `motionLocked` writes `wroteMotion_*` before
   the shell write (`AppSession.java:358-368`). If mode changed 2→1 and the
   write fails/times out, actual animator is still 0.1 but journal says 0,
   so `motionBack` treats 0.1 as a user change and never restores it.
   Fix: journal `wroteMotion_*` only after read-back confirms, or accept
   either of {0,0.1} as ours when original was neither. Partial-write status
   also lies ("animations not changed" when 2 of 3 applied); report per-key.
3. **Restore is not isolated**: `motionBack` throws `IOException` up through
   `restore()` (`AppSession.java:217-219,384-402`), skipping location
   restore after it. Wrap each restore step independently (round-35 G5
   lesson, re-learned). Also batch the shell calls: motion begin is up to
   7 serial `Priv.run` (3 get + 1 put + 3 get) **before** VD creation
   (`Screen.java:876-882`), restore up to 6 — on every Run-app start and
   reconnect this is pure added latency (inferred tens-to-hundreds of ms;
   measure). One `settings get` batch command parsed as 3 lines, one
   read-back batch, same journal semantics. `readings()` already batches
   this way (`AppSession.java:307-315`) — copy that pattern.

### A4. MEDIUM-HIGH — "No lost taps" still loses taps in three windows
Verified: (a) ctl failure throttle: after a failed connect, `connectCtl`
returns for 5 s (`AppStream.java:792-794`); taps in that window are held
but **no retry is scheduled**, so they only go if the user taps again after
the throttle — and by then `HeldLines` 2.5 s freshness drops them.
(b) `held.clear()` on connect failure (`AppStream.java:812`) discards
everything with only a toast. (c) Phone-side drop remains: ctl connected
but `appDisplay==0` (start/reconnect, VD not yet up) silently drops touches
(`Screen.java:726-729`); tablet thinks they were sent. Held keys/text are
also replayed up to 2.5 s later into whatever app is now front (after a
switch) — a held Back/Enter/text can land in the wrong app.
Fix: schedule the post-throttle retry (`postDelayed`); keep held lines
across one failed attempt within freshness; phone-side queue app-ctl touch
lines ≤2 s while `appDisplay==0` (or answer a `wait` line tablet re-queues
on); stamp held lines with the pkg they were meant for and drop on switch.
Device: hotspot off/on mid-app, tap once during outage — lands once;
tap during first-frame window — lands.

### A5. MEDIUM — EdgeRoot: correct, but every right-edge touch pays ≤220 ms
Verified `AppStream.java:1244-1312`, `EdgeSwipe.HOLD_MS=220`. Taps,
long-presses and scroll-starts beginning in the right 22 dp are delayed
until UP/slop/timeout, then replayed with original `MotionEvent`s but
phone-side arrival timestamps (F5 unchanged) — long-press fires 220 ms
late, edge scrolls start late, fast edge tap-tap can merge. This is the
right trade vs eating taps, but shrink it: release on UP immediately
(already), cut HOLD to ~140 ms (long-press threshold is ~400 ms; panel
swipe needs 28 dp travel which a deliberate swipe reaches fast), and
release early on any MOVE with |dy|>slop (already PASS) — then A/B panel
open success 10/10 vs edge tap latency. Also: held-event list is unbounded
within the hold (trivial), and `EdgeSwipe.ended()` is dead code — delete
or use it. GUI: handle is still a faint 4 dp bar; with pass-through taps
it can afford to be more visible.

### A6. MEDIUM — Keyboard insets: first-open and latch edges (needs-device)
Verified code, device behaviour unknown: (a) `restingInset` is the smallest
bottom inset seen (`AppStream.java:978-984`); if the first insets callback
arrives with keyboard already up (auto-open race), resting = keyboard+bar
and insets report 0 until keyboard closes once — first field of first
session falls back to guess. Seed resting from stable insets instead.
(b) `insetsWork` latches true forever (`AppStream.java:985-987,880-883`):
a later floating/split keyboard under the 80 dp floor reads as "measured,
height 0", suppressing the guess and confusing `keyboardUp()`. Reset latch
when typing starts and no inset arrives within ~600 ms. (c) `shrunk`
partial-shrink: window shrunk ≥80 dp but less than keyboard ⇒ `kb=0`, no
pan, field still partly covered (`AppStream.java:1055-1065`); pan by
`kb - shrink` instead. (d) Theme change (`AppStream.java:277`): verify no
status-bar strip / stage-size change on the tablet; screenshot both
orientations. (e) `measuredKb` is static per orientation but keyboard
height varies by field type (number pad vs full) — first pan can overshoot;
acceptable, note it.

### A7. MEDIUM — Texts badge can still overcount; two extra queries per refresh
Verified: `newCount = min(newIn, count-seen)` (`ThreadListRules.java:46-53`)
mixes total-unread-received with messages-since-seen including sent ones.
Old unread (1) + send 2 + reply 1 ⇒ badge 2, truly 1 new since opening;
the new test codifies 2 (`TextsRound4Test`). Owner's complaint was sent
texts counting as new — this is the residual form. Fix properly: phone
sends newest-received-unread time (already `lastIn`) **and** count of
received-unread after a tablet-supplied seen time, or tablet stores
seen-`lastIn`+seen-newIn and subtracts. Also `countIncoming` caps at 2000
rows across all threads (`SmsStore.java:669-694`): beyond that, threads
past the cap get `newIn=0` and `unread` cleared wrongly — cap per thread
or count in SQL (`GROUP BY thread_id`) instead of row-walking; that also
removes the per-refresh cost: `incomingOnly` runs 2 provider queries on
every uncached `rawThreads` whenever anything is unread
(`SmsStore.java:608`). Cache keyed on max(date) or run only when the
conversations cursor changed. Battery: small but this is a polling path.

### A8. MEDIUM — Home picker: phone CPU + tablet jank on every open; no icons
Verified: every Home tap does `GET /screen/apps`, phone re-queries
PackageManager + `loadLabel` for every launcher app, uncached
(`Screen.java:1140-1165`); tablet rebuilds lists and `refill` lowercases
every name+pkg per keystroke (`AppStream.java:1120-1188`). On the A15 +
MT8168 this is the hub's main felt latency after A1. Fix: cache app list
phone-side, invalidate on package-change broadcast (or 10 min TTL), send a
hash so tablet can reuse; precompute lowercase keys once per list;
debounce filter 80 ms. GUI next step (owner asked for cool/lightweight):
icon grid with disk-cached 56 px icons (Deck plan §5 budgets: ≤2 MB RAM,
≤600 KB transfer once) — but only after A1 confirmation exists, icons on
a lying picker help nobody. Picker dialog fixed 360 dp list height
wastes portrait space; use 70% of stage height. Recents rows and Home
rows should show a "running" dot for apps already on the VD and
"(phone screen)" badge is good — keep.

### A9. MEDIUM — Close/recents semantics now leak resident apps
Verified: switching keeps every visited app's task alive; Close
force-stops only current `pkg` (`AppStream.java:324-327,1434-1441`);
`RecentApps.closed()` and `previous()` are never called (dead code);
closed apps stay in Recents/Home-top forever (process-lifetime static).
Background apps can hold audio focus, location, wakelocks — phone battery
cost invisible to Tj. Fix: Recents long-press = close that app
(`/screen/appclose` + `RECENT.closed`), Close button becomes "Close app"
(current) with long-press "Close all shown"; cap hub-kept tasks (e.g. 4,
force-stop LRU beyond, say so in UI); mark closed-but-recent rows.
Flip (previous app, one tap) is free now — `previous()` exists; add it
as panel button or double-tap Recents. That is the highest-value GUI
addition per line of code in this release.

### A10. MEDIUM-LOW — Novig upright: good, three nits
`SENSOR_PORTRAIT` allows upside-down reverse portrait — use `PORTRAIT`
unless Tj wants reverse. `orientBefore` restore in `end()` can fight a
newer AppStream if dialogs overlap during switch (guard with a token/
generation). Picture is still pillarboxed phone aspect — true fill needs
`wm size/density` on the phone, correctly left as Tj's decision; do not
do it silently. Also real-screen Home/Recents send keys 3/187 to the
phone — during Novig that can leave Novig on the phone screen; label
them or confirm, since panel looks identical to VD mode.

### A11. MEDIUM-LOW — Compatibility fallback can force-stop a healthy app
Verified: `switchPicker` falls back to `restartWithPicker()` whenever ctl
is null/dead/no-cap (`AppStream.java:1092-1101`), and restart sets
`closeOnPhone=true` — so Home pressed during a ctl blip on a **new**
phone force-stops the current app and tears down the session, the exact
thing round 39 removed. Distinguish "old phone" (caps known-empty after a
successful connect) from "ctl down" (toast "touch line reconnecting",
reconnect, keep session). Same for Recents. Motion option on old phone
silently does nothing — hide/disable it when caps lack a motion flag, or
add `mo` to X-Caps and grey the Advanced row with a note.

### A12. LOW — Code quality / honesty batch
- `ScreenPrefs.java:349-362`: three stacked javadocs; `appAutoKeyboard`'s
  doc now documents `realUpright`. Reattach.
- Dead code: `RecentApps.previous/closed` (use per A9 or delete),
  `EdgeSwipe.ended`, `MotionPlan.isOff` (test-only), `TypingMirror.shifted`
  (test-only — A2 fix will use it).
- `AppSession.begin` status string omits motion/kb from the journal note
  (`AppSession.java:99`); Probe should show motion state + last switch
  result + held-line drops, or the next audit is blind again.
- Panel: 10 buttons in 64 dp width, "Volume up/down" labels at font
  scale 1.2 will clip/wrap (`AppStream.java:321-388`); shorten to
  "Vol +"/"Vol −", "Phone on". BarColumn shrinks items to fit
  (`BarColumn.java:35`) so landscape is exactly full — one more button
  makes all targets <48 dp; plan the Deck rail before adding more.
- `switchPicker` duplicates the original picker (`pick/showPicker`)
  with divergent behaviour (search, recents-first only in one). Merge
  into one picker component used by both entry points.

## 3. Prior findings re-checked (not re-proposed where settled)

- F1 keyboard: fixed by round 38 + A6 edges. F2 switching: shipped in-stream;
  persistent-across-drop session still open (F14) — reconnect still destroys
  VD/tasks; that remains the biggest feel gap after A1. F3 tap loss: mostly
  fixed, A4/A11 residual. F4 quality preset (0.079 bpp Balanced/60): untouched
  by round 39; animations-off should reduce motion blur — measure before
  changing defaults; 30 fps/HEVC A/B still owed, owner evidence only.
  F5 multi-touch/40 Hz moves/timestamps: untouched. F6 VD flag fallback
  visibility: untouched (Information only). F7 cold-start serial path:
  partly helped (font/density skip), hurt by A3 shell-call count; phase
  reporting still absent. F8 decode lean: unchanged, still fine.
  F9 rotation resize: untouched (Novig upright is not this). F10 dialog
  placement: untouched, now more important with switching (A1).
  F11 audio sync: untouched; switching apps with all-phone audio capture
  means background app audio arrives too (A9). F12 secure screens:
  untouched. F13 Battery Saver adaptation: untouched; animations-off is
  a genuine saver-mode win (fewer encoded frames). F15 mayClose guard:
  now present on launch; VD initial launch path still check.
- Evening 0.2.271 R1-R5 / WF / SS: no round-39 change touches Fast Wi-Fi,
  mirror sizing, governor, settle keyframe, encoder ladder. R3/R4 fixes
  claimed in 0.2.273/274 release notes remain **not device-verified**;
  Probe "Clean pictures" + Information encoder-try capture during blur is
  still the gate. Do not stack another blur change until that lands.
- GUI plan phases: Phase 1 foundation partly shipped (switching, lease,
  tap queue) without persistent session/ctl-v2; Phase 2 shell not shipped
  (list picker, no dock/drawer/icons/control centre). Deviations are
  documented in `docs/RUN_APP_HUB_PLAN.md` and mostly justified; A8/A9
  are the cheapest Phase-2 value next.

## 4. Speed / battery / CPU / GPU summary

Wins: switching no longer pays VD+encoder+first-picture (seconds → am start);
animations off = fewer, sharper encoded frames, less radio + encoder +
tablet decode; font/density skip saves up to 2 s on re-entry; edge taps and
held taps remove retry taps. Costs: A3 shell calls on start/reconnect;
A8 uncached app list; A7 SMS queries; A9 resident background apps;
220 ms edge-touch delay (feel, not energy). GPU: nothing new; SurfaceView
zero-copy path unchanged and correct. No new wakelocks, no new polling
loops found in the diff — good. Fast Wi-Fi untouched: no regression risk
there, and no improvement either.

## 5. Device proof gate (ordered; rounds 34-39 still unrun)

Install 0.2.279 on BOTH. Record versions first.
1. Switch Muse→Gemini→back via Home/Recents: state preserved, no black
   gap >500 ms, Close closes the app shown. Switch to an app already open
   on phone screen and a singleTask app (A1 discriminator).
2. Novig from picker, then VD app→Novig via Home: location accepted both
   ways, tablet upright, phone animations/keyboard normal during Novig
   (A3), tablet turns freely after.
3. Bottom compose field, sideways + upright: keyboard opens, field above
   it, closes clean (A6). Enter=new line in Run app chat + Screen tab;
   bar Enter sends (A2).
4. Right-edge button tap; edge swipe opens panel 10/10 (A5).
5. Hotspot off/on mid-app, tap during outage: lands once (A4). Home
   during outage: session survives (A11).
6. Animations: Developer options before/during (0/0/0.1)/after close,
   after force-stop mid-app, after reboot (restore at service start).
7. Send text: no badge; reply: badge 1 (A7). Volume buttons work.
8. Still owed from before: Probe video block + "Clean pictures" during
   blur, Information displayTry/encoder try, Battery Saver ON throughout
   at least one full session.

## 6. Paste-back order for Claude Code

1. A1 switch confirmation + generation guard + Probe line.
2. A2 shifted-Enter through RemoteKeyboard.
3. A3 restore-before-Novig, journal-after-readback, isolated restore
   steps, batched shell calls.
4. A11 ctl-down ≠ old phone; A4 retry scheduling + phone-side queue +
   pkg-stamped held lines.
5. A7 badge arithmetic + SQL count; A8 app-list cache + picker merge.
6. A9 Flip + close-from-recents + task cap; A5 hold 220→140 ms A/B;
   A6 inset seeding/latch/shrink; A10/A12 nits.
Then device gate §5 before any Phase-2 GUI or persistent-session round.
Owner decisions: true-fill Novig via wm size/density (no, unless Tj says
yes); task cap number; animations default mode 2 vs 1 after device feel.

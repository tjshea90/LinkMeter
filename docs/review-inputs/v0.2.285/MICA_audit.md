# LinkMeter audit — v0.2.285 (round 40) vs v0.2.279 — Mica, 2026-12-12

Read-only review for Claude Code. Upload this whole file. Priorities throughout:
SPEED and FUNCTION first, then battery/CPU/GPU/RAM. Never slower, never remove
a feature. No third-party libraries. Settled decisions are not re-proposed:
no band locks, no automatic 5 GHz swap, no keeper helper, `targetSdk 34`
deliberate (verified `app/build.gradle:17-23`, minSdk 29), tablet Android 10 Go
MT8168 2 GB, phone SM-S156V Dimensity 6100+ Android 17, Battery Saver often ON,
2.4 GHz link. RealScreenRules apps (Novig) must see an untouched phone, and Tj
has now decided **no phone screen resize for Novig** (release notes /
`docs/RUN_APP_HUB_PLAN.md` round-40 note) — that question is closed, do not
re-ask it. No agent/subagent workflows for LinkMeter (the one approved
exception is the separate pre-release reviewer in `CLAUDE.md`, round 40).

## 0. Baseline, verified

- Latest GitHub release at claim, mid-audit and before delivery: **v0.2.285**,
  published 2026-12-12T20:14:11Z, target
  `b2bf8743b9b96b612461a41c0f5644a50326625f` (GitHub releases API).
  Baseline **v0.2.279** `2cec1c2`, published 2026-12-12T19:16:08Z. No
  v0.2.280-284 releases; round 40 shipped as one release. `main` is one
  `[no-release]` note past `b2bf874` (round 40 released as v0.2.285) — no
  newer code, so v0.2.285 is the audit target, not main.
- Diff v0.2.279...v0.2.285 (GitHub compare API): 29 files, +2,088/-139.
  Code: 14 files, incl. new `DisplayTop` and `PhoneReadings` (both pure, both
  tested). Biggest: `AppSession` (+241/-75), `Screen` (+244/-23),
  `AppStream` (+93/-13). The rest is docs (the three v0.2.279 reviews copied
  in, `docs/ROUND40_FINDINGS.md`, `docs/PRERELEASE_REVIEW_v0.2.285.md`) and
  tests. **Nothing in Fast Wi-Fi, the encoder/governor, mirror sizing or
  screen-share video changed** — see §3.
- Release-note claims checked in code, not trusted. Round 40 is a fix round
  for the three v0.2.279 reviews (Claude H1/M/L/Q, Gemini B/G/S/P/C, Mica
  A1-A12) plus its own pre-release review R1-R7. Most claims are real (§1).
  The overstated ones: "switch confirmed" (B1 — unproven on Android 17's
  dump format, and it taxes every switch), "held taps retry" (B3 — the
  freshness window still eats early taps), "newest request wins" (B2 — one
  start window still outlives the wait).
- Not run on a device by me; HANDOFF says round 40 itself is NOT RUN ON A
  DEVICE, and rounds 34-39 were already unrun. Everything below is
  **verified** (code read, path:line), **inferred**, or **needs-device**.
  No measurements invented. I did not build or run tests (read-only audit);
  test counts quoted are the repo's own claims.
- Conceded / corrected from my v0.2.279 audit: A3.2's journal race was fixed
  a better way than I proposed (restore accepts either mode's value,
  `MotionPlan.java:75-90`) — journal-before-write is correct there. A8's
  duplicate-label worry I re-checked this round does not exist
  (`label + "\0" + pkg` key, `Screen.java:1228-1235`). A1/A2/A3.1/A11 fixes
  are in code as claimed, subject to B1/B4 below.

## 1. What round 40 actually shipped (verified)

| Claim | Verdict |
|---|---|
| H1 newest app request wins, `APP_DISPLAY` compareAndSet | Mostly real: `Screen.java:855-868,1089-1099,1252-1310`. Streaming zombie fixed. Starting zombie residual B2. |
| Switch confirmed on phone (`DisplayTop`, ≤~2 s) + tablet generation guard | Real in code: `Screen.java:1560-1625`, `DisplayTop.java:1-103`, `AppStream.java:1234-1285`. Android-17 format + false-error + latency risks B1/B8. |
| Restore before Novig (AppSession + AppDark), restore retried 15 s × ~5 min | Real: `Screen.java:904-914`, `AppSession.java:176-320`. Residuals B4. |
| One shell read per session start; animations write+read in one call, skipped when already ours | Real: `PhoneReadings.java:1-67`, `AppSession.java:100-140,494-565`, `MotionPlan.java:92-135`. Density-read hole B7. |
| Isolated restore steps; either-mode motion restore | Real: `AppSession.java:313-395`. A3.2/A3.3 closed in code. |
| Shift+Enter kept on keyboard path | Real: `Screen.java:739-745`, `RemoteKeyboard.java:128-160`, `RemoteField.java:74-81`. A2 closed in code (multi-line = new line, single-line = its action). |
| Ctl drops everything (typing too) while no app display | Real: `Screen.java:726-750`. Safer for Novig/phone screen; A4(c) queue still open, now keys drop too (B3). |
| Keyboard leftovers (lastState, late field info, no show after session) | Real: `RemoteKeyboard.java:165-240`, `AppSession.active()` `AppSession.java:68-74`. |
| Rotation keyboard reset (watch + insets) | Real: `KeyboardWatch.java:111-128`, `AppStream.java:993-1010`. A6 residual B9. |
| Recents once, closed leaves Recents | Real: `AppStream.java:1158-1180,1509-1518`. A9 mostly still open (B5). |
| App-list cache (10 min, same-app key) + search keys once | Real: `Screen.java:1205-1250`, `AppStream.java:1175-1210`. A8 mostly closed. |
| SMS 2000 cap no longer strips unread marks | Real: `SmsStore.java:689-696`. Trade-off B6. |
| Sound button shows on/off | Real: `AppStream.java:357-375`, `Icons.java:167-180`. Panel crowding worse (B10). |
| Ctl blip keeps session (A11); held taps survive + retry; held cleared on switch | Partly: `AppStream.java:786-870,1122-1132,1265`. B3. |
| Edge release sends press + newest move only; detach cleanup | Real: `AppStream.java:1356-1390`. A5's 220 ms unchanged (B10). |
| Phone refuses RealScreen app on VD itself (L5); javadocs Q1-Q3 | Real: `Screen.java:1575-1582`; `ScreenPrefs.java:346-390`, `ThreadListRules.java:33-55`, `CtlChannel.java:117-140`. Custom-words gap B4. |
| Pre-release review R1-R7 fixed before release | In code: gone-checks + `own()` (`Screen.java:881-885,923-926,962-1015,1038-1045`), `retryLater`, session generation (`AppSession.java:142-175,230-250`), AppDark before Novig, `topResumedActivity` skip (`DisplayTop.java:55-60`), `LAUNCH_LOCK` + okGen, rotation distrust. Residuals B1/B2/B4/B9 are what R1-R7 did not cover. |

## 2. Findings, ranked

### B1. HIGH — Switch confirmation is unproven on the A15, taxes every switch, and can false-fail
Verified mechanism, device behaviour unknown — this is now the binding
question for the whole hub. `confirmOnDisplay` (`Screen.java:1595-1625`)
sleeps 250 ms, then up to 4×400 ms, running
`dumpsys activity activities | grep -E 'Display #[0-9]+|ResumedActivity'`
(`DisplayTop.java:22`) after **every** Home/Recents switch. Three risks:
1. **Format**: the parser counts only per-display `ResumedActivity:` lines
   and explicitly skips `topResumedActivity=` (`DisplayTop.java:44-72`).
   If Android 17 on the A15 prints only `topResumedActivity=` per display
   (the test fixture's Android-14 shape has both,
   `tools/test/DisplayTopTest.java:14-19`), `resumed()` is empty,
   `confirmOnDisplay` returns null at once (`Screen.java:1608-1610`), and
   A1 is silently **not fixed** — fail-open by design, but then the release
   claim is empty and nobody can tell from the tablet. There is no Probe /
   journal line on success or UNKNOWN, only on ELSEWHERE/NOT_THERE
   (`Screen.java:1618-1624`), so Tj cannot report which branch ran.
2. **Latency/CPU**: success costs ≥250 ms + one full activity dump (grep
   over the whole dump; `head -60` only truncates grep's output) on every
   switch, even when the picture already shows the app. Failure costs
   ~1.85 s of sleeps + 5 dumps. That is a felt regression on the hub's main
   gesture, paid to confirm what the video usually proves.
3. **False NOT_THERE/ELSEWHERE**: pkg resumed nowhere after ~2 s errors
   even when the app is on the VD behind a permission/consent activity of
   another package, opened a Chrome Custom Tab (Chrome resumed on the VD,
   pkg nowhere), handed off to a trampoline/splash package, or is paused
   by a dialog on display 0. Tablet then keeps the old `pkg`
   (`AppStream.java:1256-1285`) while the picture shows the new thing —
   Close/reconnect act on the wrong app, the exact A1 failure, now
   manufactured by the fix. ELSEWHERE has the mirror case: app resumed on
   phone screen *and* starting on VD, HERE never reads because its VD
   activity is not yet resumed within the window.
Fix, in order: (a) Probe/journal every confirm outcome + ms + raw
   resumed-map size, so one device switch settles the format question;
   (b) capture the A15's real dump shape in Probe (first 60 grep lines)
   before tuning anything; (c) check immediately (0 ms) then 150/300/600 ms
   — most switches are HERE on first look, do not sleep 250 ms first;
   (d) treat "another package resumed **on this display** that is a known
   trampoline/dialog/custom-tab host" and "pkg present but not resumed"
   as UNKNOWN, not NOT_THERE — only ELSEWHERE (pkg resumed on display 0,
   nothing new here) is a hard error worth blocking on. Device test §5.1
   is the proof gate; do not stack more switch logic until it lands.

### B2. MEDIUM-HIGH — Newest-wins still has a start window longer than its wait
Verified: new request waits ≤10 s for the old (`Screen.java:866`), but an
old request that has passed `own()` can sit in `launchOnDisplay` +
`awaitFirst(12000)` (`Screen.java:996-997`, again `:1011-1012`) with no
`gone` check until before the head (`:1038-1045`). `endAndWait` destroys
`cur` (the helper proc, `Screen.java:1282-1300`), which *should* make
`awaitFirst` return false fast — inferred, needs-device — but if the
helper ignores destroy or the app is mid-launch, the new request times
out at 10 s and opens a second display/encoder beside the old; whichever
`am start` lands last holds the app, and the old display carries
`F_DESTROY_CONTENT_ON_REMOVAL` (`ScreenEncoder.java:471`), so its late
close can destroy the activity the new display is showing. Same shape,
smaller: no `gone` check immediately before either `launchOnDisplay`
(`:996`, `:1011`), so an ended request can still launch the app onto its
dying display. Also scope gaps: a plain mirror request (no `app=`, no
`launch=`) never ends the live app request (`Screen.java:855`), so
switching tablet→Screen tab can leave a VD encoder running beside the
mirror; and newest-wins assumes one tablet — two clients (or a duplicate
AppStream after a reconnect race) will end each other's video in a
ping-pong, each closing the other's socket (`:1287-1293`).
Fix: `gone` check before each `launchOnDisplay` and right after each
`awaitFirst`; make `awaitFirst` abort on `gone` (poll the flag in its
wait, or destroy + verify); journal when `endAndWait` times out with the
old request's stage; decide explicitly whether mirror ends live-app
(probably yes — one picture at a time is the product) and say so in
HANDOFF. Device: Wi-Fi drop during "Starting…", Close+reopen quickly,
Home→Novig during a slow app start (§5.2).

### B3. MEDIUM — Held taps: retry timing vs 2.5 s freshness still loses the early tap
Verified: on connect failure held lines now survive (`AppStream.java:830-838`)
and a tap during the 5 s throttle schedules `ctlRetry` at throttle-end
(`:798-807`) — but (a) the failure itself schedules **no** retry, so with
no further tap nothing reconnects until the next touch; (b) a tap 0.5 s
after failure is retried at ~5 s, age ~4.5 s > `HeldLines.MAX_AGE_MS=2500`
(`HeldLines.java:16`), so it is dropped as stale — A4(a) is fixed only
for taps in the last ~2.5 s of the throttle window; (c) phone-side,
app-ctl lines while `APP_DISPLAY==0` are now all dropped including keys/
typing (`Screen.java:726-733`) — correct for protecting the phone screen
(C2), but the start-window tap/Enter is silently lost and the tablet
believes it sent it (A4(c), deferred in ROUND40_FINDINGS, still open);
(d) `launchCap` A11 guard only helps after one successful connect
(`AppStream.java:841-845`); Home before the ctl line ever came up still
takes `restartWithPicker()` and force-stops a healthy app
(`:1122-1145`), and a stale `launchCap=true` after a phone downgrade/
swap makes Home toast-and-wait until a connect succeeds and corrects it.
Fix: schedule `ctlRetry` in the failure callback itself (not only on the
next tap); align the numbers — either throttle 2 s, or freshness counted
from retry-eligible time, or hold whole touches up to 5 s with the
pkg-stamp already added via clear-on-switch; phone-side queue ≤2 s while
display is 0 *for the app that is starting* or answer a `wait` line the
tablet re-queues (protocol change, Route-1 round is fine, but price it
honestly); persist `launchCap` per phone identity or treat "never
connected + video running" as blip, not old phone. Device §5.4.

### B4. MEDIUM — Novig untouched-phone: much better, four residuals
Verified: restore-before-Novig + AppDark restore + generation guard +
retry are real (§1). Residuals: (1) phone-side gating is asymmetric —
`dens/fs/mo` are `appMode`-gated but `kb` is not (`Screen.java:894-903`)
and `panel` is not (`:1424-1431`); the current tablet never sends them
for `launch=` (`AppStream.java:588-606`), so this is defence-in-depth,
but L5's whole point was the phone not trusting the tablet — gate both
on `appMode` the same way. (2) `AppDark.restore()` (`AppDark.java:175-180`)
does not cancel pending `RESTORE`/`PANEL_CHECK` or reset its `users`;
the delayed restore 3 s later (`AppDark.java:88-117`) can still close a
black screen / re-check the panel while Novig is up — probably harmless
(panel back on is wanted), but it is unreasoned interaction, and if a new
VD session starts inside that window `users` accounting is the only guard.
(3) A failed restore-before-Novig now retries every 15 s
(`AppSession.java:196-210,280-295`): if Novig has no session of its own
(`loc=0`), those retries **change density/font/animations/IME while
Novig is running** — restoring originals is the right end state, but
Novig sees settings move under it, which is the thing RealScreenRules
exists to avoid; better to complete restore before `showOnScreen` or
block launch with an honest error than to mutate mid-session. If Novig
does hold a session (`loc=1`), the retry loop exits on `users>0`
(`AppSession.java:258-262`) and the failed items wait for Novig's end —
Novig then runs the whole session with e.g. animations at 0. Either way
the failure branch needs an owner-visible signal, not only a journal note
(`Screen.java:910-913`). (4) Phone-side RealScreen check uses
`DEFAULT_WORDS` and empty label only (`Screen.java:1578-1582`): a custom
real-screen app Tj added via tablet words, or one matched by label, is
not refused by the phone. Pass the tablet's words with the launch request
or accept and document that the phone check is default-only.
Device §5.3, incl. Developer-options animation scales + default IME
checked *during* Novig, not just after.

### B5. MEDIUM — Resident switched-away apps + Flip/close-all: A9 still open, now the main battery leak in the hub
Verified unchanged except dedupe/closed-leaves-Recents: switching keeps
every visited task alive, Close force-stops only current `pkg`
(`AppStream.java:1509-1525`), `RecentApps.previous()` is still dead code
(`RecentApps.java:44-47`, no caller), no close-from-Recents, no task cap,
no Flip. Background apps can hold audio focus (all-phone audio capture
means their audio arrives too), location and wakelocks — phone battery
cost invisible to Tj, worse with Battery Saver ON being blamed on
LinkMeter. ROUND40_FINDINGS defers this to the GUI/Route-1 round; that
is a defensible order **only if** the device gate (§5) runs first.
Cheapest value next round, unchanged from A9: Flip button (previous()
exists), Recents long-press = close that app, Close long-press = close
all shown, cap hub-kept tasks at 4 with LRU force-stop stated in UI.
Do not add these to the panel until B10's panel-space problem is solved
(Deck rail / drawer), or targets drop under 48 dp.

### B6. MEDIUM — Texts badge A7: cap fixed by disabling the fix; arithmetic + cost unchanged
Verified: `rows < 2000` (`SmsStore.java:689-696`) stops threads past the
cap losing unread marks — correct — but when the cap is hit the whole
`incomingOnly` result is discarded, so sent texts count as new again for
exactly the heavy-unread user, and the 2,000-row walk still runs on
every uncached refresh before being thrown away. `newCount` arithmetic
(`ThreadListRules.java:41-51`) is unchanged: old-unread + sent + reply
still overcounts (my A7 example stands; ROUND40_FINDINGS defers the
badge model, honestly). Fix properly next texts round: count in SQL
(`GROUP BY thread_id`, received-unread only), cache keyed on max(date),
and tablet seen-model = seen-`lastIn` + seen-`newIn` subtracted. Until
then, at least skip the row-walk when a cheap `COUNT(*)` says ≥2000.
Battery: small, but it is a polling path on a Battery-Saver phone.

### B7. MEDIUM-LOW — One-read session start: density journal can record a lie on a failed read
Verified: `readAll()` returns `r.out` without checking `r.ok()`
(`AppSession.java:452-462`; `Priv.Result.ok()` is rc==0 && !timedOut,
`Priv.java:29-37`). Font/IME/motion fall back to their own reads when
their key is missing (`AppSession.java:410,482,510-513`), but
`densityLocked` receives the raw string and treats "no Override line in
garbage/error output" as "no override existed", journalling
`origDensity=reset` (`AppSession.java:572-588`) — restore then resets a
density the user had set themselves. Narrow window (read partially
fails but shell lives), real consequence. Fix: `readAll` returns null
unless `r.ok()` and the output contains the `wm density` line; pass
density the parsed override-or-null with an explicit "unknown" that
forces its own read. Same pattern check: `motionBack`/`confirmOnDisplay`
parse possibly-failed output — motionBack fails safe (journal kept),
confirm fails open (B1). Also `PhoneReadings.summary()` re-parses per
line (`PhoneReadings.java:50-66`) — trivial CPU, leave it.

### B8. MEDIUM-LOW — Switch queue: serialised on phone, unbounded, stale switches still execute
Verified: `LAUNCH_LOCK` serialises launches in arrival order
(`Screen.java:1560-1570`) and tablet okGen/switchGen records the newest
success (`AppStream.java:1234-1285`) — R6 closed. But the picker stays
enabled during a switch, each queued switch pays `am start` + confirm
(up to ~2 s, B1) on the phone even when already superseded, and the
tablet's 20 s call timeout (`AppStream.java:1256`) can fire while the
phone is still working through the queue — tablet toasts failure, phone
then opens that app anyway, `pkg` and picture diverge again. Fix:
disable picker rows while a switch is in flight (A1's original
suggestion, still not taken) or coalesce to latest-only tablet-side;
phone-side, drop a queued launch if a newer one is already waiting
(newest-wins, same principle as H1). Probe line "last switch: pkg, ms,
confirmed/unknown/elsewhere" (B1) makes this visible.

### B9. LOW-MEDIUM — Keyboard insets/rotation: B1 fixed, A6 edges remain (needs-device)
Verified: rotation resets watch baseline + distrusts 0 until a keyboard
is seen (`KeyboardWatch.java:111-128`), insets baseline resets per
orientation with `insetsWork=false` (`AppStream.java:993-1010`). Still
open from A6: first-open resting inset taken with keyboard already up
falls back to guess until first close; `insetsWork` latch vs
floating/split keyboard under the 80 dp floor; partial-shrink pan
(`kb - shrink` not panned); `measuredKb` per-orientation vs per-field-type
overshoot. Rotation with keyboard up now deliberately distrusts 0, so
the guess path must be right — that is a device check (§5.5), not more
code. `RemoteKeyboard.onStartInputView` re-emit (`RemoteKeyboard.java:223-240`)
only fires when type/options changed *and* lastState wasn't HIDE; a
field that first reports HIDE then corrects itself still waits for the
next show — inferred, check on device with a web compose box.

### B10. LOW — GUI/code batch (A5/A10/A12 residue)
- Edge hold still 220 ms (`EdgeSwipe.java:18`); release now sends
  press+newest-move (`AppStream.java:1356-1372`), so an edge tap's UP
  coordinates are the last move's, not the UP's if moves intervened —
  within slop, probably fine, note it. A/B 140 ms still owed; handle
  still a faint 4 dp bar that can now afford visibility.
- Panel: "Sound off/on" + "Volume up/down" + "Phone screen on" in 64 dp
  at font scale 1.2 (`AppStream.java:326-395`) — shorten to "Vol +/−",
  "Phone on"; 10 items landscape is exactly full (BarColumn shrinks to
  fit), so Flip (B5) needs the Deck rail first. Real-screen Home/Recents
  still send phone keys 3/187 unlabelled during Novig (A10) — label or
  confirm, panel looks identical to VD mode.
- Novig upright still `SENSOR_PORTRAIT` (upside-down allowed,
  `AppStream.java:497`); `orientBefore` restore still unguarded against
  overlapping dialogs. Resize question closed by Tj — pillarbox stays.
- Dead code: `RecentApps.previous` (use for Flip or delete),
  `EdgeSwipe.ended` (`EdgeSwipe.java:47`), `MotionPlan.isOff`
  (`MotionPlan.java:26`, test-only). `closed()` is now used — good.
- Probe still has no motion state, last-switch result, held-line drops,
  or confirm outcome (B1/B8) — the next audit is blind in the same
  places. Information/Probe is the cheapest observability win available.
- App-list cache key is a ~100-package TreeSet `toString()` built and
  compared on every Home (`Screen.java:1212-1222`) — fine at this scale,
  but a hash + count is cheaper; label/language changes stale ≤10 min,
  acceptable and documented in code.

## 3. Prior findings re-checked (not re-proposed where settled)

- **A1** switch confirmation: in code, unproven + taxed (B1/B8).
  **A2** Enter: closed in code. **A3** Novig/lease: 3.1 mostly closed
  (B4), 3.2/3.3 closed, shell batching done (B7 hole).
  **A4** held taps: partly (B3). **A5** edge: release fixed, 220 ms open.
  **A6** insets: rotation fixed, edges open (B9). **A7** badge: cap
  fixed, arithmetic/cost open (B6). **A8** app list: mostly closed.
  **A9** resident apps: dedupe/closed only, core open (B5).
  **A10** Novig nits: resize decided (no), rest open (B10).
  **A11** ctl-down: mostly closed, never-connected residue (B3).
  **A12** javadocs fixed; dead code/Probe/panel open (B10).
- **F1-F15** (Run-app review): F1 keyboard + F3 tap loss mostly closed
  above; F2 in-stream switching shipped, persistent-across-drop session
  (Route 1) still the biggest feel gap — reconnect still destroys
  VD/tasks, now at least newest-wins instead of zombie (B2). F4 quality
  preset (0.079 bpp Balanced/60), F5 multi-touch/40 Hz/timestamps, F6 VD
  flag visibility, F9 rotation resize, F10 dialog placement, F11 audio
  sync/background audio (B5), F12 secure screens, F13 Battery-Saver
  adaptation: **untouched by round 40** — no file in the diff touches
  them. F7 cold-start serial path: helped by one-read start (B7) and
  font/density skip; phase reporting still absent. F8 decode lean:
  unchanged, fine. F15 mayClose: present on launch + now RealScreen
  phone check (B4).
- **Evening R1-R5 / WF / SS** (Fast Wi-Fi, mirror, governor, settle
  keyframe, encoder ladder): **no round-40 change touches them.**
  R3/R4 fixes claimed in 0.2.273/274 remain not device-verified; Probe
  "Clean pictures" + Information encoder-try during a blur episode is
  still the gate. Do not stack another blur/Wi-Fi change until that
  lands — round 40 correctly didn't.
- **GUI plan phases**: Phase 1 foundation shipped (switching, lease, tap
  queue, now confirmation + newest-wins) without persistent session/
  ctl-v2; Phase 2 shell (dock/drawer/icons/Flip/control centre) not
  shipped. Deferral is documented in ROUND40_FINDINGS and defensible
  **after** the device gate; B5/B10 are the cheapest Phase-2 value.

## 4. Speed / battery / CPU / GPU summary

Wins: session start/reconnect shell calls ~11-13 → 1 read + at most 1
motion write/read, skipped entirely when already ours (inferred tens-to-
hundreds of ms per start/reconnect — measure on device, §5); app-list
labels cached; zombie VD/encoder after Wi-Fi drop ended instead of
running for minutes (real battery/radio win when it triggered);
animations-off lease now actually restores reliably (retry + isolated
steps), so the fewer/sharper-frames win doesn't leak into Novig or the
phone's daily use. Costs: B1 confirm tax on every switch (≥250 ms +
activity dump; ~2 s + 5 dumps on failure); B5 resident background apps;
B6 SMS row-walk; B8 queued stale switches. No new wakelocks, no new
polling loops in the diff (retry loops are bounded 15 s × 20 and stop on
session start — check they don't wake a sleeping phone pointlessly:
they only run while settings are held, which is the point). GPU:
nothing new; SurfaceView zero-copy unchanged. Fast Wi-Fi untouched: no
regression risk, no improvement.

## 5. Device proof gate (ordered; rounds 34-40 still unrun — this is the binding constraint)

Install 0.2.285 on BOTH. Record versions first. Battery Saver ON for at
least one full session. Stop and report at the first failure; do not
stack fixes on unproven code.
1. **Switch confirmation (B1)**: Home switch Muse→Gemini→back (state
   preserved, Close closes shown app); switch to Chrome already open on
   phone screen (expect honest error, old app stays — or note if it
   silently "succeeds": that is the format question); switch to an app
   that opens a Custom Tab / permission dialog (false-error check);
   double-tap two apps quickly. Note switch feel vs 0.2.279 (confirm tax).
2. **Newest-wins (B2)**: Wi-Fi/hotspot drop during "Starting…" and while
   an app shows; Close+reopen quickly; Home→Novig during a slow start.
   One display, touch works, no empty/black VD after.
3. **Novig untouched (B4)**: VD app→Novig via Home and from picker;
   during Novig check phone animation scales (Developer options),
   default IME, font/density are the user's own; location accepted;
   tablet upright, turns freely after; phone panel/black screen back.
4. **Held taps / ctl blip (B3)**: hotspot off/on mid-app, tap once early
   in outage and once late — which lands? Home during blip: session
   survives, app not force-stopped. Tap during first-frame window.
5. **Keyboard (A2/B9)**: bottom compose field upright + sideways, field
   above keyboard; rotate with keyboard up and down; Enter = new line in
   Run-app chat, bar Enter sends, search box Enter searches; Screen-tab
   Enter = new line.
6. **Restore**: animations/font/density/IME before/during/after close,
   after force-stop mid-app, after phone reboot (Shizuku late — settings
   back within ~5 min), after switching VD→Novig (back before Novig).
7. **Texts/Sound/edge**: send text (no badge), reply (badge 1); Sound
   button icon/state; right-edge tap + edge swipe panel 10/10; Volume.
8. **Still owed**: Probe video block + "Clean pictures" during blur,
   Information displayTry/encoder try, Fast Wi-Fi with Battery Saver ON.

## 6. Paste-back order for Claude Code

1. B1 observability first (Probe/journal confirm outcome + ms + dump
   shape), then immediate-first-check + UNKNOWN-not-NOT_THERE for
   dialog/custom-tab/trampoline. No other switch logic until §5.1 lands.
2. B2 gone-checks before launch/after awaitFirst; mirror-ends-live-app
   decision; journal endAndWait timeout stage.
3. B4 gate `kb`/`panel` on appMode; AppDark.restore cancels pending +
   resets users; failed restore-before-Novig = block-or-signal, never
   silent mid-Novig mutation; custom RealScreen words phone-side or
   document default-only.
4. B3 retry scheduled on failure; align throttle vs freshness;
   never-connected Home ≠ old phone. Phone-side touch queue with
   Route 1.
5. B7 readAll ok-check + density unknown forces own read.
6. B8 picker disable/coalesce latest-only; phone drops superseded
   queued launch.
Then device gate §5. Only after it: B5 Flip/close-from-recents/task cap
+ Deck rail, B6 SQL badge, B9/B10 nits, GUI Phase 2, Route 1.
Owner decisions: none new required — Novig resize is decided (no);
task-cap number and animations default (mode 2 vs 1) after device feel.

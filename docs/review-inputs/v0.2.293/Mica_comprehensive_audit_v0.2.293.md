# LinkMeter comprehensive audit — v0.2.293 (round 42) — Mica, 2026-12-12

Read-only review for Claude Code. Upload this whole file. This is the NEW full
audit Tj asked for 2026-12-12 17:52 EST, superseding the interrupted watch run:
**everything from his prompts today in one file, nothing dropped** — app speed,
GUI improvements, code efficiency, video quality/speed/smoothness, feature
improvements, bug fixes, RAM/CPU/GPU/battery efficiency **without sacrificing
any speed or function**; the Run app deep review (launch, touch, scroll,
sharpness, layout, keyboard/text fields, pickers, switching/full phone,
audio, rotation, reconnect, animations off); the lightweight GUI/launcher
plan; screen-share symptoms (**blur sometimes, slow connection, drops
frequently, "couldn't connect to phone", drops to pictures instead of
video**); and the phone Probe Tj uploaded, with the analysis Mica gave him
after he sent it (§3, verbatim substance, then extended).

Priorities: SPEED and FUNCTION first, then battery/CPU/GPU/RAM. Never slower,
never remove a feature. No third-party libraries (only Shizuku). Settled
decisions not re-proposed: no band locks, no automatic 5 GHz swap, no keeper
helper, `targetSdk 34` deliberate (minSdk 29), RealScreenRules apps (Novig)
see an untouched phone and Tj decided **no phone screen resize for Novig** —
closed. No agent/subagent workflows for LinkMeter itself (the one approved
exception is the separate pre-release reviewer in `CLAUDE.md`).
Hardware: phone Samsung Galaxy A15 SM-S156V, Dimensity 6100+, Android 17,
Battery Saver often ON; tablet Alps 711, MT8168, Android 10 Go, 2 GB RAM,
600×1024 @ ~170 dpi, font scale 1.2; 2.4 GHz hotspot link, Wi-Fi 5 1T1R,
no 802.11ax on either device.
Labels: **Verified** = mechanism read in code at cited line; **Inferred** =
plausible runtime consequence; **Needs-device** = only Tj's A15 + tablet
settles it. Paths are `app/src/main/java/com/tj/linkmeter/…` unless stated.
Nothing was built, run or changed; test counts are the repo's claims.

## 0. Baseline, verified

- Latest GitHub release at start and re-checked before delivery: **v0.2.293**,
  published 2026-12-12T22:36:14Z, commit `9e62a6d` (GitHub releases API).
  Round 42, the Run app GUI round. Baselines: v0.2.290 round 41 `6ae42bb`,
  v0.2.285 round 40 `b2bf874`, v0.2.279 round 39 `2cec1c2`, v0.2.275
  round 38 `280415e`. No v0.2.291/292 releases.
- Diff v0.2.290..v0.2.293: 28 files, +2,637/−191. Code: new `AppDrawer`
  (545 lines), `DrawerModel`, `PanelFit`; `AppStream`, `Screen` (+88: only
  `/screen/appicon` + app-list `"u"`/`"ic"`), `Thumbs`, `EdgeSwipe`,
  `BarColumn/BarButton`, `Icons`, `Api` (+1 route). **Nothing in the video
  engine, Fast Wi-Fi, TunStack, relay, DNS, encoder/governor, mirror sizing,
  Texts or wakelocks changed.** Every dropout/slow/blur mechanism from the
  v0.2.290 audit is still present, essentially line-identical.
- **Headline:** Round 42 is a real, well-contained GUI win — in-window app
  drawer with icons/search, close-opened-apps, Last app, two-column sideways
  panel, mid-edge-only hold — and most pre-release R1–R16 fixes are present.
  But it does not touch the connection/video path Tj is complaining about,
  and the new symptoms he named map exactly onto known code paths, not radio
  mystery: **"couldn't connect" + "drops to pictures" is the mirror giving
  up to pictures on the first no-frame failure, with no video retry and no
  auto-return (§2, D2).** That, plus no stall watchdog (D1) and zombie
  mirror streams (D4), is the dropout story. The Probe (§3) proves the
  governor never shed in its final pump run — so that session's slow/blur
  was not governor cuts; it is queueing, fallback logic, power state, and
  inherent bits-per-pixel at 60 fps.
- **Conceded errors, cumulative:** (1) v0.2.285 B1 mechanism (old app staying
  RESUMED) wrong as written; B7 fallback understated. (2) v0.2.290 §3.15
  48 px WebP icons — wrong trade, PNG as shipped is right (phone WebP encode
  costs more CPU than it saves). (3) Panel-squeeze evidence overstated — 10
  buttons fit sideways at 590 px; two columns are needed because of the 11th
  button (pre-release R13 accepted). (4) C5 bundled two bugs; round 42 fixed
  the dialog-stacking half, ctl-failed Home half remains. (5) Earlier
  file-picker SS-14/SS-15 withdrawn (root cause was `TOOL_TYPE_UNKNOWN`).

**Top fixes, in order:** (1) never give up while the view is open — retry
video with backoff before pictures/tap-to-retry, auto-return from pictures
(D2); (2) heartbeat + stall watchdog (D1); (3) mirror newest-wins/zombie
reaping (D4); (4) switch-in-flight modal + first-frame tap queue (G1/G2 —
silent tap/text-field loss); (5) C1 one-line switch-confirmation fix;
(6) shrink queue stack (S2) + settle/governor truce (S3); (7) margin
125→100/112% A/B — cheapest sharpness win, still never run.

---

## 1. Coverage map — every owner ask, where it is answered

| Ask | Section |
|---|---|
| Speed of the app | §2, §4, §6, §7 |
| GUI improvements / lightweight launcher GUI | §4 (vs Run Shell plan), §8 |
| Code efficiency | §6, §7 |
| Video quality, speed, smoothness | §2, §5 |
| Feature improvements | §4.3, §8 |
| Bug fixes | §2, §4.2, §6 |
| RAM/CPU/GPU/battery, no speed/function sacrifice | §6, §7 |
| Run app: launch, touch, scroll, sharpness, layout, keyboard, picker, switch/full phone, audio, rotation, reconnect | §4, §5 |
| Animations off while sharing/Run app | §4.4 |
| Blur sometimes | §2.4, §3, §5 |
| Slow connection, drops frequently | §2 |
| Couldn't connect to phone | §2.1 |
| Drops to pictures instead of video | §2.1 |
| Phone Probe + Mica's post-Probe analysis | §3 |
| Prior findings D/S/C/B/A/R/WF/SS rechecked | §6.1 |
| Fast Wi-Fi speed/signal, Battery Saver | §7 |
| Proof gate / paste-back order | §9, §10 |

---

## 2. OWNER SYMPTOMS: slow, drops, couldn't connect, pictures, blur

### 2.0 Structural weakness (Verified, unchanged since v0.2.290)

**No stall watchdog on the video path at either end, and recovery, when it
finally triggers, is expensive and partly gives up.** Round 42 changed none
of `VideoStream, BitrateGovernor, ScreenEncoder, SettleKeyframe, ScreenTab,
BuiltInVideo, StreamGuard, SenderService, CtlChannel, MirrorSizing,
QualityPresets, PacketCutter` (diff-verified). Steady-state video has not
changed in rounds 39–42. Drops mid-stream ⇒ link/queue/watchdog (D1/D4/S2).
Drops at start/switch/reconnect ⇒ recovery cost (D3) + give-up logic (D2).
The only new load near video is drawer icon fetching (§4.2 G4).

### 2.1 "Couldn't connect to phone" + "drops to pictures instead of video" = D2 (Verified)

This is a code path, and it explains both wordings verbatim.

**Mirror (Screen tab):**
1. `ScreenTab.onShow:582-595` → `applyMode:635-654` → `startVideo:805`
   immediately, regardless of phone awake state. Empty host (not on hotspot
   route, `Net.java:56-88`) ⇒ "not on the phone's hotspot", no retry loop of
   its own (state poll 3 s / 15 s resting, `ScreenTab.java:696-724`).
2. Connect timeout **3 s**, head read **15 s** mirror / **45 s** app
   (`VideoStream.java:275`). Phone asleep ⇒ instant `{"off":true}`
   (`Screen.java:872-875`, no wake attempted in video path) ⇒ tablet waits
   for state poll to see phone on (`ScreenTab.java:716-718,958-963`). With
   the Probe's **15 s screen timeout + sticky Battery Saver**, "open tab →
   phone asleep → nothing until Wake" is a routine "couldn't connect"
   presentation (Inferred; exact wording Tj saw is Needs-device).
3. **Any** no-frame end ⇒ pictures, no video retry:
   `videoEnded:983-986` `if(!gotFrame) fallBack(why)`. Triggers: connect
   fail, head timeout (phone budget: built-in head 9 s
   `BuiltInVideo.java:105-108` + first picture 6 s mirror `:140`, or
   screenrecord spawn; Probe wake alone is 3.0–4.1 s, plus shell work can
   exceed this), HTTP 503 pool-busy (`SenderService.java:76,187-188,225`),
   409 refusals, decoder start failure, `noPictureCheck` 8 s + 12 s
   (`fed>=6` no frame ⇒ one low-delay-off retry then
   `fallBack("decoder shows no picture")`; `fed==0` at 20 s ⇒
   `fallBack("no video from the phone")`, `ScreenTab.java:1004-1028`),
   damaged streak ≥4 (`:966-982`).
4. `fallBack:1039-1046` sets `mode=1, fellBack=true` and **never auto-returns
   to video** — only manual chip tap (`cycleMode:354-362`) or re-entering
   the tab. Pictures loop fetches JPEG every `max(40ms, gap-took)`, failure
   retry 2 s, connect 3 s/read 10 s (`ScreenTab.java:1143-1162,1198`). **One
   transient blip at start ⇒ the session lives in pictures indefinitely
   while the link is fine.** This is the top fix.
5. Post-frame mirror drops do reconnect: 600 ms, 2 s from 3rd failure,
   unbounded, no jitter/backoff cap, failures reset on first frame
   (`:988-998,853`) ⇒ flapping link = reconnect storm at full start cost,
   feeding D4 zombies.

**Run app:** `ended:746-768`: `!gotFrame || failures>=3` ⇒ "Tap here to try
again", no auto-retry. Failures reset on first frame (`:689`), so three
quick post-frame drops kill the session; a single no-frame start (cold app +
wake 3–4 s + `AppSession.begin` shell writes + encoder head 9 s +
`awaitFirst(12000)` `Screen.java:1031-1033`, HEVC-fail second display
another 12 s `:1040-1055`) ends it despite the 45 s tablet head budget.
Damaged >6/30 s ⇒ tap-to-retry (`AppStream.java:711-728`). Beat is a 60 s
state poll, result ignored (`:588-596`) — Presence only, no video-age check.

**Phone-side refusals:** pool 16 threads, `SynchronousQueue`, backlog 8
(`SenderService.java:76,168,187`): busy ⇒ 503 — mirror no-frame ⇒ pictures;
Run app ⇒ tap-to-retry. Built-in mirror failure ⇒ screenrecord fallback +
`builtInBadUntil` 1/3/10 min suppression (`Screen.java:995-1004,1214-1218`):
during suppression mirror silently uses screenrecord (no governor, no
settle, fixed bitrate) — blur/drop behaviour changes with only an X-Engine
note. Screenrecord 2 fast failures ⇒ error packet ⇒ tablet fallback
(`:1195-1200`).

**Fix (D2, first):** retry video indefinitely while the view is open,
backoff 0.6/1.2/2.4/5 s cap + jitter, reset backoff after 30 s **stable**
(not first frame); mirror retries video before pictures (pictures only
after ≥3 no-frame starts or a decoder-no-picture verdict, and auto-retry
video every ~15 s from pictures fallback); Run app same backoff instead of
tap-stop (keep tap as manual accelerator). Keep last-why + count on screen.
**Test:** unit backoff sequence; device flapping hotspot 2 min — session
survives, never settles in pictures, holds count bounded (D4).

### 2.2 Drops mid-stream, ranked (D1, D4–D7 — all unchanged at 293)

**D1. No video stall watchdog; half-open link freezes until TCP gives up
(~45 s).** Verified mechanism, Needs-device frequency. Tablet
`setSoTimeout(0)` after head (`VideoStream.java:301`), blocks in `readInt`
(`:318`); phone pump blocks in read/write (`Screen.java:1608,1635-1638`);
helper loops `dequeueOutputBuffer(200ms)` forever (`ScreenEncoder.java:210`).
Backstops only: keepalive 20 s + 3×10 s probes, `TCP_USER_TIMEOUT` 45 s
(`StreamGuard.java:198-220`), lease closing all streams after 4 min tablet
silence (`GuardRules.java:16`). `lastPacketAt` (`ScreenTab.java:871`) still
only drives the still picture (`:1100`); len-0 packets are already ignored
(`VideoStream.java:326-328`) — a heartbeat is trivially compatible. A still
screen legitimately sends nothing after ~10 repeats
(`ScreenEncoder.java:378`), so "still" vs "dead" is indistinguishable today.
**Fix:** phone pumps emit len-0 packet every 2 s when idle; built-in pump
gets a bounded reader queue (≤3 pictures; overflow ⇒ close+reconnect, never
drop mid-GOP) so heartbeat flows while the helper is silent; tablet
`setSoTimeout(5000)`, no packet 6 s while state poll succeeds ⇒ reconnect
immediately, surface "picture stalled"; phone write-block >6 s ⇒ close
socket. Consider `TCP_USER_TIMEOUT` 45→20 s as backstop only.
**Test:** fake-socket half-open stall ⇒ watchdog reconnect ≤7 s; device
hotspot off/on mid-share, time-to-recover.

**D4. Zombie mirror streams + 16-thread pool exhaustion.** Verified
mechanism, Inferred impact, slightly worse at 293. Newest-wins reaps old
**app** videos (`LIVE_APP`, `Screen.java:863-869`); **mirror has no
equivalent** — a mirror reconnect after a half-open drop leaves the old
pump/encoder alive until the 45 s user-timeout or 4 min lease. Pool still
16/`SynchronousQueue` (`SenderService.java:76`); `OPEN` count
(`Screen.java:53-56`) still not surfaced in Probe. New at 293: drawer icon
fetches also occupy pool threads (§4.2 G4). A few flapping generations +
transients ⇒ 503 "The phone is busy…" which looks like drops and blocks
Presence polls. **Fix:** single live mirror stream like `LIVE_APP` (new
mirror request closes old socket/helper first); surface OPEN/holds in Probe
+ Information; pool 16→24 only *with* reaping, not instead.
**Test:** reconnect storm ⇒ holds ≤3, no 503.

**D3. Reconnect start cost.** Verified; size Needs-device. Newest-wins
`endAndWait(10000)` (`Screen.java:867-869`), then `AppSession.begin` shell
writes under WORK, settle ≤1.2 s, encoder head 9 s + first picture 12 s,
possible HEVC second display. Restore runs 5 s after end; a slower
reconnect pays restore **and** re-begin. Probe wake alone 3.0–4.1 s.
**Fix:** `begin` fast path when session already active with same params;
restore delay 5→15 s so ordinary reconnects don't pay restore+begin
(settings held 10 s longer — owner decision, flag it); `confirmOnDisplay`
total wall-time deadline incl. dump duration, log dump ms in switch Probe
line. **Test:** close+reopen fast, hotspot drop during Starting — one
display, touch works, time-to-picture in Probe.

**D5. Tablet decoder stall → stream death.** Verified. Feeder waits
31×100 ms ≈3.1 s for an input buffer without reading the socket, then
throws (`VideoStream.java:406-414`) ⇒ full reconnect. No keyframe-request
channel tablet→phone. Drain drop-to-newest is good (`:458-464`).
**Fix:** cap wait ~400 ms, then end as damaged ⇒ reconnect from keyframe;
log max wait in Probe diag first if cautious.

**D6. Encoder/helper stall, no watchdog.** Verified. Helper wedged ⇒ pump
blocks on pipe, tablet on socket; TCP timers won't fire, connection is
healthy, just silent. Rotation intentionally exits the mirror helper (2 s
poll, `ScreenEncoder.java:263-291`) ⇒ drop+reconnect by design; exclude if
drops correlate with phone movement. **Fix:** covered by D1 heartbeat
(phone-side helper-silence detection).

**D7. Power/radio sleep — Probe confirms exposure.** Verified absences.
Wi-Fi lock only for Fast Wi-Fi (`FastVpn.java:565-577`); phone service no
wake/Wi-Fi lock; mirror without panel-off gets no screen wake lock; app
pump renews partial lock 45 s/20 s (`Screen.java:1612-1616`). Probe:
sticky Battery Saver, `wifi_power_save=120`, only `LinkMeter:fastwifi`
lock held. **Fix:** tablet `WIFI_MODE_FULL_LOW_LATENCY` (API≥29, fallback
HIGH_PERF) only while share foreground, battery A/B; phone pump/ctl threads
DISPLAY priority (S6). **Test:** 10-min share, Battery Saver on/off both
devices, drops + battery delta.

### 2.3 Slow (lag / low fps), ranked (S1–S6 — unchanged)

**S1. Governor adapts bitrate only; fps/resolution never adapt; floor
high.** Verified. Balanced ~592×1280, 3 Mbit/s, 60 fps = **0.066 bpp**
(`MirrorSizing.java:18,48`, `QualityPresets.java:17-18`). Floor
`max(400k,cap/3)` (`BitrateGovernor.java:69`): at Probe cap 4000 floor =
1333 kbit/s = 0.029 bpp mirror / 0.035 Run app at 60 fps — severe blur and
possibly still above link capacity, so queueing persists. Run app forces
fps≥30, bitrate≥3000 even if user chose less (`AppStream.java:656-657`);
real-screen (Novig) bitrate≥2000, `smart=0`, screenrecord, no governor
(`:642-644`). **Fix:** second dimension — at floor and still congested for
3 cuts, step fps 60→30→20, back up after 10 s calm; floor to 500 kbit/s
only with the fps step; respect user fps<30 in Run app. A/B before any
preset/floor default change.

**S2. Queue stack hides seconds of old video (head-of-line).** Verified
sizes. Encoder pipe + `BuiltInVideo` buffered-in 64 KB (`:103`) +
buffered-out 16 KB (`SenderService.java:257`) + send buffer 128 KB
(`Screen.java:1600`) + tablet receive buffer **never set** + decoder queue.
128 KB alone = 0.26 s at 4 Mbit/s, 0.77 s at floor. Governor measures only
`out.write+flush` into those buffers (`Screen.java:1635-1645`) ⇒ reacts
late, under-reads true delay. Screenrecord queue 32×64 KB = 2 MB
(`:1160-1178`) + `PacketCutter.MAX_PACKET` 2 MB ≈ 4 s at 4 Mbit/s.
**Fix:** send 128→48 KB, tablet receive 64 KB, screenrecord byte-bound
≤256 KB, `MAX_PACKET` 2 MB→256 KB, slice-not-copy.

**S3. Settle keyframe bursts vs governor.** Verified. Gap 1000 ms, settle
90 ms (`SettleKeyframe.java:28-34,66-86`); runs Smart-off, not suppressed
while governor cut (`Screen.java:1647-1657`); governor counts its own/settle
IDR writes toward congestion (no keyframe exemption). Probe: 10 settles /
12 keyframes with 0 cuts ⇒ bursts didn't trip it *that run*.
**Fix:** suppress settle IDR while governor <90% cap or last write >100 ms,
gap 1→2.5 s, count suppressed in Probe; exempt keyframe + next 2 pictures
from slow/cluster test (keep >400 ms stall).

**S4. Competing traffic.** Sharp still JPEG 720–1080 q75 after 450 ms idle
(`ScreenTab.java:52,1095-1127`) re-arms on any packet; during a
stall-trickle it competes. Fast Wi-Fi relay unaccounted. New: drawer icons
(§4.2 G4). **Fix:** suppress still while failures recent / governor cut.

**S5. Ctl head-of-line + stale replay.** Single executor, unbounded queue
(`CtlChannel.java:14,134-168`), socket timeout 0 (`:58`), 60 s ping on same
executor. Probe's `ERR refused: d on display 0` is a ctl/display desync
symptom. **Fix:** bounded queue ~64 + age-drop >1 s (text exempt), ping own
thread, write-block watchdog.

**S6. Thread priorities.** Tablet video/drain DISPLAY
(`VideoStream.java:266,450`), audio AUDIO; phone pump/ctl/helper + tablet
ctl default. Battery Saver CPU limit makes this bite (Inferred).
**Fix:** phone pump/ctl DISPLAY priority.

### 2.4 Blur sometimes — arithmetic (Verified maths, Needs-device preset)

Margin still 125% (`MirrorSizing.java:18,48`): Balanced asked 720 ⇒
~592×1280 shown ~473 px wide. At Probe 4000 kbit/s / 60 fps: **0.088 bpp**
mirror; Run app 608×1040@60: **0.105 bpp** (Balanced preset 3 Mbit/s:
0.079). Governor floor 1333: 0.029/0.035 bpp. 30 fps doubles all of these.
**Margin 100%** ⇒ 480×1040, 0.133 bpp at 4 Mbit/s (+52% bits per shown
pixel, −36% pixels: less encoder/radio/decoder work, sharper text; zoom
covered by still JPEG) — still never A/B'd, cheapest sharpness win.
CBR default, HEVC off, VBR off (`ScreenPrefs.java:162-183`): HEVC opt-in,
decoder-gated (`:181-182`), phone falls back to H.264 with note
(`Screen.java:1007-1026`); ≈⅓ fewer bits same quality but MT8168 decode
cost/power Needs-device — A/B, don't default-flip. VBR spikes risk queueing
on a weak link — keep off for dropout work. IDR: 20 s GOP + settle (≤1/s) +
governor owed (≥8 s gap); after damage, clean picture waits for reconnect
keyframe — no in-band IDR request. Settle already fixes still-screen smear
(Probe 10/12); remaining blur = during-motion bpp, floor episodes in
*earlier* pump runs (invisible in Probe, §3), screenrecord suppression
windows (no settle/governor), or scaler margin. Discriminator: blur while
scrolling vs still blurry >1 s after stopping; Information `Video engine:`
+ `Now/peak` during the episode.

---

## 3. Phone Probe review (`Phprobe_0_4bw7.txt`, uploaded 2026-12-12 17:30 EST)

### 3.1 What Mica told Tj after he sent it (verbatim substance, preserved)

> Probe read, and it's useful evidence:
> - **Governor never cut:** smart bitrate 4000 chosen / 4000 now / 4000
>   lowest, 0 cuts, 0 raises. So in that session slow/drop was *not*
>   governor shedding — that rules one mechanism down and pushes
>   couldn't-connect/pictures-fallback up: connection, zombie streams/pool,
>   no-frame fallback timing.
> - Clean pictures working: 10 asked, 12 keyframes sent.
> - **Battery Saver ON** (`low_power=1`, sticky), 40% battery, screen
>   timeout **15 s**, `wifi_power_save=120` — all in scope for the drop
>   trace.
> - Wakes cost 3.0–4.1 s each, wake key alone 740–790 ms.
> - 1 touch refused: `ERR refused: d on display 0`.
> - Only `LinkMeter:fastwifi` wakelock held at probe time, no virtual
>   display present then.

That analysis stands. The audit adds one critical caveat and the full
interpretation below.

### 3.2 Full interpretation — ruled in, ruled out, unknown

**Governor line:** `4000 chosen / 4000 now / lowest 4000 / 0 cuts / 0
raises / 0 gov keyframes / 0 still-restores`. Cap 4000 ⇒ user choice above
Balanced 3000 (`QualityPresets.java:17-18`); Run-app floor is
`max(vidKbps,3000)` (`AppStream.java:656`), mirror uses choice as-is
(`ScreenTab.java:821`). Verified: in that pump run, no write ever clustered
slow — congestion test is `write>100ms` or implied rate `<1.5×target`,
3-in-1s or `>400ms` stall (`BitrateGovernor.java:37-47,139-156`).
**Critical caveat (Verified): Probe shows only the LAST pump.**
`lastGov/lastSettle` are overwritten at every `pumpBuiltIn` start
(`Screen.java:1589-1591`, summary `:1568-1574`). After drops/reconnects,
earlier runs' cuts are erased. So "0 cuts" exonerates governor shed *for
the final attempt only* — it cannot clear the dropout episodes. Same for
settle counts. **Fix instrumentation:** accumulate governor/settle totals
per session across pumps, plus a timestamped ring of last 20 video
start/end/why/duration/reconnects, max packet age, holds, pool-busy count
(§2.5). Without this, every future Probe has the same blind spot.

**Clean pictures:** `10 asked (0 bitrate) / 12 keyframes sent` — settle
mechanism working (`SettleKeyframe.java:66-86`); 2 extra keyframes =
initial + 20 s IDR (`ScreenEncoder.java:363`) or rotation restart. Blur
*after settling* should now clear in ~⅓ s; residual blur is therefore
during-motion bpp (§2.4), >1 s settle-gap bursts (S3), or an earlier pump
run — Needs-device which Tj sees.

**Touch:** `1 refused: ERR refused: d on display 0` — a down-touch aimed at
display 0 when no VD/app display was live (or after it died). Consistent
with stream/display death leaving ctl briefly pointing at a dead display,
and with G2 (§4.2): ctl alive, `APP_DISPLAY==0`, lines silently dropped.
Single count, not a storm. Frequency Needs-device.

**Power:** `low_power=1, low_power_sticky=1` (sticky: won't auto-clear on
charge), level 40%, `screen_off_timeout=15000`, `wifi_power_save=120`,
`psm_refresh_rate_tag=1`. Phone sleeps 15 s after screen-off. Only wakelock
is `LinkMeter:fastwifi` — **no share-path wakelock/Wi-Fi lock held at Probe
time** (D7, Verified). Standby bucket 5 + deviceidle whitelist +
`RUN_ANY_IN_BACKGROUND: allow` ⇒ app-standby is *not* the culprit. Shizuku
healthy (shell uid 2000, api 13). No VD in `dumpsys display` (only display
0, 1080×2340@90 Hz) ⇒ Probe taken with no Run-app session live; `Run app
switch: no switch since start`, keyboard not running. **Probe is a
post-episode, idle snapshot** — the governor line is the only video evidence
and it is last-run-only.

**Wakes:** 3.0–4.1 s total, wake key 737–790 ms (six wakes, all
"Unlocked", waited 0.0 s). Wake+unlock is slow (Battery Saver throttling,
Inferred) and eats the start budget (§2.1/D3) on every cold start. 90 Hz
panel + encoder ladder try-4 losing the fps cap (prior R3 residual) would
mean 90 fps at the same bitrate if the ladder degrades — Probe doesn't show
ladder try; Information `Video engine:` line would. **Add ladder try +
formatTry to Probe.**

**Ruled out by Probe:** governor shed in final run; app-standby/doze
whitelist; Shizuku death; settle mechanism broken. **Ruled in:** D2
fallback logic, D1/D4 stall/zombie, D7 power exposure, wake-cost start
budget, ctl/display desync. **Unknown:** everything about earlier pump
runs, RSSI/link rate, queue occupancy, decoder stalls — no instrumentation
exists for them (§2.5).

### 2.5/3.3 Instrumentation gaps + next-episode capture

**Gaps (Verified):** no video start/end timestamps/durations, no reconnect
count (Run app `onStats` still empty, `AppStream.java:697-698`), no
packet-age history, no governor write-ms histogram, no queue occupancy, no
RSSI/link-rate, no encoder/decoder stall counters, `lastGov` last-run-only,
`lastError` single overwritten string, OPEN/holds not surfaced.
**Add first if Tj can capture one episode before code changes** — it
discriminates D1/D4/D5/D7: timestamped ring (last 20 starts/ends/why/
duration/reconnects + max packet age + governor cuts with write-ms + holds
+ pool-busy), per-session governor/settle totals, Run-app Information
equivalent, ladder try in Probe.
**Capture after an episode, before restarting the share** (Probe itself
runs ~25 shell/dumpsys commands and worsens a stall mid-episode): tablet
Information whole block (`Mode / Video engine / Now+peak / Last video
problem / damaged restarts / Touch channel`), phone Probe governor + Clean
+ Touch + Wakes lines, Phone-tab holds count (>3 during one share =
zombies), exact on-screen wording (frozen how long / Reconnecting /
tap-to-try / pictures), mirror vs Run app vs Novig, start/switch vs
mid-stream, scroll/still/rotation/distance/Fast-Wi-Fi/charging,
preset/fps/Smart/HEVC/panel-off. **A/B same spot/script, 5 min each:**
Balanced vs Fast, 60 vs 30 fps, Smart on/off, HEVC on/off, Battery Saver
both on/off, Fast Wi-Fi on/off.

---

## 4. GUI + Run app deep review (round 42)

### 4.1 Round-42 claims verified

| Claim | Verdict | Evidence |
|---|---|---|
| AppDrawer icons/search inside Run app window | **Shipped** | Child view, not dialog, non-real apps: `AppStream.java:439-462`; Home/Recents → `openDrawer`: `:355-372,1198-1222,1243-1286`. Search ranking `DrawerModel.java:94-115`; Done opens sole match `AppDrawer.java:178-186`. Drawer-in-window also kills the old dialog/focus/`autoPause`-after-30 s failure. |
| First pick uses drawer | **Shipped, speed caveat** | Full-screen dialog with drawer: `AppStream.java:214-255`. Waits for fresh `/screen/apps` even if `lastApps` cached (G5). |
| Home / Recents | **Shipped but nearly identical** | Same drawer, heading differs + empty-Recents toast: `:1217-1221,1256`. Recents is not a recents-only/task view. |
| Close opened apps / Close all | **Shipped, semantics weaker than label** | Chips + × + two-tap Close all: `AppDrawer.java:283-362`; parallel `/screen/appclose`: `AppStream.java:261-291`; phone force-stop `Screen.java:1222-1235`. "Opened" = tablet-process recent list, not proven running tasks: `DrawerModel.java:61-68`, `RecentApps.java:10-47` (G3). |
| Last app | **Shipped for VD apps; missing from real-screen apps** | Button only if `!real`: `AppStream.java:373-376`; logic `:1292-1319`. From Novig no Last app back (G6). |
| Two-column panel sideways, shorter labels | **Shipped** | `PanelFit.java:164-185`, `BarColumn.java:22-75`, `AppStream.java:1500-1520`; labels `:344-416`; shrink-to-fit `BarButton.java:229-241`. 11×59 px = 649 > 600 sideways ⇒ 2 cols. Portrait 1 col. |
| Edge hold only mid-edge | **Shipped** | Band 15–85%: `EdgeSwipe.java:215-229`; applied `AppStream.java:1401-1411`; handle 5×72 dp @0x77: `:424-434`. Hold stays 220 ms: `EdgeSwipe.java:208`. Top/bottom corner taps now pass straight through. |
| Phone icon route + update time | **Shipped** | `/screen/apps` adds `u`, `ic:1`: `Screen.java:1255-1288`; `/screen/appicon?p=&px=` clamp 24–192, PNG, ~1.5 MB LRU: `:1305-1363`; route `Api.java:100`. |
| Older phone fallback | **Mostly shipped** | No `ic` → letters: `AppDrawer.java:365-382`; no `launch` cap → restart picker: `AppStream.java:1209-1215`. |
| Novig untouched / real-screen | **Shipped in normal tablet path** | Drawer not built for real apps `AppStream.java:439`; Home/Recents send phone keys, "Phone …" labels `:355-372`; switch to real app ends VD view `:1334-1342`; phone refuses real apps in `launchHere` `Screen.java:1715-1722`; motion/kb/density/font gated off for `launch=` `:892-901`. Caveat: initial `app=` path lacks same guard (G7). |

**Pre-release R1–R16:** R1 compile/404 icon **fixed** (draw in try,
`NameNotFoundException|RuntimeException` → 404, `Screen.java:1334-1349`;
minor: bitmap not recycled if draw/compress throws). R2 keyboard-over-drawer
**fixed** (cancels `showTry`/`hideLater`, `AppStream.java:1247-1253,1005-1010`).
R3 icon dedupe + 30 s rest **fixed, no retry timer** (idle open drawer keeps
letters). R4 **partial** (letters cached, no drawer for real apps; but
letter set unconditionally before cached bitmap ⇒ two drawable sets/bind,
possible flicker). R5 **partial** (empty toast restored; "Recent apps"
heading still over full grid). R6 recent-first search **accepted, present**.
R7 Last-app-to-real **fixed one direction**. R8 keyboard-back **mostly
fixed** (not wired on fresh-list-failure auto-hide `:1275-1277`). R9 panel
refit **fixed**. R10 `getPackageInfo`/app **accepted, present**. R11
launcher-only icons **fixed** (still application icon, not activity icon).
R12 closing feedback **partial** (chips not disabled, duplicate closes
possible). R13 doc **fixed**. R14 Close-all armed reset **accepted,
present**. R15 pending-switch closable **accepted, present and broader**
(G1). R16 hold 220 ms **shipped**.

### 4.2 New GUI/Run-app findings, prioritised

**G1. Switch-in-flight is not modal — touches/panel/drawer × can hit the
wrong app. Verified.** `switchTo` hides drawer, shows non-blocking
"Opening…", waits for phone confirmation (poll up to ~4 s cold/Battery
Saver): `AppDrawer.java:254-257`, `AppStream.java:1344-1370`,
`Screen.java:1764-1821`. Old picture stays touchable, edge panel can open,
Back/Last/Home can fire, reopened drawer shows old `pkg` current while
target may appear in opened row with × (R15). `held.clear()` only after OK
(`AppStream.java:1355`). A tap meant for the old app can land in the new
app; closing the target force-stops it as it opens.
**Fix:** track `pendingPkg/pendingGen`; block/queue stage touches during
switch (or dim + "Opening X, tap to cancel"); exclude pending target from
close chips; disable Last/Home until settle or make newest-wins explicit.
**Test:** cold switch + immediate tap/edge/drawer/×/double-Last; no
tap/force-stop lands in target, final app = last explicit choice.

**G2. Silent tap/key/text loss while ctl alive but VD not yet published —
directly matches "text fields won't press". Verified, F3 residual.** Tablet
holds lines only when ctl null/dead (`AppStream.java:931-941`); phone drops
**all** app-ctl lines when `APP_DISPLAY==0` (`Screen.java:732-737`);
`APP_DISPLAY` set only after encoder/VD/launch/first-picture/head
(`:1026-1123`). First start and every reconnect have a window where ctl
connects, user taps a field/button or presses Back/Type, tablet believes it
sent, phone silently discards. Probe's `d on display 0` refusal is this
family. **Fix:** phone-side short queue for app-ctl until display appears
(expire ~2.5 s, whole touches only), or tablet holds until first frame +
ctl ready line; surface refusal once if expired.
**Test:** tap field during "Starting…"/forced reconnect/before first frame;
exactly one tap lands after ready, none on display 0.

**G3. "Opened from the tablet" is not proven running; single × is one-tap
force-stop. Verified.** Row derives solely from `RecentApps` process memory,
max 8 (`DrawerModel.java:61-68`, `RecentApps.java:11-47`); no task/process
query. Closed/crashed apps still get ×; phone-opened/handed-off/>8 absent.
Single × no confirm/undo, phone does `am force-stop`
(`AppDrawer.java:340-350`, `Screen.java:1227`); chip body opens app, × is
44 dp — accidental close loses draft/music/form. Close-all two-tap makes
single-close inconsistency worse. **Fix:** rename "Shown lately" unless
task state proven; running indicator only from phone evidence; confirm
single × or `removeTask`-style close first, force-stop as long-press;
disable chip while closing. (Whether Close app should also close session
apps remains Tj's open decision — correct to leave.)

**G4. Icon fetching competes with video/switch, not cancelled. Verified
mechanism, size Inferred/Needs-device.** Opening drawer binds ~50 visible
cells portrait, queues icon HTTP on 2 shared `Thumbs` workers
(`AppDrawer.java:141-157,364-382`, `Thumbs.java:96-100,128-190`). Phone
cache hit still does `getPackageInfo` + `getLaunchIntentForPackage` before
LRU lookup (`Screen.java:1317-1333`) — first open ≈48 icons ⇒ ~100–150
PackageManager binder calls + 48 PNG renders, each a fresh TCP + HTTP/1.0
close (`Client.java:102-105`, no keep-alive) + auth/`Cfg.setTablet`/
`Eco.touch` per request, on a Battery-Saver phone encoding video behind the
drawer. No pause during governor degradation/switch/first-frame; choosing
an app doesn't cancel queued icons (hidden cells retain tags,
`Thumbs.java:201-215`). Full-grid scroll ≈200 icons ≈200 connections,
~0.6–2 MB PNG once per app update, then tablet disk cache. Steady-state
cost ~0; risk is first-open/switch jank or 503 for a concurrent video start
(D4 interaction). **Fix:** phone LRU check before binder calls (10 lines);
tablet cancel/park icon queue on hide/choose, prioritise opened/current +
first screen, pause while switch/first-frame/governor-degraded; batched
icon endpoint or keep-alive later. Keep letters instant.
**Test:** cold icon cache, open drawer during scroll/video, governor lowest
+ time-to-first-frame after immediate pick; repeat warm.

**G5. First pick slower than in-window drawer; search not focused.
Verified.** In-window opens instantly with `lastApps`, refreshes behind
(`AppStream.java:1257-1285`); first pick toasts "Asking…" and waits for
`/screen/apps` even if `lastApps` exists (`:169-207`). Drawer reveal doesn't
focus search (`AppDrawer.java:235-241`). Launcher feel should be
Home→type; currently Home→tap search→type, first pick→wait→tap→type.
**Fix:** cached first-pick drawer immediately + background refresh, stale
tap fails visibly; persist app list/recents/favourites across restart;
auto-focus search only on explicit search affordance (keyboard covers grid).
**Test:** kill LinkMeter, reopen offline/online; cached drawer <100 ms,
fresh list replaces without losing search/scroll.

**G6. Recents/Last-app asymmetry at the Novig boundary. Verified.** Last
app omitted in real-screen mode (`AppStream.java:373-376`): VD→Novig one
tap, Novig→previous VD app requires confusing Phone-home path. Recents =
full drawer titled "Recent apps" (`:1256`). **Fix:** show Last app in real
mode routing safely through `switchTo`; Recents either recent-only sheet or
rename "Apps". Preserve Novig size/screen rules.
**Test:** Muse→Novig→Last app returns; Recents 0/1/many matches label.

**G7. Initial `app=` launch lacks `mayClose`/real-screen guard. Verified,
low severity, paired device.** `launchHere`/`showOnScreen` enforce
`mayClose`; initial VD launch calls `launchOnDisplay` directly
(`Screen.java:1030,1045,1824-1839`, `Menus.java:35-47`). Paired caller could
request LinkMeter/Shizuku/launcher/Novig on VD despite tablet rules.
**Fix:** same `launchRefusal`/`mayClose` + real-screen check before VD
creation. **Test:** direct API refusals, no VD created; normal app starts.

**G8. Drawer refresh rebuilds chips, steals scroll/armed state; duplicate
close taps. Verified/Inferred.** Fresh list `update` rebuilds chips +
refills grid (`AppDrawer.java:220-225`); Close-all armed state lives in
discarded view (R14); scroll not preserved; `notifyDataSetChanged` per
keystroke/refresh (`:266-281,429-432`); × enabled during ≤15 s request
(`AppStream.java:272-290`). **Fix:** diff opened list; preserve armed
state, chip scrollX, grid first-visible/search; disable closing chips;
ignore duplicate close in flight.

**G9. Touch still single-finger, arrival-timestamped; pinch impossible.
Verified (F5 open).** Tablet forwards primary pointer only
(`AspectSurfaceView.java:58-86`), moves every 8 ms (improved from 25 ms
era), ctl merges queued move (`CtlChannel.java:134-168`); phone injects
pointer 0, FINGER, fixed pressure/size, `eventTime=arrival`
(`ShellMain.java:400-448`). Pinch, two-finger scroll, stylus, true fling
velocity impossible/distorted by Wi-Fi jitter; edge-held tap duration
collapses (DOWN/UP released together, both stamped arrival-now).
**Fix:** protocol v2 multi-pointer, stable ids + tablet event-time offset;
keep single-pointer fast path; cancel edge recognition on second pointer.

**G10. Rotation: drawer/panel adapt, app picture does not. Verified (F9
open).** VD size fixed at start (`AppStream.java:650-660`); no
`VirtualDisplay.resize`/`setSurface` anywhere. Portrait VD on landscape
tablet ≈351×600 pillarbox. Drawer ~10 cols landscape, panel two-col works.
Novig sensor-portrait forcing (`:545-552`) correct for Novig.
**Fix:** VD resize on rotation, per-app opt-out; until then "turn upright
for full size" hint when pillarbox waste >30% + restart-in-new-orientation
without force-stop.

**G11. Run-app quality presets misleading. Verified maths (F4 open).**
Balanced 608×1040@172 dpi, 565 dp — native-tablet layout, near-exact
pixels, good (`AppStream.java:650-660`, `AppSizing.java:12-21`). But
bitrate floor 3 Mbit/s + fps floor 30 override Saver/Fast
(`AppStream.java:656-658`); Saver 432-wide VD upscales 1.39× yet still gets
3 Mbit/s. Balanced 0.079 bpp@60, Sharp 0.158, governor floor 0.026.
**Fix:** Run-app quality row, exact-size always: 30 fps/3M, 60/4.5M,
60/6M × AVC/HEVC; label Saver/Fast honestly. A/B 30 fps first (§5).

**G12. Text-field/dialog/protected-screen residual family. Needs-device
(F1/F10/F12).** RemoteKeyboard strong when swapped in (field/caret to
tablet, commitText back: `RemoteKeyboard.java:196-279`,
`AppStream.java:1116-1143`). But auto-keyboard off, IME swap failure,
dialog/chooser/permission/biometric/Custom Tab on display 0, or
`FLAG_SECURE` ⇒ frozen/black/unresponsive app, no explanation, no
"check phone screen" toast, no protected detection. Picker finger-tap fixed
earlier (`TOOL_TYPE_FINGER`); permission/biometric/chooser matrix untested.
**Fix:** keyboard swap status in-session; dialog/protected detection (task/
window dump or sustained-black+touch-alive heuristic); one-tap "show on
phone screen". **Test matrix:** permission, photo picker, share chooser,
Custom Tab, biometric, banking/DRM, WebView compose, password field,
auto-keyboard off, RemoteKeyboard disabled.

**G13. Audio unsynced, continues across switch. Verified (F11 open).**
128 kbit/s AAC, 60 ms prebuffer, drop >250 ms queued
(`AppStream.java:769-813`, `PhoneSound.java:34-35,154-157`); no A/V
timestamps; phone mix, not per-app; switch doesn't mute until new first
frame — previous app/notification audio over "Opening…".
**Fix:** mute/duck on switch until confirmation; packet-timestamp offset
trim; label "phone sound".

**G14. Reconnect/pause destroys VD session and task state. Verified (F14
open).** Video end → 700 ms → new request (`AppStream.java:746-767`); phone
newest ends old LiveApp (`Screen.java:859-870`); VD
`DESTROY_CONTENT_ON_REMOVAL` (`ScreenEncoder.java:470-483`). Same `pkg`
relaunches, other tasks/drafts/scroll/dialogs may be lost. Auto-pause 30 s
focus loss stops video/sound/ctl, may sleep phone (`AppStream.java:1561-1597`).
Drawer-in-window fixes drawer-caused pause only.
**Fix:** persistent session grace + surface swap/reattach; last-frame +
reconnecting overlay; restore switch stack.

**G15. GUI polish/accessibility vs plan. Verified.** Grid cells generous
(~108 dp, min 104 dp high), panel 56 dp; but search/Close/chips/× 44 dp
(`AppDrawer.java:114,123,314,350,358`) vs plan ≥56 dp. Panel labels 9.5
**dp** ignoring font scale 1.2, shrink floor 6.5 dp
(`BarButton.java:152,232-240`) — "Phone recents" landscape tiny. No running
dot, favourite/pin, long-press menu, app-info, per-app options.
**Fix:** 56 dp targets where space allows, sp labels with readable floor,
running/current badge, long-press menu (close, app info, real-screen
toggle, pin). **Test:** font 1.2 screenshots both orientations, TalkBack.

**G16. Search shallow. Verified.** Prefix > word-prefix > contains, package
included (`DrawerModel.java:94-130`); no diacritic fold, initials,
multi-token reorder, typo tolerance, frequency/favourite/recent boost.
**Fix:** tokenised + fold + initials + recent/frequency boost in tiers,
persisted favourites/recents; pure-Java tests.

**G17. Smaller items. Verified.** Letter-first bind even when bitmap cached;
letters clear-all >600 (`AppDrawer.java:364-382`) — cache-first, key by
pkg. Chips recreated per fill, pressables allocate (`:283-362,412-423`) —
cache by colour. `DrawerModel.search` 3 lists/keystroke + full rebind —
debounce/diff. Duplicate launcher activities: dedupe keeps alphabetical
label, launch may open another activity, icon is application icon —
label/icon/activity mismatch possible on Samsung, Needs-device sample.
`lastApps` static retained indefinitely, **not keyed by phone** — pair a
different phone and Home opens with old phone's list, × could close same-pkg
app on new phone before refresh (~one round-trip): key by host/token hash,
clear on pairing change, timestamp + mark stale. Panel two-column row-major
breaks spatial memory — consider column-major. Edge band 70% height × 22 dp:
mid-right buttons pay ≤220 ms + collapsed duration — narrow to 16 dp or
reduce hold only with device swipe data.

### 4.3 Vs Run Shell plan — shipped / deviated / missing

Plan: `LINKMETER_RUNAPP_GUI_PLAN_FOR_CLAUDE_CODE.md` (tablet-side shell,
dock/drawer/recents/control/notifications, gestures, RAM ≤6 MB, animations
lease, phases 1–5). **Shipped:** tablet-side GUI principle (native views,
no encoded GUI pixels — correct architecture, keep); persistent VD
in-stream switching since round 39 (deviated: VD dies on
reconnect/pause/end, no grace/reattach); animations lease (§4.4); drawer
icons/search (48 dp not 56, alphabetical not favourites, no long-press, no
running dot, search not auto-focused, recents process-local max 8).
**Missing:** dock + status strip (clock/battery/signal/link/bitrate);
recents sheet (cards/task age/thumbnails/swipe-close — chip row instead,
close is force-stop not `removeTask`); control centre sheet (flashlight,
Bluetooth, brightness, screenshot, clipboard, DND, rotation lock);
notifications/quick-settings/heads-up/reply (no `NotificationListenerService`);
bottom/top/left gestures (only right-edge mid-band); VD resize; VD
screenshot; clipboard sync; Run-app quality presets. **Correctly not
built:** phone-side launcher experiment. **RAM ≤6 MB: plausible, unproven**
— ~100 icons ≈1.0 MB bitmaps, model <0.5 MB, cells/chips/letters <1 MB,
but `Thumbs` cap 4–10 MB shared with Files + 2 workers, phone icon LRU
1.5 MB; needs PSS before/after on tablet. Feature expansion (dock/control/
notifications) should **not** precede G1/G2 correctness fixes.

**F1–F15 status:** F1 largely fixed (RemoteKeyboard route; residual G12).
F2 switching shipped, reconnect persistence missing. F3 improved, residual
G2. F4 not fixed as preset (G11). F5 not fixed (G9). F6 VD flag fallback
visibility still weak (`ScreenEncoder.java:470-493`, no user-visible
degraded action). F7 partial (wake during pick, cached in-window drawer,
switch confirmation; first pick not cached-instant, no phase progress).
F8 decode lean. F9 missing (G10). F10 untested (G12). F11 not fixed (G13).
F12 not fixed (G12). F13 partial (panel-off/motion-off/leases; no
saver-aware quality/status). F14 present (G14). F15 partial (G7).

### 4.4 Animations off — shipped, with residuals

Three global scales (`window_animation_scale`,
`transition_animation_scale`, `animator_duration_scale`), journal-before-
write, read-back verify, user-change preservation, restore/retry:
`MotionPlan.java:12-141`, `AppSession.java:528-598`. Default mode 2 =
window/transition 0, animator 0.1 (`ScreenPrefs.java:361-377`) — the
animator 0-vs-0.1 A/B from the plan, shipped as 0.1 default. Never Novig.
**Mirror mode not covered** — Tj asked "while screen sharing or Run app";
mirror still animates. Residuals: C2/C4 journal bugs (§6.1) can restore
wrong values; restore-at-5 s double-pay on reconnect (D3); what still moves
(GL/video/WebView/gesture tracking) is inherent. Encoder benefit stands:
300 ms transition ≈18 full-motion frames at 0.079 bpp poisoning the
reference frame — animations off is a sharpness/time-to-sharp fix, plus
~200–350 ms saved per navigation. **Next:** extend lease to mirror share
(same journal/refcount), fix C2/C4 first so restore is trustworthy.

---

## 5. Video quality / speed / smoothness — consolidated

Steady-state engine unchanged rounds 39–42 (§2.0). What determines Tj's
picture today: mirror margin 125% + 60 fps CBR (0.066–0.088 bpp, §2.4),
Run app exact-size 608×1040 (0.079–0.105 bpp, G11), governor bitrate-only
with high floor (S1), seconds-deep queues (S2), settle keyframes fixing
stills (Probe-proven), 20 s GOP, no in-band IDR request, decoder stall =
reconnect (D5), single-finger arrival-timestamped touch (G9), unsynced
audio (G13). Smoothness killers in order: queueing delay (S2) > governor
floor congestion (S1) > settle bursts into weak link (S3) > competing
still/icon traffic (S4/G4) > thread priorities under Battery Saver (S6).
**A/B arms, same spot/script, before any default change:** margin
125/112/100%; 60 vs 30 fps (Run app + mirror); Balanced vs Sharp;
HEVC on/off; Smart on/off; Battery Saver both on/off; Fast Wi-Fi on/off.
Measure: time-to-sharp after scroll stop, Probe governor lowest + Clean
pictures, reconnect count, touch-to-pixel feel, battery delta. Direct-feed
built-in AVC skipping AnnexBFramer copies (`VideoStream.java:314`; HEVC
already direct) is a tablet-CPU-per-frame win with no quality change —
do it. Touch move stills 25→8 ms already shipped tablet-side; historical
points + event timestamps are the next smoothness step (G9 protocol v2).

---

## 6. Code efficiency, bugs, prior findings rechecked

### 6.1 Prior verdicts at 293

**290 C1–C5: all still OPEN** (round 42 untouched). C1 superseded switch
clears `APP_SHOWN` unconditionally (`Screen.java:1743`) — double-tap A→B
destroys B's "before", 4 s NOT_THERE false-fail; one-line fix, still first.
C2 `restoreBeforeRealScreen:297-313` unconditional `users=0; gen++`,
`AppDark.holding()` journal-only — newer VD session reset under it, Novig
can open panel-off. C3 `DisplayTop` HANDED_OFF on launcher-after-crash.
C4 journal lies: font present-but-empty ⇒ journals `"null"`, restore
deletes user's scale (`AppSession.java:503`); motion same (`:538`); no
READ_ALL end marker. C5 partly: dialog-stacking fixed by drawer;
Home-after-ctl-failure open (`AppStream.java:1202` guard requires
`ctlTrying`; first connect failed ⇒ Home/Recents/Last-app →
`restartWithPicker()` force-stops healthy app). C6–C10 untouched (C10
AppList edges moot, AppList deleted).

**285 B1–B10:** B1 partly (Android-17 dump shape Needs-device; C1/C3
remain). B2 partly (`am start` 20 s shell timeout, no gone interrupt). B3
partly (phone-side `APP_DISPLAY==0` drop deferred = G2; 3 s silent connect
ages taps). B4 mostly, residuals C2. **B5 partly fixed — round 42's real
win:** Last app + drawer ×/Close-all shipped; no cap/auto-close (deliberate,
Tj decision pending, correct); resident apps still hub's main battery leak
until user closes them; R15 pending-switch × still real (G1). B6 Texts
badge open/deferred. B7 partly (C4). B8 partly. B9 partly (drawer R2/R8
guards added). **B10 mostly fixed:** labels, Phone home/recents, handle,
two-column panel, edge band; still 220 ms hold (deliberate), dead
`EdgeSwipe.ended`/`MotionPlan.isOff` (harmless), held-line-drop Probe line
missing.

**279 A1–A12:** A1 partly (=B1/C1/C3). A2 closed. A3 mostly (C2/C4). A4
partly (=B3/G2). A5 partly (band shipped; mid-edge ≤220 ms inherent). A6
partly. A7 open (=B6). A8 mostly fixed (icons/grid/search; phone list
cached 10 min, tablet instant-open in-stream; residual G4/G5). A9 partly
(=B5). A10 fixed except resize (decided no). A11 partly (=C5). A12 partly.

**R/WF/SS:** R1 margin A/B never run — cheapest sharpness win, still first.
R2 governor floor mechanism fixed, floor value S1. R3 encoder ladder fixed.
SS-1 screenrecord queue bounded but seconds deep (S2). **WF-1 TunStack
rings pin up to 24 MB** (`TunStack.java:807-810,962,1017-1029,1344`, no
shrink) — biggest idle-RAM item. R4 fixed, R5 best-effort. D1–D7/S1–S6
all stand (§2).

### 6.2 Round-42 code cost audit

**Good (Verified):** drawer in-window, no focus loss/autoPause
(`AppStream.java:437-455`); not built for Novig (`:441`); GridView cell
recycling (`AppDrawer.java:454-469`); only visible cells bind (~48 + ≤8
chips, not ~200); one icon size (48 dp ≈51 px), chips downscale same
bitmap; letters cached, bounded clear >600; `DrawerModel` search O(n)
pre-lowercased, trivial at n≈200; icon key includes update time; phone
route token-gated, pkg sanitised, px clamped, launcher-only; Thumbs
coalesces duplicates, 30 s failure rest; older phone ⇒ letters, no
breakage. Drawer adds no pool, no wakelock, no polling; panel/edge GONE
while app runs — zero steady-state cost.

**N1. Phone pays 2–3 PackageManager IPCs per icon even on cache hit;
first drawer open is a PM+PNG burst competing with encoder. Verified**
(= G4 phone half). `getPackageInfo` + `getLaunchIntentForPackage` before
`ICONS` lookup (`Screen.java:1320,1325,1331`); miss adds icon+draw+PNG
(`:1336-1342`). **Fix:** check `ICONS` by `pkg|px` first, validate
update-time only on miss, or cache launcher-pkg set from `apps()`.
Cache-first is ~10 lines. Batch endpoint later if measured.
**Test:** cold drawer, time-to-all-visible-icons + phone CPU, Battery
Saver on; repeat warm.

**N2. `apps()` rebuild adds one `getPackageInfo` per launcher app**
(`Screen.java:1263-1276`, ~100–200 binder calls) on the list first pick
waits for; cached 10 min, `"u"` ≤10 min stale (self-heals; R10 accepted).
Better: one `getInstalledPackages(0)` → map.

**N3. Icons share Thumbs LRU (4–10 MB), disk pool (40 MB prune), 2
workers, 400-deep LIFO with Files thumbnails** (`Thumbs.java:87-101,178-188,
306-333`). ~200 icons ≈2 MB bitmaps evict file thumbs; disk eviction both
ways; prune soft (40+10 MB); `setLastModified` per disk hit = flash write
per icon per cold drawer. **Fix:** separate icon subdir/cap ~4 MB or exempt
from prune accounting; drop `setLastModified` for icons (update-time key
versions them). Measure Files re-decode after drawer scroll first.

**N4. Video keeps encoding/streaming/decoding behind opaque drawer.**
Drawer covers stage, background `0xF5101216` near-opaque, nothing
pauses/caps stream; alpha forces full-screen blend over video surface while
scrolling (GPU overdraw, MT8168). A minute searching burns full 3 Mbit/s
encode+radio+decode for unseen pixels. **Fix:** opaque background now
(trivial, kills blend); optionally governor cap ~400 kbit/s + fps floor
while drawer open, settle keyframe on close — only if return-to-app stays
instant, Needs-device A/B battery + return latency.

**N5. Retained state.** Drawer/model/≤601 letters retained GONE for
AppStream life; `lastApps` static not keyed by phone (G17); first pick
doesn't use `lastApps` (G5). Phone `ICONS` LRU 1.5 MB never trimmed —
`onTrimMemory` trims only Thumbs; add `ICONS.trimToSize(0)` at level ≥20.

**N6. Thumbs waiting-map holds ImageViews (→ Activity) until job runs**
(`Thumbs.java:78,143-152`); dead link = 2 workers × 8 s batches. Bounded.
404/oversize ⇒ `missing` for process life — transient draw-failure 404
never retries till restart, letter stays. No retry timer after 30 s rest.

**N7. Bind allocations** (= G17): string concats per cell per scroll frame
(~48), chips rebuilt per fill. Cache iconKey+letter in `DrawerModel.App`,
skip bind when tag unchanged, skip chip rebuild if opened-set unchanged.

**N8. Close-all parallelism:** ≤7 parallel threads, each `am force-stop`
shell ≤10 s (`Screen.java:1227`) — shell contention with switch confirm
dumpsys; × not disabled while closing, duplicate force-stops idempotent.
Disable chip on tap, 3 lines.

**Thread pools (Verified, unchanged):** Sender 0–16/20 s SynchronousQueue,
Thumbs 2 daemon, Texts 3, Calls/CallWatch 2+2, ScreenTab 0–1, BtServer 1,
CtlChannel scheduled 1, BootDriver cached — all napping/daemon, idle ~0.
Wakelocks unchanged (StreamGuard screen, FastRelay partial, Awake,
PocketJob). Round 42 adds no sleep/wake cost.

### 6.3 Whole-app standing priorities (unchanged from 290, re-verified)

1. Dropout/slow (§2) + R1 margin A/B. Instrumentation ring prerequisite.
2. C1 → C2 → C4 → C5(ctl-failed) — correctness, small.
3. Direct AVC feed — tablet CPU/frame.
4. TunStack ring shrink-on-quiet + onTrimMemory (WF-1, ≤24 MB) — biggest
   RAM win; reclaim empty rings only under budget pressure (distinct from
   rejected shrink-when-empty).
5. Screenrecord byte-budget, decoder stall cap (D5), touch historicals
   (G9), relay `compact()` O(n²) (`FastRelayCore.java:482-507`), DNS
   in-flight coalescing (`FastRelay.java:199` rawQuery per datagram),
   HEVC/VBR A/B, Run-app 3 Mbit/s floor pixel-scaling.
6. Round-42 follow-ups: N1 cache-first → N4 opaque → N5 key lastApps +
   ICONS trim → N7 bind allocs → N2/N3/N6/N8 as measured.

---

## 7. Fast Wi-Fi, RAM/CPU/GPU/battery

Fast Wi-Fi unchanged rounds 39–42. Standing: speed/signal beat
battery/CPU/RAM; must stay fast with LinkMeter saver + Android 17 Battery
Saver on (Probe: sticky saver ON — the normal case, test in it). WF-1
TunStack rings ≤24 MB idle (above). Relay `compact()` O(n²) and DNS
per-datagram rawQuery are CPU/battery items with no speed trade. No band
locks / 5 GHz swap / keeper — settled, not re-proposed. RAM: drawer
plausibly ≤6 MB unproven (§4.3); Thumbs shared cap and phone ICONS LRU are
the bounds to trim (N3/N5). CPU: icon PM burst (N1), bind allocs (N7),
direct AVC (§5), relay/DNS (above). GPU: drawer alpha blend over video
(N4), margin 125% encodes/scales 56% unseen pixels (§2.4) — margin 100%
cuts GPU/encoder/radio/decoder work *and* sharpens. Battery: video behind
drawer (N4), resident session apps until closed (B5, Tj decision), wake
cost 3–4 s × frequency (Probe), no Wi-Fi lock A/B (D7), animations-off
saving (§4.4). Nothing above trades speed/function for efficiency; each
item is less work for the same or better result, or explicitly A/B-gated.

---

## 8. Feature improvements, ranked (after correctness)

1. **Never-give-up recovery + stall watchdog** (D2/D1) — feature-shaped
   reliability; Tj's top complaint.
2. **Truthful recents + Last app across Novig** (G3/G6); persisted
   favourites/recents, long-press menu, running dot (G15/G16).
3. **Cached instant first pick + search focus affordance** (G5).
4. **Run-app quality row** (G11) + margin/HEVC A/B (§5).
5. **Multi-touch protocol v2** (G9); VD resize on rotation (G10).
6. **Persistent VD session grace/reattach** (G14/F2/F14).
7. **Dock + status strip** (clock, phone battery/signal, link/bitrate) —
   Run Shell plan, tablet-side, zero encode cost.
8. **Control centre** (flashlight, Bluetooth, brightness save/restore, VD
   screenshot from tablet frame, clipboard session-only, DND) — named
   actions only, no generic shell endpoint, link-kill confirmations.
9. **Notifications sheet + heads-up + reply** (NotificationListener;
   biggest new surface, permission + privacy review first).
10. **Dialog/protected-screen detection + show-on-phone** (G12);
    keyboard-swap status; audio mute-on-switch + offset trim (G13).
11. **Animations lease for mirror share** (§4.4, after C2/C4).
12. **Texts badge** (B6/A7, deferred); app-info/per-app options (G15).
Open Tj decisions, not guessed: Close app also closing session apps;
Screen-tab tap ending Run app; restore-delay 5→15 s (D3); resident-app cap;
drawer quality cap while open (N4).

---

## 9. Device proof gate (binding; rounds 34–42 unrun on device)

Install 293 on both, Battery Saver ON for one full session, riskiest last.
Record installed versions first.
1. **Dropout capture** (§2.5/3.3) + margin A/B + Clean-pictures Probe;
   couldn't-connect wording; pictures-fallback reproduction (start with
   phone asleep; start then hotspot blip).
2. **Switch:** Probe format ×3, double-tap (C1/G1), sign-in hand-off,
   crash-on-start (C3), cold switch + immediate tap/drawer/×/Last (G1),
   tap field during Starting/Reconnecting (G2).
3. **Drawer cold/warm:** clear tablet thumbs, Home, time icons fill, scroll
   full grid (jank, letter→icon pop), search keystrokes, chips ×/Close-all
   (incl. arm-then-refresh R14), Last app flip ×5, Recents heading, drawer
   open 60 s battery/heat (N4), close → app instant, PSS delta.
4. **Novig boundary:** drawer → Novig → back; size/density/location/motion/
   keyboard restored; Last-app absence (G6); panel/blackout restored.
5. **Home after ctl failure** (C5); Wi-Fi blip held tap (B3).
6. **Keyboard/dialog matrix** (G12) + drawer search vs phone field (R2/R8);
   rotate/dismiss-in-turn (B9).
7. **Panel/edge:** sideways two-column, mid-edge slow swipe vs corner taps,
   long-press mid-edge, scroll starting at edge; font 1.2 label check.
8. **Quality A/B** (§5 arms) scrolling text, Battery Saver on.
9. **Reconnect:** hotspot drop 10 s mid-draft, tablet sleep/wake, task/
   scroll survival, audio resync (G13/G14).
10. **Fast Wi-Fi** Battery Saver ON; HEVC A/B; close-semantics vs actual
    tasks after phone-side close/crash (G3).
Lock/unlock-type risks last, stop on anomaly. Device evidence, not another
code round, is the binding constraint for B1, D1/D4 frequency, margin/HEVC,
drawer RAM, and every Needs-device item above.

## 10. Paste-back order for Claude Code

1. **D2 never-give-up** (mirror video retry before pictures + auto-return;
   Run-app backoff) + **instrumentation ring** (§2.5) — Tj's symptoms first.
2. **D1 heartbeat/watchdog** + **D4 mirror newest-wins**, holds in Probe.
3. **G1 switch modal** + **G2 first-frame ctl queue** — silent-loss fixes.
4. **C1** one-line, then **C2/C4/C5-ctl** journal/restore correctness.
5. **S2 queue shrink** + **S3 settle truce** + **D5 decoder cap**.
6. **N1 icon cache-first** + **N4 opaque drawer** + **G5 cached first
   pick** + **G3/G6 truthful recents/Last-app**.
7. **Margin 125/112/100 + 30 fps + HEVC A/B** (device-gated defaults);
   **S1 adaptive fps**; direct AVC feed.
8. **TunStack shrink-on-quiet**, relay compact, DNS coalescing, N3/N5/N7/N8.
9. Feature expansion §8 in order, only after 1–6 land and device gate §9
   items 1–3 are captured.

*End of comprehensive audit. One file, as requested: owner prompts, Run app
deep review, GUI plan verdict, all five screen-share symptoms, phone Probe
with Mica's post-Probe analysis preserved in §3.1, prior findings rechecked,
settled decisions respected, proof gate binding.*

# Run app lag (round 47) working notes
Ask (Tj, Dec 14 05:08Z): Run app sometimes smooth, now laggy; investigate and fix.
Repo tjshea90/LinkMeter, main = v0.2.305 (round 46). My branch: claude/runapp-lag-r47 (clone /home/claude/linkmeter).
Progress notes in repo: tools/progress.sh --show round47
## Findings (code read)
- Phone pump (Screen.pumpBuiltIn) writes each picture to a socket with a 128 KB send buffer (kernel doubles -> ~256 KB) behind a 64 KB helper pipe.
  A link a bit slower than the stream keeps those queues full: ~0.5-1 s standing lag with no blur. BitrateGovernor misses it:
  each write blocks only ~20 ms (<100 ms SLOW) and pictures are < 8000 bytes (rate check skipped).
- Tablet video socket: default (autotuned, MBs) receive buffer: if the tablet falls behind, lag hides there and the phone sees nothing.
- Run app shows no stats (AppStream.onStats empty), so the case can't be told apart.
## Plan
1 governor: busy-fraction saturation signal (pure, tested)  2 pump: reader thread + VideoQueue (skip to keyframe past 250 ms)  3 smaller send/receive buffers
4 /screen/vstat + Run app stats overlay (panel toggle)  5 review + release

## 2026-12-14 05:48Z state
- Released v0.2.309 (CI run 309 green, Releases page shows LinkMeter-0.2.309.apk). Branch claude/runapp-lag-r47, commit 3de6aa6.
- Pre-release review: docs/PRERELEASE_REVIEW_v0.2.309.md, R1 High (UI thread blocked by available()) + R2-R4 Medium + 6 Low, all verified and fixed.
- Tj's hotspot question answered: LinkMeter sets no tx power / power save / timers; manual Control choices persist; pocket return keeps Android Battery saver on (his Nov 21 rule).
- Tj asked about exempting LinkMeter from Battery saver: already done by Control > Prepare phone (deviceidle whitelist etc.), but nothing lifts the device-wide CPU/5G limits.
- OPEN: asked Tj "Should I build: LinkMeter turns Android Battery saver off when the hotspot comes back on (pocket return still turns it on)?" No answer yet. If yes: new round; hook where the hotspot comes back (BootFlow HOTSPOT_ON / Actions hotspot_on) and SystemSaver; needs a review + release.

## Round 48 (started 2026-12-14 06:15Z) — Tj: "Make linkmeter turn the phone Android Samsung battery saver off when the hotspot is in use"
Branch claude/saver-off-hotspot-r48 (from main 3de6aa6). Plan:
- SystemSaver (pure): offStep(hotspot, osOn, shizuku, recentOffs) -> NOTHING/SWITCH_OFF/NEEDS_SHIZUKU/GAVE_UP (3 switch-offs in 10 min = stop until hotspot goes off/on);
  offCommand = "cmd power set-mode 0 ...; settings put global low_power 0; echo L=..."; switchOff(Env) verifies read-back 0 and isPowerSaveMode false, forgets stored original;
  mayGoOn(hotspot) = hotspot not TRUE; fact(...) 5-arg overload with hs code ("keep"/"wait"/"stop"/"fail"/"").
- New HotspotSaverOff (phone glue): triggers = AP state 13 (Radios receiver, 3 s later), POWER_SAVE_MODE_CHANGED receiver, service start, Status poll (rate-limited). Code in status "psmHs".
- Eco: systemInLineLocked and setSystemKeep do not switch Android's saver on while hotspot on (keep waits up to 5 s for the hotspot to go off). Pocket return already waits for hotspot off before keep.
- Then: tests, docs (CLAUDE.md rule, HANDOFF round 48, SAFETY?), NO_RELEASE save, review, release.

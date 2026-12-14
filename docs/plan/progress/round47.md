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

# battery-drain review (session 2026-12-09, branch ccr-7917fccd-2r87uw)
USER REPORT: phone died overnight (20% when the Launcher tile / pocket return was pressed); tablet's last BT sight of phone = that time.
Wants: find the drain from the last ~7 updates; remove the 5 GHz band swap (BandSwap); remove the keeper (helper made in last versions);
phone must sleep properly when not in use, only Bluetooth door kept listening.
FINDINGS so far (by reading, no device):
- Screen.video holds SCREEN_DIM_WAKE_LOCK "LinkMeter:app-display" for 6 h; released only in serve() finally. The video/audio/ctl threads
  read with SO_TIMEOUT 0 and no keepalive: if the tablet vanishes silently (airplane mode / Wi-Fi off) nothing ends the stream.
- AppDark.holdAwake: SCREEN_DIM lock 40 min after video ends; AppDark.touch() on every request keeps panel-off/lock alive.
- AppSession (location on, font scale, density) is restored only when the stream ends.
- keeper (shell JVM) resident; BandSwap restarts hotspot.
PLAN: (1) remove BandSwap+tablet 5 GHz code, (2) remove keeper, (3) liveness watchdog + TCP keepalive on video/audio/ctl, bounded leases
instead of 6 h locks, no heldAwake, (4) tests, build, docs, checkpoint.

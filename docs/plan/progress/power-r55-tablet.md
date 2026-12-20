# power-r55-tablet notes (tablet side of LinkMeter, power and speed review)

Branch claude/power-r55-tablet from main = v0.2.321. Saves: WIP=1 only; parent integrates. check.sh exit 0, test.sh exit 0 (30 cases).

## Session 2 (resumed 2026-12-20)
- Verified the built T1..T5 line by line: sound (CallWatch.stop keeps status + picture; MiniTexts.start idempotent; HeadsetMic every
  ask path checks resting; ScreenTab one picture chain under picChain; WifiBack one callback, default request excludes VPN; Home look
  hotspot only; Reach skip window 8 s only).
- Finished the uncommitted work: T6 Run app pauses 30 s after the tablet's screen goes off (receiver while open; Android 10 keeps the
  default display "visible" while asleep with no keyguard, AOSP b/129750406, so focus may stay); Texts tab poll back-off ends on WifiBack.
- Fixed T3b: ScreenTab.show(Frame) off picture sets waitingForScreen (stuck black cover on a later visit + no wake kick). Pre-existing.
- Fixed ScreenPace javadoc order.
- Saved WIP 96a9b1a.

## Next
- Enumerate everything that runs with LinkMeter closed on the tablet (manifest, alarms, jobs, receivers, services); then the open-app
  hot paths not yet read (VideoStream drain, sound, ClipShare, TabletWifi, LauncherBridge/TikLiveBridge jobs, FastVpn tablet).
- Then docs/POWER_REVIEW_R55_TABLET.md.

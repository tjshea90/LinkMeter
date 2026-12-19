# power-r55-tablet notes (tablet side of LinkMeter, power and speed review)

Branch claude/power-r55-tablet from main = v0.2.321. Saves: WIP=1 only; parent integrates.

## Done so far
- Read CLAUDE.md, HANDOFF.md, POWER_AND_SIGNAL_AUDIT.md, REVIEW_ROUND52.md.
- Read: MainActivity lifecycle, BootReceiver, CallWatch, FloatingPhone*/FloatServiceRules, HeadsetMicService, FastVpn pause gate, ActivityVpn loop, SenderService (tablet = file sharing only), BtLink head.

## Candidate findings (to verify)
- C1 floating phone (a11y host on the Go tablet) holds the CallWatch long poll (20 s) 24/7 incl. screen off; card is invisible with screen off; SCREEN_ON already refreshes.
- C2 HeadsetMicService keeps SCO up with the screen off (radio + headset drain); trade-offs to weigh.

## Next
- BtLink rest, Reach/Client/Call/Net, PollPace/ScreenPace, each tab's onShow/onHide, watchWhileHidden (Texts), ClipShare, bridges, TabletWifi, decoders.

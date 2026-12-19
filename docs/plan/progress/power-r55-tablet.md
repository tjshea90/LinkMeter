# power-r55-tablet notes (tablet side of LinkMeter, power and speed review)

Branch claude/power-r55-tablet from main = v0.2.321. Saves: WIP=1 only; parent integrates. Baseline: check.sh exit 0, test.sh exit 0 (30 cases).

## Read (done)
CLAUDE.md, HANDOFF.md, POWER_AND_SIGNAL_AUDIT.md, REVIEW_ROUND52.md; MainActivity lifecycle, BootReceiver, CallWatch, FloatingPhone*/FloatServiceRules,
HeadsetMicService, FastVpn pause gate, ActivityVpn, SenderService (tablet = file sharing only), BtLink, Reach/Client/Call/Net, PollPace, ScreenPace,
HomeTab poll, SpeedTab, SignalTab, ControlTab, CallsTab, SettingsTab, FilesTab, TextsTab (poll + badge watch), MiniTexts, ScreenTab (state poll,
still tick, pictures loop), AppStream (beat, autoPause), VideoStream (decoder, drain), VideoWifi, PocketJob/TikLiveWakeJob (bounded), FastCard tick.

## Findings to build (verified in the code)
- F1 floating phone host (a11y/overlay) keeps CallWatch long poll (20 s) + MiniTexts watch + 1 s card tick with the tablet screen OFF, all night
  (FloatingPhoneController.syncHold/syncText/tick). Card cannot be seen; screenOn receiver already refreshes. -> pause with screen off.
- F2 HeadsetMicService keeps Bluetooth SCO up with the screen off for hours. -> release after the screen has been off a while and nothing records;
  re-engage at screen on. Ignore our own SCO-disconnect while resting.
- F3 ScreenTab pictures mode: phone screen off -> /screen/frame every 1.2 s (errors 2 s) for as long as the tab is shown, ignoring ScreenPace rest.
  -> pace by ScreenPace (3 s / 15 s), kick the loop when the phone wakes.
- F4 reconnect: Home's PollPace backs off to 60 s (Wi-Fi misses) or STOPS (5 min over Bluetooth) -> hotspot coming back unseen for up to 60 s or
  until "Ask again"; CallWatch backs off to 2 min; Texts badge watch / MiniTexts to 60 s. -> WifiBack: one NetworkCallback while someone listens,
  new Wi-Fi network -> nudge (Home: hotspot-only probe then resume chain; CallWatch/badge/minitexts: end the back-off wait).
- F5 Home show(): DateFormat.getTimeInstance per poll (5 s) -> cache.

## Not changing (reasons)
- Texts badge refetch of 100 threads at every resume (round-51 sync area; risk > gain).
- VideoStream drain 20 ms dequeue timeout (idle wakeups; but decoder release timing on MTK).
- AppStream 30 s autoPause after focus loss also for screen off (UX: short screen-offs keep the stream).

## Next
Build F1..F5 with pure rules + tests; then doc docs/POWER_REVIEW_R55_TABLET.md.

## Built so far (WIP, type-check exit 0, test.sh exit 0)
- T1 floating phone sleeps with the screen: FloatServiceRules.wantsWatch(+screenOn), textWatch, cardTick; FloatingPhoneController lit + SCREEN_OFF/ON receiver.
- T2 HeadsetMicRules + HeadsetMicService rest (AlarmManager listener 2 min after screen off, recheck 1 min while recording; ask again at screen on).
- T3 ScreenPace.pictureWaitMs + ScreenTab picture loop pacing, kickPictures on wake, one chain (picChain + hasCallbacks).
- T4 WifiBack (+WifiBackRules): HomeTab hotspot-only look then chain; CallWatch, Texts badge watch, MiniTexts end back-off waits.
- T5 HomeTab cached time format.
- Tests: FloatServiceRulesTest (344), ScreenPaceTest (707), HeadsetMicRulesTest (49, new), WifiBackRulesTest (136, new); registered in test.sh.
## Next
- docs/POWER_REVIEW_R55_TABLET.md; self-review of the diff; maybe more items (Run app screen-off, decoder).

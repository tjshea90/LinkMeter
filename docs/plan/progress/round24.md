# Round 24 progress (audit done, implementing)
ROUND 23 CONFIRMED: run #250 green, v0.2.250 published, main = b26dd48.

BLUETOOTH AUDIT (read BtServer all 599 lines, BtLink, Reach, Awake, SenderService, Guard, CtlChannel):
- Phone door = listenUsingInsecureRfcommWithServiceRecord (passive: page scan + SDP record only; NO discoverable, NO LE scan, NO polling,
  accept thread blocks, no wake lock while idle). Wake locks (Awake) only per accepted connection, bounded (GREETING_AWAKE_MS / REQUEST_AWAKE_MS).
- Tablet BtLink: one connection, idle close after 30 s, REUSE 25 s; status reads over BT never switch the tablet BT on; Screen tab hotspotOnly.
  No timers/pollers on the tablet side that call the phone while the app is closed. CtlChannel keep-alive only while the Screen tab is open (hotspot).
- Phone idle work: Guard ticks ONLY while a radio change is pending; Eco alarm only while Eco is active; nothing periodic otherwise.
- GAP 1: if Bluetooth goes OFF (user, system, airplane mode by hand) the door closes (receiver) and NOTHING turns it back on -> tablet locked out.
  FIX: BtKeepRules (pure) + hook in BtServer receiver: after OFF settles, switch on through Priv; backoff 30 s/2 min; gives up after
  3 failures or when the user switches it off again right after (2 quick undos) for 15 min; only when link switch is on + helper ready.
- GAP 2: BootReceiver needs autostart (default true) and a first unlock after boot (CE storage): documented limit, no change.
- Android 17: RFCOMM read() returns -1 only for target 37 (we target 34): documented + checked LinkServer treats -1 as end.
- Android 17 memory limiter: CrashNote.reason() lacks it -> ExitWords (pure) REASON_OTHER(13)+"MemoryLimiter:AnonSwap" and 17 -> words.
- targetSdk stays 34: target 37 would need ACCESS_LOCAL_NETWORK (blocks phone<->tablet LAN TCP unless granted), RFCOMM read change; platform 37 not installed.
- Shizuku: third-party; issue #2180 (13.6.0 root mode on Android 17, Pixel 10 Pro XL); LinkMeter uses adb mode via Shizuku API; cannot test here.
TODO: BtKeepRules+test, BtServer hook, BT_EXPLAIN text, ExitWords+test, docs (REMOTE_LINK, APP_REFERENCE), HANDOFF, build, tests, checkpoint.

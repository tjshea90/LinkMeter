STATUS: WORKING
TASK (user, 2026-12-10, 5th session message; branch ccr-24829f58-yseg2o): Android 17 said LinkMeter drains battery. 7 asks:
 1 audit battery/cpu/ram phone+tablet, no speed/function loss; 2 audit Fast Wi-Fi, fastest on 2.4 GHz even with LinkMeter saver + Android battery saver on (phone Galaxy A15);
 3 research boosting cell/Wi-Fi signal (Shizuku, dev options, hidden settings, Android 17) and build if possible; 4 idle features must sleep;
 5 phone screen off as much as possible, off when a feature ends; 6 app sleeps when tablet hotspot not connected, only small Bluetooth door awake;
 7 audit whole app for bugs/improvements.
DONE SO FAR: read HANDOFF, FAST_WIFI.md, DEEP_SLEEP.md, SenderService, Status, Radios, FastRelay (glue), PollPace/ScreenPace.
FOUND: phone idle path is already event-driven (no timers in SenderService, Status on request only). Doze whitelist + standby bucket exist in Actions.setup ("Allow everything").
NEXT: grep phone periodic work (Guard, BootAssist, CallService, HeadsetLink, AppDark, RemoteProfile), tablet lifecycle (MainActivity, tabs), Fast Wi-Fi levers (tablet Wi-Fi lock while traffic flows, relay), web research Android 17, screen-off defaults.

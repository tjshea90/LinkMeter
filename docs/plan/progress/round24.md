# Round 24 (user's 3rd message, 2026-12-09)

USER SAID: (1) "i just got Android 17 on the phone, optimize everything for android 17 and make sure all the features of the apps and shizuku
still work with android 17". (2) "Audit the Bluetooth link path from linkmeter phone to tablet. The Bluetooth must always be available so that
the tablet can turn on all the phone features and wifi Hotspot and turn off airplane mode etc. Make sure this Bluetooth link stays available but
use as little battery as possible. It only needs to be able to hear the tablet commands to turn the phone back on for Hotspot and nothing more."

STATE at start: round 23 (pocket-return tidy) closing save b26dd48 pushed; its CI run / release not yet confirmed (background job bm6eytzb2 was
waiting). CHECK FIRST: gh api repos/tjshea90/linkmeter/releases --jq '.[0]'.

PLAN: A) Android 17 = API 37: web-search the behaviour changes, read build.gradle (compileSdk/targetSdk), manifest, every hidden-API/reflection/
shell-helper use (Priv, ShellMain, Cells, Radios, PanelPower, StreamGuard setsockopt, BtServer enable), foreground service type, BT permissions.
B) Audit BtServer / BtLink: listen socket, page scan only (no discoverable, no LE scan, no polling, no wake lock), airplane-mode Bluetooth,
reconnect loops on the tablet, what runs while the phone sleeps. Fix what costs battery.
Rules: Shizuku is a third-party app on the phone (cannot be changed from here; LinkMeter only talks to it).

# Round 72 notes (hotspot button speed, WARP switch, design pictures)
## State
- 02:10Z claimed; reading code. Nothing built.
- User's extra ask 02:10Z: tablet scans continually from the press, stops at once when joined (must also end on cancel / never comes up).
## Findings so far (read in code)
- Android 10 disconnected scans back off 20/40/80/160 s (WifiConnectivityManager); Wi-Fi settings and the Internet panel scan every 10 s: that is why joining is quick only with settings open.
- LinkMeter opens the panel only when the tablet's Wi-Fi was OFF at the press; when it is on but not joined, nothing opens and nothing scans.
- Phone: `DeepSleepRules.wake` waits for the radio (up to 30 s) before it starts the hotspot.
## Android 10 source read (LineageOS 17.1 = AOSP 10, frameworks_opt_net_wifi + Settings), 02:25Z
- `WifiConnectivityManager`: disconnected scans at 0, +20, +40, +80, +160 s (then every 160 s). A hotspot that comes up just after a scan is seen only at the next one = "takes a long time to join".
- `AllSingleScanListener`: the results of ANY app's full single scan are used for auto-join (so an app's scan is enough to join a saved network at once).
- `WifiServiceImpl.startScan`: needs CHANGE_WIFI_STATE + ACCESS_FINE_LOCATION + location ON; foreground app 4 scans per 2 minutes, else false. LinkMeter declares both; the location permission is asked only by the boot flow.
- `WifiServiceImpl.reconnect` -> `forceConnectivityScan`: a full scan at once, NO throttle, NO location. Allowed for target < 29, device owner, OR an app that may draw over other apps (SYSTEM_ALERT_WINDOW app-op). LinkMeter targets 34, so it needs that app-op; Android 10 Go does not let the user give it, adb can: `adb shell appops set com.tj.linkmeter SYSTEM_ALERT_WINDOW allow`.
- `setWifiEnabled`: only target < 29 / device owner / system. SYSTEM_ALERT_WINDOW does not help. The Launcher (target 28) can do it, LinkMeter cannot.
- Settings `InternetConnectivityPanel` = Wi-Fi slice; `WifiScanWorker` runs a WifiTracker while the panel is on screen (scan every 10 s, not throttled, no permission). `SettingsPanelActivity` is singleInstance.
## Causes of the three complaints (read in code; not measured on the devices), 02:50Z
1. "slow to respond": the hotspot buttons are disabled until the phone has answered a status (over Bluetooth: a connect of 1-5 s, up to 14 s); at the press the button only goes grey, its words do not change, and the
   "Switching the hotspot on..." line is written at the bottom of the Switches card, out of sight. Phone: 0.8 s pause, airplane off, then `waitRadioState` asks a NEW helper process every 2 s, then another new helper process for the start.
2. "the Wi-Fi settings only come up sometimes": by design they open only when the tablet's Wi-Fi was OFF at the press, and only after the phone has answered; a phone that answers late or not at all = they never open.
3. "takes a long time to join": nothing scans. Android's own look-outs back off to 160 s.
## Plan for the fix
- Tablet: button pressable at once, says "Turning on..." at the press, progress in the card itself. The tablet's half starts AT the press, beside the phone's: Wi-Fi off -> Android's panel at once (one tap). Then look for the hotspot
  until joined: reconnect() (if allowed) > startScan (location permission + location on; 4 per 2 min) > Android's Internet panel (it scans every 10 s). Joined -> stop at once, LinkMeter comes back in front by itself. Hard end after 2 minutes.
- Android's own panel only covers (pause, not stop): Home and the Bluetooth link keep going behind it.
- Phone: one helper process that watches the radio every 0.25 s and starts the hotspot the moment it is up.
## WARP (so far)
- The 1.1.1.1 app has had a Quick Settings tile since Feb 2019 (Cloudflare community thread 61029). Shell (Shizuku) can press a tile: `cmd statusbar add-tile/click-tile <component>`. The component is found at run time (QS_TILE services of com.cloudflare.onedotonedotonedotone), nothing guessed.
- Phone has one VPN slot: WARP and LinkMeter's Activity Log on the phone exclude each other.
## Evidence from the real tablet (public Launcher repo, research/tablet/2026-12-26/tablet-report.txt)
- Pocket return is ON: 19:30:16 phone asleep (airplane mode), the Launcher switched the tablet's Wi-Fi OFF (setWifiEnabled from its target 28 works on this ROM). 19:37:37 unlocked, 19:37:38 LinkMeter opened, 19:37:40 Android's Settings window came up.
  So Tj's usual press: tablet Wi-Fi OFF, phone in LinkMeter's airplane mode, reached over Bluetooth.
- `Settings$WifiSettingsActivity`, `SettingsPanelActivity`, `RequestToggleWiFiActivity` are all there and exported.
## Decisions
- Android's full Wi-Fi settings page is started FOR RESULT (standard launch mode, same task), so LinkMeter can close it itself (finishActivity) the moment the tablet has joined. The Internet panel cannot be closed by an app (singleInstance) and would reappear on Back.
- Location permission + location on -> the tablet looks by itself (startScan, 4 per 2 min) with no page; Wi-Fi off then uses Android's small "turn on Wi-Fi?" question. Otherwise the page (it scans every 10 s).
- New: JoinRules (pure, tested), HotspotJoin (glue), HomeTab uses them for "hotspot_on". Ends at: joined, phone refused, 2 minutes, screen off, Stop, another switch.
- Zero taps would need the Launcher (target 28) to switch the Wi-Fi on when LinkMeter asks: a Launcher release, Tj's decision. Tell him in one line.

## 2026-12-27, emulator check run 1 (branch claude/hotspot-warp-r72-check, run 52047941615)
- Android 17 phone: FOUND A REAL FAULT: every "warp"/"vpn-owner" helper call failed: "SecurityException: Package android does not belong to 2000" (ConnectivityManager keeps the system context). Fixed: its mContext is set to the shell's context (WarpHelper.run). Second run on its way.
- Previews on the whole tree: all pass but the ones that fail on v0.2.357 too (typingFieldAllowsGlide, typingFieldFollowsAnyKeyboard, theTextsButtonCountsNewTexts).
- glue breakages: rewritten (tools/mutate_wifi_glue.py, --part i/n, PREVIEW_RUN=script); gaps found by it closed with 6 new scenarios.

## Review findings being fixed (2026-12-27, later)
- R1-R5, R7-R9 fixed in the app code with a test each (WifiFollowPreviewTest 44/44, JoinLinkPreviewTest 2/2, DeepSleep 13/13). R10 (docs) and R6 (Fast Wi-Fi's UDP while a VPN takes everything) open.
- WARP on a phone locked with a PIN: no press reaches a tile (seen on simulated Android 17). Warp.set now unlocks with the saved PIN (Screen.unlockIfSaved), presses, puts the phone back to sleep; no PIN saved: says so at once.
- Next: check branch: priv must be 2 (not 2000) in phone_stand.py; stand-in VPN must call VpnService.prepare; the app's phone service is started with `am start-foreground-service .../.SenderService`; a build with Priv going through a shell socket (nc -L sh) to try the whole chain with a locked phone; UDP of Fast Wi-Fi with the VPN up.

## Emulator run 52056507781 (2026-12-27 04:35Z), what it showed
- TABLET: new version: settings page at the press, closes itself, LinkMeter in front again (7.8 s; 28 s when the network came up 9 s after the press, v0.2.357 28.6 s: the join itself is not faster there, look at Android's own log in run 3). The "Wi-Fi on" cases were wrong (the tablet had not yet noticed the lost network). Run 3 (9dee500) repeats each case twice.
- PHONE: `NetworkCapabilities.getOwnerUid()` is ALWAYS -1 for the shell too (ConnectivityService redacts it for everybody but the owner). So the switch said "did not connect" although WARP was on. Needs another way to know whose VPN it is: `dumpsys` (shell has DUMP).
- A VPN that takes everything (default route v4 and v6, no excluded routes, no allowBypass) ISOLATES the phone's apps from the hotspot (Android lets a covered app hear only the VPN's interface): LinkMeter's whole link (8765, relay) is dead until it is off. A VPN that leaves private networks out: link, relay TCP and UDP all fine.
  Plan: after "on", look at the VPN's routes; if it shuts the tablet out and the request came over the hotspot, switch it off again and say why.
- Fast Wi-Fi's relay with WARP-like VPN (private networks excluded): TCP ok, UDP 4 of 4.
- Phone run 4 (52059406945): every helper case ok (both kinds of tile, screen on/off, another VPN, names only, a VPN that takes everything is named "shut"); the whole way over a pretend hotspot: on 4.6 s, off 3.6 s, dark screen put back, taken back in 6.4 s when it shuts the tablet out, link and Fast Wi-Fi's relay (TCP, UDP) fine with WARP on; locked with the PIN saved: on 7.1 s and dark and locked again. One fault: "off" right after unlocking refused without a reason (keyguard gone, isDeviceLocked lags): fixed with a short wait (SETTLE_MS).

## 2026-12-27 ~06:35Z
- F1-F9 of the recheck fixed + the settings take over after LinkMeter's own looks (JoinRules.pageAfterAll). New WarpPhonePreviewTest (10 cases) + stand-in Shizuku class for all previews.
- Emulator run 52068004332 (tablet phone lab) on the candidate 9790a5d is running. All previews + breakages running locally (rob/wall/all.txt, rob/mutd1..3.txt).

## 2026-12-27 ~07:10Z, last emulator runs
- Run 52068004332 (candidate 9790a5d): app-lab's 6 jobs green (phone and tablet, default / all-on / all-off). TABLET (Android 10, each case twice, v0.2.357 against this branch, seconds from the press to being on the network; the simulated access point needs about 19 s after it comes up before anything can join it):
  Wi-Fi off at the press, hotspot up after 9 s: 29.1 and 28.0 (old), 28.1 and 28.0 (new). Wi-Fi on, up after 9 s: 70.5 and 71.6 (old), 35.1 and 35.0 (new, settings at once), 34.9 and 34.8 (new, own looks, settings take over at 20 s).
  Wi-Fi on, up after 40 s: 71.3 and NOT within 100 (old), 65.1 and 65.0 (new, settings), 68.4 and 68.1 (new, own looks first). Settings closed by themselves and LinkMeter in front again 0.2 to 0.9 s after the join every time; old version leaves its panel open. No crash. 20 to 40 ms of processor time in the 20 s after leaving.
- Run 52069832559 (phone, Android 17): every case ok, no crash. The wrong PIN "failure" of the run before was the test: the phone had not locked yet, so no PIN was needed.
- All 52 glue breakages caught, 48/48 WifiFollow, 10/10 WarpPhone, 6/6 Warp, 2/2 JoinLink, all other previews as in v0.2.357 (three known fails).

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

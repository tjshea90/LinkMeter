# Round 72 notes (hotspot button speed, WARP switch, design pictures)
## State
- 02:10Z claimed; reading code. Nothing built.
- User's extra ask 02:10Z: tablet scans continually from the press, stops at once when joined (must also end on cancel / never comes up).
## Findings so far (read in code)
- Android 10 disconnected scans back off 20/40/80/160 s (WifiConnectivityManager); Wi-Fi settings and the Internet panel scan every 10 s: that is why joining is quick only with settings open.
- LinkMeter opens the panel only when the tablet's Wi-Fi was OFF at the press; when it is on but not joined, nothing opens and nothing scans.
- Phone: `DeepSleepRules.wake` waits for the radio (up to 30 s) before it starts the hotspot.

# Pre-release review, v0.2.339 (round 63: AI Hub merged audit, F1-F8)

One fresh-context reviewer read the full diff `1a50cd4..2c044fd` (app, tools, USER_GUIDE) with the report's asks, not the writer's reasoning.
It ran `tools/test.sh` (exit 0). The writer ran `./gradlew --no-daemon assembleRelease` (green). Nothing was tried on a device.

**High: none. Medium: none.**

**Low 1 (left open).** `ActivityVpn.up()` reads `isLockdownEnabled()` only when the VPN is set up. If "Block connections without VPN" is switched
while the log's VPN is already up and "Leave the tablet's Fast Wi-Fi out" is on, the card's note is out of date until the VPN is next rebuilt
(switching the log or the new switch off and on does it).
*Why left open:* the state takes two unusual settings together (lockdown is not used with this log), Android does not tell a running VPN
service that the setting changed, and by the reviewer's reading of AOSP (not checked on a device) Android exempts the VPN app's own package
from lockdown blocking, so no connection is cut: only the note is stale.

Checked by the reviewer with no finding: the viewer's new pause and ask-only-after-tap (F1), per-command failures and the time budget of the
probe (F2; worst case about 55 s inside the tablet's 60 s), the quiet stamp (F3), F4, F5, nothing extra running for the power report except a
per-request counter (F6), and for F7: unchanged behaviour with the switch off, a reconnect never switches the log off, late events of the old
engine are ignored, no other LinkMeter network code depends on going through the VPN; no protocol change between phone and tablet; API 29 fine.

#!/usr/bin/env bash
# Activity Log capture engine, end to end, on a REAL Linux tun device: ActivityStack with the Linux kernel's own TCP/UDP as the
# "app", test servers as the internet (tools/test/ActivityE2E.java, tools/test/activity_tun_bridge.py).
# Needs root and /dev/net/tun (the cloud sandbox has both); prints SKIPPED and exits 0 where they are missing (GitHub's runner),
# so it can be called from anywhere. Takes well under a minute.
set -u -o pipefail
cd "$(dirname "$0")/.." || exit 1
if [ "$(id -u)" != 0 ] || [ ! -c /dev/net/tun ]; then
  echo "SKIPPED: the Activity Log end-to-end test needs root and /dev/net/tun"
  exit 0
fi
out=$(mktemp -d)
. tools/lib-androidpoll.sh
android_poll "$out/androidpoll" || { echo "Android's way of waiting could not be compiled (Java 17 or newer is needed)"; exit 1; }
FM=app/src/main/java/com/tj/linkmeter
javac -proc:none -encoding UTF-8 -d "$out" $FM/Ip4.java $FM/TrafficSniffer.java $FM/ActivityCaptureRules.java $FM/ActivityStack.java $FM/ErrorBudget.java $FM/SelectorRest.java \
  tools/test/ActivityE2E.java || exit 1
timeout 300 java $ANDROID_POLL -cp "$out" com.tj.linkmeter.ActivityE2E
rc=$?
rm -rf "$out"
exit $rc

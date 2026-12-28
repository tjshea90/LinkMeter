#!/usr/bin/env bash
# A second simulated device beside app-lab's phone (which is emulator-5554): the tablet, Android 10, 600x1024 at 170 dpi, 2 GB, low-memory mode.   check/two.sh
set -uo pipefail
export ANDROID_AVD_HOME="${ANDROID_AVD_HOME:-$HOME/avd}"
SM=$(ls "$ANDROID_HOME"/cmdline-tools/*/bin/sdkmanager | sort -V | tail -1); ADB="$ANDROID_HOME/platform-tools/adb -s emulator-5556"
IMG="system-images;android-29;default;x86_64"
for try in 1 2 3; do (yes || true) | timeout 600 "$SM" --install "$IMG" > w/sdk2.log 2>&1 && break; sleep 10; done
echo no | "$(dirname "$SM")/avdmanager" create avd -n tab -k "$IMG" --force > w/avd2.log 2>&1 || { tail -5 w/avd2.log; exit 1; }
printf '%s\n' "disk.dataPartition.size=3G" "hw.keyboard=yes" "hw.mainKeys=no" >> "$ANDROID_AVD_HOME/tab.avd/config.ini"
nohup "$ANDROID_HOME/emulator/emulator" -avd tab -port 5556 -skin 600x1024 -dpi-device 170 -no-window -no-audio -no-boot-anim -no-snapshot -no-metrics \
  -gpu swiftshader_indirect -memory 2048 -cores 2 > w/emulator2.log 2>&1 < /dev/null &
up() { local end=$(( $(date +%s) + $1 )); until [ "$(timeout 5 $ADB shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do [ "$(date +%s)" -lt "$end" ] || { tail -20 w/emulator2.log; return 1; }; sleep 3; done; }
up 420 || exit 1
for i in 1 2 3; do timeout 60 $ADB root; sleep 3; timeout 60 $ADB wait-for-device; [ "$(timeout 10 $ADB shell id -u | tr -d '\r')" = 0 ] && break; done
timeout 60 $ADB shell 'setprop ro.config.low_ram true; setprop dalvik.vm.heapgrowthlimit 128m; setprop dalvik.vm.heapsize 256m; stop; setprop sys.boot_completed 0; start'
up 300 || exit 1
sleep 10; echo "tablet up: Android $(timeout 10 $ADB shell getprop ro.build.version.release)"

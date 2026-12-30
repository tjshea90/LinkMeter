#!/usr/bin/env bash
# The file engine of this branch and of the released version on a simulated device's own shared storage.   check/caps/run.sh OLDTAG
set -uo pipefail
B=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1); J=$(ls "$ANDROID_HOME"/platforms/android-3[4-9]/android.jar | sort -V | tail -1); bad=0
mkdir -p w/caps/old; git archive "$1" app/src/main/java | tar -x -C w/caps/old
for v in new old; do
  [ $v = new ] && T=. || T=w/caps/old; S=$T/app/src/main/java/com/tj/linkmeter; O=w/caps/$v-c; mkdir -p "$O"
  javac -proc:none -nowarn -encoding UTF-8 --release 17 -d "$O" $S/{FsEntry,FsPath,FileKind,FileSort,FsFormat,Clip,Store,DiskStore,TransferEngine}.java check/caps/Caps.java || exit 1
  "$B/d8" --min-api 29 --lib "$J" --output "w/caps/$v.jar" $(find "$O" -name '*.class') || exit 1
  adb push "w/caps/$v.jar" "/data/local/tmp/caps-$v.jar" > /dev/null
  echo "=== $v on Android $(adb shell getprop ro.build.version.release | tr -d '\r'), $(adb shell 'mount | grep -E " /storage/emulated | /mnt/runtime/default/emulated | /data/media " | cut -c1-120' | head -3)"
  adb shell "CLASSPATH=/data/local/tmp/caps-$v.jar app_process /system/bin com.tj.linkmeter.Caps /storage/emulated/0/Download/lmcaps 300; echo exit \$?" | tr -d '\r' | cut -c1-900 | tee "w/caps/$v.txt"
done
grep -q "^exit 0" w/caps/new.txt || bad=1; exit $bad

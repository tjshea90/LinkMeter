#!/usr/bin/env bash
# Builds the small test apps that are shown on the tablet: check/apps/build.sh OUTDIR
set -euo pipefail
OUT=$(realpath -m "$1"); cd "$(dirname "$0")"; mkdir -p "$OUT/c"
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1); LIB=$(ls "$ANDROID_HOME"/platforms/android-*/android.jar | sort -V | tail -1)
javac -proc:none -nowarn -encoding UTF-8 --release 11 -cp "$LIB" -d "$OUT/c" src/applab/*.java
"$BT/d8" --min-api 26 --lib "$LIB" --output "$OUT" $(find "$OUT/c" -name '*.class')
[ -f "$OUT/k.jks" ] || keytool -genkeypair -keystore "$OUT/k.jks" -storepass standin -keypass standin -alias k -dname CN=standin -keyalg RSA -validity 1000 2> /dev/null
one() { # NAME LABEL LAUNCHMODE
  mkdir -p "$OUT/$1"; sed -e "s/PACKAGE/lab.$1/" -e "s/LABEL/$2/" -e "s/MODE/$3/" AndroidManifest.xml > "$OUT/$1/AndroidManifest.xml"
  "$BT/aapt2" link -o "$OUT/$1.u.apk" -I "$LIB" --manifest "$OUT/$1/AndroidManifest.xml"
  (cd "$OUT" && zip -q -j "$1.u.apk" classes.dex)
  "$BT/zipalign" -f 4 "$OUT/$1.u.apk" "$OUT/lab-$1.apk"
  "$BT/apksigner" sign --ks "$OUT/k.jks" --ks-pass pass:standin "$OUT/lab-$1.apk"
}
one one "Lab One" standard
one two "Lab Two" singleTask
one slow "Lab Slow" standard
one hop "Lab Hop" standard
one kalshi "Lab Event Trading" standard
one polymarket "Lab Poly" singleTask
one prophetxsweepstake "Lab Prophet" standard
one novig "Lab Vig" standard
one brand "Draft Kings" standard
one prophet "Lab Prophet Stories" standard
ls -l "$OUT"/lab-*.apk

#!/usr/bin/env bash
# Builds the stand-in VPN app, once for each package name it plays: check/standin/build.sh OUTDIR
set -euo pipefail
cd "$(dirname "$0")"; OUT=$1; mkdir -p "$OUT/c"
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1); LIB=$(ls "$ANDROID_HOME"/platforms/android-*/android.jar | sort -V | tail -1)
javac -proc:none -nowarn -encoding UTF-8 --release 11 -cp "$LIB" -d "$OUT/c" src/standin/*.java
"$BT/d8" --min-api 29 --lib "$LIB" --output "$OUT" $(find "$OUT/c" -name '*.class')
[ -f "$OUT/k.jks" ] || keytool -genkeypair -keystore "$OUT/k.jks" -storepass standin -keypass standin -alias k -dname CN=standin -keyalg RSA -validity 1000 2> /dev/null
one() { # NAME PACKAGE ACTIVE
  mkdir -p "$OUT/$1"; sed -e "s/PACKAGE/$2/" -e "s/value=\"ACTIVE\"/value=\"$3\"/" AndroidManifest.xml > "$OUT/$1/AndroidManifest.xml"
  "$BT/aapt2" link -o "$OUT/$1.u.apk" -I "$LIB" --manifest "$OUT/$1/AndroidManifest.xml"
  (cd "$OUT" && zip -q -j "$1.u.apk" classes.dex)
  "$BT/zipalign" -f 4 "$OUT/$1.u.apk" "$OUT/$1.apk"
  "$BT/apksigner" sign --ks "$OUT/k.jks" --ks-pass pass:standin "$OUT/$1.apk"
}
one warp com.cloudflare.onedotonedotonedotone false
one active lab.standin.active true
one secure lab.standin.secure false
one dns lab.standin.dns false
ls -l "$OUT"/*.apk

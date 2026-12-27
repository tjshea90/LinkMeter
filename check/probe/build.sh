#!/usr/bin/env bash
# check/probe/build.sh OUT.jar
set -euo pipefail
OUT=$1; T=$(mktemp -d)
D8=$(ls "$ANDROID_HOME"/build-tools/*/d8 | sort -V | tail -1); LIB=$(ls "$ANDROID_HOME"/platforms/android-*/android.jar | sort -V | tail -1)
javac -proc:none -nowarn -encoding UTF-8 --release 11 -d "$T" "$(dirname "$0")/Probe.java"
"$D8" --min-api 29 --lib "$LIB" --output "$OUT" $(find "$T" -name '*.class')

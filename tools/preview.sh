#!/usr/bin/env bash
# Draws the app's screens to PNG files (tools/uipreview/out/*.png) so they can be looked at without a device.
# See tools/uipreview/README.md. Not part of tools/test.sh or of the release pipeline.
set -e
cd "$(dirname "$0")/uipreview"
# The wrapper's Gradle fits the Android plugin; a machine's own one may be too new for it (GitHub's was). PREVIEW_GRADLE=gradle takes that one where the wrapper can't load.
G="${PREVIEW_GRADLE:-../../gradlew}"
"$G" --no-daemon -q :app:testDebugUnitTest "$@"
ls -1 out/*.png

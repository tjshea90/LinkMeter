#!/usr/bin/env python3
"""Android's dark theme switched on or off must not rebuild the main screen (round 70). Android 10 switches it together with Battery saver, also
by itself (the charger plugged in ends Battery saver), and it rebuilds every screen whose manifest entry does not name "uiMode": an open Run app
window closed and the app went back to its first tab. Staying as it is is right only while nothing in the app looks different at night, so
that is checked too: whoever adds a night colour has to repaint in MainActivity.onConfigurationChanged and change this test with it."""
import glob
import os
import re
import sys
import xml.etree.ElementTree as ET

A = "{http://schemas.android.com/apk/res/android}"
MAIN = "app/src/main/"
bad = []


def check(ok, what):
    print(("ok: " if ok else "FAIL: ") + what)
    if not ok:
        bad.append(what)


app = ET.parse(MAIN + "AndroidManifest.xml").getroot().find("application")
main = next(a for a in app.findall("activity") if a.get(A + "name") == ".MainActivity")
handled = set((main.get(A + "configChanges") or "").split("|"))
check("uiMode" in handled, "Battery saver or the dark theme does not rebuild the main screen (configChanges names uiMode)")
turned = {"orientation", "screenSize", "screenLayout", "smallestScreenSize", "keyboard", "keyboardHidden", "navigation"}
check(turned <= handled, "turning the tablet or connecting a keyboard does not rebuild it either: " + (", ".join(sorted(turned - handled)) or "nothing missing"))

black = next(a for a in app.findall("activity") if a.get(A + "name") == ".BlackoutActivity")
check("uiMode" in (black.get(A + "configChanges") or "").split("|"),
      "nor the phone's black screen (round 76, F16: rebuilt, it closed itself, because LinkMeter's leave to show it lasts 20 seconds)")

theme = (main.get(A + "theme") or app.get(A + "theme") or "")
styles = {s.get("name"): s for f in glob.glob(MAIN + "res/values/*.xml") for s in ET.parse(f).getroot().findall("style")}
for _ in range(5):  # the app's own theme only gives colours to the Android theme it is made from (round 73): that one counts
    if theme.startswith("@style/"):
        theme = styles[theme[len("@style/"):]].get("parent") or ""
check(theme == "@android:style/Theme.DeviceDefault.NoActionBar", "its theme is the one that is dark day and night: " + theme)
parents = sorted(set((s.get("parent") or "none") for s in styles.values()))
check(all(p in ("@android:style/Theme.DeviceDefault.NoActionBar", "@android:style/Theme.DeviceDefault.Dialog.Alert") for p in parents),
      "the app's own themes are made from Android's dark ones only: " + ", ".join(parents))
night = [d for d in glob.glob(MAIN + "res/*") if "night" in os.path.basename(d).split("-")]
check(not night, "no night resources: " + (", ".join(night) or "none"))
follows = re.compile(r"DayNight|UI_MODE_NIGHT|isNightModeActive|setForceDarkAllowed")
lines = []
for f in glob.glob(MAIN + "java/**/*.java", recursive=True) + glob.glob(MAIN + "res/**/*.xml", recursive=True) + [MAIN + "AndroidManifest.xml"]:
    with open(f, encoding="utf-8") as h:
        lines += ["%s:%d" % (f, n) for n, line in enumerate(h, 1) if follows.search(line)]
check(not lines, "no code and no theme follows the night flag: " + (", ".join(lines) or "none"))
sys.exit(1 if bad else 0)

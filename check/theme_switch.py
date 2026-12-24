"""One simulated device: LinkMeter is open on its Files tab, then Battery saver and the dark theme are switched. Is its main screen rebuilt, and what is on show?
python3 check/theme_switch.py tablet|phone OLD.apk NEW.apk   (needs app-lab's folder "lab" on the path)"""
import re
import sys
import time

from lab import parse, steps
from lab.adb import Adb

PKG = "com.tj.linkmeter"
KIND = sys.argv[1]
adb = Adb(print)
sh = adb.sh
CFG = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n    <string name=\"mode\">%s</string>\n</map>\n" % KIND


class Run:
    pkg = PKG
    sh = staticmethod(sh)


ui = steps.Steps(Run())


def words():
    return [n[0] for n in ui.nodes() if n[0]]


def rebuilt():
    log = sh("logcat -b events -d")
    return len(re.findall(r"[aw]m_relaunch\w*activity[^\n]*" + re.escape(PKG), log)), len(re.findall(r"[aw]m_on_destroy_called[^\n]*" + re.escape(PKG), log))


def tap_tab(name):
    hits = [n for n in ui.nodes() if n[0].strip().lower() == name.lower() and n[2][3] > n[2][1]]
    if not hits:
        raise SystemExit("no tab " + name + " in " + str(words()[:40]))
    ui.press(max(hits, key=lambda n: n[2][3])[2])  # the one lowest on the screen: the tab bar
    time.sleep(3)


sh("mkdir -p /data/local/tmp/lab")  # where the lab's screen reader writes
for which, apk in (("v0.2.353", sys.argv[2]), ("this branch", sys.argv[3])):
    sh("dumpsys battery unplug; settings put global low_power 0; cmd uimode night no; pm uninstall " + PKG)
    print(which, "install:", adb.install(apk)[-60:])
    uid = parse.package(sh("dumpsys package " + PKG), PKG)["uid"]
    with open("cfg.tmp", "w") as f:
        f.write(CFG)
    adb.push("cfg.tmp", "/data/local/tmp/cfg.tmp")
    sh("mkdir -p /data/data/{0}/shared_prefs; cp /data/local/tmp/cfg.tmp /data/data/{0}/shared_prefs/cfg.xml; chown -R {1}:{1} /data/data/{0}/shared_prefs; chmod 771 /data/data/{0}/shared_prefs; "
       "chmod 660 /data/data/{0}/shared_prefs/cfg.xml; restorecon -R /data/data/{0}".format(PKG, uid))
    print(sh("input keyevent 224; wm dismiss-keyguard; am start -W -n %s/.MainActivity" % PKG, 90).strip().replace("\n", " | ")[-200:])
    time.sleep(8)
    print(which, "first screen:", words()[:12])
    tap_tab("Files")
    before = set(words())
    print(which, "on Files:", sorted(before)[:14])
    for what, first, cmd in (("Battery saver on", "", "settings put global low_power 1"),
                             ("the charger is plugged in", "", "dumpsys battery reset"),
                             ("dark theme on by hand", "dumpsys battery unplug; settings put global low_power 0", "cmd uimode night yes"),
                             ("dark theme off", "", "cmd uimode night no"),
                             ("Battery saver on again", "", "settings put global low_power 1"),
                             ("Battery saver off by hand", "", "settings put global low_power 0")):
        if first:
            sh(first)
            time.sleep(6)
        if len(before & set(words())) < 0.7 * len(before):
            tap_tab("Files")  # the case before threw us back: start this one from the same place
        sh("logcat -b events -c")
        sh(cmd)
        time.sleep(7)
        again, ended = rebuilt()
        now = set(words())
        mode = re.search(r"mCurUiMode=(\S+)", sh("dumpsys uimode"))
        if "charger" in what:
            print("   " + sh("dumpsys battery | grep -E 'powered|status'; dumpsys power | grep -E 'mIsPowered|mPlugType|mState=|mLastChanged'").replace("\n", " | ")[:500])
        stays = len(before & now) >= 0.7 * len(before)
        print("RESULT %s | %s | saver=%s uiMode=%s | rebuilt %d times, ended %d | %s" % (
            which, what, sh("settings get global low_power").strip(), mode.group(1) if mode else "?", again, ended,
            "still on Files" if stays else "NOT on Files any more: " + ", ".join(sorted(now - before)[:8])))
    if KIND == "tablet":
        sh("logcat -b events -c; settings put system accelerometer_rotation 0; settings put system user_rotation 1")
        time.sleep(5)
        print("RESULT %s | turned sideways | rebuilt %d times | %s" % (which, rebuilt()[0], "still on Files" if len(before & set(words())) >= 0.5 * len(before) else "NOT on Files"))
        sh("settings put system user_rotation 0")
        time.sleep(3)
    crash = parse.crashes(sh("logcat -b crash -d"), PKG)
    print("RESULT %s | crashes: %d" % (which, len(crash)))

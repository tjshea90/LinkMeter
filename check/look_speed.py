"""Is the new look (B) as quick and as light as the released version (A)? One simulated device, A B B A: cold starts, Home left alone, a walk through every screen, memory, and the rest.
python3 check/look_speed.py tablet|phone OLD.apk NEW.apk OUTDIR   (needs app-lab's folder "lab" on the path). Prints a table; numbers in OUTDIR/numbers.json, pictures of B in OUTDIR."""
import json
import os
import re
import sys
import time

from lab import parse, steps
from lab.adb import Adb
from phone_stand import Phone

ROLE, OLD, NEW, OUT = sys.argv[1:5]
PKG = "com.tj.linkmeter"
SECRET = "00112233445566778899aabbccddeeff"
adb = Adb(print)
sh = adb.sh
os.makedirs(OUT, exist_ok=True)


class Run:
    pkg = PKG
    sh = staticmethod(sh)


ui = steps.Steps(Run())
W, H = (int(x) for x in re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1])


def pid():
    p = sh("pidof " + PKG).split()
    return p[0] if p else None


def cpu():
    p = pid()
    if not p:
        return 0
    f = sh("cat /proc/%s/stat" % p).rsplit(")", 1)[-1].split()
    return (int(f[11]) + int(f[12])) * 10


def reset():
    sh("dumpsys gfxinfo %s reset > /dev/null" % PKG)


def gfx():
    t = sh("dumpsys gfxinfo " + PKG, 60)
    out = {}
    for name, key in (("Total frames rendered", "frames"), ("Janky frames", "slow"), ("50th percentile", "p50"), ("90th percentile", "p90"), ("95th percentile", "p95"), ("99th percentile", "p99"),
                      ("Number Slow UI thread", "slow_ui"), ("Number Slow issue draw commands", "slow_draw")):
        m = re.search(name + r": (\d+)", t)
        out[key] = int(m.group(1)) if m else None
    m = re.search(r"HISTOGRAM: (.*)", t)
    out["ms"] = sum(int(a) * int(b) for a, b in re.findall(r"(\d+)ms=(\d+)", m.group(1))) if m else None  # all frames together
    return out


def mem():
    t = sh("dumpsys meminfo " + PKG, 60)
    out = {}
    for name, key in (("TOTAL", "total"), ("Java Heap:", "java"), ("Native Heap:", "native"), ("Graphics:", "graphics"), ("Code:", "code")):
        m = re.search(r"^\s*" + name + r"\s+(?:PSS:\s*)?(\d+)", t, re.M)
        out[key] = int(m.group(1)) if m else None
    m = re.search(r"\bViews:\s+(\d+)", t)
    out["views"] = int(m.group(1)) if m else None
    return out


def install(apk):
    sh("pm uninstall " + PKG)
    said = adb.install(apk)
    uid = parse.package(sh("dumpsys package " + PKG), PKG)["uid"]
    with open("cfg.tmp", "w") as f:
        f.write("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n    <string name=\"mode\">%s</string>\n%s</map>\n" % (ROLE,
                "    <string name=\"token\">%s</string>\n    <string name=\"host\">10.0.2.2</string>\n    <boolean name=\"fastWanted\" value=\"false\" />\n" % SECRET if ROLE == "tablet" else
                "    <set name=\"trusted\">\n        <string>%s</string>\n    </set>\n" % SECRET))
    adb.push("cfg.tmp", "/data/local/tmp/cfg.tmp")
    sh("mkdir -p /data/data/{0}/shared_prefs; cp /data/local/tmp/cfg.tmp /data/data/{0}/shared_prefs/cfg.xml; chown -R {1}:{1} /data/data/{0}/shared_prefs; chmod 771 /data/data/{0}/shared_prefs; "
       "chmod 660 /data/data/{0}/shared_prefs/cfg.xml; restorecon -R /data/data/{0}".format(PKG, uid))
    sh("dumpsys deviceidle whitelist +%s" % PKG)
    return said[-20:]


def start():
    return parse.start_ms(sh("am start -W -n %s/.MainActivity" % PKG, 90))


TABS = ["Home", "Speed", "Signal", "Phone", "Screen", "Files", "Calls", "Texts", "Settings"] if ROLE == "tablet" else ["Phone", "Files"]


def bar():
    """Where the buttons of the bottom bar are (they speak their names)."""
    at = {}
    for t, kind, b in ui.nodes():
        name = t.split(",")[0]
        if name in TABS and b[1] > H * 0.8:
            at[name] = b
    return at


def swipe(up=True):
    a, b = (int(H * 0.72), int(H * 0.25)) if up else (int(H * 0.25), int(H * 0.72))
    sh("input swipe %d %d %d %d 250" % (W // 2, a, W // 2, b))


def walk(at, pictures=None):
    for t in TABS:
        ui.press(at[t])
        time.sleep(1.0)
        if pictures:
            time.sleep(2.0)
            adb.shot("%s/%s.png" % (OUT, pictures + t))
        if t != "Screen":
            for k in range(3):
                swipe()
                time.sleep(0.35)
                if pictures and k < 3:
                    time.sleep(0.6)
                    adb.shot("%s/%s-%d.png" % (OUT, pictures + t, k + 2))
            for _ in range(3):
                swipe(False)
                time.sleep(0.35)


phone = Phone()
phone.hotspot = True
sh("mkdir -p /data/local/tmp/lab; settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0; "
   "settings put system screen_off_timeout 1800000; settings put system font_scale %s; input keyevent 224; wm dismiss-keyguard" % ("1.2" if ROLE == "tablet" else "1.0"))
all_ = {"old": [], "new": []}
for turn, (which, apk) in enumerate((("old", OLD), ("new", NEW), ("new", NEW), ("old", OLD))):
    print("=====", turn, which, install(apk))
    n = {"starts": []}
    start(); time.sleep(6)
    for _ in range(9):
        sh("am force-stop " + PKG)
        time.sleep(1.2)
        n["starts"].append(start())
        time.sleep(1.0)
    time.sleep(8)
    at = bar()
    if len(at) < len(TABS):
        sh("input keyevent 4"); time.sleep(2)
        at = bar()
    print("bar:", sorted(at), "| on the screen:", [x[0][:40] for x in ui.nodes() if x[0]][:12])
    ui.press(at[TABS[0]]); time.sleep(3)
    reset(); c = cpu(); time.sleep(45)
    n["alone"] = dict(gfx(), cpu=cpu() - c)          # the first screen left alone with an answering phone: every frame here is one nobody asked for
    walk(at)                                         # the first walk builds every screen
    n["mem_after_walk"] = mem()
    n["walks"] = []
    for _ in range(3):
        reset(); c = cpu(); walk(at)
        n["walks"].append(dict(gfx(), cpu=cpu() - c))
    ui.press(at[TABS[0]]); time.sleep(2)
    sh("input keyevent 3"); time.sleep(3)
    c = cpu(); time.sleep(40); n["away_cpu"] = cpu() - c
    sh("input keyevent 223"); time.sleep(3)
    c = cpu(); time.sleep(40); n["dark_cpu"] = cpu() - c
    sh("input keyevent 224; wm dismiss-keyguard"); time.sleep(1)
    n["mem_end"] = mem()
    n["crashes"] = len(parse.crashes(sh("logcat -b crash -d"), PKG))
    n["warnings"] = len([l for l in sh("logcat -d --pid=%s" % (pid() or 0), 60).splitlines() if re.search(r" [EW] (Typeface|View|ResourceType|LinkMeter|AndroidRuntime)", l)])
    all_[which].append(n)
    if turn == 1:
        start(); time.sleep(3); walk(at, "new-")
        if ROLE == "tablet":  # the hotspot off, as the ring shows it, and sideways
            phone.hotspot = False
            ui.press(at["Home"]); time.sleep(8); adb.shot(OUT + "/new-Home-off.png"); phone.hotspot = True
            sh("settings put system accelerometer_rotation 0; settings put system user_rotation 1"); time.sleep(8); adb.shot(OUT + "/new-sideways-Home.png")
            sh("settings put system user_rotation 0"); time.sleep(4)
    print(json.dumps(n))
json.dump(all_, open(OUT + "/numbers.json", "w"))


def mid(xs):
    xs = sorted(x for x in xs if x is not None)
    return xs[len(xs) // 2] if xs else None


def row(name, f):
    a, b = ([f(n) for n in all_[k]] for k in ("old", "new"))
    print("RESULT %-46s old %-22s new %-22s" % (name, a, b))


row("cold start, ms (middle of 9)", lambda n: mid(n["starts"]))
for k in ("frames", "ms", "cpu"):
    row("first screen left alone 45 s: " + k, lambda n: n["alone"][k])
for k in ("frames", "slow", "p50", "p90", "p95", "p99", "ms", "slow_ui", "slow_draw", "cpu"):
    row("a walk through every screen: " + k, lambda n: [w[k] for w in n["walks"]])
for k in ("total", "java", "native", "graphics", "code", "views"):
    row("memory after the walk, KB: " + k, lambda n: n["mem_after_walk"][k])
row("memory at the end, KB: total", lambda n: n["mem_end"]["total"])
row("processor, 40 s behind another app, ms", lambda n: n["away_cpu"])
row("processor, 40 s with the screen dark, ms", lambda n: n["dark_cpu"])
row("crashes", lambda n: n["crashes"])
row("warnings in the log", lambda n: n["warnings"])

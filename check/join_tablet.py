"""One simulated tablet (Android 10, low memory): "Hotspot on" is pressed. When does Android's Wi-Fi page open, when is the tablet on the network, does the page close by itself, does
everything stop afterwards? The released version against this branch.
python3 check/join_tablet.py OLD.apk NEW.apk [look]   (needs app-lab's folder "lab" on the path)"""
import re
import sys
import time

from lab import parse, steps
from lab.adb import Adb, StepFailed
from phone_stand import Phone

PKG = "com.tj.linkmeter"
SECRET = "00112233445566778899aabbccddeeff"
adb = Adb(print)
sh = adb.sh


class Run:
    pkg = PKG
    sh = staticmethod(sh)


ui = steps.Steps(Run())
AP = None


def words():
    return [n[0] for n in ui.nodes() if n[0]]


def now():
    return float(sh("date +%s.%N").strip()[:14])


def front():
    m = re.search(r"mResumedActivity: ActivityRecord\{\S+ \S+ (\S+)", sh("dumpsys activity activities | grep mResumedActivity"))
    return m.group(1) if m else "?"


def cpu():
    """Processor time (ms) LinkMeter has used, from its process's own books."""
    p = sh("pidof " + PKG).split()
    if not p:
        return 0
    f = sh("cat /proc/%s/stat" % p[0]).rsplit(")", 1)[-1].split()
    return (int(f[11]) + int(f[12])) * 10


def wifi(on):
    sh("svc wifi " + ("enable" if on else "disable"))


def online():
    return re.search(r"inet 10\.\d+\.\d+\.\d+", sh("ip addr show wlan0")) is not None


def ap(on):
    """The simulated Wi-Fi network itself (it lives in the same simulated machine)."""
    if AP:
        sh("setprop ctl.%s %s" % ("start" if on else "stop", AP))


def scans():
    """How often the radio looked for networks: Android's own count."""
    m = re.findall(r"(?:mWifiScanCount|Scan count|scanCount|mNumScans\w*|numOneshotScans|mOneshotScan\w*)\D{0,5}(\d+)", sh("dumpsys wifi", 60))
    return m[:4]


def find_ap():
    global AP
    s = sh("getprop | grep init.svc")
    print("services that may hold the simulated network:", [x for x in re.findall(r"init\.svc\.([\w.\-]+)\]: \[(\w+)", s) if re.search("host|wifi|wlan|router|net|dhcp|ipv6", x[0])])
    for name in ("emu_hostapd", "hostapd_nohidl", "emulator_hostapd", "hostapd"):
        if re.search(r"init\.svc\.%s\]: \[running" % name, s):
            AP = name
            break
    print("the simulated network's service:", AP)


def events(since):
    out = []
    for l in sh("logcat -b events -v epoch -d").splitlines():
        m = re.match(r"\s*(\d+\.\d+)\s.*?\b[aw]m_(set_resumed_activity|resume_activity|finish_activity|destroy_activity|on_resume_called|on_paused_called)\s*: \[?(.*)", l)
        if m and float(m.group(1)) >= since - 0.2:
            out.append((float(m.group(1)) - since, m.group(2), m.group(3)[:110]))
    return out


def settings_opened(ev):
    return next((t for t, k, w in ev if k in ("set_resumed_activity", "on_resume_called") and "settings" in w.lower()), None)


def back(ev, after):
    return next((t for t, k, w in ev if k in ("set_resumed_activity", "on_resume_called") and PKG in w and t > after), None)


def install(which, apk):
    sh("pm uninstall " + PKG)
    print("\n=====", which, "install:", adb.install(apk)[-40:])
    uid = parse.package(sh("dumpsys package " + PKG), PKG)["uid"]
    with open("cfg.tmp", "w") as f:
        f.write("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n    <string name=\"mode\">tablet</string>\n    <string name=\"token\">%s</string>\n"
                "    <string name=\"host\">10.0.2.2</string>\n    <boolean name=\"fastWanted\" value=\"false\" />\n</map>\n" % SECRET)
    adb.push("cfg.tmp", "/data/local/tmp/cfg.tmp")
    sh("mkdir -p /data/data/{0}/shared_prefs; cp /data/local/tmp/cfg.tmp /data/data/{0}/shared_prefs/cfg.xml; chown -R {1}:{1} /data/data/{0}/shared_prefs; chmod 771 /data/data/{0}/shared_prefs; "
       "chmod 660 /data/data/{0}/shared_prefs/cfg.xml; restorecon -R /data/data/{0}".format(PKG, uid))


def button():
    names = ("turn on the phone's hotspot", "turn the hotspot on", "turn on hotspot", "hotspot on")
    ns = ui.nodes()
    for name in names:
        hits = [n for n in ns if n[0].strip().lower() == name and n[2][3] > n[2][1]]
        if hits:
            return min(hits, key=lambda n: n[2][1])
    return None


def wifi_story(since):
    """Android's own log of looking and joining since the press (seconds after it)."""
    out = []
    day = sh("date +%s.%N; date '+%Y-%m-%dT'").split()
    for l in sh("dumpsys wifi", 60).splitlines():
        m = re.match(r"\s*(?:\d{4}-\d\d-\d\dT)?(\d\d):(\d\d):(\d\d)\.(\d{3})\d* - (.*)", l)
        if m:
            h = int(m.group(1)) * 3600 + int(m.group(2)) * 60 + int(m.group(3)) + int(m.group(4)) / 1000
            t = h - (since % 86400)
            if -1 <= t < 200 and re.search(r"[Cc]onnect|scan|Scan|network selection|candidate|NetworkSelect", m.group(5)):
                out.append("%.1f %s" % (t, m.group(5)[:110]))
    seen, short = set(), []
    for x in out:
        if x not in seen:
            seen.add(x); short.append(x)
    return short[:60]


def press_case(which, name, phone, start_wifi, user_turns_wifi_on, starts, network_down):
    """One press on Home. Returns nothing, prints the times."""
    phone.reset(starts)
    sh("am force-stop %s; am force-stop com.android.settings; input keyevent 224; wm dismiss-keyguard" % PKG)
    if network_down:
        wifi(False)  # as after the phone's hotspot went off: no network, and Android has not just looked for one either
        time.sleep(2)
        ap(False)
        time.sleep(2)
    wifi(start_wifi)
    time.sleep(6)
    for _ in range(40):  # the tablet has to have noticed that the network is gone
        if not network_down or not online():
            break
        time.sleep(2)
    sh("logcat -b events -c; logcat -c")
    sh("am start -W -n %s/.MainActivity" % PKG, 90)
    b = None
    for _ in range(12):
        b = button()
        if b:
            break
        time.sleep(1)
    if not b:
        print("RESULT %s | %s | NO BUTTON on the screen: %s" % (which, name, words()[:20]))
        return
    time.sleep(1.5)
    if network_down:
        phone.on_up = lambda: ap(True)
    else:
        phone.on_up = None
    c0, s0 = cpu(), scans()
    t0 = now()
    ui.press(b[2])
    pressed = now()
    joined = None
    turned = None
    end = time.time() + 100
    seen = []
    while time.time() < end:
        t = now() - t0
        f = front()
        if not seen or seen[-1][1] != f:
            seen.append((round(t, 1), f))
        if user_turns_wifi_on is not None and turned is None and t >= user_turns_wifi_on:
            wifi(True)
            turned = now() - t0
        if joined is None and online() and (turned is not None or start_wifi):
            joined = now() - t0
        if joined is not None and t > joined + 8:
            break
        time.sleep(0.4)
    ev = events(t0)
    opened = settings_opened(ev)
    b2 = back(ev, opened) if opened is not None else None
    up = phone.up_at and phone.up_at
    asked = next((x for x in phone.asked if x[1] == "POST"), None)
    print("RESULT %s | %s | press took %.1f s to send | Android's Wi-Fi page in front after %s | Wi-Fi switched on by hand after %s | on the network after %s | LinkMeter in front again after %s | asked the phone: %s"
          % (which, name, pressed - t0, "%.1f s" % opened if opened is not None else "never", "%.1f s" % turned if turned else "-", "%.1f s" % joined if joined else "NEVER",
             "%.1f s" % b2 if b2 is not None else "-", [x[2] for x in phone.asked if x[1] == "POST"]))
    print("   screens:", seen)
    if up and asked:
        print("   the phone's hotspot was up %.1f s after it was asked" % (up - asked[0]))
    if joined is None or not up or joined > 14:
        print("   ANDROID'S OWN LOG:", "\n      ".join([""] + wifi_story(t0)))
    print("   on the screen now:", [w for w in words() if len(w) > 3][:14])
    # does everything stop? Two minutes later nothing may be going on that was not before the press
    c1 = cpu()
    sh("input keyevent 3")
    time.sleep(20)
    c2 = cpu()
    print("   settings left behind: %s | scans before/after: %s / %s | processor: %d ms from the press to the end, %d ms in the 20 s after leaving the app"
          % (bool(re.search(r"ActivityRecord\{\S+ \S+ com\.android\.settings", sh("dumpsys activity activities"))), s0, scans(), c1 - c0, c2 - c1))
    print("   " + " | ".join(x.strip() for x in sh("dumpsys power | grep -iE 'WAKE_LOCK.*linkmeter|LinkMeter'").splitlines())[:300])


sh("mkdir -p /data/local/tmp/lab; settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0; settings put system screen_off_timeout 1800000")
print(sh("getprop ro.build.version.release; cmd wifi 2>&1 | head -3; dumpsys wifi | grep -iE 'mWifiInfo|SSID' | head -4"))
find_ap()
phone = Phone()
times = {}
for turn in (1, 2):
    for which, apk in (("v0.2.357", sys.argv[1]), ("this branch", sys.argv[2])):
        install(which, apk)
        sh("pm revoke %s android.permission.ACCESS_FINE_LOCATION; pm revoke %s android.permission.ACCESS_COARSE_LOCATION" % (PKG, PKG))
        press_case(which, "Wi-Fi off, the network comes up 9 s after the press, switched on by hand after 3 s", phone, False, 3.0, 9.0, True)
        press_case(which, "Wi-Fi on, the network comes up 9 s after the press, no permission to look", phone, True, None, 9.0, True)
        press_case(which, "the same, 40 s after the press", phone, True, None, 40.0, True)
        if which == "this branch":
            sh("pm grant %s android.permission.ACCESS_FINE_LOCATION; settings put secure location_mode 3" % PKG)
            press_case(which, "Wi-Fi on, the network comes up 9 s after the press, LinkMeter may look itself", phone, True, None, 9.0, True)
            press_case(which, "the same, 40 s after the press, LinkMeter may look itself", phone, True, None, 40.0, True)
        print("RESULT %s | crashes: %d" % (which, len(parse.crashes(sh("logcat -b crash -d"), PKG))))
ap(True)

"""What it costs: the released LinkMeter and this branch in turn on ONE simulated phone (Android 17): first picture, processor time, memory. cost.py OLD.apk NEW.apk APPS"""
import re
import statistics as st
import sys
import time

import phone
from tab import Ctl, Video

p = phone.make()
R = {}


def note(which, what, x):
    R.setdefault(what, {}).setdefault(which, []).append(x)


def pids():
    o = {}
    for l in p.sh("ps -A -o PID,ARGS").splitlines():
        m = re.match(r"\s*(\d+) (.*)$", l)
        if m:
            a = m.group(2)
            k = "LinkMeter" if a.strip() == "com.tj.linkmeter" else "picture helper" if "ShellMain stream" in a and "app_process" in a else "other helpers" if "ShellMain" in a and "app_process" in a else "system" if a.strip() == "system_server" else None
            if k:
                o.setdefault(k, []).append(m.group(1))
    return o


def used(ps):
    o = {}
    for k, l in ps.items():
        n = 0
        for x in l:
            f = p.sh("cat /proc/%s/stat 2>/dev/null" % x).rsplit(")", 1)
            n += sum(int(z) for z in f[1].split()[11:13]) if len(f) > 1 else 0
        o[k] = n
    return o


def measure(which, what, secs, v=None):
    ps = pids(); a, pa, ta = used(ps), v.pics if v else 0, time.time()
    time.sleep(secs)
    b, pb, tb = used(ps), v.pics if v else 0, time.time()
    for k in a:
        note(which, "%s: %s, hundredths a second" % (what, k), round((b[k] - a[k]) / (tb - ta), 2))
    if v:
        note(which, what + ": pictures a second", round((pb - pa) / (tb - ta), 1))
    return ps


for turn in range(2):
    for which, apk in (("old", sys.argv[1]), ("new", sys.argv[2])):
        print("--- %s, turn %d" % (which, turn + 1), flush=True)
        p.sh("am force-stop com.tj.linkmeter")
        T = p.setup(apk, ["%s/lab-%s.apk" % (sys.argv[3], n) for n in ("one", "two")] if turn == 0 and which == "old" else [])
        keep = "&w=592&h=1024&dpi=170&br=3000000&fps=60&smart=1&fs=100&panel=1&mo=2&kb=1" + ("&keep=600" if which == "new" else "")
        for i in range(5):
            v = Video(T, "lab.one", keep); c = Ctl(T); v.wait(); c.up()
            if i:
                note(which, "start: first picture, s", round(v.first or 99, 2)); note(which, "start: touch ready, s", round(c.took or 99, 2))
            v.stop(); c.stop(); T.ask("POST", "/screen/appclose?app=lab.one&end=1"); time.sleep(2.5)
        for i in range(3):
            T.ask("POST", "/screen/off"); time.sleep(5); v = Video(T, "lab.one", keep); c = Ctl(T); v.wait(); c.up()
            note(which, "start on the sleeping phone: first picture, s", round(v.first or 99, 2)); note(which, "start on the sleeping phone: touch ready, s", round(c.took or 99, 2))
            v.stop(); c.stop(); T.ask("POST", "/screen/appclose?app=lab.one&end=1"); time.sleep(2.5)
        v = Video(T, "lab.one", keep); c = Ctl(T); v.wait(); c.up(); time.sleep(3)
        ps = measure(which, "still picture", 25, v)
        for k, l in ps.items():
            if k != "system":
                m = [re.search(r"TOTAL PSS:\s+(\d+)", p.sh("dumpsys meminfo %s" % x)) for x in l]
                note(which, "memory: %s, MB" % k, round(sum(int(x.group(1)) for x in m if x) / 1024, 1))
        p.app("lab.one", "fast"); time.sleep(1); measure(which, "moving picture", 25, v); p.app("lab.one", "still")
        for a in ("lab.two", "lab.one") * 2:
            code, j, t = T.switch(a); note(which, "switch: answered after, s", round(t, 2)); time.sleep(1.5)
        v.stop(); c.stop(); T.ask("POST", "/screen/appclose?app=lab.one&end=1"); T.ask("POST", "/screen/appclose?app=lab.two&end=1"); time.sleep(8)
        measure(which, "after Close app", 20)

print("\n%-62s %28s %28s" % ("", "released 0.2.365", "this branch"))
for k in sorted(R):
    f = lambda w: "%6.2f  %s" % (st.median(R[k].get(w, [0])), R[k].get(w, "-"))
    print("%-62s %28s %28s" % (k, f("old")[:44], f("new")[:44]))
print("crashes:", p.crashes())

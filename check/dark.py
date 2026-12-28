"""Where the time goes when the phone is put to sleep while an app waits. dark.py OLD.apk NEW.apk APPS"""
import re
import sys
import threading
import time

import phone
from tab import Ctl, Video

p = phone.make()
T = p.setup(sys.argv[2], ["%s/lab-%s.apk" % (sys.argv[3], n) for n in ("one",)])
base = "&w=592&h=1024&dpi=170&br=3000000&fps=60&smart=1&fs=100&panel=1&mo=2&kb=1&keep=600"


def watch(secs, a):
    seen = {}
    while time.time() - a < secs:
        now = {}
        for l in p.sh("ps -A -o PID,ARGS | grep -vE 'grep|\\[|ps -A' | grep -E 'ShellMain|sh -c|cmd |input |settings |wm |am |service call|dumpsys|ime '").splitlines():
            m = re.match(r"\s*(\d+) (.*)", l)
            if m and "nc -s" not in l:
                now[m.group(1)] = m.group(2)[:170]
        for k in now:
            if k not in seen:
                print("      +%.1f start %s %s" % (time.time() - a, k, now[k]), flush=True)
        for k in seen:
            if k not in now:
                print("      +%.1f end   %s" % (time.time() - a, k), flush=True)
        seen = now
        time.sleep(0.15)


for what in ("off after 2 s", "off after 2 s", "off after 8 s", "nothing"):
    print("=== the app waits, then: " + what, flush=True)
    p.sh("input keyevent 224; wm dismiss-keyguard"); time.sleep(1)
    v = Video(T, "lab.one", base); c = Ctl(T); v.wait(); c.up(); time.sleep(2); p.sh("logcat -b main,system,events -c")
    a = time.time(); v.stop(); c.stop(); w = threading.Thread(target=watch, args=(40, a)); w.start()
    if what != "nothing":
        time.sleep(2 if "2" in what else 8); b = time.time(); r = T.ask("POST", "/screen/off"); print("   +%.1f off asked, answered after %.1f s: %s" % (b - a, r[2], r[1]), flush=True)
        time.sleep(3); v = Video(T, "lab.one", base); v.wait(); print("   first picture again after %.2f s %s" % (v.first or 99, v.head.get("x-caps")), flush=True); v.stop()
    w.join()
    x = str(T.ask("GET", "/probe", 120)[1]).splitlines()
    print("\n".join("   probe: " + l[:300] for l in x if re.search(r"Sleep|Wake|text size|panel|font|animat|keyboard|waits|kept", l))[:3500])
    print(p.sh("logcat -d -v time -b main,system,events | grep -E ' [EWI]/.*(LinkMeter|linkmeter|PowerManager|power_)' | grep -v adbd | cut -c1-200 | head -60"))
    T.ask("POST", "/screen/appclose?app=lab.one&end=1"); time.sleep(3)

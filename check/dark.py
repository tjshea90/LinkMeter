"""How long an app takes to show on a sleeping phone, the released LinkMeter and this branch in turn, with the story of each slow one. dark.py OLD.apk NEW.apk APPS"""
import re
import sys
import time

import phone
from tab import Ctl, Video

p = phone.make()
told = set()
for turn in range(2):
    for which, apk in (("old", sys.argv[1]), ("new", sys.argv[2])):
        p.sh("am force-stop com.tj.linkmeter")
        T = p.setup(apk, ["%s/lab-%s.apk" % (sys.argv[3], n) for n in ("one",)] if turn == 0 and which == "old" else [])
        base = "&w=592&h=1024&dpi=170&br=3000000&fps=60&smart=1&fs=100&panel=1&mo=2&kb=1" + ("&keep=600" if which == "new" else "")
        for kind in ("opened new", "opened new", "opened new", "had waited", "had waited", "had waited"):
            if kind == "had waited" and which == "old":
                continue
            if kind == "had waited":
                v = Video(T, "lab.one", base); v.wait(); time.sleep(1.5); v.stop(); time.sleep(2)
            T.ask("POST", "/screen/off"); time.sleep(13); p.sh("logcat -b main,system,events -c; input keyevent 0")
            locked = "true" in p.sh("dumpsys window | grep -m1 -iE 'mKeyguardShowing|isKeyguardShowing|KeyguardShowing='").lower()
            d0 = p.sh("date +%H:%M:%S.%N")[:12]; v = Video(T, "lab.one", base); c = Ctl(T); v.wait(); c.up(); d1 = p.sh("date +%H:%M:%S.%N")[:12]
            print("%s, %s: first picture %.2f s, touch %.2f s, keyguard %s (%s to %s) %s" % (which, kind, v.first or 99, c.took or 99, locked, d0, d1, v.head.get("x-caps")), flush=True)
            if (which, kind) not in told:
                told.add((which, kind))
                for l in p.sh("logcat -d -v time -b main,system,events | grep -vE 'adbd|ziparchive|chatty|StrictMode|gralloc|nativeloader' | cut -c1-190").splitlines()[:260]:
                    print("    ", l)
            v.stop(); c.stop(); T.ask("POST", "/screen/appclose?app=lab.one&end=1"); time.sleep(3)

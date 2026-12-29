"""Coming back to an app that waits on a phone that was put to sleep: where the time goes. sleepy.py NEW.apk APPS"""
import re
import sys
import time

import phone
from tab import Video

p = phone.make()
T = p.setup(sys.argv[1], ["%s/lab-%s.apk" % (sys.argv[2], n) for n in ("one",)])
BASE = "&w=592&h=1024&dpi=170&br=3000000&fps=60&smart=1&fs=130&panel=1&mo=2&kb=1&dens=1&keep=600"
v = Video(T, "lab.one", BASE); v.wait(); time.sleep(2); p.app("lab.one", "type", text="4711"); time.sleep(1); all_ = []
for i, (a, b) in enumerate(((2, 3), (2, 3), (2, 14), (7, 3), (7, 14), (2, 3), (2, 14), (7, 3))):
    v.stop(); time.sleep(a); r = T.ask("POST", "/screen/off"); time.sleep(b); w = p.sh("dumpsys power | grep mWakefulness=").strip(); p.sh("logcat -c"); t = time.strftime("%H:%M:%S") + ".%03d" % (time.time() * 1000 % 1000)
    v = Video(T, "lab.one", BASE); v.wait(); all_.append(v.first or 99); time.sleep(1)
    x = str(T.ask("GET", "/probe", 120)[1]); m = re.search(r"\nLAB\n(.*?)\nLABEND", x, re.S)
    print("\n%d: left %d s, asleep %d s (%s), asked %s phone clock %s: first picture %.2f s %s" % (i, a, b, w, t, p.sh("date +%T.%3N").strip(), v.first or 99, v.head.get("x-caps")), flush=True)
    print("   " + "\n   ".join((m.group(1) if m else "?").splitlines()[-3:] + [l[:260] for l in x.splitlines() if " app lab" in l][-1:]))
    print("   " + "\n   ".join(l[6:190] for l in p.sh("logcat -d -v time | grep -E 'HELPER o|VirtualDisplayAdapter|DisplayPowerController|changed state|PowerGroup|SleepToken|Froze|freez|VRI-lab.one|Displayed|wake' | grep -v adbd | grep -v BrightnessEvent | tail -34").splitlines()), flush=True)
print("\nall:", ["%.2f" % f for f in all_]); m = [x for x in (re.search(r"code=(\S*)", l) for l in (p.clear(), p.app("lab.one", "read"), time.sleep(1), p.said("lab.one"))[-1]) if x]; print("code:", m[-1].group(1) if m else None, "crashes:", p.crashes())

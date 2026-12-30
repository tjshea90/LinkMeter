"""What helpers stay on the phone after an app was closed: one row per process, with its command, age and memory. left.py OLD.apk NEW.apk APPS"""
import re
import sys
import time

import phone
from tab import Ctl, Video

p = phone.make()


def left(when):
    l = [x for x in p.sh("ps -A -o PID,PPID,ELAPSED,ARGS | grep ShellMain | grep -v grep").splitlines() if "sh -c" not in x]
    print("== %s: %d helpers" % (when, len(l)))
    for x in l:
        pid = x.split()[0]
        m = re.search(r"TOTAL PSS:\s+(\d+)", p.sh("dumpsys meminfo %s" % pid))
        print("   ", x.strip()[:170], "| %s KB" % (m.group(1) if m else "?"))
    sys.stdout.flush()
    return [x.split()[0] for x in l]


for which, apk in (("old", sys.argv[1]), ("new", sys.argv[2])):
    p.sh("am force-stop com.tj.linkmeter")
    T = p.setup(apk, ["%s/lab-%s.apk" % (sys.argv[3], n) for n in ("one", "two")] if which == "old" else [])
    left(which + ", at the start")
    for panel, line in ((0, 0), (0, 1), (1, 0), (1, 1)):
        for i in range(2):
            v = Video(T, "lab.one", "&w=592&h=1024&dpi=170&br=3000000&fps=60&smart=1&fs=100&panel=%d&mo=2&kb=1&keep=600" % panel)
            c = Ctl(T) if line else None
            v.wait()
            if c:
                c.up()
            time.sleep(1); v.stop()
            if c:
                c.stop()
            T.ask("POST", "/screen/appclose?app=lab.one&end=1"); time.sleep(4)
        l = left("%s, panel %d, touch line %d, twice opened and closed" % (which, panel, line))
    time.sleep(90)
    l = left(which + ", 90 s later")
    for pid in l[:2]:
        print(p.sh("su 0 debuggerd -b %s 2>&1 | grep -E 'sysTid|#0[0-9]|^\"' | head -60; ls -l /proc/%s/fd 2>&1 | head -12" % (pid, pid)))
        p.sh("su 0 kill -3 %s" % pid); time.sleep(2)
        print(p.sh("logcat -d | grep -A40 -E '\"main\" prio' | tail -60"))
    p.sh("am force-stop com.tj.linkmeter"); time.sleep(5); left(which + ", LinkMeter ended")
print("crashes:", p.crashes())

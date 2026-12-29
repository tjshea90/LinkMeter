"""Whether the phone's own screen works as ever while an app waits: a touch, the home screen's app list, the icon. touch.py NEW.apk APPS"""
import re
import sys
import time

import phone
from tab import Video

p = phone.make()
T = p.setup(sys.argv[1], ["%s/lab-%s.apk" % (sys.argv[2], n) for n in ("one", "two")])
base = "&w=592&h=1024&dpi=170&br=3000000&fps=60&smart=1&fs=100&panel=0&mo=2&kb=1&keep=600"
print("size:", p.sh("wm size").strip())


def texts():
    x = p.sh("rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml 2>&1; cat /sdcard/u.xml")
    return re.findall(r'text="([^"]+)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x), x[:120]


def look(when):
    print("\n=== " + when, p.truth(), flush=True)
    p.sh("input keyevent 224; wm dismiss-keyguard"); time.sleep(1)
    p.sh("am start -W --display 0 -n lab.two/applab.Main"); time.sleep(1.5); p.clear(); a = time.time(); p.sh("input tap 200 600"); b = time.time(); time.sleep(1); print("  tap in an app on the phone: %.2f s" % (b - a), [l for l in p.said("lab.two") if "touch" in l][-2:])
    for how in ("input swipe 270 1000 270 300 150", "input swipe 270 1000 270 200 200", "input swipe 270 900 270 100 100"):
        p.sh("input keyevent 3"); time.sleep(2); a = time.time(); p.sh(how); b = time.time(); time.sleep(2); t, x = texts()
        print("  %s: %.2f s, %d texts, Lab One in it: %s %s" % (how, b - a, len(t), any(z[0] == "Lab One" for z in t), [z[0] for z in t][:14] if len(t) < 20 else ""), "" if t else x, flush=True)
        if any(z[0] == "Lab One" for z in t):
            break
    print("   ", re.findall(r"mCurrentFocus=.*|mFocusedApp=.*|mTopFocusedDisplayId=.*", p.sh("dumpsys window"))[:6], p.sh("dumpsys power | grep -E 'mWakefulness=|Display Group|wakefulness' | head -8").split("\n"))
    print("   ", [l.strip()[:160] for l in p.sh("dumpsys input | grep -iE 'FocusedDisplay|FocusedApplication|displayId=.*focus' | head -8").splitlines()])


look("nothing of LinkMeter")
v = Video(T, "lab.one", base); v.wait(); time.sleep(3)
look("an app is shown on the tablet")
v.stop(); time.sleep(4)
look("the app waits")
p.sh("input keyevent 3"); time.sleep(20)

T.ask("POST", "/screen/off"); time.sleep(6)

z = [q for q in texts()[0] if q[0] == "Lab One"]
if z:
    q = [int(i) for i in z[0][1:]]; p.sh("input tap %d %d" % ((q[0] + q[2]) // 2, (q[1] + q[3]) // 2)); time.sleep(3); print("tapped its icon:", p.truth())
T.ask("POST", "/screen/appclose?app=lab.one&end=1"); time.sleep(4)
look("closed again")
print("crashes:", p.crashes())
print("ShellMain processes left:\n" + p.sh("ps -A -o PID,PPID,ELAPSED,ARGS | grep ShellMain | grep -v grep | cut -c1-200"))
for i in range(3):
    v = Video(T, "lab.one", base); v.wait(); time.sleep(2); v.stop(); time.sleep(1); T.ask("POST", "/screen/appclose?app=lab.one&end=1"); time.sleep(6)
    print("after round %d:\n" % i + p.sh("ps -A -o PID,PPID,ELAPSED,ARGS | grep ShellMain | grep -v grep | cut -c1-200"))
print("dev null input:", p.sh("ls -l /proc/$(pgrep -f ShellMain | head -1)/fd 2>&1 | head -5"))

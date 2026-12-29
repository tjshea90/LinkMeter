"""Round 74, step 1: what the RELEASED LinkMeter does on a simulated Android 17 phone when an app is opened, switched and left. Nothing is judged, everything is written down.
PYTHONPATH=lab-src:check python3 -u check/causes.py SHELL.apk APPS_DIR"""
import sys
import time

import phone
from tab import Ctl, Video

p = phone.make()
T = p.setup(sys.argv[1], ["%s/lab-%s.apk" % (sys.argv[2], n) for n in ("one", "two", "slow", "hop")])
print(p.sh("getprop ro.build.version.release; getprop ro.build.fingerprint").strip())


def show(tag):
    print("  [%s] tasks on top per display: %s" % (tag, p.truth()))


def switch(pkg):
    p.clear()
    code, j, t = T.switch(pkg)
    print("SWITCH to %s: %d %s in %.2f s" % (pkg, code, j, t))
    show("at the answer")
    time.sleep(3)
    show("3 s later")
    print("  LinkMeter's words:", [l for l in str(T.ask("GET", "/probe", 120)[1]).splitlines() if "Run app switch" in l][:1])


print("\n=== the first app: picture and touch line at the same moment, as the tablet asks for them")
for i in range(3):
    v = Video(T, "lab.one")
    c = Ctl(T)
    v.wait()
    c.up()
    print("start %d: %s\n   touch line: up after %s, err %s" % (i, v.said(), c.took, c.err))
    if i == 0:
        print(p.dump())
        print(p.procs())
        show("lab.one")
        print("  apps:", p.said())
        print(p.sh("dumpsys display | grep -E 'mDisplayId|LinkMeter|mState=|mCommittedState' | head -40"))
    if i < 2:
        v.stop(); c.stop()
        time.sleep(1 if i == 0 else 8)
        print("  after the picture ended:", p.said("lab.one")[-6:])
print("\n=== switching")
for a in ("lab.two", "lab.one", "lab.slow", "lab.two", "com.android.settings", "lab.hop", "lab.one"):
    switch(a)
print(p.dump())
print("\n=== the app opens another app by itself (a link), then the user wants the first one, then the other")
p.app("lab.one", "other", app="lab.two"); time.sleep(3); show("lab.one opened lab.two")
switch("lab.one")
print("\n=== Back leaves the app: what is under it")
c.send("k 4"); time.sleep(3); show("after Back"); print(p.dump())
switch("lab.two")
print("\n=== an app that is open on the phone's own screen")
v.stop(); c.stop(); time.sleep(8)
print(p.sh("am force-stop lab.one; am force-stop lab.two; am start -W -n lab.two/applab.Main | tail -4"))
show("lab.two on the phone's own screen")
v = Video(T, "lab.one"); v.wait(); print(v.said()); show("lab.one asked for")
switch("lab.two")
v.stop(); time.sleep(8)
print(p.sh("am start -W -n lab.one/applab.Main | tail -4")); show("lab.one on the phone's own screen")
v = Video(T, "lab.one"); v.wait(); print("the app that is open on the phone is asked for first:", v.said()); show("lab.one asked for")
print("\n=== the picture is lost and asked for again at once (a Wi-Fi drop): is the app's screen still there?")
p.app("lab.one", "type", text="4711"); time.sleep(1); p.clear()
v.stop(); v = Video(T, "lab.one"); v.wait(); print(v.said()); p.app("lab.one", "read"); time.sleep(1); print("\n".join(p.said()))
print("\n=== phone asleep and dark, then an app is asked for with the touch line")
v.stop(); time.sleep(8); p.sh("input keyevent 223"); time.sleep(4)
v = Video(T, "lab.one"); c = Ctl(T); v.wait(); c.up(); print(v.said(), "\n   touch line: up after", c.took, c.err)
v.stop(); c.stop()
print("crashes:", p.crashes())

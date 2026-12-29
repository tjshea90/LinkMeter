"""Round 74: the new LinkMeter on a simulated Android 17 phone: an app that waits, switches, the touch line. Each line is judged.
PYTHONPATH=lab-src:check python3 -u check/hold.py SHELL.apk APPS_DIR PART"""
import random
import re
import sys
import threading
import time

import phone
from tab import Ctl, Video

PART = sys.argv[3]
p = phone.make()
T = p.setup(sys.argv[1], ["%s/lab-%s.apk" % (sys.argv[2], n) for n in ("one", "two", "slow", "hop")])
BASE = "&w=592&h=1024&dpi=170&br=3000000&fps=60&smart=1&fs=130&panel=1&mo=2&kb=1&dens=1"
bad = []
n = [0]


def ok(c, what, more=""):
    n[0] += 1
    print(("ok   " if c else "FAIL ") + what + ("  | " + str(more) if more != "" else ""), flush=True)
    if not c:
        bad.append(what)
    return c


def video(app="lab.one", keep=600, extra=BASE, kind="app"):
    return Video(T, app, extra + ("&keep=%d" % keep if keep else ""), kind)


def caps(v):
    return v.head.get("x-caps", "").split(",")


def display(pkg="lab.one"):
    """The display (not the phone's own) that has this app in front, or None."""
    for d, a in p.truth().items():
        if d != 0 and a.startswith(pkg + "/"):
            return d
    return None


def helpers():
    return [l for l in p.sh("ps -A -o PID,ARGS | grep 'ShellMain stream' | grep -v grep | grep -v 'sh -c'").splitlines() if l.strip()]


def displays():
    """The displays LinkMeter made that exist now."""
    return re.findall(r"DisplayDeviceInfo\{\"LinkMeter[^\"]*\"", p.sh("dumpsys display"))


def quiet(what, wait=3):
    """Nothing of an app that waited is left."""
    end = time.time() + wait
    while time.time() < end and (helpers() or displays()):
        time.sleep(0.4)
    ok(not helpers(), what + ": no helper runs", helpers() or "")
    ok(not displays(), what + ": no display is left", displays() or "")
    a = p.sh("dumpsys alarm | grep -c 'linkmeter:waiting-app' | head -1").strip()
    pend = [l for l in p.sh("dumpsys alarm | grep 'linkmeter:waiting-app'").splitlines() if "tag=" in l and "when" in l]
    ok(not pend, what + ": no alarm is left", pend or "")


def read(pkg="lab.one"):
    p.clear()
    p.app(pkg, "read")
    time.sleep(0.7)
    m = [re.search(r"#(\d+) code=(\S*) ticks=(\d+)", l) for l in p.said(pkg)]
    m = [x for x in m if x]
    return (int(m[-1].group(1)), m[-1].group(2), int(m[-1].group(3))) if m else None


def fresh():
    T.ask("POST", "/screen/appclose?app=lab.one&end=1"); T.ask("POST", "/screen/appclose?app=lab.two&end=1")
    time.sleep(1.5)
    p.clear()


def wakelocks():
    return [l.strip() for l in p.sh("dumpsys power | sed -n '/Wake Locks: size/,/^$/p' | grep -i linkmeter").splitlines()]


def cpu(pid):
    f = p.sh("cat /proc/%s/stat" % pid).rsplit(")", 1)
    return sum(int(x) for x in f[1].split()[11:13]) if len(f) > 1 else -1


def icon(name):
    for n in range(16):  # this home screen often takes a made swipe for nothing, with or without LinkMeter (touch.py)
        if n % 2 == 0:
            p.sh("input keyevent 3"); time.sleep(1.5); p.sh("input swipe 270 1000 270 200 %d" % (120 + 25 * n)); time.sleep(2.5)
        x = p.sh("rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml > /dev/null 2>&1; cat /sdcard/u.xml")
        m = re.search(r'text="%s"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"' % name, x)
        if m:
            a = [int(z) for z in m.groups()]; p.sh("input tap %d %d" % ((a[0] + a[2]) // 2, (a[1] + a[3]) // 2)); return True
        p.sh("input swipe 270 900 270 400 300"); time.sleep(1.5)
    print("     no icon:", re.findall(r'text="([^"]+)"', x)[:30]); return False


def reach(c, when):
    p.clear(); c.send("d 300 100"); time.sleep(0.05); c.send("u 300 100"); time.sleep(1.2); s = p.said("lab.one")
    ok(any("touch 0 at 300 100" in l for l in s) and any("touch 1 at 300 100" in l for l in s), "a touch reaches it, " + when, s[-4:])
    p.clear(); c.send("k 61"); time.sleep(1.2); s = p.said("lab.one"); print("     Tab:", s[-3:])
    p.clear(); p.app("lab.one", "read"); time.sleep(0.7); m = [re.search(r"code=(\S*) .* at (\d+) (\d+)", l) for l in p.said("lab.one")]; m = [x for x in m if x]
    a = m[-1].groups(); c.send("d %s %s" % a[1:]); time.sleep(0.05); c.send("u %s %s" % a[1:]); time.sleep(2); c.send("t " + "".join("%04x" % ord(z) for z in "9z")); time.sleep(1.5); r = read()
    ok(r and sorted(r[1]) == sorted(a[0] + "9z"), "typing on the tablet reaches the code field, " + when, (a[0], r))


def basic():
    print("\n=== an app waits and is shown again as it was")
    font = p.sh("settings get system font_scale").strip()
    v = video(); c = Ctl(T)
    ok(v.wait(), "the app shows", v.said())
    ok("hold" in caps(v) and "kept" not in caps(v), "the phone says it can keep an app, and that this one is new", caps(v))
    ok(c.up(), "touch line", c.err)
    time.sleep(2)
    p.app("lab.one", "type", text="4711"); p.app("lab.one", "fast"); time.sleep(1.5)
    reach(c, "before")
    d = display(); was = read()
    ok(d and was and "4711" in was[1] and was[2] > 20, "code typed, the app moves", (d, was))
    p.clear(); v.stop(); c.stop(); time.sleep(2.5)
    said = p.said("lab.one")
    ok(display() == d, "its display is still there", p.truth())
    ok(len(helpers()) == 1, "one helper", helpers())
    ok(any("stopped" in l for l in said) and not any("destroyed" in l for l in said), "Android stopped the app, nothing destroyed it", said)
    ok(not p.crashes(), "no crash", p.crashes())
    time.sleep(6.5)
    ok(p.sh("settings get system font_scale").strip() == font, "the phone's text size is back", font)
    said = p.said("lab.one")
    ok(not any("created" in l or "destroyed" in l for l in said), "putting the settings back did not start the app's screen again", said[-6:])
    pid = helpers()[0].split()[0]
    app = p.sh("pidof lab.one").strip()
    a, b, t1 = cpu(pid), cpu(app), read()
    time.sleep(15)
    a2, b2, t2 = cpu(pid), cpu(app), read()
    ok(a2 - a <= 3, "the helper uses no processor time while it waits (1/100 s in 15 s)", a2 - a)
    print("     the app itself: %s hundredths, ticks %s -> %s" % (b2 - b, t1, t2))
    ok(not wakelocks(), "no wake lock while it waits", wakelocks())
    f = re.findall(r"mTopFocusedDisplayId=(\d+)", p.sh("dumpsys window")); z = time.time(); p.sh("input keyevent 0"); z = time.time() - z
    ok(z < 3, "a key pressed on the phone while it waits is not held up", ("%.1f s" % z, "display in use", f[:1]))
    print("     helper memory:", p.sh("dumpsys meminfo %s | grep -E 'TOTAL PSS|TOTAL:'" % pid).strip()[:120])
    print("     what the phone says it holds:", re.findall(r"an app waits[^;\"]*", str(T.ask("GET", "/status")[1]))[:1], [l for l in str(T.ask("GET", "/probe", 120)[1]).splitlines() if "waits" in l][:3])
    p.clear(); v = video(); c = Ctl(T)
    ok(v.wait(), "asked for again: it shows", v.said())
    ok("kept" in caps(v), "the phone says it is the app that waited", caps(v))
    time.sleep(1.5); now = read()
    ok(display() == d and now and now[:2] == was[:2], "same display, same screen, the code still typed", (display(), now))
    pics = v.pics; time.sleep(2)
    ok(v.pics - pics > 30, "the picture moves", v.pics - pics)
    ok(c.up(), "touch line again", c.err)
    reach(c, "after it waited")
    p.clear(); c.send("k 4"); time.sleep(0.6); c.send("k 4"); time.sleep(2.5); s = p.said()
    ok(any("destroyed, finishing true" in l or "paused" in l for l in s), "Back leaves the app", (s[-5:], p.truth()))
    c.stop(); v.stop(); time.sleep(3)

    print("\n=== Close app ends it, shown or waiting")
    fresh(); v = video(); v.wait(); time.sleep(1)
    v.stop(); code, j, t = T.ask("POST", "/screen/appclose?app=lab.one&end=1")
    ok(code == 200 and j.get("ok"), "Close app right after the picture ended", (code, j, "%.2f s" % t)); quiet("closed")
    ok(not p.sh("pidof lab.one").strip(), "the app itself is closed")
    v = video(); v.wait(); v.stop(); time.sleep(4); ok(display() is not None, "waiting")
    T.ask("POST", "/screen/appclose?app=lab.one&end=1"); quiet("closed while it waited")
    for i in range(8):
        v = video(); v.wait(); time.sleep(random.random())
        th = threading.Thread(target=v.stop); r = random.random() * 0.3
        th.start(); time.sleep(r); T.ask("POST", "/screen/appclose?app=lab.one&end=1"); th.join(); time.sleep(3)
        if helpers() or displays():
            ok(False, "race %d (%.2f s): something was left waiting" % (i, r), (helpers(), displays()))
    quiet("8 closes at the same moment as the picture's end")
    v = video(); v.wait(); time.sleep(1); T.switch("lab.two"); v.stop(); time.sleep(3)
    ok(display("lab.two") is not None, "two apps wait on one display", p.truth())
    T.ask("POST", "/screen/appclose?app=lab.one"); time.sleep(2)
    ok(display("lab.two") is not None, "closing the one behind from the list leaves the one in front", p.truth())
    T.ask("POST", "/screen/appclose?app=lab.two"); quiet("closing the waiting one from the list")


def over():
    print("\n=== nobody comes back")
    fresh(); v = video(keep=20); v.wait(); time.sleep(1); p.app("lab.one", "type", text="1"); time.sleep(0.5); p.clear(); v.stop(); t = time.time()
    time.sleep(12); ok(display() is not None, "12 s: still there")
    while time.time() - t < 40 and helpers():
        time.sleep(0.5)
    took = time.time() - t
    ok(19 <= took <= 24, "20 s were asked for: closed after %.1f s" % took)
    time.sleep(1.5); quiet("time over")
    b = time.time()
    here = lambda: "lab.one" in p.sh("dumpsys activity activities | grep -E 'Hist |ResumedActivity'")
    while time.time() - b < 25 and here():
        time.sleep(0.5)
    ok(not here(), "the app's screen was closed", # by Android's own list: an app frozen in the background hears of it later
       ("%.1f s later" % (time.time() - b), p.said("lab.one")[-3:], p.sh("dumpsys activity activities | grep -E 'lab.one|Display #' | cut -c1-160 | head -12")))
    ok(p.sh("pidof lab.one").strip() != "", "the app was not force-stopped (a messaging app still gets its messages)")
    v = video(); ok(v.wait(), "asked for after that: opened anew", v.said()); ok("kept" not in caps(v), "and the phone says so", caps(v)); time.sleep(1)
    r = read(); ok(r and r[1] == "", "a new screen", r)

    print("\n=== the phone sleeps meanwhile")
    v.stop(); time.sleep(2); fresh(); v = video(keep=25); v.wait(); time.sleep(1); p.app("lab.one", "type", text="77"); time.sleep(0.5); v.stop(); time.sleep(2)
    T.ask("POST", "/screen/off"); time.sleep(2.5)
    print("     ", re.sub(r"\s+", " ", p.sh("dumpsys power | grep -E 'mWakefulness=|Display Power: state|mHoldingDisplaySuspendBlocker|mHoldingWakeLockSuspendBlocker'")))
    ok("Awake" not in p.sh("dumpsys power | grep mWakefulness="), "the phone is asleep")
    ok(display() is not None, "the app still waits", p.truth())
    v = video(keep=25); ok(v.wait(), "asked for on the sleeping phone: it shows", v.said()); ok((v.first or 99) < 4, "and quickly", v.first); ok("kept" in caps(v), "as it was", caps(v)); time.sleep(1); r = read(); ok(r and r[1] == "77", "with its code", r)
    v.stop(); time.sleep(2); T.ask("POST", "/screen/off"); time.sleep(32)
    ok("Awake" not in p.sh("dumpsys power | grep mWakefulness="), "the time over does not light the phone up", p.sh("dumpsys power | grep mWakefulness=").strip()); quiet("time over on a sleeping phone")
    p.sh("input keyevent 224; wm dismiss-keyguard")

    print("\n=== LinkMeter or its helper dies on the phone while an app waits")
    fresh(); v = video(); v.wait(); time.sleep(1); v.stop(); time.sleep(3); ok(len(helpers()) == 1, "waits")
    p.sh("kill -9 $(pidof com.tj.linkmeter)"); time.sleep(4); quiet("LinkMeter killed")
    p.go(); v = video(); ok(v.wait(), "LinkMeter back: the app opens", v.said()); time.sleep(1)
    v.stop(); time.sleep(3); p.sh("kill -9 " + helpers()[0].split()[0]); time.sleep(1)
    v = video(); ok(v.wait(), "its helper killed while it waited: the app opens anew", v.said()); ok("kept" not in caps(v), "and says so", caps(v)); ok(len(helpers()) == 1, "one helper", helpers())
    v.stop(); time.sleep(3)
    p.sh("am force-stop lab.one"); time.sleep(1); v = video(); ok(v.wait(), "the app itself was stopped while it waited: it opens on the display that waited", v.said()); ok("kept" not in caps(v), "and says it is new", caps(v))
    v.stop(); time.sleep(3)
    print("\n=== the phone's service is stopped while an app waits")
    p.sh("am stopservice -n com.tj.linkmeter/.SenderService"); time.sleep(3); quiet("service stopped"); p.go()
    ok(not p.crashes(), "no crash", p.crashes())


def mixed():
    print("\n=== the link drops: the tablet asks again before the phone has noticed")
    fresh(); v = video(); v.wait(); time.sleep(1); p.app("lab.one", "type", text="5150"); time.sleep(0.5); w = read()
    for i in range(3):
        v2 = video(); ok(v2.wait(), "asked again", v2.said()); time.sleep(0.7); ok("kept" in caps(v2) and v.ended is not None, "the old one ended, the app stayed", caps(v2)); v = v2
    r = read(); ok(r and w and r[:2] == w[:2], "same screen, same code after three drops", (w, r)); ok(len(helpers()) == 1 and len(displays()) == 1, "one helper, one display", (helpers(), displays()))
    for seed in (74, 75, 76, 77):
        print("\n=== left and back again and again, quickly (%d)" % seed)
        random.seed(seed); trail = []
        for i in range(14):
            t = random.choice([0.05, 0.2, 0.5, 0.9, 1.4, 2.2]); g = random.choice([0, 0.05, 0.3, 1.0])
            time.sleep(t); v.stop(); time.sleep(g); trail.append("%.2f/%.2f %s%s" % (t, g, v.code, " kept" if "kept" in caps(v) else "")); v = video()
        ok(v.wait(), "the last one shows", v.said()); time.sleep(1.5)
        r = read(); good = ok(r and r[:2] == w[:2], "still the same screen and code", r); ok(len(helpers()) == 1 and len(displays()) == 1, "one helper, one display", (helpers(), displays()))
        j = T.ask("GET", "/status")[1]; print("     journal:", [x for x in str(j.get("hlog") if isinstance(j, dict) else j)[:1500].splitlines() if "wait" in x or "app" in x][-8:])
        if not good:
            print("     ", trail); print("     ", [l for l in str(T.ask("GET", "/probe", 120)[1]).splitlines() if " app lab" in l][-16:]); w = r

    print("\n=== the tablet turned, another size, an older tablet")
    turned = BASE.replace("w=592&h=1024", "w=1024&h=592")
    v.stop(); time.sleep(1); v = video(extra=turned); ok(v.wait() and "kept" in caps(v), "turned: the app as it was", v.said()); ok(v.head.get("x-video") == "592x1024", "its display is not turned", v.head.get("x-video")); time.sleep(1); r = read(); ok(r and r[:2] == w[:2], "same screen", r)
    v.stop(); time.sleep(1); v = video(extra=BASE.replace("dpi=170", "dpi=120")); ok(v.wait() and "kept" not in caps(v), "another app size: opened anew", v.said()); time.sleep(1.5); ok(len(helpers()) == 1 and len(displays()) == 1, "one helper, one display", (helpers(), displays()))
    v.stop(); time.sleep(1); v = video(keep=0); ok(v.wait(), "an older tablet (it never asks to keep)", v.said()); time.sleep(1); p.clear(); v.stop(); quiet("an older tablet left"); ok(any("destroyed" in l for l in p.said("lab.one")), "as before this round")

    print("\n=== another app while one waits")
    v = video(); v.wait(); time.sleep(1); v.stop(); time.sleep(2.5); v = video("lab.two"); ok(v.wait(), "another app is opened from the list", v.said()); ok("kept" not in caps(v), "it is new"); time.sleep(1.5); ok(len(helpers()) == 1 and len(displays()) == 1, "the waiting one is gone", (helpers(), displays(), p.truth()))
    v.stop(); time.sleep(2.5); ok(display("lab.two") is not None, "it waits now")
    p.clear(); s = video("lab.one", 0, "&w=592&br=3000000&eng=0&smart=0", "launch"); s.wait(25); time.sleep(1)
    print("     an app on the phone's own screen:", s.said()); ok(not displays() and not helpers(), "an app that stays on the phone's own screen: no display of ours is left", (displays(), helpers()))
    ok(p.truth().get(0, "").startswith("lab.one"), "it is on the phone's own screen", p.truth()); s.stop(); time.sleep(1); p.sh("input keyevent 3"); time.sleep(6)

    print("\n=== the waiting app is opened on the phone itself meanwhile: by its icon, then as another app would")
    for how in ("icon", "intent"):
        fresh(); v = video(); v.wait(); time.sleep(1); p.app("lab.one", "type", text="88"); time.sleep(0.5); w = read(); v.stop(); time.sleep(3)
        p.sh("input keyevent 224; wm dismiss-keyguard; input keyevent 3"); time.sleep(1.5)
        if how == "icon":
            ok(icon("Lab One"), "tapped its icon")
        else:
            p.sh("am start -W --display 0 -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10200000 -n lab.one/applab.Main")
        time.sleep(2); top = p.truth(); ok(top.get(0, "").startswith("lab.one/"), "it opens on the phone's own screen", top); r = read(); ok(r, "and answers there", (w, r))
        v = video(); ok(v.wait(), "then the tablet comes back", v.said()); time.sleep(2); ok(display() is not None, "it is shown on the tablet", p.truth()); print("     ", caps(v), w, read())
        v.stop(); time.sleep(2)

    print("\n=== a phone with a screen lock, no PIN saved in LinkMeter")
    fresh(); v = video(); v.wait(); time.sleep(1); p.app("lab.one", "type", text="99"); time.sleep(0.5); v.stop(); time.sleep(2)
    p.sh("locksettings set-pin 1234; input keyevent 223"); time.sleep(4)
    v = video(); shows = v.wait(40); print("     locked:", v.said()); time.sleep(1)
    if shows:
        ok("kept" in caps(v), "the locked phone shows the app that waited", caps(v)); v.stop(); time.sleep(2)
    else:
        ok("waits" in v.err, "said as it is", v.err)
    ok(display() is not None and len(helpers()) == 1, "the app still waits", (p.truth(), helpers()))
    p.sh("input keyevent 224; sleep 1; wm dismiss-keyguard; sleep 1; input text 1234; input keyevent 66"); time.sleep(2); p.sh("locksettings clear --old 1234"); time.sleep(1)
    v = video(); ok(v.wait() and "kept" in caps(v), "unlocked: as it was", v.said()); time.sleep(1); r = read(); ok(r and r[1] == "99", "with its code", r)
    v.stop(); fresh(); quiet("closed")
    ok(not p.crashes(), "no crash", p.crashes())
    anr = [l[:160] for l in p.sh("logcat -d -b events -s am_anr").splitlines() if "am_anr" in l and ("lab." in l or "linkmeter" in l)]; ok(not anr, "nothing hung", anr)


def switches():
    print("\n=== switching")
    v = video(); c = Ctl(T); v.wait(); c.up(); time.sleep(1); worst = 0
    for a in ("lab.two", "lab.one", "lab.slow", "lab.two", "com.android.settings", "lab.one", "lab.two", "lab.one"):
        code, j, t = T.switch(a); worst = max(worst, t); ok(code == 200 and j.get("ok"), "switch to " + a, "%s in %.2f s" % (j, t)); time.sleep(1.2)
        ok(display(a) is not None, a + " is in front", p.truth())
        code, j, t = T.ask("GET", "/screen/top"); ok(j.get("top") == a or (a == "lab.slow" and j.get("top") == ""), "and the phone says so", "%s in %.2f s" % (j, t))
    T.switch("lab.one"); time.sleep(1)
    p.app("lab.one", "other", app="lab.two"); time.sleep(2.5)
    code, j, t = T.ask("GET", "/screen/top"); ok(j.get("top") == "lab.two", "an app opened another one by itself: the phone says which is in front", j)
    code, j, t = T.switch("lab.one"); ok(j.get("ok"), "back to the first", (j, t)); time.sleep(1); ok(display("lab.one") is not None, "it is in front", p.truth())
    p.app("lab.one", "second"); time.sleep(1.5); ok(T.ask("GET", "/screen/top")[1].get("top") == "lab.one", "its own second screen is still that app")
    code, j, t = T.switch("lab.hop"); ok(j.get("ok"), "an app that opens another app's screen at once", (j, t)); time.sleep(1.5); print("     ", p.truth(), T.ask("GET", "/screen/top")[1])
    p.app("lab.one", "finish"); c.send("k 4"); time.sleep(2.5); print("     after Back and an end:", p.truth(), T.ask("GET", "/screen/top")[1])
    code, j, t = T.switch("com.not.there"); ok("err" in j, "an app that is not there: a true error stays", j)
    print("\n=== an app open on the phone's own screen comes over")
    v.stop(); c.stop(); fresh(); time.sleep(6)
    p.sh("am start -W -n lab.two/applab.Main"); time.sleep(1); v = video(); v.wait(); time.sleep(1); code, j, t = T.switch("lab.two"); ok(j.get("ok"), "switch to it", (j, "%.2f s" % t)); ok(display("lab.two") is not None, "it came over", p.truth())
    ok(T.ask("GET", "/screen/apps")[0] == 200, "list of apps"); v.stop(); time.sleep(3)
    print("\n=== the touch line and the picture asked for at the same moment, the phone asleep")
    for i in range(3):
        fresh(); T.ask("POST", "/screen/off"); time.sleep(5); v = video(); c = Ctl(T); ok(v.wait(), "picture", v.said()); ok(c.up(), "touch line up", "%s s %s" % (c.took, c.err)); v.stop(); c.stop(); time.sleep(1)
    print("\n=== the screen itself (Screen tab), as before")
    for eng in (0, 1):
        s = Video(T, "0", "&w=592&br=3000000&fps=30&eng=%d&smart=1&keep=600" % eng, "x"); p.sh("input swipe 500 1500 500 500 300; input swipe 500 500 500 1500 300"); ok(s.wait(20), "engine %d" % eng, s.said()); ok("hold" not in caps(s), "never waits"); time.sleep(1); s.stop(); time.sleep(3)
    fresh(); quiet("all closed"); ok(not p.crashes(), "no crash", p.crashes())


{"basic": basic, "over": over, "mixed": mixed, "switches": switches}[PART]()
print("\n%s: %d checks, %d failed" % (PART, n[0], len(bad)))
for b in bad:
    print("  FAILED:", b)
print("LinkMeter's own notes:\n" + p.sh("logcat -d -v time | grep -iE 'linkmeter' | grep -vE 'ActivityTaskManager|WindowManager|applab' | tail -40"))
sys.exit(1 if bad else 0)

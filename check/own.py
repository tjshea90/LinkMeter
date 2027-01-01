"""Round 77, one simulated phone (Android 17), a tablet played by this script: apps that stay on the phone's own screen, opened by hand while the phone's screen is shared.
own.py OLD.apk NEW.apk APPS PART"""
import re
import sys
import threading
import time

import phone
from tab import Ctl, Video

OLD, NEW, APPS, PART = sys.argv[1:5]
ALL = ("one", "two", "kalshi", "polymarket", "prophetxsweepstake", "novig", "brand", "prophet")
bad, n = [], [0]
RW = "&rw=novig%2C%20polymarket%2C%20prophetx%2C%20kalshi%2C%20draft%20kings"
OPENED, LEFT = "An app that stays on the phone's own screen was opened.", "The app that stays on the phone's own screen was left."


def ok(c, what, more=""):
    n[0] += 1
    print(("ok   " if c else "FAIL ") + what + ("  | " + str(more) if more != "" else ""), flush=True)
    if not c:
        bad.append(what)
    return c


p = phone.make()
T = p.setup(OLD if PART in ("cost", "launched", "pilesold") else NEW, ["%s/lab-%s.apk" % (APPS, x) for x in ALL])


def mirror(extra=RW):
    return V(extra)


class V(Video):
    def __init__(self, extra):
        self.extra = extra
        super().__init__(T, "", "", kind="app")

    def start(self):
        self.target = "/screen/video?w=720&br=3000000&fps=60&eng=1&smart=1&hold=1" + self.extra
        super().start()


def ours():
    """LinkMeter's displays that Android lists now."""
    return [l.strip()[:150] for l in p.sh("dumpsys display | grep -E 'DisplayDeviceInfo.\"LinkMeter'").splitlines() if l.strip()]


def procs(what):
    return [l.strip()[:160] for l in p.sh("ps -A -o PID,ARGS | grep -E '%s' | grep -v grep | grep -v 'sh -c'" % what).splitlines() if l.strip()]


def engine(v):
    return v.head.get("x-engine", "")


def hand(pkg):
    """Opened as a finger on its icon does."""
    p.sh("am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10200000 -n lab.%s/applab.Main > /dev/null" % pkg)


def home():
    p.sh("input keyevent 3"); time.sleep(1)


def over(v, secs):
    end = time.time() + secs
    while time.time() < end and v.ended is None:
        time.sleep(0.02)
    return v.ended is not None


def log():
    return [l for l in p.sh("logcat -d -v time -s applab:I DisplayManagerService:I").splitlines() if "LinkMeter" in l or "applab" in l]


def secs_of(l):
    m = re.match(r"\S+ (\d+):(\d+):([\d.]+) ", l)
    return int(m.group(1)) * 3600 + int(m.group(2)) * 60 + float(m.group(3)) if m else 0


def opened(pkg, how):
    """The phone's screen is shared by the usual engine; the app is opened by hand."""
    home(); v = mirror(); ok(v.wait(), "%s: the phone's screen is shared" % how, v.said()); ok(engine(v).startswith("built-in"), "%s: by the usual engine" % how, engine(v)); ok(ours(), "%s: with its mirror display" % how, ours()[:1])
    time.sleep(1); p.clear(); a = time.time(); hand(pkg); ok(over(v, 6), "%s: the video ends" % how, v.said()); took = time.time() - a; ok(v.err == OPENED, "%s: and says why" % how, v.err)
    w = mirror(); ok(w.wait(15), "%s: the tablet asks again and sees it" % how, w.said()); print("     from the tap to the new picture: %.2f s (the old video ended after %.2f s, the new one's first picture took %.2f s)" % (time.time() - a, took, w.first or 99))
    ok("own screen is in front" in engine(w), "%s: by the plain recorder" % how, engine(w)); ok(not ours(), "%s: no display of LinkMeter's" % how, ours()); ok(p.truth().get(0, "").startswith("lab.%s/" % pkg), "%s: on the phone's own screen" % how, p.truth())
    l = log(); gone = [secs_of(x) for x in l if "removed" in x.lower() and "LinkMeter" in x]; starts = [(secs_of(x), x.split("): ")[1]) for x in l if "App starts" in x]
    if starts:
        ok("LinkMeter" not in starts[0][1], "%s: the app finds no display of LinkMeter's when it starts" % how, starts[0][1]); print("     display removed at", gone, "the app's process began at", starts[0][0])
    else:
        print("     it was running already;", [x.split("): ")[1] for x in l if "applab" in x][:6], gone)
    return w


def left(w, how):
    a = time.time(); home(); ok(over(w, 42), "%s left: the video ends" % how, w.said()); ok(w.err == LEFT, "%s left: and says why" % how, w.err) or print("     " + "\n     ".join(l[:300] for l in p.sh("logcat -d -v time -s lmfront:I | tail -25").splitlines())); t = time.time() - a; ok(29 < t < 40, "%s left: half a minute later" % how, "%.1f s" % t)
    v = mirror(); ok(v.wait(15), "%s left: shared again" % how, v.said()); ok(engine(v).startswith("built-in"), "%s left: by the usual engine" % how, engine(v)); v.stop(); time.sleep(1.5); ok(not procs("own-watch|ShellMain stream|screenrecord"), "%s left: nothing of it still runs" % how, procs("own-watch|ShellMain stream|screenrecord"))


def basic():
    for pkg in ("kalshi", "polymarket", "prophetxsweepstake", "novig", "brand"):
        print("\n=== lab.%s, started cold" % pkg); p.sh("am force-stop lab." + pkg); left(opened(pkg, pkg), pkg)
    print("\n=== again, still running behind"); left(opened("kalshi", "kalshi again"), "kalshi again")
    print("\n=== other apps change nothing")
    home(); v = mirror(); v.wait()
    for pkg in ("one", "prophet", "two"):
        hand(pkg); time.sleep(2)
    hand("one"); time.sleep(3); ok(v.ended is None and engine(v).startswith("built-in"), "lab.one, lab.prophet and lab.two: the same video goes on", v.said()); v.stop()
    print("\n=== in front already when the sharing begins")
    time.sleep(11); hand("kalshi"); time.sleep(2); p.clear(); v = mirror(); ok(v.wait(15), "it shows", v.said()); ok("own screen is in front" in engine(v), "by the plain recorder at once", engine(v)); ok(not [x for x in log() if "LinkMeter" in x and "DisplayManager" in x], "no display was made for a moment", log()[:4]); print("     first picture after %.2f s" % (v.first or 99))
    time.sleep(4); print("\n=== a look at another app, as for a sign-in code"); hand("one"); time.sleep(20); hand("kalshi"); time.sleep(20); ok(v.ended is None and not ours(), "20 s in another app: the same video goes on, no display", v.said()); ok(procs("own-watch"), "and it is watched", procs("own-watch"))
    print("\n=== the link drops, the app still open"); v.stop(); time.sleep(3); ok(not procs("own-watch|screenrecord"), "nothing runs for nobody", procs("own-watch|screenrecord")); v = mirror(); ok(v.wait(), "back"); ok("own screen is in front" in engine(v), "the recorder at once", engine(v)); print("     first picture after %.2f s" % (v.first or 99)); v.stop()
    print("\n=== left while nobody looked"); home(); time.sleep(1); v = mirror(); v.wait(); print("     begins with:", engine(v)); ok(over(v, 42) and v.err == LEFT if "own screen" in engine(v) else True, "it changes back by itself", v.said()); v.stop(); v = mirror(); v.wait(); ok(engine(v).startswith("built-in"), "the usual engine", engine(v)); v.stop()
    print("\n=== an older tablet (it sends no words)"); home(); v = mirror(""); v.wait(); hand("kalshi"); ok(over(v, 6) and v.err == OPENED, "the four count all the same", v.said()); home(); time.sleep(11); v = mirror(""); v.wait(); hand("brand"); time.sleep(4); ok(v.ended is None, "its own words are not known: nothing changes", v.said()); v.stop()
    print("\n=== H.265 asked for"); home(); v = mirror(RW + "&codec=hevc"); v.wait(20); print("     ", v.said()); hand("polymarket"); ok(over(v, 6) and v.err == OPENED, "the same", v.said()); v = mirror(RW + "&codec=hevc"); ok(v.wait(15) and v.head.get("x-codec") == "avc" and not ours(), "the recorder's H.264", v.said()); v.stop(); home(); time.sleep(11)
    hand("kalshi"); time.sleep(1); v = mirror(RW + "&codec=hevc"); ok(v.wait(20) and "own screen is in front" in engine(v) and not ours(), "in front at the start, H.265 asked for", v.said()); v.stop(); home(); time.sleep(11)
    print("\n=== the panel option (experimental) is on"); v = mirror(RW + "&panel=1"); v.wait(); time.sleep(2); hand("kalshi"); over(v, 6); v = mirror(RW + "&panel=1"); v.wait(15); time.sleep(3); print("     ", T.ask("GET", "/screen/appdark")[1]); ok(not procs("panel-hold"), "the phone's panel is not switched off for it", procs("panel-hold")); v.stop(); home()


def more():
    print("\n=== behind the lock screen"); hand("kalshi"); time.sleep(1); p.sh("locksettings set-pin 1111; input keyevent 223"); time.sleep(3); p.sh("input keyevent 224"); time.sleep(2); print("     locked:", T.state()[1]); v = mirror(); v.wait(15); print("     ", v.said()); ok("own screen is in front" in engine(v) and not ours(), "Kalshi behind the lock screen counts as in front", engine(v)); p.sh("input keyevent 82; input text 1111; input keyevent 66"); time.sleep(8); ok(p.truth().get(0, "").startswith("lab.kalshi/") and v.ended is None and not ours(), "unlocked: the same video goes on", (p.truth(), v.said())); v.stop(); p.sh("locksettings clear --old 1111"); home(); time.sleep(11)
    print("\n=== home behind the lock screen, then the app"); p.sh("locksettings set-pin 1111; input keyevent 223"); time.sleep(3); p.sh("input keyevent 224"); time.sleep(2); v = mirror(); v.wait(15); print("     ", engine(v)); p.sh("input keyevent 82; input text 1111; input keyevent 66"); time.sleep(3); hand("kalshi"); ok(over(v, 6) and v.err == OPENED, "found after the unlocking too", v.said()); p.sh("locksettings clear --old 1111"); home(); time.sleep(11)
    print("\n=== an app of Run app waits on a display of its own"); v = Video(T, "lab.one", "&w=592&h=1024&dpi=170&br=3000000&fps=60&smart=1&keep=600&panel=1"); ok(v.wait(), "lab.one is shown by Run app", v.said()); time.sleep(6); print("     the panel:", procs("panel-hold"), T.ask("GET", "/screen/appdark")[1]); v.stop(); time.sleep(4); ok(len(ours()) == 1, "it waits", ours()); m = mirror(); m.wait(); hand("kalshi"); ok(over(m, 6) and m.err == OPENED, "Kalshi is opened by hand"); m = mirror(); m.wait(15); time.sleep(3); ok(not ours(), "no display of LinkMeter's is left, the waiting one neither", ours()); ok(not procs("panel-hold"), "the phone's panel, switched off by Run app, is on for Kalshi", (procs("panel-hold"), T.ask("GET", "/screen/appdark")[1])); m.stop(); home(); time.sleep(11)
    print("\n=== Run app itself"); v = Video(T, "lab.kalshi", "&w=720&br=3000000&eng=0&smart=0", kind="launch"); ok(v.wait(), "Kalshi from Run app", v.said()); ok(not ours() and p.truth().get(0, "").startswith("lab.kalshi/"), "on the phone's own screen, no display", (ours(), p.truth())); ok(T.switch("lab.two")[1] == {"err": "No app is being shown on the tablet now."}, "no switch there"); v.stop(); home()
    v = Video(T, "lab.one"); v.wait(); time.sleep(1); ok(v.ended is None and ours(), "lab.one from Run app: a display of its own, as ever", v.said())
    for x in ("kalshi", "polymarket", "prophetxsweepstake", "novig"):
        ok("stays on the phone's own screen" in str(T.switch("lab." + x)[1]), "the phone never opens %s on that display" % x)
    ok(T.switch("lab.two")[1] == {"ok": True}, "lab.two it does", p.truth()); v.stop(); T.ask("POST", "/screen/appclose?app=lab.two&end=1"); time.sleep(3)
    print("\n=== in and out, 24 times"); time.sleep(11); fd = lambda q: p.sh("ls /proc/%s/fd 2>/dev/null | wc -l" % q).strip(); lm = p.sh("pidof com.tj.linkmeter").strip(); ss = p.sh("pidof system_server").strip(); before = (fd(lm), fd(ss), p.sh("ls /proc/%s/task | wc -l" % lm).strip()); wrong = 0
    for i in range(24):
        v = mirror(); v.wait(); a = engine(v); hand(("kalshi", "novig")[i % 2]); e = over(v, 6); w = mirror(); w.wait(15); b = engine(w); home(); time.sleep((0.2, 1, 2.5)[i % 3]); w.stop(); good = e and v.err == OPENED and "own screen is in front" in b and not ours()
        wrong += not good
        if not good:
            print("     %d:" % i, a, v.said(), w.said(), ours())
        time.sleep(11)  # the phone remembers the app for 10 s after such a video
    time.sleep(6); ok(not wrong, "every time right", "%d wrong" % wrong); print("     files open in LinkMeter and in Android, threads: before", before, "after", (fd(lm), fd(ss), p.sh("ls /proc/%s/task | wc -l" % lm).strip())); ok(int(fd(lm)) - int(before[0]) < 12, "no files left open in LinkMeter"); ok(not procs("own-watch|ShellMain stream|screenrecord"), "no helper left", procs("own-watch|ShellMain stream|screenrecord"))
    print("\n=== many changes of other apps while the usual engine shares the screen"); v = mirror(); v.wait(); h = procs("ShellMain stream"); pid = h[-1].split()[0]; a = fd(pid)
    for i in range(60):
        hand(("one", "two", "prophet")[i % 3]); time.sleep(0.3)
    home(); time.sleep(2); b = fd(pid); ok(v.ended is None and int(b) - int(a) < 5, "one video throughout, no files pile up in its helper", (a, b, v.said())); v.stop()
    print("\n=== LinkMeter is killed while it watches"); time.sleep(2); hand("kalshi"); time.sleep(1); v = mirror(); v.wait(15); time.sleep(4); print("     ", procs("own-watch")); p.sh("am force-stop com.tj.linkmeter"); time.sleep(4); ok(not procs("own-watch|screenrecord"), "its helpers end with it", procs("own-watch|screenrecord"))


def kinds(pid):
    """What the open files of a process are, by kind."""
    from collections import Counter
    c = Counter()
    for l in p.sh("ls -l /proc/%s/fd 2>/dev/null" % pid).splitlines():
        if "->" in l:
            c[re.sub(r"[0-9]+", "#", l.split("->", 1)[1].strip())[:60]] += 1
    return c


def piles():
    def row(pid, what, before=None):
        k = kinds(pid); print("     %-44s %4d files" % (what, sum(k.values())), dict((x, n - (before or {}).get(x, 0)) for x, n in k.items() if n != (before or {}).get(x, 0)) if before is not None else ""); return k
    def about(n, apps):
        for i in range(n):
            hand(apps[i % len(apps)]); time.sleep(0.3)
        home(); time.sleep(3)
    print("\n=== the usual engine's helper while other apps change"); home(); v = mirror(); v.wait(); time.sleep(3); pid = procs("ShellMain stream")[-1].split()[0]; a = row(pid, "at the start")
    for n in (60, 60, 60, 120):
        about(n, ("one", "two", "prophet")); b = row(pid, "%d changes more" % n, a)
    p.sh("kill -10 %s" % pid); time.sleep(4); c = row(pid, "after its memory was tidied (signal 10)", a)
    about(60, ("one", "two", "prophet")); row(pid, "60 changes more", a); p.sh("kill -10 %s" % pid); time.sleep(4); c = row(pid, "tidied again", a); ok(sum(c.values()) - sum(a.values()) < 8, "nothing is held for good", (sum(a.values()), sum(c.values()))); ok(sum(b.values()) - sum(a.values()) < 250, "and not much before the tidying", sum(b.values())); print("     ", v.said()); v.stop(); time.sleep(12)
    if PART == "pilesold":
        return
    print("\n=== the watcher beside the recorder"); hand("kalshi"); time.sleep(1); v = mirror(); v.wait(15); time.sleep(5); pid = procs("own-watch")[-1].split()[0]; a = row(pid, "at the start")
    for n in (60, 60, 60):
        about(n, ("one", "kalshi", "two")); hand("kalshi"); b = row(pid, "%d changes more" % n, a)
    p.sh("kill -10 %s" % pid); time.sleep(4); c = row(pid, "tidied", a); ok(v.ended is None, "one video throughout", v.said()); ok(sum(c.values()) - sum(a.values()) < 8, "nothing is held for good", (sum(a.values()), sum(c.values()))); v.stop(); home(); time.sleep(3)
    print("\n=== LinkMeter is killed while Kalshi shows"); hand("kalshi"); time.sleep(1); v = mirror(); v.wait(15); time.sleep(4); p.sh("am force-stop com.tj.linkmeter"); time.sleep(4); ok(not procs("own-watch"), "the watcher ends with it", procs("own-watch")); print("      the recorder:", procs("screenrecord")); p.sh("pkill screenrecord")


def launched():
    """The same with the released version and Novig from Run app: what becomes of the recorder when LinkMeter is killed (the stand-in for Shizuku does not end it)."""
    v = Video(T, "lab.novig", "&w=720&br=3000000&eng=0&smart=0", kind="launch"); v.wait(); time.sleep(4); p.sh("am force-stop com.tj.linkmeter"); time.sleep(4); print("      the released version, Novig from Run app, LinkMeter killed, the recorder:", procs("screenrecord")); n[0] += 1


def used(pid):
    f = p.sh("cat /proc/%s/stat 2>/dev/null" % pid).rsplit(")", 1)
    return sum(int(z) for z in f[1].split()[11:13]) if len(f) > 1 else 0


def cost():
    """The usual sharing, no such app in front: the released version and this one in turn on one device."""
    R = {}
    for turn in range(4):
        for which, apk in ((("old", OLD), ("new", NEW)) if turn % 2 == 0 else (("new", NEW), ("old", OLD))):
            p.sh("am force-stop com.tj.linkmeter"); p.setup(apk); home(); hand("one"); time.sleep(2); firsts = []
            for i in range(7):
                v = mirror(); v.wait(); firsts.append(round(v.first or 99, 2)); v.stop(); time.sleep(1.2)
            r = R.setdefault(which, {"first": [], "still": [], "moving": [], "system": [], "pics": [], "mem": []}); r["first"] += firsts[1:]
            v = mirror(); v.wait(); time.sleep(2); pid = procs("ShellMain stream")[-1].split()[0]; ss = p.sh("pidof system_server").strip()
            a, sa, t = used(pid), used(ss), time.time(); time.sleep(20); r["still"].append(round((used(pid) - a) / (time.time() - t), 2)); r["system"].append(round((used(ss) - sa) / (time.time() - t), 2))
            m = re.search(r"TOTAL PSS:\s+(\d+)", p.sh("dumpsys meminfo " + pid)); r["mem"].append(round(int(m.group(1)) / 1024, 1) if m else -1)
            p.app("lab.one", "fast"); time.sleep(1); a, c, t = used(pid), v.pics, time.time(); time.sleep(12); r["moving"].append(round((used(pid) - a) / (time.time() - t), 2)); r["pics"].append(round((v.pics - c) / (time.time() - t), 1)); p.app("lab.one", "still"); v.stop(); time.sleep(1)
            print(which, {k: (sorted(x) if k == "first" else x) for k, x in r.items()}, flush=True)
    mid = lambda l: sorted(l)[len(l) // 2]
    for k, what in (("first", "first picture, s"), ("still", "helper on a still screen, hundredths of a second a second"), ("system", "Android's own process meanwhile, the same unit"), ("moving", "helper on a moving screen, the same unit"), ("pics", "pictures a second"), ("mem", "helper's memory, MB")):
        print("RESULT %-62s released %-8s this %-8s" % (what, mid(R["old"][k]), mid(R["new"][k])))


try:
    {"basic": basic, "more": more, "cost": cost, "piles": piles, "pilesold": piles, "launched": launched}[PART]()
    ok(not p.crashes(), "no crash", p.crashes())
finally:
    if bad:
        print(str(T.ask("GET", "/probe", 120)[1])[-9000:]); print(p.sh("cat /data/local/tmp/linkmeter-stream.err; logcat -d -v time -s lmnote:I | tail -40"))
    f = p.sh("logcat -d -v time -s lmfront:I").splitlines(); print("     the watcher's looks in the log:", len(f), "asks by the clock:", len([1 for l in f if "ASKS" in l])); print("\n%s: %d checks, %d failed" % (PART, n[0], len(bad)))
    for b in bad:
        print("  FAILED:", b)
sys.exit(1 if bad else 0)

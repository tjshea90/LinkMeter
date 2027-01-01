"""Round 74: both LinkMeters, a simulated phone (Android 17) and a simulated tablet (Android 10, 2 GB), as a person uses them. The tablet reaches the phone through this
script, which can hold or cut the connection like a hotspot that drops.   PYTHONPATH=lab-src:check python3 -u check/pair.py PHONE.apk TABLET.apk APPS PART"""
import os
import re
import select
import socket
import subprocess
import sys
import threading
import time
import xml.etree.ElementTree as ET

import phone
from tab import TOKEN

PKG = "com.tj.linkmeter"
PART = sys.argv[4]
OUT = "out"
os.makedirs(OUT, exist_ok=True)
bad, n = [], [0]


def ok(c, what, more=""):
    n[0] += 1
    print(("ok   " if c else "FAIL ") + what + ("  | " + str(more) if more != "" else ""), flush=True)
    if not c:
        bad.append(what)
    return c


class On:
    """adb with a serial."""
    serial = ""

    def raw(self, args, t=60, data=None):
        try:
            r = subprocess.run(["adb", "-s", self.serial] + args, input=data, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=t)
            return r.returncode, r.stdout.decode("utf-8", "replace").replace("\r\n", "\n")
        except subprocess.TimeoutExpired as e:
            return -1, (e.stdout or b"").decode("utf-8", "replace") + "\n(no end within %d s)" % t


class P(On, phone.Phone):
    serial = "emulator-5554"


class Air:
    """The hotspot between the two: passes bytes, holds them (a drop nobody is told of) or cuts everything."""

    def __init__(self, listen, to):
        self.to, self.held, self.shut, self.socks, self.log = to, False, False, set(), []
        self.s = socket.socket(); self.s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); self.s.bind(("0.0.0.0", listen)); self.s.listen(64)
        threading.Thread(target=self.accept, daemon=True).start()

    def accept(self):
        while True:
            c, _ = self.s.accept()
            threading.Thread(target=self.serve, args=(c,), daemon=True).start()

    def note(self, *w):
        self.log.append("%.2f " % (time.time() % 1000) + " ".join(str(x) for x in w)); del self.log[:-400]

    def serve(self, c):
        came = time.time()
        while self.held:
            time.sleep(0.05)
        if self.shut:
            c.close(); return
        try:
            d = socket.create_connection(("127.0.0.1", self.to), 5)
        except OSError:
            c.close(); return
        self.socks |= {c, d}; asked = [None]; i = c.fileno()
        for a in (c, d):
            a.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        try:
            while True:
                r, _, _ = select.select([c, d], [], [], 0.5)
                if self.held:
                    time.sleep(0.05); continue
                for a in r:
                    b = a.recv(65536)
                    if asked[0] is None and a is c:
                        asked[0] = re.sub(r"(token|t)=[^& ]*", "t=", b[:260].split(b"\r")[0].decode("latin1")); self.note("ask", i, asked[0], "" if time.time() - came < 0.3 else "(came %.1f s before)" % (time.time() - came))
                    if not b:
                        self.note("end", i, "by the " + ("tablet" if a is c else "phone"), (asked[0] or "")[:60]); return
                    if a is d and b[:5] == b"HTTP/":
                        self.note("  got", i, re.sub(r"\s+", " ", b[:420].split(b"\r\n\r\n")[0].decode("latin1"))[:330])
                    (d if a is c else c).sendall(b)
        except (OSError, ValueError):
            pass
        finally:
            self.socks -= {c, d}
            for a in (c, d):
                try:
                    a.close()
                except OSError:
                    pass

    def cut(self):
        for a in list(self.socks):
            try:
                a.shutdown(socket.SHUT_RDWR)
            except OSError:
                pass


class Tab(On, phone.Adb):
    serial = "emulator-5556"

    def setup(self, apk):
        print("tablet:", self.install(apk)[-30:])
        self.sh("settings put system screen_off_timeout 1800000; svc power stayon false; settings put system accelerometer_rotation 0; input keyevent 224; input keyevent 82")
        cfg = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n    <string name=\"mode\">tablet</string>\n    <string name=\"token\">%s</string>\n    <string name=\"host\">10.0.2.2</string>\n%s</map>\n" % (TOKEN, "    <string name=\"realScreenWords\">novig</string>\n" if PART == "own" else "")
        open("cfg2.tmp", "w").write(cfg); self.push("cfg2.tmp", "/data/local/tmp/cfg.tmp")
        u = re.search(r"userId=(\d+)", self.sh("dumpsys package " + PKG)).group(1)
        self.sh("am force-stop {0}; mkdir -p /data/data/{0}/shared_prefs; cp /data/local/tmp/cfg.tmp /data/data/{0}/shared_prefs/cfg.xml; chown -R {1}:{1} /data/data/{0}/shared_prefs; chmod 771 /data/data/{0}/shared_prefs; "
                "chmod 660 /data/data/{0}/shared_prefs/cfg.xml; restorecon -R /data/data/{0}; logcat -G 4M".format(PKG, u))

    def front(self):
        """The launcher's own way to an app: its icon."""
        self.sh("am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n %s/.MainActivity" % PKG)

    def nodes(self):
        """What LinkMeter's own windows show, the one on top first: (words, bounds)."""
        self.n = getattr(self, "n", 0) + 1; tag = "q%d" % self.n
        self.sh("am broadcast -a lm.EYES -p %s --es id %s > /dev/null" % (PKG, tag), 20)
        for _ in range(8):
            l = [m.group(1) for m in re.finditer(r"lmui\s*\(\s*\d+\): %s (.*)" % tag, self.sh("logcat -d -v time -s lmui:I").replace("\r", ""))]
            if l and l[-1] == "end":
                break
            time.sleep(0.25)
        o = []
        for x in l:
            m = re.match(r"(-?\d+) (-?\d+) (-?\d+) (-?\d+) (.*)", x)
            if m:
                o.append((m.group(5), tuple(int(m.group(k)) for k in (1, 2, 3, 4))))
        return o

    def find(self, text, secs=15, exact=False):
        end = time.time() + secs
        while True:
            for t, b in self.nodes():
                if (t == text if exact else text.lower() in t.lower()) and b[2] > b[0] and b[3] > b[1]:
                    return b
            if time.time() > end:
                return None
            time.sleep(0.5)

    def tap(self, text, secs=15, exact=False):
        b = self.find(text, secs, exact)
        if not b:
            print("     nothing to tap called %r; on the screen: %s" % (text, [t for t, _ in self.nodes() if t][:40])); self.shot("no-" + re.sub(r"\W", "", text)); return False
        self.sh("input tap %d %d" % ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)); return True

    def shot(self, name):
        r = subprocess.run(["adb", "-s", self.serial, "exec-out", "screencap", "-p"], stdout=subprocess.PIPE, timeout=60)
        open("%s/%s-%s.png" % (OUT, PART, name), "wb").write(r.stdout)
        if name in ("shown", "paused", "closed", "drawer", "restored") or name.startswith("no-"):
            import base64
            print("PNG %s-%s %s" % (PART, name, base64.b64encode(r.stdout).decode()))

    def said(self):
        """[(seconds of the day, words)] what LinkMeter said on the tablet since the log was cleared."""
        o = []
        for l in self.sh("logcat -d -v time -s lmsay:I").splitlines():
            m = re.match(r"\S+ (\d+):(\d+):([\d.]+) .*?lmsay\s*\(\s*\d+\): (.*)$", l)
            if m:
                o.append((int(m.group(1)) * 3600 + int(m.group(2)) * 60 + float(m.group(3)), m.group(4)))
        return o

    def words(self, kinds=("TOAST", "WINDOW")):
        return [w for _, w in self.said() if w.startswith(kinds)]

    def clear(self):
        self.sh("logcat -b main,crash -c")


p, t = P(print), Tab(print)
p.setup(sys.argv[1], ["%s/lab-%s.apk" % (sys.argv[3], x) for x in ("one", "two", "slow", "hop", "kalshi", "polymarket", "prophetxsweepstake", "novig", "prophet")])
air = Air(8765, p.port)
t.root = lambda: None
t.sh("settings put global hidden_api_policy 1; settings put global hide_error_dialogs 1")
t.setup(sys.argv[2])
FALSE = ("Touch is not available", "already open", "Could not open", "slower mode")


def shows(pkg="lab.one", secs=40):
    """The tablet shows that app: the phone has it in front on LinkMeter's display and pictures flow."""
    end = time.time() + secs
    while time.time() < end:
        d = [k for k, a in p.truth().items() if k != 0 and a.startswith(pkg + "/")]
        if d and "connected" in state():
            return True
        time.sleep(0.5)
    return False


def state():
    """Whether a picture stream is open: the phone's own word."""
    from tab import Tablet
    j = Tablet(p.port).ask("GET", "/screen/vstat", 10)[1]
    return "connected" if isinstance(j, dict) and j.get("run") else "none"


def read(pkg="lab.one"):
    p.clear(); p.app(pkg, "read"); time.sleep(0.8)
    m = [re.search(r"#(\d+) code=(\S*) ticks=(\d+)", l) for l in p.said(pkg)]
    m = [x for x in m if x]
    return (int(m[-1].group(1)), m[-1].group(2)) if m else None


def helpers():
    return [l for l in p.sh("ps -A -o PID,ARGS | grep 'ShellMain stream' | grep -v grep | grep -v 'sh -c'").splitlines() if l.strip()]


def open_app(label="Lab One", pkg="lab.one"):
    t.front(); time.sleep(4)
    if not getattr(t, "told", 0):
        t.told = 1; print("     the tablet's first screen:", [x for x, _ in t.nodes()][:40]); t.shot("no-first")
    if not t.tap("Screen", exact=True):
        return False
    time.sleep(4)
    if not t.tap("Run app", exact=True):
        return False
    if not t.tap(label, 40):
        return False
    return shows(pkg)


def panel(button):
    t.sh("input swipe 596 460 380 460 180"); time.sleep(0.8)
    return t.tap(button, 8, True)


def away(secs, app="com.android.settings"):
    t.sh("input keyevent 3"); time.sleep(1); t.sh("am start -n com.android.settings/.Settings"); time.sleep(secs - 1)


def false_ones(what):
    w = [x for x in t.words(("TOAST", "WINDOW", "STATUS")) if any(f in x for f in FALSE)]
    ok(not w, what + ": no false error", w or t.words()[-4:])


def same(was, what, secs=40):
    a = time.time(); s = shows(secs=secs); took = time.time() - a; time.sleep(1.5); r = read()
    if not ok(s and r == was, what + ": the same screen, the code still typed", (was, r, "%.1f s" % took)):
        tell(-1)
    if took > 6:
        print("     SLOW: %s" % [l[:200] for l in str(__import__("tab").Tablet(p.port).ask("GET", "/probe", 120)[1]).splitlines() if "Wake" in l or "Sleep" in l][-5:])


def use():
    print("\n=== starts: what the tablet says")
    for i in range(3):
        t.clear(); ok(open_app(), "start %d: the app shows" % i, t.words()); time.sleep(3); false_ones("start %d" % i)
        if i < 2:
            ok(panel("Close app"), "Close app"); time.sleep(5); ok(not helpers(), "nothing left on the phone", helpers()); p.sh("am force-stop lab.one")
    t.shot("shown")
    p.app("lab.one", "type", text="4711"); time.sleep(1); was = read(); print("     ", was)
    print("\n=== to the mail app for the code and back")
    t.clear(); away(12); ok(state() == "none", "the picture has stopped meanwhile"); t.front(); same(was, "12 s away")
    ok(not [w for w in t.words(("TOAST",)) if "opened again" in w or "closed" in w], "no word about a closed app", t.words())
    t.clear(); away(50); t.shot("away"); t.front(); same(was, "50 s away, no tap"); print("     ", t.words())
    print("\n=== Pause")
    t.clear(); ok(panel("Pause"), "the Pause button"); time.sleep(2.5); t.shot("paused"); b = t.find("is paused", 5); ok(b, "the window says it is paused", [x for x, _ in t.nodes() if x][:8]); ok(state() == "none", "no picture runs"); ok(read() == was, "the app is there")
    time.sleep(8); ok(state() == "none", "it stays paused"); ok(t.tap("Continue", exact=True), "Continue"); same(was, "Pause and Continue")
    ok(panel("Pause"), "Pause again"); time.sleep(1); away(8); t.front(); same(was, "paused by hand, left and back")
    print("\n=== the tablet's screen goes off")
    t.clear(); t.sh("input keyevent 223"); time.sleep(45); ok(state() == "none", "no picture for a dark tablet"); t.sh("input keyevent 224; input keyevent 82"); same(was, "dark for 45 s")
    print("\n=== Android ends LinkMeter on the tablet behind another app")
    away(6); t.sh("am kill " + PKG); time.sleep(2); ok(not t.sh("pidof " + PKG).strip(), "LinkMeter is gone from the tablet"); time.sleep(4); ok(len(helpers()) == 1, "the app still waits on the phone", helpers()); t.clear(); t.front(); same(was, "LinkMeter started again"); time.sleep(2); t.shot("restored"); print("     ", t.words())
    print("\n=== the hotspot drops")
    del air.log[:]; air.note("--- held"); air.held = True; time.sleep(14); air.cut(); air.held = False; air.note("--- over"); same(was, "14 s without a word, then back", 60); was = read()
    t.clear(); air.shut = True; air.cut(); time.sleep(20); t.shot("hotspot-gone"); print("     ", t.words()[-3:]); air.shut = False; air.note("--- hotspot back"); same(was, "20 s without the hotspot", 60); time.sleep(4)
    t.sh("input tap 300 300"); time.sleep(1); false_ones("after the drops")
    print("\n=== Close app"); ok(panel("Close app"), "Close app"); time.sleep(5); ok(not helpers(), "nothing left on the phone", helpers()); print("     tablet alarms:", [l.strip()[:90] for l in t.sh("dumpsys alarm | grep 'linkmeter:run-app'").splitlines()][:3])
    ok(not p.crashes(), "no crash on the phone", p.crashes()); c = t.sh("logcat -b crash -d"); ok(PKG not in c, "no crash on the tablet", c[:900])


def drops():
    print("\n=== many drops, long and short")
    ok(open_app(), "the app shows", t.words()); time.sleep(3)
    for i in range(int(__import__("os").environ.get("ROUNDS", "14"))):
        p.app("lab.one", "type", text="4711"); time.sleep(1); was = read(); t.clear(); del air.log[:]; bads = len(bad); kind = ("held", "shut", "cut")[i % 3 if i < 9 else 0]; secs = (14, 20, 1, 9, 6, 1, 25, 12, 1, 14, 16, 11, 19, 14)[i % 14]
        air.note("---", kind, secs)
        if kind == "held":
            air.held = True; time.sleep(secs); air.cut(); air.held = False
        elif kind == "shut":
            air.shut = True; air.cut(); time.sleep(secs); air.shut = False
        else:
            air.cut()
        air.note("--- over"); same(was, "%d: %s %d s" % (i, kind, secs), 60)
        if len(bad) > bads:
            print("     through the air:\n        " + "\n        ".join(l[:420] for l in air.log)); print("     tablet:", t.said()[-20:]); x = str(__import__("tab").Tablet(p.port).ask("GET", "/probe", 120)[1])
            print("     phone:\n" + "\n".join("        " + l[:420] for l in x.splitlines() if re.search(r"video|wait|switch:|Last|kept|closed|app ", l))[:7000]); print(str(__import__("tab").Tablet(p.port).ask("GET", "/status", 60)[1])[:3000])
        time.sleep(3)
    ok(panel("Close app"), "Close app"); time.sleep(5); ok(not helpers(), "nothing left on the phone", helpers())


def tell(bads):
    if len(bad) > bads:
        x = str(__import__("tab").Tablet(p.port).ask("GET", "/probe", 120)[1])
        print("     through the air:\n        " + "\n        ".join(l[:420] for l in air.log)); print("     tablet:", t.said()[-20:])
        print("     phone:\n" + "\n".join("        " + l[:420] for l in x.splitlines() if re.search(r"video|wait|switch:|Last|kept|closed|app ", l))[:7000]); j = __import__("tab").Tablet(p.port).ask("GET", "/status", 60)[1]; print("     journal:", (j.get("hlog") if isinstance(j, dict) else str(j))[:4000])
        print("     notes:\n" + p.sh("logcat -d -v time -s lmnote:I | tail -40")); print("     hidden:\n" + p.sh("logcat -d -v time | grep -iE 'linkmeter|DisplayPower|VirtualDisplay|C2|MediaCodec|WindowManager|Slow|lab.one' | tail -160")[:26000])


def kills():
    print("\n=== LinkMeter ended by Android on the tablet, then a drop soon after it is back")
    ok(open_app(), "the app shows", t.words()); time.sleep(3)
    for i in range(int(__import__("os").environ.get("ROUNDS", "9"))):
        p.app("lab.one", "type", text="4711"); time.sleep(1); was = read(); t.clear(); del air.log[:]; bads = len(bad); air.note("--- away and killed")
        away(6); t.sh("am kill " + PKG); time.sleep(6); air.note("--- front"); t.front(); same(was, "%d: LinkMeter started again" % i); wait = (2, 4, 0, 6, 1, 3)[i % 6]; time.sleep(wait); air.note("--- held, %d s after" % wait)
        air.held = True; time.sleep(14); air.cut(); air.held = False; air.note("--- over"); same(was, "%d: 14 s without a word, then back" % i, 60); tell(bads); time.sleep(3)
    ok(panel("Close app"), "Close app"); time.sleep(5); ok(not helpers(), "nothing left on the phone", helpers())


def switch():
    print("\n=== switching between apps on the tablet")
    t.clear(); ok(open_app(), "Lab One shows", t.words()); time.sleep(2)
    for label, pkg in (("Lab Two", "lab.two"), ("Lab One", "lab.one"), ("Lab Slow", "lab.slow"), ("Lab Two", "lab.two")):
        t.clear(); ok(panel("Home"), "Home"); time.sleep(1.5); ok(t.tap(label, 20), "tap " + label); ok(shows(pkg, 25), label + " is in front", p.truth()); time.sleep(7 if pkg == "lab.slow" else 3); false_ones(label)
    t.clear(); ok(panel("Last app"), "Last app"); time.sleep(5); ok(shows("lab.slow", 5), "Last app: the one before", (p.truth(), t.words()))
    t.clear(); ok(panel("Recents"), "Recents"); time.sleep(3); b = t.find("(shown now)", 5); ok(b, "the drawer marks the app shown now", [x for x, _ in t.nodes() if "now" in x]); ok(t.find("Lab Slow (shown now)", 3), "and it is the right one"); t.shot("drawer"); t.tap("Lab One", 5); ok(shows("lab.one", 10), "Lab One is in front", p.truth()); time.sleep(2); false_ones("Recents")
    print("\n=== an app opens another app by itself")
    from tab import Tablet
    p.clear(); p.app("lab.one", "other", app="lab.two"); time.sleep(3); print("     then:", p.truth(), Tablet(p.port).ask("GET", "/screen/top", 10)[1], p.said()[-6:])
    print("     ", p.sh("dumpsys activity activities 2>/dev/null | grep -E 'Display #[0-9]+|ResumedActivity|Hist +#[0-9]+:|Task[{]' | cut -c1-170").strip()[:3500])
    t.clear(); ok(panel("Recents"), "Recents"); time.sleep(3); ok(t.find("Lab Two (shown now)", 5), "the tablet knows which one is in front", [x for x, _ in t.nodes() if "Lab" in x]); ok(t.tap("Lab One", 5, True), "tap Lab One"); ok(shows("lab.one", 10), "Lab One is in front again", p.truth()); time.sleep(2); false_ones("back to it")
    p.app("lab.one", "other", app="lab.two"); time.sleep(3); ok(panel("Last app"), "Last app"); time.sleep(4); ok(shows("lab.one", 5), "Last app goes back to the app that opened it", p.truth())
    ok(panel("Close app"), "Close app"); time.sleep(5); ok(not helpers(), "nothing left on the phone", helpers())
    ok(not p.crashes(), "no crash on the phone", p.crashes()); c = t.sh("logcat -b crash -d"); ok(PKG not in c, "no crash on the tablet", c[:900])


def over():
    print("\n=== nobody comes back for ten minutes")
    ok(open_app(), "the app shows", t.words()); time.sleep(2); p.app("lab.one", "type", text="1"); time.sleep(1); a = time.time(); away(3)
    end = a + 560; seen = 0
    while time.time() < end:
        time.sleep(30); seen += 1
        if not helpers():
            break
    ok(helpers(), "after %.0f s it still waits" % (time.time() - a)); print("     phone:", p.sh("dumpsys power | grep -E 'mWakefulness='").strip(), "tablet LinkMeter alive:", bool(t.sh("pidof " + PKG).strip()))
    while time.time() - a < 640 and helpers():
        time.sleep(2)
    ok(not helpers(), "closed after %.0f s" % (time.time() - a)); t.clear(); t.front(); time.sleep(4); t.shot("closed"); ok(t.find("was closed", 5), "the tablet says so and waits for a tap", [x for x, _ in t.nodes() if x][:6]); ok(not helpers(), "nothing was started by itself")
    ok(t.tap("Open it again", 5), "tap"); ok(shows(), "it opens again", t.words()); time.sleep(2); ok(panel("Close app"), "Close app"); time.sleep(5); ok(not helpers(), "nothing left on the phone")


def mix():
    """An older LinkMeter on one side: as it was before this round, nothing new, nothing broken."""
    t.clear(); ok(open_app(), "the app shows", t.words()); time.sleep(3); print("     said:", t.words())
    p.app("lab.one", "type", text="4711"); time.sleep(1); was = read()
    away(10); t.front(); ok(shows(), "10 s away: it shows again", t.words()); time.sleep(2); print("     before and after:", was, read())
    if panel("Pause"):  # both versions of round 75's comparison (0.2.367 and later) know Pause, on either side
        time.sleep(2.5); print("     Pause said:", t.words()[-2:]); ok(t.find("is paused", 5) and state() == "none", "Pause: the window says so and no picture runs", [x for x, _ in t.nodes() if x][:8])
        ok(t.tap("Continue", exact=True), "Continue"); same(was, "Pause and Continue"); time.sleep(2)
    ok(panel("Home"), "Home"); time.sleep(1.5); ok(t.tap("Lab Two", 20), "tap Lab Two"); ok(shows("lab.two", 25), "it is in front", p.truth()); time.sleep(3); print("     said:", t.words()[-3:])
    away(45); t.front(); time.sleep(3); print("     45 s away:", t.words()[-2:], [x for x, _ in t.nodes() if x][:3]); t.tap("Tap here", 5); time.sleep(8); print("     ", p.truth(), state())
    ok(panel("Close app"), "Close app"); time.sleep(6); ok(not helpers(), "nothing left on the phone", helpers())
    ok(not p.crashes(), "no crash on the phone", p.crashes()); c = t.sh("logcat -b crash -d"); ok(PKG not in c, "no crash on the tablet", c[:900])


def ours():
    return [l.strip()[:120] for l in p.sh("dumpsys display | grep -E 'DisplayDeviceInfo.\"LinkMeter'").splitlines() if l.strip()]


def phone_runs(what):
    return [l.strip()[:140] for l in p.sh("ps -A -o PID,ARGS | grep -E '%s' | grep -v grep | grep -v 'sh -c'" % what).splitlines() if l.strip()]


def until(f, secs):
    end = time.time() + secs
    while time.time() < end:
        if f():
            return True
        time.sleep(0.2)
    return False


def asked(what="/screen/video"):
    return [l[:200] for l in air.log if "ask" in l and what in l]


def hand(pkg):
    p.sh("am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10200000 -n lab.%s/applab.Main > /dev/null" % pkg)


def own():
    """Round 77. The tablet has the list that version 0.2.373 saved (Novig alone)."""
    print("\n=== the Screen tab, the four opened by hand")
    p.sh("input keyevent 3"); t.front(); time.sleep(4); ok(t.tap("Screen", exact=True), "the Screen tab"); ok(until(lambda: ours(), 25), "the phone's screen is shared with the mirror display", ours()); time.sleep(4); t.shot("mirror")
    for pkg in ("kalshi", "polymarket", "prophetxsweepstake", "novig"):
        t.clear(); del air.log[:]; hand(pkg); a = time.time()
        ok(until(lambda: phone_runs("screenrecord"), 8), pkg + ": the recorder takes over after %.1f s" % (time.time() - a), phone_runs("screenrecord")); time.sleep(4); ok(not ours(), pkg + ": no display of LinkMeter's", ours()); ok(len(asked()) == 1, pkg + ": the tablet asked once more", asked()); w = t.words(("STATUS", "TOAST")); ok(not [x for x in w if "interrupted" in x or "econnecting" in x or "didn't start" in x], pkg + ": no word of a fault on the tablet", w)
        x = {"kalshi": "shown"}.get(pkg, pkg); t.shot(x); a = time.time(); del air.log[:]; t.clear(); p.sh("input keyevent 3"); ok(until(lambda: ours(), 45), pkg + " left: the usual picture after %.1f s" % (time.time() - a), ours()) or print("     " + "\n     ".join(l[:300] for l in p.sh("logcat -d -v time -s lmfront:I | tail -25").splitlines())); time.sleep(3); ok(not phone_runs("own-watch|screenrecord"), pkg + " left: nothing else runs", phone_runs("own-watch|screenrecord")); ok(len(asked()) == 1, pkg + " left: one new video", asked()); w = t.words(("STATUS", "TOAST")); ok(not [x for x in w if "interrupted" in x or "econnecting" in x], pkg + " left: no word of a fault", w)
    print("\n=== a touch on the tablet while Kalshi shows"); hand("kalshi"); time.sleep(5); p.clear(); t.sh("input tap 300 500"); time.sleep(2); ok([l for l in p.said("lab.kalshi") if "touch" in l], "it reaches the app", p.said()[-4:]); p.sh("input keyevent 3"); time.sleep(36)
    print("\n=== from Run app"); t.clear(); ok(t.tap("Run app", exact=True), "Run app"); time.sleep(3); print("     ", [x for x, _ in t.nodes() if "Lab" in x][:20]); t.shot("drawer"); ok(t.tap("Lab Event Trading", 30), "Kalshi's icon"); ok(until(lambda: p.truth().get(0, "").startswith("lab.kalshi/"), 25), "on the phone's own screen", p.truth()); time.sleep(5); ok(not ours() and phone_runs("screenrecord"), "by the recorder, no display", (ours(), phone_runs("screenrecord|ShellMain stream"))); t.shot("paused"); print("     ", t.words())
    ok(panel("Close app"), "Close app"); time.sleep(6); ok(not phone_runs("screenrecord|ShellMain stream|own-watch"), "nothing left on the phone", phone_runs("screenrecord|ShellMain"))
    print("\n=== an ordinary app, then ProphetX from its drawer"); ok(open_app(), "Lab One on its own display", t.words()); time.sleep(3); ok(panel("Home"), "Home"); time.sleep(2); ok(t.tap("Lab Prophet", 20, True), "ProphetX's icon"); ok(until(lambda: p.truth().get(0, "").startswith("lab.prophetxsweepstake/"), 25), "it opens on the phone's own screen", p.truth()); time.sleep(6); ok(not ours(), "and the display of the app before is gone", ours()); ok(panel("Close app"), "Close app"); time.sleep(6)
    print("\n=== and the ordinary app again"); ok(open_app(), "Lab One on its own display", t.words()); time.sleep(3); ok(panel("Close app"), "Close app"); time.sleep(5); ok(not helpers(), "nothing left on the phone", helpers())
    ok(not p.crashes(), "no crash on the phone", p.crashes()); c = t.sh("logcat -b crash -d"); ok(PKG not in c, "no crash on the tablet", c[:900])


def ownmix():
    """Only one side has round 77: nothing may break."""
    p.sh("input keyevent 3"); t.front(); time.sleep(4); ok(t.tap("Screen", exact=True), "the Screen tab"); ok(until(lambda: ours(), 25), "the phone's screen is shared", ours()); time.sleep(4); t.clear(); hand("kalshi"); time.sleep(10); print("     Kalshi by hand:", ours(), phone_runs("screenrecord|ShellMain stream"), t.words(("STATUS", "TOAST"))); ok(ours() or phone_runs("screenrecord"), "a picture is there"); t.shot("shown"); p.sh("input keyevent 3"); ok(until(lambda: ours(), 50), "the usual picture afterwards", ours()); time.sleep(3)
    ok(t.tap("Run app", exact=True), "Run app"); ok(t.tap("Lab Event Trading", 30), "Kalshi's icon"); time.sleep(12); print("     Kalshi from Run app:", p.truth(), ours()); ok([1 for a in p.truth().values() if a.startswith("lab.kalshi/")], "it is open"); ok(panel("Close app"), "Close app"); time.sleep(6); ok(not phone_runs("screenrecord|ShellMain stream|own-watch"), "nothing left on the phone", phone_runs("screenrecord|ShellMain"))
    ok(not p.crashes(), "no crash on the phone", p.crashes()); c = t.sh("logcat -b crash -d"); ok(PKG not in c, "no crash on the tablet", c[:900])


try:
    {"own": own, "ownmix": ownmix, "ownmix2": ownmix, "use": use, "drops": drops, "kills": kills, "switch": switch, "over": over, "mix": mix, "mix2": mix}[PART]()
finally:
    print("\n%s: %d checks, %d failed" % (PART, n[0], len(bad)))
    for b in bad:
        print("  FAILED:", b)
    print("the tablet's last words:", t.said()[-25:])
sys.exit(1 if bad else 0)

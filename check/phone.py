"""One simulated phone (Android 17) with LinkMeter on it; its shell commands go to a waiting shell instead of to Shizuku. Used by the checks of round 74."""
import re
import subprocess
import time

from lab import parse
from lab.adb import Adb
from tab import TOKEN, Tablet

PKG = "com.tj.linkmeter"


class Phone(Adb):
    port = 18765

    def root(self):
        for _ in range(4):
            self.raw(["root"], 60)
            time.sleep(3)
            self.raw(["wait-for-device"], 60)
            if self.sh("id -u").strip() == "0":
                return
        raise SystemExit("no root")

    def uid(self, p):
        return re.search(r"(?:appId|userId|uid)=(\d+)", self.sh("dumpsys package " + p)).group(1)

    def setup(self, apk, apps=()):
        self.root()
        for a in apps:
            print(a, self.install(a)[-40:])
        print("LinkMeter:", self.install(apk)[-40:])
        self.sh("input keyevent 224; wm dismiss-keyguard; settings put system screen_off_timeout 1800000; svc power stayon false; settings put global verifier_verify_adb_installs 0")
        cfg = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n    <string name=\"mode\">phone</string>\n    <set name=\"trusted\">\n        <string>%s</string>\n    </set>\n</map>\n" % TOKEN
        with open("cfg.tmp", "w") as f:
            f.write(cfg)
        self.push("cfg.tmp", "/data/local/tmp/cfg.tmp")
        u = self.uid(PKG)
        self.sh("am force-stop {0}; mkdir -p /data/data/{0}/shared_prefs; cp /data/local/tmp/cfg.tmp /data/data/{0}/shared_prefs/cfg.xml; chown -R {1}:{1} /data/data/{0}/shared_prefs; chmod 771 /data/data/{0}/shared_prefs; "
                "chmod 660 /data/data/{0}/shared_prefs/cfg.xml; restorecon -R /data/data/{0}; dumpsys deviceidle whitelist +{0}".format(PKG, u))
        if "9977" not in self.sh("ps -A -o ARGS | grep 9977 | grep -v grep"):
            self.sh("(su 2000 sh -c 'exec nc -s 127.0.0.1 -p 9977 -L sh' > /dev/null 2>&1 &); sleep 1")
        self.go()
        return Tablet(self.port)

    def go(self):
        """LinkMeter on the phone starts and listens."""
        self.sh("am start -W -n %s/.MainActivity" % PKG, 90)
        time.sleep(2)
        self.sh("am start-foreground-service -n %s/.SenderService" % PKG)
        for _ in range(30):
            if parse.listening(self.sh("cat /proc/net/tcp /proc/net/tcp6"), 8765):
                break
            time.sleep(1)
        else:
            raise SystemExit("LinkMeter does not listen")
        self.run(["forward", "tcp:%d" % self.port, "tcp:8765"])
        self.sh("input keyevent 3")
        time.sleep(1)

    def app(self, pkg, do, **more):
        """Tells a test app to do something; what it said afterwards is in log()."""
        self.sh("am broadcast -a applab.DO.%s -p %s --es do %s %s" % (pkg, pkg, do, " ".join("--es %s '%s'" % kv for kv in more.items())))

    def clear(self):
        self.sh("logcat -b main,crash -c")

    def said(self, pkg=None):
        """What the test apps said, oldest first."""
        o = []
        for l in self.sh("logcat -d -v time -s applab:I").splitlines():
            m = re.search(r"^\S+ (\S+) .*?applab\s*\(\s*\d+\): (.*)$", l)
            if m and (pkg is None or m.group(2).startswith(pkg + " ")):
                o.append(m.group(1) + " " + m.group(2))
        return o

    def dump(self):
        return self.sh("dumpsys activity activities 2>/dev/null | grep -E 'Display #[0-9]+|ResumedActivity|Resumed:|Resumed activ' | cut -c1-200")

    def truth(self):
        """{display: package on top}, from Android's own list of tasks."""
        o = {}
        d = None
        for l in self.sh("dumpsys activity activities 2>/dev/null").splitlines():
            m = re.match(r"Display #(\d+)", l)
            if m:
                d = int(m.group(1))
                continue
            m = re.match(r"\s+\* Hist\s+#\d+: ActivityRecord\{\S+ u\d+ ([^/ ]+)/(\S+)", l)
            if m and d is not None and d not in o:
                o[d] = m.group(1) + "/" + m.group(2)
        return o

    def procs(self):
        return self.sh("ps -A -o PID,PPID,USER,ARGS | grep -E 'ShellMain|linkmeter|lab\\.' | grep -v grep")

    def crashes(self):
        return [c["text"][:900] for c in parse.crashes(self.sh("logcat -b crash -d"), PKG)]


def make():
    return Phone(print)

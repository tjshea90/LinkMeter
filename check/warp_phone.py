"""One simulated phone (Android 17): what LinkMeter's helper can do with another app's VPN, run as the shell user, as Shizuku runs it.
python3 check/warp_phone.py LINKMETER.apk STANDIN_DIR   (needs app-lab's folder "lab" on the path)"""
import re
import sys
import time

from lab import parse
from lab.adb import Adb

PKG = "com.tj.linkmeter"
WARP = "com.cloudflare.onedotonedotonedotone"
SECRET = "00112233445566778899aabbccddeeff"
adb = Adb(print)
sh = adb.sh
bad = []


def root():
    for _ in range(4):
        adb.raw(["root"], 60)
        time.sleep(3)
        adb.raw(["wait-for-device"], 60)
        if sh("id -u").strip() == "0":
            return
    raise SystemExit("no root")


def shell():
    adb.raw(["unroot"], 60)
    time.sleep(3)
    adb.raw(["wait-for-device"], 60)
    print("now:", sh("id").strip())


def helper(args, t=60):
    a = time.time()
    out = sh("P=$(pm path %s | head -1 | cut -d: -f2); CLASSPATH=$P app_process /system/bin com.tj.linkmeter.ShellMain %s 2>&1" % (PKG, args), t).strip()
    return out, time.time() - a


def vpn():
    return re.search(r"^\s*tun\d+", sh("cat /proc/net/dev"), re.M) is not None


def uid(p):
    return re.search(r"(?:appId|userId|uid)=(\d+)", sh("dumpsys package " + p)).group(1)


def awake():
    return "mWakefulness=Awake" in sh("dumpsys power | grep mWakefulness=")


def said(n=12):
    return " | ".join(x.split("standin :")[-1].strip() for x in sh("logcat -d -s standin").splitlines() if "standin" in x and "beginning" not in x)[-700:]


def case(name, args, want_vpn, starts="OK", t=60):
    sh("logcat -c")
    before = awake()
    out, took = helper(args, t)
    time.sleep(1)
    now, after = vpn(), awake()
    shade = sh("dumpsys statusbar | grep -iE 'mExpandedVisible|mDisabled1=' | head -3; dumpsys window | grep -E 'mCurrentFocus' | head -2").replace("\n", " | ").strip()
    ok = out.splitlines()[-1:] != [] and out.splitlines()[-1].startswith(starts) and now == want_vpn and before == after
    if not ok:
        bad.append(name)
    print("RESULT %s | %s | %s | %.1f s | VPN up: %s | awake %s -> %s | %s\n    app: %s" % ("ok  " if ok else "BAD ", name, out[-300:].replace("\n", " // "), took, now, before, after, shade, said()))
    return out


apk, where = sys.argv[1], sys.argv[2]
root()
print("LinkMeter:", adb.install(apk)[-40:])
sh("input keyevent 224; wm dismiss-keyguard; settings put system screen_off_timeout 1800000; svc power stayon false")
shell()
print(sh("getprop ro.build.version.release; getprop ro.build.fingerprint").strip())
print("tiles before:", sh("settings get secure sysui_qs_tiles").strip()[:400])
case("the app is not installed", "warp on", False, "ERR")
case("whose VPN, with none", "vpn-owner", False)
for n in ("warp", "active", "secure", "dns"):
    print(n, adb.install("%s/%s.apk" % (where, n))[-30:])
for p in (WARP, "lab.standin.active", "lab.standin.secure", "lab.standin.dns"):
    print(p, sh("appops set %s ACTIVATE_VPN allow; dumpsys deviceidle whitelist +%s; pm grant %s android.permission.POST_NOTIFICATIONS" % (p, p, p)).strip()[:200])

print("\n--- a tile that only listens while quick settings are open (the 1.1.1.1 stand-in), screen on")
case("on, the tile is not among the quick settings yet", "warp on", True)
print("tiles now:", sh("settings get secure sysui_qs_tiles").strip()[-200:])
out = case("whose VPN", "vpn-owner", True)
if uid(WARP) not in out:
    bad.append("owner"); print("RESULT BAD  the owner is not", uid(WARP))
case("on again: nothing to do", "warp on", True)
case("off", "warp off", False)
case("off again: nothing to do", "warp off", False)
case("on, the tile is there", "warp on", True)
case("off", "warp off", False)
print("\n--- the same, screen off (no lock)")
sh("input keyevent 223"); time.sleep(3)
case("on, screen off", "warp on", True)
sh("input keyevent 223"); time.sleep(2)
case("off, screen off", "warp off", False)
print("\n--- a tile that keeps its own state")
sh("input keyevent 224; wm dismiss-keyguard"); time.sleep(2)
case("active tile on", "warp on lab.standin.active", True)
case("active tile off", "warp off lab.standin.active", False)
sh("input keyevent 223"); time.sleep(3)
case("active tile on, screen off", "warp on lab.standin.active", True)
print("\n--- another app has the VPN: ours takes its place, and off leaves another one's alone")
sh("input keyevent 224; wm dismiss-keyguard"); time.sleep(2)
case("off while another app's VPN is on", "warp off", True)
case("on over another app's VPN", "warp on", True)
case("off", "warp off", False)
print("\n--- only names go through it")
case("dns only on", "warp on lab.standin.dns", True, "OK dns")
case("dns only off", "warp off lab.standin.dns", False)
print("\n--- a phone with a PIN, locked")
print(sh("locksettings set-pin 1234").strip())
sh("input keyevent 223"); time.sleep(4)
sh("input keyevent 224"); time.sleep(2)
print("locked:", sh("dumpsys window | grep -E 'mDreamingLockscreen|isKeyguardShowing|mShowingLockscreen' | head -3").replace("\n", " | "))
case("on, locked, screen on", "warp on", True)
case("off, locked, screen on", "warp off", False)
sh("input keyevent 223"); time.sleep(4)
case("on, locked, screen off", "warp on", True)
case("off, locked, screen off", "warp off", False)
case("active tile on, locked, screen off", "warp on lab.standin.active", True)
case("active tile off, locked, screen off", "warp off lab.standin.active", False)
case("a tile that asks for the PIN, locked", "warp on lab.standin.secure", False, "ERR")
print(sh("input keyevent 224; locksettings clear --old 1234").strip()); time.sleep(2)
sh("wm dismiss-keyguard"); time.sleep(2)

print("\n--- the tablet on the hotspot, while the VPN takes everything")
root()
cfg = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n    <string name=\"mode\">phone</string>\n    <set name=\"trusted\">\n        <string>%s</string>\n    </set>\n</map>\n" % SECRET
with open("cfg.tmp", "w") as f:
    f.write(cfg)
adb.push("cfg.tmp", "/data/local/tmp/cfg.tmp")
u = uid(PKG)
sh("mkdir -p /data/data/{0}/shared_prefs; cp /data/local/tmp/cfg.tmp /data/data/{0}/shared_prefs/cfg.xml; chown -R {1}:{1} /data/data/{0}/shared_prefs; chmod 771 /data/data/{0}/shared_prefs; "
   "chmod 660 /data/data/{0}/shared_prefs/cfg.xml; restorecon -R /data/data/{0}; dumpsys deviceidle whitelist +{0}".format(PKG, u))
print(sh("am start -W -n %s/.MainActivity" % PKG, 90).strip().replace("\n", " | ")[-160:])
time.sleep(8)
def inside(cmd, t=30):
    """Runs a command as the device on the other end of the hotspot (its own network space)."""
    with open("ns.tmp", "w") as f:
        f.write(cmd + "\n")
    adb.push("ns.tmp", "/data/local/tmp/ns.sh")
    return sh("nsenter -t $(cat /data/local/tmp/lab.ns) -n sh /data/local/tmp/ns.sh", t)


print(sh("""ip link add vt0 type veth peer name vt1; ip addr add 10.98.0.1/24 dev vt0; ip link set vt0 up
ndc network interface add local vt0; ndc network route add local vt0 10.98.0.0/24
(unshare -n sleep 100000 > /dev/null 2>&1 &) ; sleep 1; N=$(pidof sleep | cut -d' ' -f1); echo $N > /data/local/tmp/lab.ns
ip link set vt1 netns $N""", 60))
print(inside("ip addr add 10.98.0.2/24 dev vt1; ip link set vt1 up; ip link set lo up; ping -c 1 -W 2 10.98.0.1 | tail -2"))
for i in range(45):
    if parse.listening(sh("cat /proc/net/tcp /proc/net/tcp6"), 8765):
        break
    time.sleep(2)
print("LinkMeter listens after", 2 * i, "s:", parse.listening(sh("cat /proc/net/tcp /proc/net/tcp6"), 8765))


def ask(what, secs=12):
    a = time.time()
    r = inside("printf '%s HTTP/1.0\\r\\nX-Token: %s\\r\\nContent-Length: 0\\r\\n\\r\\n' | timeout %d nc 10.98.0.1 8765" % (what, SECRET, secs), secs + 10)
    return r.split("\r\n\r\n")[-1].strip()[:4000] if "200" in r.split("\n")[0] or "409" in r.split("\n")[0] else "NO ANSWER " + r[:200], time.time() - a


def warp_field(tag, want):
    s, took = ask("GET /s")
    m = re.search(r'"warp":(\{[^}]*\})', s)
    got = m.group(1) if m else "(no warp field)" if s.startswith("{") else s
    ok = want in got
    if not ok:
        bad.append(tag)
    print("RESULT %s | %s | %s | %.1f s" % ("ok  " if ok else "BAD ", tag, got, took))


warp_field("status over the hotspot, WARP off", '"st":"off"')
sh("am start-foreground-service -n %s/standin.Vpn -a on" % WARP); time.sleep(5)
print("VPN up:", vpn())
warp_field("status over the hotspot, WARP on (no Shizuku here: whose it is is not known)", '"st":"?"')
r = sh("ip rule | grep -E 'tun|local_network' | head -12")
print(r)
s, took = ask("POST /act?name=warp_off")
print("warp_off asked over the hotspot (no Shizuku: must say so):", s[:300], "%.1f s" % took)
time.sleep(4)
s, _ = ask("GET /s")
print("status afterwards:", (re.search(r'"warp":\{[^}]*\}', s) or [s[:200]])[0])
sh("am start-foreground-service -n %s/standin.Vpn -a off" % WARP); time.sleep(3)
warp_field("status over the hotspot, WARP off again", '"st":"off"')
sh("pm uninstall " + WARP); time.sleep(62)
s, _ = ask("GET /s")
print("RESULT %s | without the 1.1.1.1 app the status has no word of it" % ("ok  " if s.startswith("{") and '"warp"' not in s else "BAD "))
print("crashes:", len(parse.crashes(sh("logcat -b crash -d"), PKG)))
print("\nRESULT bad cases:", bad or "none")
sys.exit(1 if bad else 0)

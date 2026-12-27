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
sh("touch /data/local/tmp/everything; chmod 644 /data/local/tmp/everything")
if not case("a VPN that takes everything is named as one", "warp on", True).endswith(" shut"):
    bad.append("shut"); print("RESULT BAD  not named")
sh("rm /data/local/tmp/everything")
case("off", "warp off", False)
print("Android's list:", sh("dumpsys vpn_management | head -6").replace("\n", " | "))
print("\n--- a phone with a PIN, locked: the helper alone (the app does not get here with a locked phone)")
print(sh("locksettings set-pin 1234").strip())
sh("input keyevent 223"); time.sleep(4)
case("helper alone, on, locked, screen off", "warp on", False, "ERR")
print(sh("input keyevent 224; locksettings clear --old 1234").strip()); time.sleep(2)
sh("wm dismiss-keyguard"); time.sleep(2)

print("\n=== the whole way: the tablet on the hotspot asks LinkMeter on the phone (its shell commands go to a waiting shell here, not to Shizuku)")
root()
print("LinkMeter with a waiting shell:", adb.install(where + "/shell.apk")[-40:])
cfg = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n    <string name=\"mode\">phone</string>\n    <set name=\"trusted\">\n        <string>%s</string>\n    </set>\n</map>\n" % SECRET
with open("cfg.tmp", "w") as f:
    f.write(cfg)
adb.push("cfg.tmp", "/data/local/tmp/cfg.tmp")
u = uid(PKG)
sh("am force-stop {0}; mkdir -p /data/data/{0}/shared_prefs; cp /data/local/tmp/cfg.tmp /data/data/{0}/shared_prefs/cfg.xml; chown -R {1}:{1} /data/data/{0}/shared_prefs; chmod 771 /data/data/{0}/shared_prefs; "
   "chmod 660 /data/data/{0}/shared_prefs/cfg.xml; restorecon -R /data/data/{0}; dumpsys deviceidle whitelist +{0}".format(PKG, u))
adb.push(where + "/probe.jar", "/data/local/tmp/probe.jar")
sh("ip addr add 198.51.100.10/32 dev lo; chmod 644 /data/local/tmp/probe.jar")
sh("(su 2000 sh -c 'exec nc -s 127.0.0.1 -p 9977 -L sh' > /dev/null 2>&1 &); (CLASSPATH=/data/local/tmp/probe.jar nohup app_process /system/bin Probe echo 198.51.100.10 > /data/local/tmp/echo.log 2>&1 &); sleep 2")
print("the waiting shell:", sh("ps -A -o USER,PID,LABEL,ARGS | grep 9977 | grep -v grep").strip())
print(sh("am start -W -n %s/.MainActivity" % PKG, 90).strip().replace("\n", " | ")[-160:])
time.sleep(4)
print(sh("am start-foreground-service -n %s/.SenderService" % PKG).strip())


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
for i in range(30):
    if parse.listening(sh("cat /proc/net/tcp /proc/net/tcp6"), 8765):
        break
    time.sleep(2)
print("LinkMeter listens after", 2 * i, "s:", parse.listening(sh("cat /proc/net/tcp /proc/net/tcp6"), 8765))


def ask(what, secs=12, body=""):
    a = time.time()
    r = inside("printf '%s HTTP/1.0\\r\\nX-Token: %s\\r\\nContent-Length: %d\\r\\n\\r\\n%s' | timeout %d nc 10.98.0.1 8765" % (what, SECRET, len(body), body, secs), secs + 10)
    r = r.replace("\r", "")
    return r.split("\n\n", 1)[-1].strip()[:6000] if re.match(r"HTTP/1\S+ (200|409)", r) else "NO ANSWER " + r[:200], time.time() - a


def warp_now():
    s, took = ask("GET /s")
    m = re.search(r'"warp":(\{[^}]*\})', s)
    return m.group(1) if m else "(no warp field)" if s.startswith("{") else s


def warp_field(tag, want):
    got = warp_now()
    if want not in got:
        time.sleep(2)
        got = warp_now()  # (whose VPN it is comes with the look after the first)
    ok = want in got
    if not ok:
        bad.append(tag)
    print("RESULT %s | %s | %s" % ("ok  " if ok else "BAD ", tag, got))


def locked():
    return "true" in sh("dumpsys trust | grep -o 'deviceLocked=[a-z]*' | head -1") or "deviceLocked=1" in sh("dumpsys trust")


def dark_and_locked():
    sh("input keyevent 223")
    for _ in range(20):
        time.sleep(1)
        if locked():
            return
    print("RESULT BAD  the phone does not lock")


def press(tag, on, want_vpn, words="", dark=None, lock=None, limit=40):
    sh("logcat -c")
    before = (awake(), locked())
    s, took = ask("POST /act?name=warp_" + ("on" if on else "off"))
    a, got, looks = time.time(), "", 0
    while time.time() - a < limit:
        got = warp_now()
        looks += 1
        if '"busy"' not in got and "NO ANSWER" not in got:
            break
        time.sleep(1)
    t = time.time() - a
    time.sleep(3)
    end = time.time() + 14  # a phone that went dark is locked by Android some seconds later (its own delay)
    while lock and not locked() and time.time() < end:
        time.sleep(1)
    after = (awake(), locked())
    ok = vpn() == want_vpn and words in got and after == (before if dark is None else (not dark, lock)) and "NO ANSWER" not in got
    if not ok:
        bad.append(tag)
    print("RESULT %s | %s | answered in %.1f s: %s | settled %.1f s later (%d looks): %s | VPN up: %s | awake, locked: %s -> %s\n    app: %s" % (
        "ok  " if ok else "BAD ", tag, took, s[:90], t, looks, got, vpn(), before, after, said()))


def relay(tag, want=None):
    r = inside("CLASSPATH=/data/local/tmp/probe.jar timeout 40 app_process /system/bin Probe ask 10.98.0.1 %s 198.51.100.10 2>&1 | tail -1" % SECRET, 60).strip()
    ok = want is None or r == want
    if not ok:
        bad.append(tag)
    print("RESULT %s | %s | %s" % ("ok  " if want and ok else "BAD " if not ok else "SEEN", tag, r))


warp_field("status over the hotspot, WARP off", '"st":"off"')
relay("Fast Wi-Fi's relay, no VPN", "TCP ok, UDP 4 of 4")
press("the tablet switches WARP on, phone unlocked, screen on", True, True, "WARP is on.")
warp_field("status over the hotspot, WARP on", '"st":"on"')
print(sh("ip rule | head -24"))
relay("Fast Wi-Fi's relay, the VPN leaves private networks out", "TCP ok, UDP 4 of 4")
press("and off", False, False, "WARP is off.")
sh("input keyevent 223"); time.sleep(3)
press("on, screen dark, no lock", True, True, "WARP is on.")
press("off, screen dark, no lock", False, False, "WARP is off.")

print("\n--- a VPN that takes the private networks too: it shuts the tablet out, so LinkMeter takes it back")
sh("input keyevent 224; wm dismiss-keyguard; touch /data/local/tmp/everything; chmod 644 /data/local/tmp/everything"); time.sleep(2)
press("on, a VPN that takes everything", True, False, "switched off again")
sh("rm /data/local/tmp/everything")
warp_field("the link is there again", '"st":"off"')
relay("Fast Wi-Fi's relay afterwards", "TCP ok, UDP 4 of 4")

print("\n--- locked with a PIN, none saved in LinkMeter")
print(sh("input keyevent 224; locksettings set-pin 1234; ").strip()); dark_and_locked()
print("locked:", locked(), "|", sh("dumpsys trust | head -12").replace("\n", " | ")[:300])
press("on, locked, no PIN saved: said at once", True, False, "no PIN is saved", limit=8)
print("\n--- the PIN saved in LinkMeter (the tablet's own way to save it)")
print(ask("PUT /screen/pinsave", body="1234"), ask("GET /screen/pinstate"))
press("on, locked, screen dark", True, True, "WARP is on.", True, True)
press("on again: nothing to do, the phone is not opened", True, True, "WARP is on.", True, True)
press("off, locked, screen dark", False, False, "WARP is off.", True, True)
sh("input keyevent 224"); time.sleep(2)
press("on, locked, screen lit", True, True, "WARP is on.", True, True)
dark_and_locked()
press("off again", False, False, "WARP is off.", True, True)
print("\n--- dark for a moment only, not locked yet; a VPN that takes everything: taken back although the phone has locked itself meanwhile")
sh("input keyevent 224; touch /data/local/tmp/everything; chmod 644 /data/local/tmp/everything; locksettings clear --old 1234; wm dismiss-keyguard; locksettings set-pin 1234"); time.sleep(3)
sh("input keyevent 223"); time.sleep(0.5)
print("locked:", locked())
press("on, dark, not locked yet, a VPN that takes everything", True, False, "switched off again", True, True, 60)
sh("rm /data/local/tmp/everything")
warp_field("the link is there again", '"st":"off"')
dark_and_locked()
print("\n--- a wrong PIN saved")
print(ask("PUT /screen/pinsave", body="9999"))


def lock_story(tag):
    w = sh("dumpsys window policy | grep -iE 'showing=|occluded|inputRestricted|secure=|KeyguardServiceDelegate' | tr '\\n' ' '")
    print("   lock | %s | awake %s, device locked %s | %s" % (tag, awake(), locked(), re.sub(r"\s+", " ", w)[:300]))


print("lock delay:", sh("settings get secure lock_screen_lock_after_timeout; locksettings get-disabled; dumpsys lock_settings | grep -iE 'auto|power_button|disabled' | head -8").replace("\n", " | "))
for wait in (2, 12):
    dark_and_locked(); time.sleep(wait)
    lock_story("%d s after it was locked" % wait)
    sh("input keyevent 224")
    for i in range(3):
        time.sleep(0.7); lock_story("woken")
    sh("S=$(wm size | grep -o '[0-9]*x[0-9]*' | tail -1); W=${S%x*}; H=${S#*x}; input swipe $((W/2)) $((H*85/100)) $((W/2)) $((H*20/100)) 250; sleep 0.7")
    lock_story("swiped up, no PIN")
dark_and_locked(); time.sleep(12)
press("on, locked, wrong PIN", True, False, "still locked", True, True)
lock_story("after the wrong PIN")
press("on, locked, wrong PIN, a second time", True, False, "", True, True)
print(ask("PUT /screen/pinsave", body="1234"))
time.sleep(35)
dark_and_locked()
press("on once the PIN is right again", True, True, "WARP is on.", True, True)
press("off", False, False, "WARP is off.", True, True)
print(sh("input keyevent 224; locksettings clear --old 1234").strip()); time.sleep(2)
sh("wm dismiss-keyguard; pm uninstall " + WARP); time.sleep(62)
s, _ = ask("GET /s")
print("RESULT %s | without the 1.1.1.1 app the status has no word of it" % ("ok  " if s.startswith("{") and '"warp"' not in s else "BAD "))
print("crashes:", len(parse.crashes(sh("logcat -b crash -d"), PKG)), [c["text"][:600] for c in parse.crashes(sh("logcat -b crash -d"), PKG)][:2])
print("\nRESULT bad cases:", bad or "none")
sys.exit(1 if bad else 0)

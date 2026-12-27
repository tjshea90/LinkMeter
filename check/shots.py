"""Pictures of every screen of the new version on one simulated device, nothing measured: python3 check/shots.py tablet|phone OLD.apk NEW.apk OUTDIR"""
import re
exec(compile(open("check/look_speed.py").read().split("\nphone = Phone()")[0], "check/look_speed.py", "exec"))
def snap(name):
    adb.shot("%s/%s.png" % (OUT, name))


phone = Phone()
phone.hotspot = True
sh("mkdir -p /data/local/tmp/lab; settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0; "
   "settings put system screen_off_timeout 1800000; settings put system font_scale %s; input keyevent 224; wm dismiss-keyguard" % ("1.2" if ROLE == "tablet" else "1.0"))
print(install(NEW))
start(); time.sleep(10)
at = bar()
if len(at) < len(TABS):
    sh("input keyevent 4"); time.sleep(2)
    at = bar()
print("bar:", sorted(at), "| on the screen:", [x[0][:40] for x in ui.nodes() if x[0]][:12])
snap("first")


def ask(tab, word, name):
    """Press a button that asks first, take the question's picture, and answer no (Back)."""
    ui.press(at[tab]); time.sleep(3)
    for _ in range(4):
        hit = [b for t, kind, b in ui.nodes() if t == word and b[3] < H * 0.92]
        if hit:
            ui.press(hit[0]); time.sleep(2.5); snap(name); sh("input keyevent 4"); time.sleep(1.5)
            return
        swipe(); time.sleep(1)
    print("not found:", word)


walk(at, "s-")
if ROLE == "tablet":
    ask("Home", "Hotspot off", "ask-hotspot-off")
    phone.hotspot = False
    ui.press(at["Home"]); time.sleep(9); snap("Home-off"); phone.hotspot = True
    sh("settings put system accelerometer_rotation 0; settings put system user_rotation 1"); time.sleep(9); snap("sideways-Home")
else:
    ask("Phone", "Stop", "ask-stop")
print("crashes:", len(parse.crashes(sh("logcat -b crash -d"), PKG)))

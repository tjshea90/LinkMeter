"""Only the cold start, old against new, in many short turns (A B B A A B B A ...): python3 check/starts.py tablet|phone OLD.apk NEW.apk OUTDIR"""
exec(compile(open("check/look_speed.py").read().split("\nphone = Phone()")[0], "check/look_speed.py", "exec"))
phone = Phone()
phone.hotspot = True
sh("mkdir -p /data/local/tmp/lab; settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0; "
   "settings put system screen_off_timeout 1800000; settings put system font_scale %s; input keyevent 224; wm dismiss-keyguard" % ("1.2" if ROLE == "tablet" else "1.0"))
got = {"old": [], "new": []}
for turn, which in enumerate(["old", "new", "old", "new", "new", "old", "old", "new", "new", "old", "old", "new", "new", "old"]):
    install({"old": OLD, "new": NEW}[which])
    start(); time.sleep(5)
    ms, work = [], []
    for _ in range(12):
        sh("am force-stop " + PKG); time.sleep(0.8)
        ms.append(start()); time.sleep(1.5)
        work.append(cpu())
    print(turn, which, "ms", sorted(ms), "processor", sorted(work), flush=True)
    if turn >= 2:  # the first two turns warm the machine up
        got[which].append((mid(ms) if "mid" in globals() else sorted(ms)[6], sorted(work)[6]))
for k in ("old", "new"):
    a = sorted(x[0] for x in got[k]); b = sorted(x[1] for x in got[k])
    print("RESULT", ROLE, k, "cold start ms, middle of 12, six turns:", a, "| processor time ms in the first 1.5 s:", b)

"""What the first picture of a cold start costs, for several versions in turn: python3 check/starts2.py tablet|phone OLD.apk NEW.apk OUTDIR ROUNDS (every other APK beside NEW named v-*.apk takes part)"""
import glob
exec(compile(open("check/look_speed.py").read().split("\nphone = Phone()")[0], "check/look_speed.py", "exec"))
ROUNDS = int(sys.argv[5]) if len(sys.argv) > 5 else 4
apks = {"old": OLD, "new": NEW}
apks.update({os.path.basename(f)[2:-4]: f for f in sorted(glob.glob(os.path.dirname(NEW) + "/v-*.apk"))})
phone = Phone()
phone.hotspot = True
sh("mkdir -p /data/local/tmp/lab; settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0; "
   "settings put system screen_off_timeout 1800000; settings put system font_scale %s; input keyevent 224; wm dismiss-keyguard" % ("1.2" if ROLE == "tablet" else "1.0"))
print(sh("dumpsys gfxinfo com.android.systemui | grep -i pipeline"))
KEYS = ["total", "layout", "record", "sync", "draw", "swap", "frame1", "main", "render"]


def first_frame():
    """The first frame's own times in ms, from Android's list of frames."""
    t = sh("dumpsys gfxinfo %s framestats" % PKG, 60)
    for part in t.split("---PROFILEDATA---")[1:]:
        rows = [l.strip().strip(",").split(",") for l in part.strip().splitlines() if "," in l]
        if len(rows) > 1 and rows[0][0] == "Flags":
            r = dict(zip(rows[0], [int(x) for x in rows[1]]))
            d = lambda a, b: round((r[b] - r[a]) / 1e6, 1)
            return {"layout": d("PerformTraversalsStart", "DrawStart"), "record": d("DrawStart", "SyncQueued"), "sync": d("SyncStart", "IssueDrawCommandsStart"),
                    "draw": d("IssueDrawCommandsStart", "SwapBuffers"), "swap": d("SwapBuffers", "FrameCompleted"), "frame1": d("PerformTraversalsStart", "FrameCompleted")}
    return {}


def threads():
    p = pid()
    out = {}
    for l in sh("for t in /proc/%s/task/*; do echo $(cat $t/comm) '|' $(cat $t/schedstat); done" % p).splitlines():
        m = re.match(r"(.*) \| (\d+) ", l)
        if m:
            n = m.group(1)
            k = "render" if n == "RenderThread" else "main" if n.startswith("com.tj") or n.endswith("linkmeter") else None
            if k:
                out[k] = round(int(m.group(2)) / 1e6, 1)
    return out


got = {k: [] for k in apks}
names = list(apks)
for rnd in range(ROUNDS + 1):
    order = names[rnd % len(names):] + names[:rnd % len(names)]
    if rnd % 2:
        order.reverse()
    for which in order if rnd else ["old", "new"]:  # the first round only warms the machine up
        install(apks[which])
        start(); time.sleep(4)
        turn = []
        for _ in range(10):
            sh("am force-stop " + PKG); time.sleep(0.7)
            n = {"total": start()}
            time.sleep(1.0)
            n.update(first_frame()); n.update(threads())
            turn.append(n)
        middle = {k: sorted(x[k] for x in turn if x.get(k) is not None) for k in KEYS}
        middle = {k: v[len(v) // 2] for k, v in middle.items() if v}
        print(rnd, which, middle, flush=True)
        if rnd:
            got[which].append(middle)
print("RESULT %-10s" % ROLE + "".join("%9s" % k for k in KEYS))
for which in names:
    print("RESULT %-10s" % which + "".join("%9s" % (lambda v: round(sum(v) / len(v), 1) if v else "-")([m[k] for m in got[which] if k in m]) for k in KEYS) + "   totals %s" % sorted(m["total"] for m in got[which]))

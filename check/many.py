"""An app left and shown again hundreds of times, in every order and pace, on a quiet and on a busy phone: how long each step takes and whether it is
ever lost. many.py NEW.apk APPS SEED"""
import random
import re
import sys
import time

import phone
from tab import Video

p = phone.make()
T = p.setup(sys.argv[1], ["%s/lab-%s.apk" % (sys.argv[2], n) for n in ("one",)])
seed = int(sys.argv[3]); random.seed(seed)
BASE = "&w=592&h=1024&dpi=170&br=3000000&fps=60&smart=1&fs=130&panel=1&mo=2&kb=1&dens=1&keep=600"
new = lambda: Video(T, "lab.one", BASE)


def read():
    p.clear(); p.app("lab.one", "read"); time.sleep(0.7)
    m = [x for x in (re.search(r"#(\d+) code=(\S*) ticks=(\d+)", l) for l in p.said("lab.one")) if x]
    return m[-1].groups()[:2] if m else None


def notes():
    x = str(T.ask("GET", "/probe", 120)[1]); m = re.search(r"\nLAB\n(.*?)\nLABEND", x, re.S)
    return "\n".join((m.group(1) if m else x[-1500:]).splitlines()[-14:] + [l[:300] for l in x.splitlines() if " app lab" in l][-5:]) + "\n" + p.sh("logcat -d -v time | grep 'HELPER off' | tail -3")


v = new(); v.wait(); time.sleep(2); p.app("lab.one", "type", text="4711"); time.sleep(1); was = read(); print("start:", was, v.said(), flush=True)
lost = slow = refused = again = 0; firsts = []; load = False; end = time.time() + 12 * 60; i = 0; p.sh("logcat -G 4M; logcat -c")
while time.time() < end and lost < 4:
    i += 1
    if i % 25 == 0:
        fresh = p.sh("logcat -d -v time | grep -c 'HELPER off'").strip(); again += int(fresh) if fresh.isdigit() else 0; p.sh("logcat -c")
        load = not load; p.sh("pkill yes"); print("  %d so far, busy next: %s, first picture %s" % (i, load, sorted("%.2f" % f for f in firsts)[-5:]), flush=True)
        if load:
            p.sh("for n in 1 2 3 4; do (yes > /dev/null 2>&1 &) ; done")
    mode = random.choice(("after", "after", "beside", "together", "silent"))
    stay = random.choice((0, 0.05, 0.2, 0.5, 1.2, 2.5)) if mode != "silent" else 7; gap = random.choice((0, 0.03, 0.2, 0.6, 1.5, 4))
    time.sleep(stay); old = v
    if mode in ("after", "silent"):
        old.stop(); time.sleep(gap); v = new()
    elif mode == "beside":
        v = new(); time.sleep(gap if gap < 1 else 0.1); old.stop()
    else:
        v = new(); old.stop()
    burst = 0
    if random.random() < 0.25:  # and that one is left again before it shows
        burst = random.choice((0.02, 0.1, 0.3, 0.5)); time.sleep(burst); o2 = v; v = new(); o2.stop()
    good = v.wait(2.8)
    if not good and v.ended is None:  # no picture yet: what the phone's display does right now
        dark = p.sh("dumpsys display | grep -iE 'LinkMeter|mWakefulness|mScreenState|mPendingScreen|mPowerRequest|mDisplayState|mCommittedState|mActualState|mDisplayBlanks' | cut -c1-260 | tail -45; echo ==POWER; dumpsys power | grep -iE 'groupId|wakefulness|LinkMeter' | cut -c1-240 | head -30; echo ==WINDOW; dumpsys window displays | grep -iE 'Display: mDisplayId|mSleeping|sleepToken|mCurrentFocus|mAwake|isSleeping|mAllSleepTokens|mDisplayInfo=' | cut -c1-240 | head -30; echo ==ACT; dumpsys activity activities | grep -iE 'Display #|SleepToken|isSleeping|mResumed|state=|ResumedActivity|nowVisible|sleeping' | cut -c1-200 | head -40; echo ==SF; dumpsys SurfaceFlinger | grep -iE -A6 'LinkMeter' | cut -c1-220 | head -70")
        good = v.wait(22)
    else:
        dark = ""
    if v.code is None and "Refused" in v.err:  # two requests that crossed on the way: the tablet asks again
        refused += 1; v = new(); good = v.wait(25)
    f = v.first or 99; firsts.append(f); kept = "kept" in v.head.get("x-caps", "")
    if not kept or not good or f > 4:
        w = read()
        print("%s %d: %s stay %.2f gap %.2f burst %.2f busy %s: first picture %.2f s, kept %s, %s, now %s" % ("LOST" if not kept or not good else "slow", i, mode, stay, gap, burst, load, f, kept, v.said(), w), flush=True)
        print("     notes:\n" + notes(), flush=True); print("     while there was no picture:\n" + dark[:12000], flush=True)
        if not kept or not good:
            lost += 1; print(p.sh("logcat -d -v time | grep -E 'VirtualDisplayAdapter|DisplayPowerController|DisplayDevice|LogicalDisplay|PowerGroup|SleepToken|PowerManager|lmnote|SurfaceFlinger|power mode|screen on|screen off|Unblocked|Transition requested|DeferredDisplay|Content Recording|setClientSurface|wm_|PhoneWindowManager|DisplayPolicy|KeyguardService' | sed 's/remoteTransitionInfo.*//' | cut -c1-210 | tail -170")[:34000], flush=True)
            p.app("lab.one", "type", text="4711"); time.sleep(1); was = read()
        else:
            slow += 1
    elif i % 10 == 0:
        w = read()
        if w != was:
            lost += 1; print("LOST %d: %s was %s" % (i, w, was), flush=True); p.app("lab.one", "type", text="4711"); time.sleep(1); was = read()
p.sh("pkill yes"); firsts.sort()
print("\n%d times: %d lost, %d slow, %d crossed, about %d times off and on; first picture middle %.2f, 95%% %.2f, 99%% %.2f, longest %s" % (i, lost, slow, refused, again, firsts[len(firsts) // 2], firsts[int(len(firsts) * 0.95)], firsts[int(len(firsts) * 0.99)], ["%.2f" % f for f in firsts[-8:]])); print("crashes:", p.crashes())
sys.exit(1 if lost else 0)

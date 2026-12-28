"""How long an app takes to show on a sleeping phone, the released LinkMeter and this branch in turn, with the story of each slow one. dark.py OLD.apk NEW.apk APPS"""
import re
import sys
import time

import phone
from tab import Ctl, Video

p = phone.make()
for turn in range(3):
    for which, apk in (("old", sys.argv[1]), ("new", sys.argv[2])):
        p.sh("am force-stop com.tj.linkmeter")
        T = p.setup(apk, ["%s/lab-%s.apk" % (sys.argv[3], n) for n in ("one",)] if turn == 0 and which == "old" else [])
        keep = "&w=592&h=1024&dpi=170&br=3000000&fps=60&smart=1&fs=100&panel=1&mo=2&kb=1" + ("&keep=600" if which == "new" else "")
        for i in range(5):
            code, j, t = T.ask("POST", "/screen/off"); time.sleep(5); p.sh("logcat -b main,system,events -c")
            state = re.sub(r"\s+", " ", p.sh("dumpsys power | grep -E 'mWakefulness=|Display Power: state'; dumpsys window | grep -E 'mKeyguardShowing|isKeyguardShowing|showing=' | head -3; dumpsys display | grep -E 'mScreenState|mActiveSf' | head -2"))
            v = Video(T, "lab.one", keep); c = Ctl(T); v.wait(); c.up()
            print("%s %d.%d: first picture %.2f s, touch %.2f s | off: %s %.1f s %s" % (which, turn, i, v.first or 99, c.took or 99, code, t, str(j)[:160]), flush=True)
            if (v.first or 99) > 4:
                print("   before:", state[:400])
                for l in p.sh("logcat -d -v time -b main,system,events | grep -iE 'Waking up|wakefulness|power_screen|screen_toggled|START u0|am_create_activity|wm_create|wm_on_resume|wm_resume|applab|Starting: |keyguard|input  *:|AndroidRuntime.*(entry|Calling)|LinkMeter' | grep -v adbd | cut -c1-210").splitlines()[:70]:
                    print("    ", l)
                print("   power:", [l for l in str(T.ask("GET", "/probe", 120)[1]).splitlines() if "Wake" in l][-3:])
            v.stop(); c.stop(); T.ask("POST", "/screen/appclose?app=lab.one&end=1"); time.sleep(3)

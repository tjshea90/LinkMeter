#!/usr/bin/env python3
"""Every /screen/... route that Screen.java handles must also be listed in Api.handle, or the phone answers 404 "unknown request"
(the "Run app" list failed that way on 2026-12-08: the handler existed, the route was not passed on to it)."""
import re, sys
base = "app/src/main/java/com/tj/linkmeter/"
screen = open(base + "Screen.java").read()
api = open(base + "Api.java").read()
handled = set(re.findall(r'case "(/screen/[a-z]+)"', screen))
passed = set(re.findall(r'case "(/screen/[a-z]+)"', api))
bad = sorted(handled - passed)
print("screen routes handled: %d, passed on by Api: %d" % (len(handled), len(passed & handled)))
if bad:
    print("FAIL: handled by Screen.java but not passed on by Api.handle: %s" % bad)
    sys.exit(1)
# round 76 (F2): the PIN that the tablet sends again once per run says so (sync=1), and the phone then keeps its count of wrong tries for the
# same PIN; a PIN the user saved (no sync) always starts the count again
sync = open(base + "PinSync.java").read()
save = screen[screen.index('case "/screen/pinsave"'):]
save = save[:save.index("break;")]
ensure = sync[sync.index("static void ensure("):]
if '/screen/pinsave?sync=1' not in sync or "push(c, pin, true," not in ensure or "push(c, pin, false, done)" not in sync \
        or not re.search(r'if \(!"1"\.equals\(r\.q\("sync"\)\) \|\| !p\.equals\(PhonePin\.get\(c\)\)\) \{\s*PhonePin\.set\(c, p\);', save):
    print("FAIL: the same PIN sent again must not reset the phone's count of wrong tries")
    sys.exit(1)
print("ok")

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
print("ok")

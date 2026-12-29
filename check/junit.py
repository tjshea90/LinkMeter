"""Counts and names what the preview tests said.   check/junit.py DIR"""
import glob, sys, xml.etree.ElementTree as ET
n = bad = skip = 0; t = 0.0
for f in glob.glob(sys.argv[1] + "/**/*.xml", recursive=True):
    r = ET.parse(f).getroot()
    for c in r.iter("testcase"):
        n += 1; t += float(c.get("time") or 0)
        if c.find("skipped") is not None: skip += 1
        e = c.find("failure") if c.find("failure") is not None else c.find("error")
        if e is not None:
            bad += 1; print("FAILED", c.get("classname"), c.get("name"), "|", (e.get("message") or "")[:300])
print("previews: %d tests, %d failed, %d skipped, %.0f s" % (n, bad, skip, t))

"""Builds the look with one thing taken out at a time: python3 check/variants.py OUTDIR (in the build job, after the ordinary build)."""
import os, shutil, subprocess, sys
J = "app/src/main/java/com/tj/linkmeter/"
V = {
    "noticks": [(J + "HotspotDial.java", "        cv.drawLines(ring, lit * 4, ring.length - lit * 4, tick);\n", ""), (J + "HotspotDial.java", "            cv.drawLines(ring, 0, lit * 4, tick);\n", "")],
    "nodial": [(J + "HomeTab.java", "        col.addView(dial, Ui.lp(act, 14));\n", "")],
    "oldtheme": [("app/src/main/AndroidManifest.xml", "@style/Look", "@android:style/Theme.DeviceDefault.NoActionBar")],
    "rrdot": [(J + "Look.java", "cv.drawCircle(b.left + size / 2f, b.exactCenterY(), size / 2f, p);",
               "cv.drawRoundRect(b.left, b.exactCenterY() - size / 2f, b.left + size, b.exactCenterY() + size / 2f, size * 0.49f, size * 0.49f, p);")],
    "regular": [(J + "Look.java", 'Typeface.create("sans-serif-light", Typeface.NORMAL)', "Typeface.DEFAULT")],
}
out = sys.argv[1]
for name, subs in V.items():
    for f, a, b in subs:
        s = open(f).read()
        assert s.count(a) == 1, (name, f, a, s.count(a))
        open(f, "w").write(s.replace(a, b))
    subprocess.run("GITHUB_RUN_NUMBER=$((100000 + GITHUB_RUN_NUMBER)) ./gradlew --no-daemon assembleRelease --console=plain 2>&1 | tail -4", shell=True, check=True, executable="/bin/bash")
    shutil.copy("app/build/outputs/apk/release/app-release.apk", out + "/v-" + name + ".apk")
    subprocess.run(["git", "checkout", "--"] + sorted({f for f, _, _ in subs}), check=True)
print(sorted(os.listdir(out)))

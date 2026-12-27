#!/usr/bin/env python3
"""Deliberate breakages of the glue between the screens and the tablet's Wi-Fi and the WARP switch (HomeTab, HotspotJoin, MainActivity, TabletWifi,
SettingsTab): each must make the NAMED scenario of WifiFollowPreviewTest or WarpPreviewTest (tools/uipreview) fail (or of JoinLinkPreviewTest, with the real Bluetooth link). The pure rules have their own:
`python3 tools/mutate_link.py join wififollow warp`. Run it after changing that code or those tests, WITH EVERYTHING COMMITTED, from a git worktree
(it restores each file with `git checkout -- <file>`, which would throw away uncommitted work in the main tree):
    git worktree add --detach /tmp/wt HEAD && python3 /tmp/wt/tools/mutate_wifi_glue.py; git worktree remove --force /tmp/wt
Every line must say "caught". python3 tools/mutate_wifi_glue.py [part-of-a-name ...] [--part 1/4]: only those; every 4th, for four at a time (each in its own
worktree). It uses the preview project's Gradle (about a minute each); PREVIEW_RUN=script uses "script TREE Class#test" instead, which must print "N tests, M failed"."""
import os, re, shutil, subprocess, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
J = "app/src/main/java/com/tj/linkmeter/"
GRADLE = "gradle" if shutil.which("gradle") else "../../gradlew"
W = "WifiFollowPreviewTest#"
V = "WarpPreviewTest#"
L = "JoinLinkPreviewTest#"
M = [
 ("the phone's final answer does not settle the Wi-Fi", J + "HomeTab.java",
  "            settleWifi(ok && !sentOnly, text);\n", "", W + "overBluetoothTheAnswerSwitchesTheWifiOff"),
 ("a Sent answer counts as confirmed", J + "HomeTab.java",
  "settleWifi(ok && !sentOnly, text);", "settleWifi(ok, text);", W + "aSentAnswerAfterTheScreenWasLeftConfirmsNothing"),
 ("the follow-up outcome ignores ok", J + "HomeTab.java",
  "settleWifi(o.ok, o.text);", "settleWifi(true, o.text);", W + "aGivenUpFollowUpLeavesTheWifiAlone"),
 ("the network at the press is not remembered", J + "HomeTab.java",
  "wifiNetworkAtPress = Reach.WIFI.equals(lastVia) ? TabletWifi.network(act) : TabletWifiRules.NO_NETWORK;",
  "wifiNetworkAtPress = TabletWifiRules.NO_NETWORK;", W + "theDyingHotspotNetworkIsTheHotspots"),
 ("the network now is not looked at", J + "HomeTab.java",
  "TabletWifi.on(act), before, TabletWifi.network(act));", "TabletWifi.on(act), before, TabletWifiRules.NO_NETWORK);", W + "hotspotOffLeavesAnotherNetworkAlone"),
 ("the user's setting is ignored (hotspot off)", J + "HomeTab.java",
  "TabletWifiRules.atPress(Cfg.wifiFollow(act), action,", "TabletWifiRules.atPress(true, action,", W + "theSettingOffLeavesTheWifiOnAfterHotspotOff"),
 ("the user's setting is ignored (hotspot on)", J + "HomeTab.java",
  "join.start(Cfg.wifiFollow(act), false, false);", "join.start(true, false, false);", W + "theSettingOffLeavesTheWifiAlone"),
 ("the Wi-Fi switch opens although the app is out of sight", J + "HomeTab.java",
  "TabletWifi.set(act, false, act::inFront,", "TabletWifi.set(act, false, () -> true,", W + "theOffSwitchIsNotOpenedWhileTheAppIsOutOfSight"),
 ("the tablet's half does not start with the press", J + "HomeTab.java",
  "        join.start(Cfg.wifiFollow(act), false, false);\n", "", W + "aWholePressFromTheFirstMoment"),
 ("a phone that refused is waited for", J + "HomeTab.java",
  "if (!Reach.mayBeDone(text)) {", "if (false) {", W + "aPhoneThatRefusesClosesTheSettings"),
 ("the button waits for the phone's first answer again", J + "HomeTab.java",
  ": BtLink.ready(act) || Net.wifi(act) != null);", ": false);", W + "aWholePressFromTheFirstMoment"),
 ("a press of Switch Wi-Fi on leaves a pending Wi-Fi off", J + "HomeTab.java",
  "        wifiWish = TabletWifiRules.Wish.NONE;\n        wifiNetworkAtPress = TabletWifiRules.NO_NETWORK;\n        bannerNoteAt",
  "        bannerNoteAt", W + "yourOwnWifiPressWinsOverAPendingWifiOff"),
 ("the card for an unreached phone has no Wi-Fi switch", J + "HomeTab.java",
  "if (Trouble.wifiFirst(k, TabletWifi.on(act))) {", "if (false) {", W + "theCardOffersTheWifiSwitchWhenThePhoneCannotBeReached"),
 ("the card for an unreached phone offers the Wi-Fi switch with the Wi-Fi on", J + "HomeTab.java",
  "if (Trouble.wifiFirst(k, TabletWifi.on(act))) {", "if (Trouble.wifiFirst(k, Boolean.FALSE)) {", W + "theUnreachedCardIsTheUsualOneWithTheWifiOn"),
 ("the settings are left open after the join", J + "HotspotJoin.java",
  "act.finishActivity(MainActivity.REQ_JOIN); // LinkMeter is in front again,", "// LinkMeter is in front again,", W + "aWholePressFromTheFirstMoment"),
 ("the network the tablet was on already counts as joined", J + "HotspotJoin.java",
  "network != networkBefore && Net.joined(act)", "Net.joined(act)", W + "settingsAskedForOnAnotherNetworkStayOpen"),
 ("a dark screen does not end the looking", J + "HotspotJoin.java",
  "return pm == null || pm.isInteractive();", "return true;", W + "aDarkScreenEndsIt"),
 ("settings that did not come up are taken as open", J + "HotspotJoin.java",
  "act.pauseCount() == pausesBefore) {", "false) {", W + "whenTheSettingsDoNotComeUpThePanelsAreTried"),
 ("coming back with the Wi-Fi off is not noticed", J + "HotspotJoin.java",
  "if (Boolean.FALSE.equals(TabletWifi.on(act)) && Net.wifi(act) == null) {", "if (false) {", W + "backWithTheWifiStillOff"),
 ("own looks go on behind the settings or another app", J + "HotspotJoin.java",
  "if (covers || refusedLook || !act.inFront()", "if (refusedLook", W + "theSettingsLookAloneAndADestroyEndsIt"),
 ("a refused look is asked again and again", J + "HotspotJoin.java",
  "            refusedLook = true;\n", "", W + "aRefusedLookOpensTheSettings"),
 ("LinkMeter stops working behind the settings", J + "MainActivity.java",
  "if (join != null && join.covers()) {\n            heldOverPause", "if (false) {\n            heldOverPause", W + "nothingGoesOnBehindForgottenSettings"),
 ("LinkMeter goes on for ever behind forgotten settings", J + "HotspotJoin.java",
  "        act.joinOver();\n", "", W + "nothingGoesOnBehindForgottenSettings"),
 ("Home destroyed behind the settings goes on", J + "MainActivity.java",
  "            outOfSight(); // destroyed behind", "            // destroyed behind", W + "theSettingsLookAloneAndADestroyEndsIt"),
 ("the late end of the looking cuts the Bluetooth link of another app's job", J + "MainActivity.java",
  "            if (late) {", "            if (false) {", L + "thePocketReturnAfterAHotspotPress"),
 ("the same, TikLive's", J + "MainActivity.java",
  "            if (late) {", "            if (false) {", L + "theTikLiveWakeWhileTheTabletJoins"),
 ("the tablet looks for a hotspot that the phone says is off", J + "HomeTab.java",
  "|| joinOnly && Boolean.FALSE.equals(hsNow)", "", W + "backFromTheSettingsThePhoneIsAskedAtOnce"),
 ("Hotspot on is ended by a status that still says off", J + "HomeTab.java",
  "|| joinOnly && Boolean.FALSE.equals(hsNow)", "|| Boolean.FALSE.equals(hsNow)", W + "backFromTheSettingsThePhoneIsAskedAtOnce"),
 ("a press of Hotspot on after the card's Wi-Fi button counts as that button's", J + "HomeTab.java",
  "        joinOnly = false;\n", "", W + "backFromTheSettingsThePhoneIsAskedAtOnce"),
 ("on the hotspot already, and still looking", J + "HomeTab.java",
  "Reach.WIFI.equals(s.via) && Net.wifi(act) != null || ", "", W + "onTheHotspotAlreadyTheLookingEndsWithTheAnswer"),
 ("Hotspot off does not end the looking", J + "HomeTab.java",
  "TabletWifiRules.wishOf(action) == TabletWifiRules.Wish.OFF && !join.covers()", "false", W + "hotspotOffEndsTheLooking"),
 ("WARP: the phone goes dark in the hand that has just opened it", J + "Warp.java",
  'sleepAgain[0] |= typed.startsWith("Unlocked") || dark && km.isKeyguardLocked();', 'sleepAgain[0] |= typed.startsWith("Unlocked") || dark;', "WarpPhonePreviewTest#aFingerThatOpensThePhoneKeepsIt"),
 ("WARP: the PIN is typed into a call", J + "Warp.java",
  ".getMode() != AudioManager.MODE_NORMAL) {", ".getMode() == 99) {", "WarpPhonePreviewTest#duringACallThePinIsNotTyped"),
 ("WARP: taken back without a look at the lock", J + "Warp.java",
  "            openLock(c, false, false, sleepAgain);\n", "            openLock(c, false, true, sleepAgain);\n", "WarpPhonePreviewTest#aVpnThatShutsTheTabletOutIsTakenBackFromALockedPhone"),
 ("WARP: taken back although LinkMeter is left out of the VPN", J + "Warp.java",
  "if (shut && !underVpn(c)) {", "if (false) {", "WarpPhonePreviewTest#aVpnThatLeavesLinkMeterOutStaysOn"),
 ("WARP: the phone stays open after the press", J + "Warp.java",
  "if (sleepAgain[0] && Screen.uses() == uses) {", "if (false) {", "WarpPhonePreviewTest#darkAndLockedWithTheSavedPin"),
 ("WARP: a Wake meanwhile is not respected", J + "Warp.java",
  "if (sleepAgain[0] && Screen.uses() == uses) {", "if (sleepAgain[0]) {", "WarpPhonePreviewTest#aWakeDuringTheSwitchStays"),
 ("the usual Hotspot off (only Sent) does not end the looking", J + "HomeTab.java",
  "TabletWifiRules.wishOf(action) == TabletWifiRules.Wish.OFF && !join.covers()", "!sentOnly && TabletWifiRules.wishOf(action) == TabletWifiRules.Wish.OFF && !join.covers()", W + "theDeepHotspotOffEndsTheLookingToo"),
 ("back on the same network, and still looking", J + "HotspotJoin.java",
  "networkBefore != TabletWifiRules.NO_NETWORK && TabletWifi.network(act) == networkBefore) {\n            end(", "false) {\n            end(", W + "backOnTheSameNetworkNothingIsLookedFor"),
 ("the settings come up over the question of Hotspot off", J + "HomeTab.java", "        join.noPage();\n", "", W + "noSettingsOpenOverTheHotspotOffQuestion"),
 ("the settings come up again and again", J + "HotspotJoin.java",
  "        mayOpen = false; // once per press", "        // once per press", W + "aLookThatFindsNothingOpensTheSettings"),
 ("the settings come up by themselves against the user's setting", J + "HotspotJoin.java",
  "        mayOpen = follow;\n", "        mayOpen = true;\n", W + "withTheSettingOffTheSettingsAreOnlyOffered"),
 ("back from the settings the phone is not asked", J + "HomeTab.java",
  "                    back.post(pollTask);\n", "", W + "backFromTheSettingsThePhoneIsAskedAtOnce"),
 ("a lost answer counts as a refusal", J + "HomeTab.java",
  "if (!Reach.mayBeDone(text)) {", "if (true) {", W + "aLostAnswerIsNotARefusal"),
 ("any network is called the hotspot", J + "HomeTab.java",
  "? JoinRules.JOINED_LINE :", "? \"Tablet: on the hotspot.\" :", W + "anotherNetworkIsNotCalledTheHotspot"),
 ("an opened panel is called done", J + "TabletWifi.java",
  "shown ? TabletWifiRules.Way.ASKED", "shown ? TabletWifiRules.Way.DONE", W + "hotspotOffOpensAndroidsSwitchWhenAndroidRefuses"),
 ("the switch in Settings stores nothing", J + "SettingsTab.java",
  "(b, on) -> Cfg.setWifiFollow(act, on));", "(b, on) -> { });", W + "theSettingsSwitch"),
 ("WARP: the switch does not go back after a press that came to nothing", J + "HomeTab.java",
  "        if (warping) {\n            warp.show(", "        if (warping || warpWanted) {\n            warp.show(", V + "aPressThatCameToNothingGoesBack"),
 ("WARP: a tab change forgets the press", J + "HomeTab.java",
  "        if (warping) {\n            warp.show(", "        if (false) {\n            warp.show(", V + "aTabChangeKeepsThePress"),
 ("WARP: shown before the phone says it has the app", J + "HomeTab.java",
  "warp.view.setVisibility(w == null ? View.GONE : View.VISIBLE);", "warp.view.setVisibility(View.VISIBLE);", V + "nothingWithoutTheApp"),
 ("WARP: off again until the next status", J + "HomeTab.java",
  "                saidWarp(action.equals(\"warp_on\"));\n", "", V + "overBluetoothTheAnswerIsTheResult"),
 ("WARP: usable while the one VPN place is LinkMeter's own", J + "HomeTab.java",
  "boolean may = can && WarpRules.usable(st);", "boolean may = can;", V + "theOtherStates"),
 ("WARP: on again when off was pressed", J + "HomeTab.java",
  "send(on ? \"warp_on\" : \"warp_off\",", "send(\"warp_on\",", V + "onOverTheHotspot"),
]
args = sys.argv[1:]
part, parts = 1, 1
if "--part" in args:
    i = args.index("--part")
    part, parts = (int(x) for x in args[i + 1].split("/"))
    del args[i:i + 2]
only = args
OWN = os.environ.get("PREVIEW_RUN", "")


def failed_tests(test):
    """How many tests failed; None: it did not compile or did not run."""
    if OWN:
        out = subprocess.run([OWN, ROOT, test], capture_output=True, text=True, timeout=1200)
        m = re.search(r"(\d+) tests?, (\d+) failed", out.stdout)
        return int(m.group(2)) if m and int(m.group(1)) > 0 and "error:" not in out.stdout else None
    # The verdict comes from the test's own report, not from an exit code: tools/preview.sh ends with "ls out/*.png", which fails
    # where nothing was drawn yet (a fresh worktree), and a breakage would then count as caught although the test passed.
    cls, name = test.split("#")
    report = os.path.join(ROOT, "tools/uipreview/app/build/test-results/testDebugUnitTest/TEST-com.tj.linkmeter.%s.xml" % cls)
    if os.path.exists(report):
        os.remove(report)
    subprocess.run([GRADLE, "--no-daemon", "-q", ":app:testDebugUnitTest", "--tests", "com.tj.linkmeter." + cls + "." + name], cwd=os.path.join(ROOT, "tools/uipreview"),
                   capture_output=True, text=True, timeout=1200)
    if not os.path.exists(report):
        return None
    head = re.search(r'failures="(\d+)" errors="(\d+)"', open(report).read())
    return int(head.group(1)) + int(head.group(2))


todo = [m for m in M if not only or any(o in m[0] for o in only)][part - 1::parts]
for name, f, old, new, test in M:
    assert old in open(os.path.join(ROOT, f)).read(), "pattern not found for: " + name
caught = missed = 0
for name, f, old, new, test in todo:
    path = os.path.join(ROOT, f)
    t = open(path).read()
    open(path, "w").write(t.replace(old, new, 1))
    try:
        n = failed_tests(test)
    finally:
        subprocess.run(["git", "checkout", "--", f], cwd=ROOT)
    if n is None:
        print("DOES NOT COMPILE  %s" % name)
        missed += 1
    elif n:
        caught += 1
        print("caught   %-72s by %s" % (name, test.split("#")[1]))
    else:
        missed += 1
        print("MISSED   %-72s (%s passed)" % (name, test.split("#")[1]))
    sys.stdout.flush()
print("%d caught, %d missed" % (caught, missed))

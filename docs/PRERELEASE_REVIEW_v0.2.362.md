# Fresh-context review of the change after v0.2.357 (hotspot button + WARP switch)

Reviewer: separate session, fresh context, 2026-12-27. Read: `/home/claude/mut4` (9bd2c50), compared with `/home/claude/lm357` (v0.2.357).
No High finding. Three Medium (R1, R2, R3: reproduced on the new code, not there in v0.2.357), seven Low.
Paths are under `app/src/main/java/com/tj/linkmeter/` unless a folder is given.

## Findings

| # | Severity | File : line | What happens, exact steps | How known | Smallest fix |
|---|---|---|---|---|---|
| R1 | **Medium** | `MainActivity.java:103` `joinOver()`, `:114` `outOfSight()`, `:121` | The held pause now gets its end LATE (2.5 s after the looking is over, LinkMeter out of sight) and calls `BtLink.closeSoon()`, which cuts the process's one Bluetooth connection under a background job. Steps: tablet Wi-Fi off, Hotspot on, Android's settings open, Home key, then the Launcher's pocket return or a TikLive wake within the 2 minutes; the looking ends (screen dark, joined, 2 min). The job fails: "POCKET RETURN FAILED, the phone could not be reached, so nothing was changed on it" (the phone is not put to rest, its hotspot stays on); TikLive: "closed on this tablet while asking" | Reproduced: `ReviewBtTest#thePocket`, `#theTik` (real Home, BtLink, LinkClient/LinkServer, PocketJob, TikLiveWakeJob; the radio is a loopback socket). v0.2.357: both go through | In `outOfSight()` keep `boolean late = heldOverPause;` before it is cleared; when late: `new Thread(BtLink::closeWhenFree, "linkmeter-bt-close").start();` instead of `closeSoon()`. Tried: both jobs go through |
| R2 | **Medium** | `HomeTab.java:668` `paintCard()`, `:612` `show()` | `join.active()` comes before what the phone says, and nothing ends the looking when the phone says otherwise. Up to 2 min the card says "Joining the phone's hotspot… looking" and hides the useful buttons. (a) First call not answered, card "The tablet's Wi-Fi is off", Switch Wi-Fi on, Wi-Fi on, Back; the phone answers "hotspot off": no "Turn the hotspot on", no "Ask again". (b) Hotspot on, not joined yet, then Hotspot off: phone answers "The hotspot is off", card keeps "Phone: its hotspot is on.", 3 more radio looks. (c) Tablet IS on the hotspot, card "The phone answered over Bluetooth this time", Wi-Fi settings, Back: 2 min "looking", 4 radio looks beside the chip "Hotspot", then "has not found the phone's hotspot in two minutes" | Reproduced: (a) `ReviewBackTest` on both versions (v0.2.357 shows "The phone's hotspot is off, Turn the hotspot on"), (b) `ReviewR72Test#e`, `#f`, (c) `#b` | Three small stops with `End.NOTHING`, each only when `!turningOn && !join.covers()`: when an answer came over the hotspot (`Reach.WIFI`); when the phone says "off" and this looking came from the card's Wi-Fi buttons (`joinHotspot`; a flag, cleared in `turnOn()`); when an action with `wishOf(action) == OFF` succeeded. Do NOT simply stop on "off" after Hotspot on: the phone's flag may lag behind its answer, and `theLookingEndsByItself` then fails (tried). Diff: `/home/claude/revfix2` |
| R3 | **Medium** | `HomeTab.java:368` `onShow()` (`if (polling) return;`) | Back from settings opened by "Switch Wi-Fi on" / "Wi-Fi settings", the phone is no longer asked at once: the next question comes at the pace of before (15 to 60 s over Bluetooth) | Reproduced: `ReviewBackTest`: 28 s, v0.2.357 within 1 s | In that branch: `touched()`, then under `chain` remove and post `pollTask`. Tried: at once |
| R4 | Low | `HotspotJoin.java:266` `tick()`, `HomeTab.java:685` | Any new Wi-Fi network counts as the hotspot. With another saved network in range the tablet joins that one first: settings closed, looking over, card "Tablet: on the hotspot." while the phone is still ending airplane mode | Reproduced: `ReviewR72Test#g` | Say "Tablet: on a Wi-Fi network." until the phone has answered over it |
| R5 | Low | `HomeTab.java:1102` | A LOST answer ("may or may not have done it") is handled as a refusal: settings closed, looking stopped, although the phone's hotspot comes on | Reproduced: `ReviewR72Test#c` | Carry "may have done it" (the three texts at `BtLink.java:390-404`) through `Reach.Result`, and do not stop then |
| R6 | Low, **not known: try it on the phone** | `docs/WARP.md:39`, `WarpRules.java:120-121`, `FastRelayCore.java:816, 870` | "LinkMeter's own link stays" and "this tablet's Fast Wi-Fi go through Cloudflare" hold for TCP. The relay's one UDP socket (all UDP and EVERY DNS answer to the tablet) is unmarked, so Android looks in the VPN's routes (rule 13000) before the local network's (20000). If the 1.1.1.1 app's VPN covers private addresses, Fast Wi-Fi has no DNS while WARP is on; it would then be Medium | Read: Android's netd (RouteController, FwmarkServer); Cloudflare's pages do not say what the consumer app routes | Move the claim under "Not known until the phone has tried it"; test Fast Wi-Fi with WARP on |
| R7 | Low | `Warp.java:94-98` `owner()` | `askedNetwork` is set before the helper answers. One failed helper call and that VPN's owner is never asked again: the switch stays greyed, "whose it is could not be read", until the VPN reconnects or the phone app restarts | Read | Allow another try after a minute |
| R8 | Low | `HomeTab.java:991-1003` `paintWarp()` | WARP pressed, another tab and back while it is on its way: the rebuilt switch shows off with an empty line | Reproduced: `ReviewR72Test#d` | When `warping`, show the pressed state and "Connecting…" / "Disconnecting…" |
| R9 | Low (test) | `tools/uipreview/.../WarpPreviewTest.java:115` | `overBluetoothTheAnswerIsTheResult` fails here in 9 of 10 runs (7 of 7 on this checkout). It waits longer than its own 700 ms delay, and the pretend phone still says "off". The app is right | Run | Let the pretend phone's status say "on" once asked, or check before the delayed status |
| R10 | Low (docs) | `docs/WARP.md:28-29`, `docs/WIFI_FOLLOWS_HOTSPOT.md:151-152`, `docs/USER_GUIDE.md:45` | Quick settings stay open until the VPN is up (up to 14 s), not "about a second". Leaving with the Home key from Android's settings does not end the looking: it goes on up to 2 min (31 Bluetooth calls measured, v0.2.357: 0), then nothing | Read; measured with `ReviewR72Test#h` | Correct the three sentences |

## What was done about each (same day, before the release)

| # | Done | Test |
|---|---|---|
| R1 | Fixed as proposed: a late end closes Bluetooth only after the request that is on it (`MainActivity.outOfSight`, `BtLink.closeWhenFree`) | `JoinLinkPreviewTest` (the reviewer's own test with the real link, kept): the pocket return ends DONE, TikLive's wake keeps its link |
| R2 | Fixed as proposed, in three places (`HomeTab.show`, `send`, `joinOnly`). One condition more: an answer over the hotspot ends the looking only if the tablet is on a Wi-Fi network | `backFromTheSettingsThePhoneIsAskedAtOnce`, `onTheHotspotAlreadyTheLookingEndsWithTheAnswer`, `hotspotOffEndsTheLooking` |
| R3 | Fixed as proposed (`HomeTab.onShow`) | `backFromTheSettingsThePhoneIsAskedAtOnce` |
| R4 | Fixed: "Tablet: on Wi-Fi, asking the phone over it." (`JoinRules.JOINED_LINE`) | `anotherNetworkIsNotCalledTheHotspot` |
| R5 | Fixed: the two sentences of a lost answer are constants (`Reach.MAY_BE_DONE`, `MAY_BE_DOING`), `Reach.mayBeDone` tells them from a refusal; the looking goes on | `aLostAnswerIsNotARefusal`, `ReachTest.lostAnswers` |
| R6 | Said in `docs/WARP.md` as not known; tried on a simulated phone (HANDOFF, round 72) | `check/warp_phone.py` on the branch `claude/hotspot-warp-r72-check` |
| R7 | Fixed: asked again after a minute (`Warp.owner`) | read |
| R8 | Fixed: the switch, built anew, shows the press (`HomeTab.paintWarp`) | `WarpPreviewTest#aTabChangeKeepsThePress` |
| R9 | Fixed: the pretend phone's status takes longer than the look at the switch | 6/6 |
| R10 | The three sentences are corrected | |

**Found after the review, on a simulated Android 17 phone, and fixed too:** on a phone locked with a PIN no press reaches a tile, and the helper's question "is it locked?" threw an
exception that the user would have read. Now LinkMeter looks before it presses and, with the PIN saved for it, opens the phone for the press and locks it again (`Warp.set`,
`WarpRules.lock`; `docs/WARP.md`).

Each fix has a deliberate breakage in `tools/mutate_wifi_glue.py` or `tools/mutate_link.py`; all are caught.

## The recheck of those fixes (a second fresh reviewer, 48c673e): no High, no Medium, nine Low

| # | What | Done | Test |
|---|---|---|---|
| F1 | "Hotspot off" in its usual form is only answered "Sent", and the tablet went on looking | Fixed as proposed (`HomeTab.send`) | `theDeepHotspotOffEndsTheLookingToo` |
| F2 | On the hotspot, but the phone answers over Bluetooth only; Wi-Fi settings, Back: two minutes of looking for nothing | Fixed as proposed (`HotspotJoin.resumed`) | `backOnTheSameNetworkNothingIsLookedFor` |
| F3 | A finger or a Wake that opened the phone while WARP was at work: the phone went dark afterwards | Fixed as proposed (`Warp.openLock`) | `WarpPhonePreviewTest` `aFingerThatOpensThePhoneKeepsIt`, `aWakeThatWasOnItsWayStays` |
| F4 | During a call the PIN would have been typed into the call's screen | Fixed as proposed: refused with the reason | `duringACallThePinIsNotTyped` |
| F5 | A phone that locks itself while "on" is being taken back | Fixed as proposed (`Warp.takeBack`) | `aVpnThatShutsTheTabletOutIsTakenBackFromALockedPhone`; also on the simulated phone |
| F6 | LinkMeter left out of the VPN by the user: "on" was taken back without need | Fixed as proposed (`Warp.underVpn`) | `aVpnThatLeavesLinkMeterOutStaysOn` |
| F7 | A work profile's VPN could be taken for the user's own | Fixed as proposed: the network the process itself is on comes first (`WarpHelper.vpn`) | read |
| F8 | The Wi-Fi was asked about at every status, also when nobody looks | Fixed as proposed (`HomeTab.show`) | read |
| F9 | `JoinLinkPreviewTest`: one test's job ran into the next one | Fixed: it waits for the end of the job | 2/2 |

**Added after the recheck, from the simulated tablet's times:** with the Wi-Fi on, LinkMeter's own four looks could be spent before the tablet had joined, and then nobody looked for a long time
(65 s, or not within 100 s; v0.2.357 did the same). Now Android's Wi-Fi settings take over 10 seconds after the first look that followed the phone's "on" (`JoinRules.pageAfterAll`), once per
press and only with the setting "Switch the tablet's Wi-Fi with the hotspot" on (`aLookThatFindsNothingOpensTheSettings`, `withTheSettingOffTheSettingsAreOnlyOffered`, `aRefusedLookOpensTheSettings`).

**On the simulated devices with that** (runs 52068004332 and 52069832559 of the check branch; the simulated access point can be joined only about 19 s after it comes up): Wi-Fi off at the
press: on the network after 28 s, as v0.2.357. Wi-Fi on: 35 s against 71 s, and 65 to 68 s against 71 s or not within 100 s when the hotspot came up 40 s after the press. The settings closed by themselves
every time, 20 to 40 ms of processor time in the 20 s after leaving. The phone's 40-odd WARP cases all right, app-lab's six ordinary jobs green, no crash.

## A third fresh reviewer, on the lines that are newer than the recheck (48c673e..91d9f59): no High, no Medium, one Low

| # | What | Done | Test |
|---|---|---|---|
| D1 | "Hotspot off" or Standby pressed while the tablet still looks: the settings could open by themselves over the question, or before the phone's answer, and the looking then went on | Fixed as proposed (`HotspotJoin.noPage`, `HomeTab.confirmOff`) | `noSettingsOpenOverTheHotspotOffQuestion` |

It also ran 152 cases and 120 random orders of the new opening, and 88 random orders of the WARP lock handling (Wake, Sleep, finger, call, wrong PIN): the phone never left open or lit, never "busy" for
good. Left as they are, with the reason: a call that begins in the two seconds between the look for a call and the PIN gets the PIN (Wake has had the same gap); how quickly One UI locks after its
sleep key is known only on the phone.

## Checked and found right

- **HotspotJoin / JoinRules:** double taps, the quiet thread, Stop, tab change, dark screen, activity destroyed, Back, settings that do not come up; the request-code numbers do not clash.
- **Battery:** nothing asks, scans or holds a wake lock after the end; bounded by 120 s + 2.5 s. Random use of the real screens (about 22 seeds of 110 to 160 steps): no exception, nothing stuck, nothing running 130 s after leaving.
- **Android 10 facts:** four looks in two minutes, the results of any scan are used, the settings screen can be closed with `finishActivity` (LineageOS 17.1 source).
- **Hotspot off / Standby** Wi-Fi-off path; the phone's 0.3 s answer and 0.25 s radio look.
- **WARP switch:** only for paired tablets; the Launcher and TikLive doors cannot send it; the tile name is checked and passed as an argument (no shell); it presses only when the state differs, reads the result back, puts everything back in `finally`; refused while the Activity Log runs; the busy flag is always reset; its cost in the status is a few cheap calls.
- **Old and new versions mixed:** no "warp" in the status means no line; protocol unchanged.
- **Small tablet:** screen-thread work is small, repaint only on change.
- **Runs on 9bd2c50:** type check exit 0; `tools/test.sh` 122 sections exit 0; WifiFollowPreviewTest 39/39, DeepSleepPreviewTest 13/13, FastPreviewTest 33/33, WarpPreviewTest 4/5 (R9).
- **With the fixes for R1, R2 and R3 together** (`/home/claude/revfix2`): type check exit 0; WifiFollowPreviewTest 39/39, DeepSleepPreviewTest 13/13; `ReviewBtTest` pocket return DONE and TikLive goes on; `ReviewBackTest` and `ReviewR72Test#b, #e, #f` show the right card; random use s1, s3, m2, m6 pass.

## Not checked

No device and no emulator: the real 1.1.1.1 tile, One UI 9, Shizuku, the tablet's real join times, Bluetooth and Wi-Fi scanning at the same time, the settings really closing on the tablet, WARP's real routes. No Gradle/R8 build.

## Throw-away material (mine, not to be shipped)

`/home/claude/mut4/tools/uipreview/app/src/test/java/com/tj/linkmeter/Review{Bt,Back,R72,Monkey}Test.java` (uncommitted; `ReviewR72Test#a` fails by itself, replaced by ReviewBtTest), `/home/claude/revfix2` (the three fixes; compare with mut4), `/home/claude/revfix` (an earlier R2 fix that breaks `theLookingEndsByItself`: do not use), `/home/claude/rev357`, `/home/claude/review/findings-working-notes.md`.

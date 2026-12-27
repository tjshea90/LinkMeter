# The tablet's Wi-Fi follows the phone's hotspot

**The user's request (2026-11-11):** "When I press turn Hotspot on from my tablet to turn the phone Hotspot on, automatically turn on my
tablet wifi. When I turn the phone Hotspot off from the tablet, automatically turn off my tablet wifi."

**Status:** Hotspot OFF works as described here. Hotspot ON was built anew in round 72 (2026-12-27): **the last section of this page is what
holds for it**; what the older sections say about ON (after the phone's answer, the panel, `atSent`) is history.

## The fact that shapes it (from the code and the Android sources, not measured on the tablet)

**Android 10 does not let an app switch Wi-Fi.** The tablet is Android 10 and the app targets SDK 34. For an app that targets Android 10
or newer, `WifiManager.setWifiEnabled()` answers `false` and does nothing (the Wi-Fi service checks the caller's target SDK), whatever
permissions it holds. The boot flow already ran into this (`BootSection.openWifi`). So "automatic" can only mean: try every way there is,
read the state back, and when none works open Android's own Wi-Fi switch for **one tap** of the user. The screen never claims more than it
read back.

## What it does

| The user presses | The tablet's Wi-Fi |
|---|---|
| **Hotspot on** (Home: the card's "Turn the hotspot on", or the Switches card's "Hotspot on") | wanted ON **from the press on**, and looking for the hotspot until it has joined (round 72, last section) |
| **Hotspot off**, or **Standby** (the hotspot goes off with the screen) | wanted OFF, after the phone has said its hotspot is off (or its status showed it) |
| anything else (Screen, the phone's own Wi-Fi, Restart hotspot, power) | not touched |

The ways, in this order (`TabletWifi.set`), each one checked by reading the Wi-Fi state back (`WifiManager.getWifiState`, "coming on" counts
as on, "going off" as off, anything else is "not known" and never acted on):
1. the direct call (works only where Android allows it; on this tablet it answers false at once);
2. **Shizuku on the tablet**, if it runs there and LinkMeter is allowed in it: `svc wifi enable|disable` (never asks for anything; the
   tablet has no button that asks Shizuku for LinkMeter's permission, so on a normal tablet this way is simply skipped);
3. **Android's own Wi-Fi panel** (`Settings.Panel.ACTION_INTERNET_CONNECTIVITY`, the Wi-Fi settings if there is no panel): the usual outcome,
   and said as what it is: "Switch the tablet's Wi-Fi on in the panel that opened: Android does not let an app do it by itself."

The result is added to the line under the Home buttons: "The tablet's Wi-Fi is on." only after a read-back; the panel sentence when the
user was asked; "LinkMeter could not switch the tablet's Wi-Fi on. Do it in Android's quick settings." when nothing worked and nothing
could be opened (for example the app was not in front: Android 10 lets an app open a screen only then).

## The rules (`TabletWifiRules`, pure, `tools/test/TabletWifiRulesTest.java`)

- Decided at the press (`HomeTab.send`): the user's setting is on, the action asks something of the Wi-Fi, and the Wi-Fi is not already
  as wanted (and its state is known). Also remembered: the Wi-Fi **network** the tablet was on, **if the phone answered over it** at the
  last look (so it was the phone's hotspot).
- Carried out only when the phone's switch is **confirmed** (`settleWifi`): a final "ok" answer (over Bluetooth the phone acts before it
  answers), or a follow-up outcome with ok (the phone's status showed it, or it no longer answers after a hotspot-off). A switch the phone
  refused, a "Sent" nobody confirmed, a follow-up that gave up and a Home screen that was left confirm nothing: the Wi-Fi is left alone.
  **One exception, for ON only (since 2026-11-12, `TabletWifiRules.atSent`):** when the phone took "Hotspot on" and answered "Sent" (it
  acts after the answer; a phone in airplane mode does so), the Wi-Fi switch opens right then. See the last section.
  (The phone can also answer ok with a hedge, "The phone was asked to switch the hotspot off. It does not say whether it is off." That counts
  as ok. It only arises over Bluetooth, where the tablet is not on the hotspot's own Wi-Fi: the usual Hotspot off while connected is answered
  "Sent" and then checked against the phone's status. Over Bluetooth the Wi-Fi it would switch off was carrying no hotspot, so nothing is lost.)
- **ON**: only when it is still off then (it may have come on by itself).
- **OFF**: only when it is still on, **and** the tablet is on no Wi-Fi network, or still on the very network the phone answered over at the
  press (the hotspot, going away). A tablet that fell onto **another** network (the home router) keeps its Wi-Fi; the line says
  "The tablet's Wi-Fi was left on: the tablet is on another network."
- The setting `Cfg.wifiFollow` (Settings > This tablet > "Switch the tablet's Wi-Fi with the hotspot") is the master switch, on by default.

## Why the panel opens AFTER the phone's answer, not at the press (for OFF; for ON until round 72)

Pausing the app (the panel covers it) runs `MainActivity.onPause`, which closes the Bluetooth socket (`BtLink.closeSoon`). Opening the
panel while the Bluetooth call that switches the hotspot is still on its way would kill that call, although the phone may already have
carried the action out. So the Wi-Fi step comes after the answer; the cost is a few seconds, which the tablet needs anyway to find the
hotspot once the phone has switched it on.

## Home, the other two changes

- The meter "Tablet Wi-Fi to phone" says **Off** ("the tablet's Wi-Fi is switched off") for a switched-off Wi-Fi (it said "Not connected: join
  the phone's hotspot").
- A hotspot that is **on** while the tablet's Wi-Fi is **off** gets its own card: "The hotspot is on, but the tablet's Wi-Fi is off" with a
  **Switch Wi-Fi on** button (the same steps as above). The old card said the tablet joins the hotspot by itself, which cannot happen then.
- (2026-11-12) A phone that **cannot be reached** while the tablet's Wi-Fi is **off**: the card is "The tablet's Wi-Fi is off" with
  **Switch Wi-Fi on** and Ask again (`Trouble.wifiFirst`; it had only Ask again). A hotspot that is on while the tablet's Wi-Fi is on but
  has not joined it: the card has **Wi-Fi settings** next to Ask again (its text already sent the user there).

## Tests

- `tools/test/TabletWifiRulesTest.java` (in `tools/test.sh`): every combination of setting, action, Wi-Fi state at the press and at the
  result, network at the press and now (2,595 checks); the words never say "is on/off" without a read-back.
- `python3 tools/mutate_link.py wififollow`: 26 deliberate breakages of the rules, all must be caught.
- `tools/preview.sh --tests com.tj.linkmeter.WifiFollowPreviewTest` (21 scenarios): the real `HomeTab` and `TabletWifi` against the pretend
  phone (`PreviewTest.Pretend`), Robolectric's pretend Wi-Fi manager (it, unlike Android 10, lets the app switch Wi-Fi:
  `TabletWifi.refusedForTest` stands for the real Android), and a pretend list of Wi-Fi networks: Hotspot on switches it / opens the panel /
  leaves it alone (phone refused, setting off, already on, app out of sight); Hotspot off and Standby switch it off; another network, a
  screen that was left, a "Sent" answer after the screen was left and a follow-up that gave up leave it alone; the new card, the meter and
  the Settings switch. Pictures: `tools/uipreview/out/state-home-wifi-*.png`, `state-settings-wifi-follow.png`.
- `python3 tools/mutate_wifi_glue.py`: deliberate breakages of `HomeTab`, `HotspotJoin`, `MainActivity`, `TabletWifi` and `SettingsTab` (run with
  everything committed), each must make a named scenario above fail.

## Not built (ask the user first)

- **Zero taps.** Only possible with a tiny second app that targets API 28: an app that targets below Android 10 may still switch Wi-Fi.
  It would be one more Gradle module whose APK is embedded in this one, installed once through the same installer path the Updater uses,
  and started by an explicit intent from LinkMeter (an explicit start works for an app that was never opened); `TabletWifi` would try
  it first. It is a second app on the tablet, it cannot be tried here, and it only matters if one tap is not acceptable to the user.
- Android's own "Turn on Wi-Fi automatically" (Wi-Fi preferences) may bring the Wi-Fi on near the saved hotspot with no tap at all; it is
  Android's, not LinkMeter's, and has not been tried.
- A card "Switch Wi-Fi on" for a tablet that cannot reach the phone at all because its Wi-Fi **and** the Bluetooth link are off (the
  meter says "Off" there now).

## 2026-11-12: "the WiFi setting didn't show up" (the user's report, after v0.2.169)

**Their words:** "When I pressed the turn phone hotspot on button, then turn tablet WiFi on the tablet button, the WiFi setting didn't
show up. But before it was showing up."

**What the code showed (read, not seen on a device).** Until v0.2.168 "Hotspot on" over Bluetooth was answered after the phone had acted,
so the Wi-Fi switch opened within seconds. v0.2.169 made "Hotspot off" put the phone in airplane mode, and "Hotspot on" to a phone in
airplane mode is answered "Sent" first (`RemoteRoutes.cutsLink`, because ending airplane mode disturbs Bluetooth). The tablet then followed
the result for up to 90 seconds and opened the Wi-Fi switch only once a status showed the hotspot on. With the tablet's Wi-Fi off, that
status can only come over Bluetooth, the very link the phone was disturbing; when it did not come, the switch never opened. Meanwhile the
card's "Switch Wi-Fi on" was greyed out and ignored presses for as long as the follow-up ran, and when the phone could not be reached at
all the card offered only "Ask again".

**What changed.** (1) `TabletWifiRules.atSent`: the Wi-Fi switch opens at the phone's "Sent" for "Hotspot on" (ON only; the call is over,
so the switch cannot cut anything, and a Wi-Fi that is on with no hotspot yet does no harm; OFF still waits for the confirmation). (2) The
follow-up goes on behind Android's Wi-Fi switch: the pause that LinkMeter's own switch causes (within 3 seconds of opening it,
`HomeTab.keepFollowUntil`) no longer ends it as "the screen was left"; any other pause still does. (3) "Switch Wi-Fi on" works while a
follow-up runs (`HomeTab.wifiFree`: only a request on its way holds it back), and a press clears a pending automatic "Wi-Fi off". (4) The
two cards above. Tests: `TabletWifiRulesTest.atSent` (3,243 checks in all), `TroubleTest.wifiOff`, seven new scenarios in
`WifiFollowPreviewTest` (the report's case, a real leave, the button during a follow-up, the unreached card with the Wi-Fi off and on, the
not-joined card, your own press wins) and the deep-sleep scenario updated; 10 more pure breakages (`python3 tools/mutate_link.py "Switch
Wi-Fi" "at Sent" "Wi-Fi card"`) and 9 more glue breakages (`tools/mutate_wifi_glue.py`, run from a git worktree), all caught.
NOT KNOWN until the devices try it: how long this phone takes to come out of airplane mode and start its hotspot, and whether the
tablet then joins the hotspot by itself once its Wi-Fi is on (it should: the network is saved).

## 2026-12-27 (round 72): "simplify and speed up the turn on hotspot button"

**The user's words:** "Right now, I press the button and it is slow to respond, the tablet WiFi settings only comes up sometimes, and then it takes a
long time for the tablet to join the hotspot unless I have the tablet WiFi settings open and scanning for networks." And: "maybe the tablet should
continually scan for WiFi networks when I press the button, but then stop scanning immediately after it joins the hotspot so it doesn't waste battery".

**Three causes (read in the code and in Android 10's sources).**
1. *Slow to respond:* both hotspot buttons were greyed until the phone had answered once. With the hotspot off that answer comes over Bluetooth, 1 to 14
   seconds after LinkMeter was opened (longer when the phone is asleep).
2. *Settings only sometimes:* they were opened only after the phone had taken the request, and only if the tablet's Wi-Fi was off at that moment; when the
   request took long, or the Wi-Fi was on without a network, nothing opened.
3. *Joins late:* while the tablet is on no network, Android 10 looks for saved ones 20, 40, 80 and then 160 seconds apart
   (`WifiConnectivityManager.periodicScan`). A hotspot that comes up just after a look is found up to 160 s later. Android's Wi-Fi settings, while they are
   on show, look every 10 seconds (`WifiTracker.WIFI_RESCAN_INTERVAL_MS`), which is what the user saw.

**What happens now.** The button works from the first moment there is a way to the phone (`HomeTab.canTurnOn`), says "Turning on…" at the press, and the
press starts both halves at once: the request to the phone (which waits for the Bluetooth link by itself) and the tablet's half (`HotspotJoin`, rules in
`JoinRules`, pure):

| At the press the tablet's Wi-Fi is | How the tablet looks |
|---|---|
| off (the usual case after "Hotspot off") | Android's own Wi-Fi settings open **at the press**. They hold the switch (an app may not flip it on Android 10) and look every 10 s |
| on, and Android lets LinkMeter look (location permission given, location on) | no screen at first: LinkMeter asks for looks itself, at most four in two minutes (Android's own limit), one of them kept for the moment the phone says "on". If the tablet has not joined 10 seconds after the first look that followed that word (`JoinRules.pageAfterAll`), or Android refuses the looks, Android's Wi-Fi settings take over, which look every 10 s: once per press, not when the setting is off, and not once "Hotspot off" or Standby has been pressed |
| on, but LinkMeter may not look | the settings, as in the first line |
| on a network already | nothing to do |

- **It ends at once when the tablet has joined** a network that it was not on at the press: LinkMeter closes the settings it opened
  (`startActivityForResult`, `finishActivity(REQ_JOIN)`; Android 10 closes a screen of another app that was started for a result) and is in front again.
- It also ends (`JoinRules.End`): the phone refused or was not reached; "Stop" on the card; the tablet's screen goes dark; back from the settings with the
  Wi-Fi still off; LinkMeter is left; the phone answers over its hotspot, says it is off (for the card's own Wi-Fi buttons), or was told "Hotspot off" (also in its usual form, which is only
  answered "Sent"); back from the settings on the same network as at the press; two minutes are over. Nothing looks after that: no timer, no scan, no wake lock was ever held. A lost answer of the phone ("may or may not have done it") is not a refusal.
- Leaving Android's settings with the Home key looks the same to LinkMeter as staying in them, so the phone is then asked for up to two minutes more (or until the
  tablet has joined or its screen goes dark). The Bluetooth connection is closed only after a request that is on it (`BtLink.closeWhenFree`): a pocket return of the
  Launcher or TikLive's wake may be using it.
- While the settings cover LinkMeter, Home and the Bluetooth connection stay at work (`MainActivity.heldOverPause`), otherwise the pause would cut the very
  call that switches the hotspot on; when the looking is over and LinkMeter is not back in front, they get their usual end (`joinOver`).
- If the settings do not come up within 2.5 s, the small panels are tried as before (`TabletWifi.showSwitch`).
- The card shows both halves (the phone: being asked, starting, on; the tablet: Wi-Fi off, looking, joined), a Stop button, and "Wi-Fi settings" when
  nobody looks for the tablet any more (LinkMeter's own looks did not help and the settings were left again, or the setting is off).
- The phone's part: "Sent" is answered 0.3 s after the request (was 0.8), and the wait for the radio after airplane mode looks every 0.25 s (was 1 s).
- The Screen tab's Information box has a line `Last "Hotspot on" from this tablet` with the times of the last press.

**Why not LinkMeter's own scanning only, as the user suggested?** The settings screen is needed for the Wi-Fi switch anyway, it looks more often than
Android allows an app (every 10 s against four times in two minutes) and needs no location permission. Where the Wi-Fi is on already and LinkMeter may look,
it does so without any screen, which is the suggestion; the settings follow only if that did not find the hotspot (seen on a simulated Android 10 tablet: once
LinkMeter's looks were spent, Android's own came so rarely that the tablet joined after 65 s or not at all within 100 s).

**Tests:** `tools/test/JoinRulesTest.java` (also a small model of Android 10's looks: the worst wait for a hotspot that just came up is 82 s with Android alone,
12 s with the settings, 6 s with LinkMeter's looks), `WifiFollowPreviewTest` (49 scenarios on the real screens), `JoinLinkPreviewTest` (the real Bluetooth link), `python3 tools/mutate_link.py join wififollow`,
`tools/mutate_wifi_glue.py`. **On a simulated Android 10 tablet:** see `docs/PRERELEASE_REVIEW` of this round's version and HANDOFF.

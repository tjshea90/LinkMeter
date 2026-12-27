# The WARP switch (Cloudflare's 1.1.1.1 app on the phone)

**The user's request (2026-12-27):** "see if there is a way to build into linkmeter a simple toggle to turn on and off the phone cloudflare 1.1.1.1 app warp vpn
and connect".

## What is possible, and what is not

- Android gives **no app and no shell** a direct way to connect ANOTHER app's VPN: `VpnManagerService` starts an app's VPN only for the system's settings
  (`CONTROL_VPN`, `CONTROL_ALWAYS_ON_VPN`: the shell, and so Shizuku, has neither). Making 1.1.1.1 the always-on VPN by writing its setting does nothing until a
  restart, and then it could not be switched off from here.
- The 1.1.1.1 app has one door: its own **tile in the phone's quick settings**. The shell may press a tile (`cmd statusbar click-tile`), and Shizuku gives
  LinkMeter the shell. So the switch presses that tile, exactly as a finger would, and then **reads what Android really has up**.
- A press is a toggle and says nothing about its result. So LinkMeter looks first: is a VPN up, whose is it (Android's own list, `dumpsys vpn_management`, which the
  shell may read: only the app named there can have a VPN up; `NetworkCapabilities.getOwnerUid` is blanked out for everybody else, the shell included), and presses only when the state is not the wanted one; afterwards it waits until the VPN is up (up to 14 s) or gone (up to 8 s) and answers
  with that. "On" on the tablet is never a guess.

## How it works

| Where | What |
|---|---|
| Tablet, Home > Switches | "WARP on the phone (1.1.1.1 app)" (`HomeTab.paintWarp`, `warpPressed`). Shown only when the phone says it has the app. It shows the phone's last word; after a press it says "Connecting…" and goes back by itself if nothing came of it, with the phone's reason under the buttons |
| Phone, status | `"warp":{"st":"off|on|dns|other|own|?","busy":true,"said":"..."}` (`Warp.status`), left out when the app is not installed. Reading it costs nothing extra: Android tells any app whether a VPN is up; whose it is, the helper is asked once for every VPN that comes up |
| Phone, actions | `warp_on`, `warp_off` (`Actions`, `Warp.set`). Over the hotspot they are answered first and carried out then (`RemoteRoutes.cutsLink`): Android closes every app's connections when a VPN takes over. The tablet follows the status (`FollowUp`) |
| Phone, helper | `ShellMain warp on|off`, `vpn-owner` (`WarpHelper`; the pure rules are `WarpRules`) |

- **The tile is found at run time** (the service of `com.cloudflare.onedotonedotonedotone` that Android lists as a tile). If it is not among the phone's quick
  settings it is added there once; Android only delivers presses to tiles that are.
- **A tile that does not keep its own state** hears a press only while the quick settings are open (`TileLifecycleManager` drops the others). So they are opened,
  with the screen woken for it if it was dark, until the VPN is up or gone (a few seconds; at most 14), and everything is put back.
- **A phone locked with a PIN.** No press reaches any tile on a locked phone (seen on a simulated Android 17 with both kinds of tile). So `Warp.set` looks first
  (`WarpRules.lock`): with the PIN saved for LinkMeter (the tablet's Settings; the same PIN and the same care as after a Wake, `Screen.unlockIfSaved`) it unlocks the phone,
  presses, and puts the phone back to sleep, which locks it again, unless the phone's screen was asked for meanwhile. Without a saved PIN it says at once that the
  phone is locked. Nothing is unlocked when WARP is that way already, while screen control is switched off on the phone, or during a call (its screen lies over the
  lock screen, so the PIN would be typed into the call: "Try again after the call."). It is put back to sleep only if this press opened or lit it: not when a Wake was still at
  work, and not when a finger has opened it meanwhile.
- States: `on` = the 1.1.1.1 app's VPN carries the traffic; `dns` = it is connected in its "1.1.1.1" mode, names only (the line says to choose "1.1.1.1 with WARP" in
  the app); `other` = another app's VPN; `own` = LinkMeter's Activity Log on the phone; `?` = a VPN whose owner could not be read (no Shizuku).

## What it does to everything else

- **One VPN at a time** (Android). The phone's Activity Log is a VPN too: "WARP on" is refused with that sentence while the log runs, so that it never ends without a word.
  Another app's VPN is replaced, as when the user connects WARP by hand.
- **The tablet's plain hotspot internet does not go through WARP**: Android sends tethered traffic out by the mobile network. **Fast Wi-Fi does**: LinkMeter carries it
  as the phone's own traffic. The line under the switch says which of the two it is.
- **LinkMeter's own link stays** as long as the VPN leaves private networks out, as Cloudflare documents for WARP (tried on a simulated Android 17: status, Fast Wi-Fi's
  TCP and UDP all go on). **A VPN that takes everything** (a route for all of IPv4 and all of IPv6, nothing left out, no app may go round it) is another matter: Android then
  lets the phone's apps hear nothing but the VPN (`ConnectivityService.getVpnIsolationInterface`), so LinkMeter no longer hears the hotspot at all. The helper sees that in
  the VPN's routes (`WarpRules.shutsOut`; it does not count when the user has left LinkMeter out of the VPN in the 1.1.1.1 app, `Warp.underVpn`); asked over the hotspot, "on" is then taken back at once and the tablet reads why (it could not even ask for "off" any more);
  asked over Bluetooth it stays on, with a sentence about it. Connections that are open at the moment the VPN comes up or goes
  are cut once by Android; every part of LinkMeter reconnects by itself (it is the same as a hotspot restart, only shorter).
- **Battery:** nothing runs because of this switch. WARP itself costs what WARP costs.

## Not known until the phone has tried it

Whether the 1.1.1.1 app's tile keeps its own state (then no quick settings flash up), and how One UI 9 behaves. Whether the
1.1.1.1 app really leaves private networks out on this phone (if not, the switch says so and takes it back). WARP must have been
connected once by hand in the 1.1.1.1 app (Android's VPN question, the app's terms); LinkMeter never answers either for the user.

**Tests:** `tools/test/WarpRulesTest.java`, `FollowUpTest`, `WarpPreviewTest` (the switch on the real Home screen), `WarpPhonePreviewTest` (the phone's half with a
pretend phone behind Shizuku: screen, lock, PIN, call, a Wake or a finger meanwhile), `python3 tools/mutate_link.py warp`,
`tools/mutate_wifi_glue.py WARP`. **On a simulated Android 17 phone** with a small VPN app that stands in for 1.1.1.1 (its own tile, both kinds; screen on, off, locked with a
PIN): see HANDOFF.

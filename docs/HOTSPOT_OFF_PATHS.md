# What switches the phone's hotspot off (checked in the code, 2026-12-19, round 55)

Tj's rule: "Leave the Hotspot on unless i do the launcher app return to custom launcher gesture or turn off the Hotspot explicitly".
Read in the code, not guessed: LinkMeter `main` = v0.2.321 (`7f7ff85`) plus round 55, and the Launcher repo `tjshea90/Launcher` `main` (`6518d98`,
2026-12-16; its newest branch). Written so the TikLive session (TikLive round 11) and later sessions do not have to trace it again.

## Every path in LinkMeter that sends `hotspot_off` or `hotspot_off_deep` to the phone

1. **Tj's own buttons on the tablet:** Home's hotspot dialog (`HomeTab.java` near line 1197: "Putting the phone to sleep" = `hotspot_off_deep`,
   "Switching the hotspot off" / "Hotspot only" = `hotspot_off`). Explicit, with a dialog.
2. **The Launcher's "pocket return"** (`LauncherBridge` provider `content://com.tj.linkmeter.launcher`, call `pocket_start`, answered only for the
   Launcher's own signing key; `PocketJob` + `PocketRules`, design in `docs/LAUNCHER_BRIDGE.md`): the phone's Wi-Fi off, LinkMeter's saver on,
   `hotspot_off_deep` (hotspot off, location off, airplane mode on), Android's Battery saver on, screen off.

Nothing else. The phone side switches the hotspot off only when asked (`RemoteRoutes`/`Actions`); no timer, saver, Eco step, TikLive path or
round-55 change does it by itself (`docs/POWER_REVIEW_R55_PHONE.md`). LinkMeter's only TikLive path, `tiklive_wake` (`docs/TIKLIVE_WAKE.md`),
only switches things ON. Closing TikLive (its ✕) reaches no LinkMeter code.

## What the "return to custom launcher gesture" is, in the Launcher

- `ProfileSession.returnToCustom` / `beginReturn` runs the pocket return only when `PocketRules.active(switchOn, via)` is true
  (`app/src/main/java/com/tj/launcher/PocketRules.java` line 32): the Launcher's **"Pocket return" switch is ON** (key `pocket_return`, **default
  OFF**) AND the return came from one of three ways: the **Quick Settings tile** (`VIA_TILE`), the **app drawer icon** (`VIA_ICON`), both through
  `BackToCustomActivity`, or the **double Home press** (`VIA_HOME2`, `RouterActivity`, since Tj 2026-12-14: "double Home must do the pocket and
  tidy exactly like the tile").
- The other ways back to the custom launcher (the key code, the side-key flurry, shake, double knock, volume/back methods, a plain PIN unlock)
  go through `returnToCustom(app, why)` with no `via`, so they never switch the hotspot off.
- `PocketReturn.begin` then asks LinkMeter's bridge for `pocket_start` on a thread of its own and switches the TABLET's Wi-Fi off once the phone
  accepted its sleep order (or after 25 s, or when LinkMeter does not answer).

So today the hotspot goes off by itself only when Tj uses the tile, the drawer icon or a double Home press WITH the Pocket return switch on, or
when he presses the hotspot button in LinkMeter's Home. NOT VERIFIED ON A DEVICE: whether the Pocket return switch is on on Tj's tablet (its
default is off); the Launcher's own report ("Launcher control") shows the last pocket return (`pocket_last`).

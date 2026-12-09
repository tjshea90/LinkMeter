# Round 23 (user's 2nd message, 2026-12-09): manual 5 GHz stays; pocket return tidy

USER SAID: (1) keep the OLD manual "Hotspot Wi-Fi band" choice (2.4 / 5 / Either) - only the AUTOMATIC swap (BandSwap, removed in
v0.2.249) must stay gone. CHECKED: ControlTab "More" card + Actions hotspot_band_2/5/auto are intact (never touched). Nothing to restore.
(2) The Launcher's "return to custom launcher" quick settings tile (= pocket return, PocketRules over PocketJob) must: phone screen off,
Android battery saver on, airplane mode on, hotspot off, CLOSE the phone apps LinkMeter opened, phone as idle as possible, only the
Bluetooth door awake; "in a logical order so that one step cannot prevent the next or break anything".

FOUND (reading): PocketRules order = wifi_off, eco_auto_on, hotspot_off_deep (hotspot, location, airplane, screen), wait, Android saver,
screen off, saver read back. GAPS: nothing closes the apps LinkMeter opened on the phone (Screen.launchOnDisplay -> Menus.openOnDisplay;
Menus.open/usual); AppSession restore (density/font/location) runs 5 s after the last video, panel hold (AppDark) and RemoteProfile
timeout are undone only by stream handlers finishing = not ordered before the radio steps.

PLAN: PhoneTidy (phone, after StreamGuard.releaseAll): end streams, wait for handlers, force-stop apps LinkMeter opened (OpenedApps list),
HOME key if a settings screen was opened, AppSession.restore now, AppDark/RemoteProfile end; TidyRules pure + test; call it as the FIRST
step of DeepSleepRules.sleep and of standby; tablet PocketRules: new first step phone_tidy (tolerates "unknown action"). Then Launcher repo:
check the tile only calls the bridge in the right order (read docs/LAUNCHER_BRIDGE.md).

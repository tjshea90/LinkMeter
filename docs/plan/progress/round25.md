# Round 25 (user's 4th message, 2026-12-09) - STARTED
USER SAID: "Research and implement the best version or fork of shizuku which would work best for android 17 and linkmeter and the custom launcher.
Make any changes or optimizations needed to ensure linkmeter and shizuku and the custom launcher's phone features are well optimized for android 17 and
work well on android 17. Tablet side: Android 10 Go, unchanged, will not change: change NOTHING on the tablet side, or only the minimum needed for efficient
phone connection to the Android 17 phone. Any change targeted for Android 17 on the phone, only if optimized for 17 and does not break anything."
RESOURCES GIVEN: github thejaustin/ShizukuPlus ; RikkaApps/Shizuku issue 2180 ; tripbaxup/shizuku-android17 ; DarkmoonOnDiscord/Cinnazuku ;
xdaforums thread "The official Shizuku app by RikkaApps is currently broken on Android 17" (behind a bot shield: curl cannot read it, use WebSearch) ;
thedjchi/Shizuku. github.com pages via curl are 403 (not attached); add_repo gave READ access (git clone only, no issues API) -> clone --depth 1 into
/home/user/<owner>/<repo> one at a time.
STATE: round 24 closing save 7e14659 pushed, CI run #251 (48379948860) was still in progress when this round started: CHECK IT + release v0.2.251.
PLAN: 1) clone + read the 5 forks (what they change for Android 17: manager app, server, API library), read issue text via search; 2) decide which fork is best for
a phone that runs Shizuku in wireless-debugging mode (not root; unknown - ask nothing, say what each needs); 3) see how LinkMeter and Launcher bind to Shizuku
(LinkMeter: rikka.shizuku.Shizuku API class in app; Launcher: check /home/user/Launcher) = API package compatibility of the fork's server with the apps' client;
4) apply only phone-side changes that are Android 17 specific; tablet side untouched.

## DECISION (research done, 2026-12-09)
FACTS read from source (shallow clones, NOT run on a device):
- REAL Android 17 break in official Shizuku 13.6.0: hidden API IPackageManager.getInstalledPackages(long,int) returns PackageInfoList (was ParceledListSlice) ->
  NoSuchMethodError/ClassCastException in the SERVER (ShizukuService.sendBinderToClient ~l.431, ShizukuConfigManager ~l.152) and the manager's app list (empty).
  Official repo has no fix (PR #2233 claims hidden-api compat 4.5.0). Issue #2180 text unreadable (WebSearch snippet: "13.6.0 root mode not working on Android 17 Pixel 10 Pro XL").
- thedjchi/Shizuku: package moe.shizuku.privileged.api (DROP-IN), ONLY release v13.7.0-thedjchi (2026-07-02, stable) has Android17Compat (r1318/r1337/r1349 betas do NOT);
  server-side fix incl. getPackageInfo/getApplicationInfo/checkPermission/grant/revoke fallbacks (reflective, only on NoSuchMethodError); extras: start-on-boot waits for Wi-Fi,
  TCP mode, watchdog, start/stop intents. Manager-side app list NOT patched (cosmetic). MAINTENANCE PAUSED (README, 2026-07-14).
- DarkmoonOnDiscord/Cinnazuku: DROP-IN package, only a "Beta" tag, head 2026-09-05, patches server AND manager list (InstalledPackagesCompat) + big UI redo (blur nav). Version name
  scheme IDENTICAL to official (13.6.0.rNNNN.hash) -> cannot be told apart from official by versionName.
- thejaustin/ShizukuPlus: default package af.shizuku.plus.api (NOT drop-in; a "Drop-In" flavor uses moe.shizuku.privileged.api); huge change surface (Dhizuku compat, AI devlog...) -> not recommended.
- tripbaxup/shizuku-android17: README + a debug ZIP, no source -> NOT recommended (unreviewable binary that gets shell power).
- Launcher repo: ZERO Shizuku use in code (only a mention in OUTBOX.md); it talks to LinkMeter's tablet side. TABLET + LAUNCHER: NO CHANGE.
RECOMMENDATION: thedjchi v13.7.0-thedjchi (drop-in, only maintained-ish release with the fix, watchdog/TCP/boot extras help LinkMeter's boot flow). Fallback: Cinnazuku Beta
(if the manager's list is empty or thedjchi fails). Install = uninstall official (signatures differ), install fork, start by wireless debugging, re-allow LinkMeter.
LINKMETER WORK: (1) docs/SHIZUKU_ANDROID17.md; (2) pure ShizukuRules (+test): version parse, "known A17 fix" = thedjchi >= 13.7.0, A17 hint only when SDK>=37 and Shizuku OFF and build not known-fixed;
 (3) hint in PhoneScreenRules attention text + Probe line (manager version, server version/uid/context); (4) fix the APP_REFERENCE bullet (root-mode report -> real cause); (5) HANDOFF.

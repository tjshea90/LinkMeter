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

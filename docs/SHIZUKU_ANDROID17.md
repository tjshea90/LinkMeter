# Shizuku on the Android 17 phone: which build, and why (round 25, 2026-12-09)

**NOT RUN ON A DEVICE.** Everything below was read from the source code of the projects named here (shallow clones in a cloud sandbox) and from search
results. No Android 17 phone, emulator or Shizuku APK was available. The phone is the only place this can be proved.
The tablet (Android 10 Go) and the Launcher are not touched by any of this: the Launcher has no Shizuku code at all (it talks to
LinkMeter's tablet side; checked by searching its sources), and the tablet never runs Shizuku.

## What this app needs from Shizuku

Only the phone uses Shizuku. LinkMeter asks the Shizuku server for a shell (`Priv`: `Shizuku.newProcess`) to run `svc`, `cmd`, `settings`, `pm`, `am`,
`dumpsys`, `wm`, `input` as the shell user, and for the one-time `WRITE_SECURE_SETTINGS` grant that Boot assist uses. It needs three things to be true:
the server runs, the server hands its connection to LinkMeter (`Shizuku.pingBinder()`), and LinkMeter is allowed (`checkSelfPermission`).
`Priv.state()` says OFF / NO_PERM / READY from exactly those.

## What Android 17 broke (as far as the sources show)

Android 17 changed the return type of the hidden call `IPackageManager.getInstalledPackages(long, int)` from `ParceledListSlice` to `PackageInfoList`.
The official Shizuku 13.6.0 (the last official release) calls it with the old shape in three places, and the fork authors report `NoSuchMethodError` /
`ClassCastException` there:

- the **server**, when it hands its connection to the apps that are allowed (`ShizukuService.sendBinderToClient`, about line 431),
- the **server**, when it loads its list of allowed apps (`ShizukuConfigManager`, about line 152),
- the **manager app**, for the list of apps on its "Authorized applications" screen (shows empty).

What that does to a phone is my reading, not an observation: a server that fails while it hands out its connection can leave LinkMeter at "Shizuku is not
running" (`OFF`) although Shizuku's own screen says it is running. The official project's issue
[#2180](https://github.com/RikkaApps/Shizuku/issues/2180) ("13.6.0 root mode not working on Android 17", Pixel 10 Pro XL) is about the same release; its text
could not be read from here. The XDA thread ("The official Shizuku app by RikkaApps is currently broken on Android 17") is behind a bot challenge and was
not read. There is no official release with a fix (a pull request, #2233, claims one through a newer `hidden-api` library; not merged as far as the
clone shows).

## The candidates

| | Package | State | Fix for Android 17 | Verdict |
| :- | :- | :- | :- | :- |
| [thedjchi/Shizuku](https://github.com/thedjchi/Shizuku), release **v13.7.0-thedjchi** (2026-07-02) | `moe.shizuku.privileged.api` (drop-in) | stable release; **maintenance paused** since 2026-07-14 (README) | server side, complete: `InstalledPackagesCompat` plus `Android17Compat` (also `getPackageInfo`, `getApplicationInfo`, `checkPermission`, grant / revoke, tried only if the old call is missing). The manager's own app list is not patched (cosmetic). | **recommended** |
| [DarkmoonOnDiscord/Cinnazuku](https://github.com/DarkmoonOnDiscord/Cinnazuku), "Beta" | `moe.shizuku.privileged.api` (drop-in) | one beta tag, last commit 2026-09-05 | server **and** manager list (`InstalledPackagesCompat`), plus a redone look (blur navigation) | **fallback** (same size of fix, more untested UI) |
| [thejaustin/ShizukuPlus](https://github.com/thejaustin/ShizukuPlus) | `af.shizuku.plus.api` by default (a "Drop-In" flavor uses the official name) | very active | yes, among many other changes (Dhizuku compatibility, a lot of new surface) | not recommended: a big change surface for a feature that needs a shell and nothing more |
| [tripbaxup/shizuku-android17](https://github.com/tripbaxup/shizuku-android17) | n/a | a README and a debug **zip**, no source | claims one | **do not use**: an APK nobody can read gets shell power on the phone |
| official 13.6.0 | `moe.shizuku.privileged.api` | last official release (2025) | none | works only if the phone does not hit the problem above |

Why thedjchi's v13.7.0 first: it is the only one of the three forks with a published **stable** release that contains the fix (checked: its older tags
`r1318`, `r1337-beta`, `r1349-beta` do NOT contain `Android17Compat`; only `v13.7.0-thedjchi` does); it keeps the package name, so LinkMeter's
`<queries>` entry, `Boot.SHIZUKU` and the "Open Shizuku" button need no change; and its extras help the exact weak spot of this project's phone:
a start after a restart that waits for Wi-Fi, a watchdog that restarts the server if it stops, a "TCP mode" (after one start with Wi-Fi the server can
be restarted without Wi-Fi) and start / stop intents. The pause in maintenance is a risk to be honest about: if a later Android 17 update breaks
something else, that fork will not fix it. Check the official repository again then (a fix there would be numbered above 13.6.0).

## What the app does about it (code)

- `ShizukuRules` (pure, `tools/test/ShizukuRulesTest.java`): on Android 17 or later, when the card says **Shizuku is not running**, it adds one sentence if the
  installed Shizuku is not numbered above the official 13.6.0 (or is not installed): which version it saw, that the official 13.6.0 has this known problem,
  "if starting it does not help, install the build with the fix", and where these steps are. It says nothing on older Androids, nothing for a build
  numbered 13.7.0 or higher, and nothing at all when Shizuku works. It cannot tell Cinnazuku from the official build (Cinnazuku numbers its builds
  the same way), so the sentence is a hint, not a verdict.
- The **Probe** (the tablet's Control tab > More > "Probe phone"; the phone answers `/probe`) now starts with a block about Shizuku as this app sees it: Android's SDK number, the Shizuku
  app's version name and code, whether the server answered, its API and patch version, the user it runs as (shell 2000 or root 0) and its SELinux context;
  and then asks the shell for the Shizuku package's version and update time, a plain package listing (`pm list packages`, `cmd package list packages -U`) and the
  server's process. That is what the next session needs to see whether the installed build is the one with the fix, and whether the shell's package manager
  answers on Android 17.
- Nothing else changed in how LinkMeter talks to Shizuku (`Priv`, `BootFlow`, `BootAssist` are as before), because every drop-in keeps the same client interface.
  The client library stays `dev.rikka.shizuku:api` / `provider` 13.1.5.

## Steps on the phone (only if Shizuku does not work after the Android 17 update)

First look: if the LinkMeter Phone tab says Shizuku is ready, **do nothing**; the official build may be fine on that phone. Migrate only when LinkMeter says
"Shizuku is not running" although Shizuku's own screen says it runs, or when Shizuku's list of authorized apps is empty, or Shizuku will not start.

1. Open the releases page of the fork: <https://github.com/thedjchi/Shizuku/releases> and download the APK of **v13.7.0-thedjchi** (the stable release).
   Download only from that page; compare the file size and the SHA-256 shown there if GitHub shows one. (This sandbox could not download it, so the APK
   itself has not been looked at.)
2. **Uninstall the official Shizuku first.** The fork is signed with a different key, so Android will not update the official one in place. Uninstalling stops
   the server and forgets the list of allowed apps; both come back in the next steps. (Nothing of LinkMeter is lost: its settings and the tablet pairing stay.)
3. Install the fork's APK.
4. Start it the way you started Shizuku before: wireless debugging, pair, tap Start. **Android 17 only lets wireless debugging run on a Wi-Fi network you have
   allowed once** (ADB Wi-Fi 2.0), so open Wireless debugging while connected to the home Wi-Fi and allow the network.
5. Open LinkMeter's Phone tab and tap "Allow LinkMeter in Shizuku", then **Allow**.
6. In the fork's settings switch on its "start on boot" and watchdog options (they wait for Wi-Fi and restart the server if it stops; I have not seen the
   fork's menu, so the names may differ).
7. On the tablet run Control > Safety check once, one Screen tab session, and More > "Probe phone"; the Probe's first block tells the Shizuku version the phone really runs.
8. If the manager's "Authorized applications" list is empty (the fork does not patch the manager's own list), that is cosmetic: LinkMeter's own "Allow"
   button uses Shizuku's permission dialog and does not need that list. If anything else fails, uninstall the fork and try **Cinnazuku** (its releases page), same steps.

To go back: uninstall the fork, install the official build, start it again, allow LinkMeter again.

## What could not be checked here

- That the fork's APK runs on the phone, starts in wireless-debugging mode on Android 17, hands its connection to LinkMeter and keeps the watchdog alive.
- That the official Shizuku really fails the way the forks' authors say on this phone (the phone may be one that does not hit it).
- Issue #2180's real cause, and the XDA thread.
- The hidden-call shapes `IPermissionManager` uses on Android 17 (the fork's fallbacks are reflective guesses that only run if the old call is missing).
- Whether the phone's Shizuku runs as shell or as root. The Probe block shows it.

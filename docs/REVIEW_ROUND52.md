# LinkMeter: full review, round 52 (2026-12-16, from v0.2.316)

Tj's ask: "Do a thorough review of linkmeter and look for any improvements. If you find any, build it". Every finding below was
checked in the code before anything was changed ("do not assume correctness"). Nothing here was run on a phone or a tablet.

## How it was checked

- Branch `claude/full-review-r52`, from `main` = v0.2.316 (round 51).
- Gradle cannot run in this sandbox (dl.google.com answers 403 through the proxy). Instead the WHOLE app was type-checked with
  `javac -proc:none` against `android-all-14-robolectric` (Maven Central) plus the classes.jar of the four Shizuku 13.1.5 aars and a
  stub `R` (`drawable.ic_launcher`, `drawable.ic_fast`): exit 0 before and after the changes. CI does the real build.
- `tools/test.sh` (all offline tests): 0 failed before and after.
- Read in full or in the parts that matter: the phone's server (`SenderService`, `Http`, `Api`, the Pair window), the tablet's
  client (`Client`, `Call`, `Reach`, `Net`), the relay (`FastRelayCore`, `FastProto`), files (`FsApi`, `DiskStore`), `Json`,
  clipboard sharing (`ClipShare`, `PhoneClip`, `ClipRules`), texts (`TextsTab` round-51 logic, `FetchDue`, `MiniTexts`), the
  battery and hold code (`Holds`, `HotspotSaverOff`, `Status`, `CrashNote`), the animated views (`BatteryIconView`,
  `MiniPhoneView`), `SignalTab`, `Translator`, `Pools`. Sweeps across all 339 files: socket and HTTP timeouts, wake locks, logging of
  message text or clipboard (none found), `commit()` on the main thread (only where intended), busy flags, allocations in
  `onDraw`, unbounded static collections, FLAG_SECURE, foreground-service types and the target SDK on Android 16.

## Findings, by severity

### High
**P1. HANDOFF.md had grown to about 254 KB (about 65,000 tokens), read in full at the start of every session.** CLAUDE.md says it
is "kept SHORT on purpose", but the RESUME HERE block held every round back to 2026-11-10. Evidence: `wc -c HANDOFF.md` = 254,069;
the block ran from line 9 to line 589. Cost: a large share of every new session's usage, and the newest state was buried.
**Built:** rounds 48 and older (and the old START HERE block) moved word for word to `docs/HANDOFF_ARCHIVE.md` section 0; the
still-current DECISIONS TAKEN and SETUP SCRIPT / PREWARM lines copied back. HANDOFF.md is now about 14 KB. Checked: the moved block
is present verbatim in the archive, and no line of the old archive was lost (only its "Sections:" line was extended).

### Medium
**F1. The phone's server accepted connections from any address, including the mobile network's side.** `SenderService.serve()`
binds `new InetSocketAddress(Cfg.PORT)` (every interface, IPv4 and IPv6) and handed every accepted socket to a worker with no look
at who called. The tablet only ever comes from a local network (the hotspot, Wi-Fi Direct, tethering; the tablet code never uses
IPv6). Over IPv6 a carrier can let internet callers reach a phone directly (not verified for Total Wireless). Such a caller could
feed the request reader, take the up to 16 workers and the 4 "busy" answer threads (the tablet then gets 503s), or try its luck in the two
minutes when Pair is open. The relay (`FastRelayCore.allowed`) already refused non-local callers; the main server did not.
**Built:** `PeerRules.local(InetAddress)` (pure, no Android): 10/8, 172.16/12, 192.168/16, 169.254/16, loopback, fe80::/10,
fc00::/7 and the ::ffff: forms of the IPv4 ones are local; everything else (including 100.64/10, the carrier's shared space) is
not. `SenderService` closes a non-local caller right after accept(), before reading a byte, and counts it; the status JSON carries
`"outside": N` when N > 0 (older tablets ignore the field). Bluetooth (RFCOMM) is a different path and is untouched.
Test: `tools/test/PeerRulesTest.java` (49 checks) in `tools/test.sh`.

**P2. CLAUDE.md contradicted itself and the pipeline.** Lines 61 to 74 repeated three rules, and the repeat said that a push to a
`claude/<name>` branch "starts NO run" and waits for a patch; `build.yml` has listened to `claude/**` since v0.2.220 (and the first
copy said so). It also said the sandbox can always run Gradle. **Built:** the repeat removed (its one unique line, `[no-merge]`,
kept); the Gradle line now says what to do when Google's Maven is blocked.

### Low
**L2. `ClipShare.send` caught only IOException.** A RuntimeException on its bare thread would crash the tablet app and leave
`sending` true (Copy dead until restart). Unlikely (the paths are defensive), cheap to close. **Built:** caught as a failed send.
The same pattern exists in some `TextsTab` / `MiniTexts` executor jobs; there the parsing is defensive and the jobs report through
the UI, so they were left alone (a change across many jobs for an unlikely case).

**L1. `Net.phoneHost()` makes 3 to 4 binder calls each time** (all networks, their capabilities and link properties) and is called
about 25 places, twice per `Call` request and per picture in picture mode. Not measured; binder calls of this kind are cheap, and picture mode is
only the fallback (video is normal). **Not built**: caching needs a NetworkCallback and its own
lifetime rules, a real change for a small gain. Recommendation: only if the tablet ever shows lag in picture mode.

### Left for Tj (product choices, not built)
- Item 7 of the 2026-12-13 audit is still open on purpose: the tablet sends its token to the gateway of whatever Wi-Fi it is on.
  With F1 the phone no longer listens to strangers, but the tablet side is a protocol change (pinning the phone by identity) that
  needs Tj's choice. Recommendation: leave it unless the tablet is used on other Wi-Fi networks.
- If the phone is ever reached through a VPN such as Tailscale (100.64/10) or a network with non-private addresses, the phone now
  closes that caller (pre-release review R1). Nothing in the app or its docs uses such a route today, so nothing was changed. If Tj
  wants that, one line in `PeerRules` would allow it.
- Translation sends the text to MyMemory or Google over HTTPS when Tj presses Translate (documented in the user guide). No change.

### Checked and sound (no change)
Client timeouts and `ConnectFailed`; `Http.readHead` caps (8 KB head, a deadline for the whole head); `FsApi` / `DiskStore.resolve`
(canonical paths kept inside the shared folder); `Json` (depth cap 64, safe accessors); the clipboard is never logged
(`Screen.java` routes CLIP lines away from logs); round-51 texts catch-up (`FetchDue`, `TextsTab`); `HotspotSaverOff`; the
infinite animators only run while critical battery / ringing and stop on detach; `SignalTab`'s shown/generation guards; the relay's
traffic-based wake lock; `Translator` (HTTPS, user-pressed, timeouts); `Pools`; `CrashNote`.

## What to check on the devices
- Phone: after updating, the tablet still connects over the hotspot, over Wi-Fi Direct and over Bluetooth; Pair still works.
- Tablet: Home, Screen, Texts and Files behave as before; the Information box shows no new errors.

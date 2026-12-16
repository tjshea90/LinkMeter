# Pre-release review for v0.2.318 (round 52)

**Reviewer:** a separate, fresh-context session that did not write this change (the one pre-release reviewer CLAUDE.md allows).
It got the diff, the repo and the owner's ask ("Do a thorough review of linkmeter and look for any improvements. If you find any,
build it"), not the writer's reasoning. "Do not assume correctness": every claim below was checked in the code, and each finding
says how.

**What was read:** `CLAUDE.md`; the top of `HANDOFF.md` (RESUME HERE); `docs/REVIEW_ROUND52.md` (the author's report); the
whole diff `git diff bd8229c..HEAD` (bd8229c = v0.2.316, HEAD = 9408833 on `claude/full-review-r52`): `PeerRules.java` (new),
`SenderService.serve()`, `Status.java`, `ClipShare.send`, `tools/test/PeerRulesTest.java`, `tools/test.sh`, `CLAUDE.md`,
`HANDOFF.md`, `docs/HANDOFF_ARCHIVE.md`, `CHECKPOINTS.md`. To trace who reaches the phone's server I also read `Client`,
`Net`, `PhoneAddress`, `SettingsTab` (address field), `Reach`, `BtServer` (how it serves), `FastVpn` (routes), `FastProto`
(`EXCLUDED`, `publicRoutes`), `FastRelayCore.allowed/lanSide`, `FastDirect`/`TabletDirect`, `BootDriver`/`Subnet`,
`LauncherBridge`, `KeeperGone`, `Eco.tabletAnswers`, `Api` (`setTablet`), and `.github/workflows/build.yml`,
`tools/checkpoint.sh`.

**Results:**
- `tools/test.sh`: exit 0 (all sections pass; PeerRules: 49 checks, 0 failed; the pipeline's own merge/release cases: 30 cases,
  0 failed).
- Whole-app type check `bash /home/claude/tc/typecheck.sh` (javac against android-all 14 + the Shizuku 13.1.5 jars + a stub R):
  `javac exit 0`. Gradle cannot run in this sandbox; CI is the real build.
- Mutation check of `PeerRules` (8 hand-made mutants in a copy under /tmp, the repo untouched): 7 caught, 1 survived (R2).

**Short answer: no High and no Medium finding.** Nothing in the change refuses the real tablet (traced below). Five Low findings.

## Item 1 traced: can PeerRules refuse the real tablet? No.

How I checked each way a caller reaches TCP port 8765 (`Http.PORT` = `Cfg.PORT`):
- **Only one client.** `grep` for `Http.PORT`, `Cfg.PORT`, `new Socket(`, `InetSocketAddress(`, `HttpURLConnection`: the only
  connection to 8765 is `Client.connect` (`Client.java:117`). `KeeperGone` uses 127.0.0.1:8766 (another port); `Translator` and
  `SpeedTest` go to the internet; `FastVpn` goes to the relay port. The Launcher bridge is a ContentProvider on the tablet that goes
  through the tablet's own client.
- **The host the tablet dials is always IPv4.** `Net.phoneHost` (`Net.java:56-93`) returns the typed address, else the Wi-Fi
  network's default-route gateway only if it is an `Inet4Address`, else the DHCP gateway (IPv4 by type). The typed address can only
  be digits and dots (`SettingsTab.java` `DigitsKeyListener("0123456789.")`) and is stored only as a complete IPv4 address
  (`PhoneAddress.toStore`). An IPv4 destination gives an IPv4 source, so the phone sees the tablet's IPv4 hotspot address, never
  a carrier IPv6 address the hotspot may also hand out.
- **Hotspot, Wi-Fi Direct, USB and Bluetooth tethering** are all Android tethering downstreams, which take their IPv4 prefix from
  192.168/16, 172.16/12 or 10/8: all local in `PeerRules`. Wi-Fi Direct (`FastDirect`) is a plain Wi-Fi network for the tablet,
  found by the same `Net.phoneHost`.
- **The tablet's own Fast Wi-Fi VPN does not carry its traffic to the phone.** `FastVpn.up` routes only `FastProto.publicRoutes()`,
  i.e. all of IPv4 minus `EXCLUDED` (0/8, 10/8, 127/8, 169.254/16, 172.16/12, 192.168/16, 224/3), so traffic to the phone's private
  address goes straight over Wi-Fi with the tablet's private source.
- **464XLAT / clat (192.0.0.0/29):** only on the phone's own mobile side; no caller of 8765 comes from it (nothing on the phone calls
  its own server: `Net.peerHost` on the phone is the tablet's address).
- **Bluetooth RFCOMM** (`BtServer.java:609`) calls `Api.handle` directly; it never goes through the TCP accept loop.
- **The other direction:** the server runs on both devices (`SenderService` starts the accept thread before the phone-only parts).
  The phone calls the tablet at `Cfg.tabletIp`, which `Api.java:54/257` stores from a caller that has now passed `PeerRules`, and
  the phone's source is its hotspot address. The boot flow (`BootDriver.pollHotspotNetwork`) calls from the tablet's own hotspot
  address. All private.
- **Dual-stack sockets:** `PeerRules` takes both forms of an IPv4 caller, `Inet4Address` and `::ffff:a.b.c.d` (`mapped4` then
  `local4(b, 12)`), so it does not depend on how Android reports it. Field evidence for the `Inet4Address` form: the relay's
  `FastRelayCore.lanSide` accepts only `Inet4Address` on a server bound the same way (`new InetSocketAddress(port)`) and serves the
  tablet.

Conclusion: every documented way in is accepted. The only callers now refused that were served before are undocumented setups
(R1).

## Findings

### R1. A refused caller gets no explanation, and the `outside` count is shown nowhere
- **Severity:** Low
- **Where:** `SenderService.java:187-193`, `Status.java:56-59`, `Client.java:210`, `Reach.java:153-157`
- **What is wrong:** A caller that is not on a local network is closed right after accept(). That is right for strangers, but a
  setup the docs do not mention would now fail without a word: the tablet reaching the phone over an overlay VPN (Tailscale or
  similar use 100.64/10) or on a shared LAN that uses public or 100.64 addresses, with the address typed in Settings. The tablet
  then reads end-of-stream and shows "Couldn't reach the phone: closed". `Reach` counts that as a working Wi-Fi route
  (`noteWifi(true)`) and does not try Bluetooth. The phone counts the refusal in `"outside"`, but no screen reads that field, and a
  refused tablet cannot fetch it anyway.
- **How I checked:** `grep -rn '"outside"'` finds only the writer in `Status.java:58`. `Client.readHead` throws
  `IOException("closed")` on EOF (`Client.java:210`). `Reach.java:148-157` falls back only on `Client.ConnectFailed`. No
  overlay-VPN or public-LAN use is documented: I searched docs and code for tailscale, zerotier, wireguard, 100.64, CGNAT and shared
  Wi-Fi, and found only the rule itself and the relay's matching rule.
- **Suggested fix (optional):** show the count on the phone's own screen or in the tablet's Information box when it is above 0
  ("N callers from outside the local networks were refused"), and add to the Settings address hint that only an address on the
  phone's hotspot or another local network works. No change to the rule itself.

### R2. The test does not catch a too-short IPv4-mapped prefix check
- **Severity:** Low
- **Where:** `PeerRules.java:72-79` (`mapped4`), `tools/test/PeerRulesTest.java`
- **What is wrong:** If `mapped4` checked only the first 9 bytes for zero (`i < 9` instead of `i < 10`), an address such as
  `::1:ffff:c0a8:2b05` (not IPv4-mapped) would count as local. The code is correct today, but no test pins this.
- **How I checked:** I compiled 8 mutants of a copy of `PeerRules` with the real test. `i < 10 -> i < 9` survived
  ("49 checks, 0 failed"). The other 7 (172.16/12 bounds both sides, fe80::/10 mask, fc00::/7 mask, mapped offset 12 -> 11,
  169.254 -> 169.254-255, loopback check removed) were each caught.
- **Suggested fix:** add a check that builds the 16 bytes by hand with byte 9 = 1, bytes 10-11 = 0xff and 192.168.43.5 after them,
  and expects "outside".

### R3. CLAUDE.md: what `NO_RELEASE=1` does with main is no longer said, and one duplicate is left
- **Severity:** Low
- **Where:** `CLAUDE.md:44` and `CLAUDE.md:59`; `CLAUDE.md:68`
- **What is wrong:** The removed duplicate held the only words saying that a `NO_RELEASE=1` save is "merged into main, no
  release". Both remaining lines (44 and 59, identical) say only "a finished step (tests and build first)". That matters, because
  the review rule (line 37) says to save with `NO_RELEASE=1` until the review file exists, and such a save does go to main
  unreviewed. The two identical lines are the same kind of duplicate that P2 set out to remove. Line 68 points to a prose
  description of the javac type check, not to a command anyone can run.
- **How I checked:** `git diff bd8229c..HEAD -- CLAUDE.md`. `build.yml:142-158` merges any good `claude/*` build without
  `[no-merge]`/`[wip]`, and `tools/checkpoint.sh:23-26` adds only `[no-release]` for `NO_RELEASE=1`. So it is merged but not
  released. Everything else CLAUDE.md states matches `build.yml`: `claude/**` and `ccr-*` are built (line 14), `[no-merge]` and
  `[wip]` stay off main (153), `.github/`, the signing key and the application id block the automatic merge (149-152), and a
  release needs an app change and no `[no-release]` (172-177).
- **Suggested fix:** delete line 59 (keep line 44) and add "merged into main when the build is good, no release" to line 44.
  Optionally put the type-check command in the repo (e.g. a `tools/typecheck.sh` that takes the jar paths) and point line 68 at it.

### R4. Two pointers into HANDOFF.md are now out of date
- **Severity:** Low
- **Where:** `docs/APP_REFERENCE.md:6`; `HANDOFF.md:21`
- **What is wrong:** `APP_REFERENCE.md` says that where it disagrees with "`HANDOFF.md` (START HERE, DECISIONS TAKEN)" the newer
  one wins. START HERE is now in `docs/HANDOFF_ARCHIVE.md` section 0. `HANDOFF.md:21` says "Two parts of those entries are still
  current", but the moved rounds also hold device checks the user has not answered yet, e.g. round 48's "TO CHECK ON THE PHONE"
  (Battery saver goes off when the hotspot is on, and so on) and the "ASK THE USER" lists of rounds 27-46.
- **How I checked:** A script compared the old and new files. All 506 lines removed from HANDOFF.md are present word for word in
  the new archive, in 66 contiguous blocks, each found verbatim. The old archive lost only its "Sections:" line, which was extended.
  The live references still resolve: "decision 9" (`docs/SAFETY.md:179`, `:223`) is in the copied DECISIONS TAKEN, and
  "SETUP SCRIPT" (`tools/prewarm.sh:3`) is in the copied line. I listed the moved rounds' "ASK THE USER" / "TO CHECK" / "NOT DONE"
  / "STILL OPEN" items to find the unanswered checks. Nothing was lost; only these two pointers are now wrong.
- **Suggested fix:** in `APP_REFERENCE.md:6` write "`HANDOFF.md` (DECISIONS TAKEN) or `docs/HANDOFF_ARCHIVE.md` section 0
  (START HERE)". In `HANDOFF.md:21` add one line: "Device checks the user has not answered yet are in those entries: `grep -n
  'ASK THE USER\|TO CHECK ON THE PHONE'` the archive."

### R5. The author's report says 8 workers; the pool has up to 16
- **Severity:** Low (report wording only)
- **Where:** `docs/REVIEW_ROUND52.md:36`
- **What is wrong:** "take the 8 workers". The pool is `new ThreadPoolExecutor(0, 16, ...)` (`SenderService.java:76`). 8 is the
  listen backlog (`bind(..., 8)`, `SenderService.java:164`). The point of F1 stands either way.
- **How I checked:** read both lines.
- **Suggested fix:** "take the 16 workers".

## Checked and found sound (no finding)
- **PeerRules boundaries:** 10/8, 172.16-172.31, 192.168/16, 169.254/16, 127/8, ::1, fe80::/10 (fe80-febf), fc00::/7 (fc, fd), and
  `::ffff:` + the IPv4 rules. 100.64/10, NAT64 64:ff9b::/96, fec0::/10, `::`, 0.0.0.0, multicast and broadcast are refused. A null
  address is refused. Read line by line and confirmed by the test and the mutants. It cannot throw for any `InetAddress`
  (`getAddress()` does not throw; null is handled first), so the accept loop, which catches only `IOException`, cannot be ended by
  it.
- **Accept loop:** the check comes before `pool.execute`, so a refused caller takes no worker and no busy thread. `closeQuietly`
  swallows a failed close, and the descriptor is released by `close()` anyway. The counter is an `AtomicInteger` (no lock, no
  allocation). There is no log line per refusal, so a flood cannot fill a log. `Status.json` runs only in the app process (via
  `Api`), so reading `SenderService.OUTSIDE_REFUSED` there adds no new class loading in the Shizuku shell process. Older tablets
  ignore an unknown status key.
- **ClipShare.send (L2):** a `RuntimeException` now becomes `err`. The UI post then resets `sending`, and for an automatic send
  sets `failedText` (no retry loop), exactly as for an `IOException`. The message reads "Could not copy to the phone: something went
  wrong (ClassName)". `Thread.start()` sits outside the try, as before the change, so nothing new there.
- **test.sh:** the new step compiles `PeerRules.java` and the test without `-encoding UTF-8`. Both files are pure ASCII
  (`grep -P '[^\x00-\x7F]'`: 0 lines), so this is harmless. A failure sets `fail=1` like every other step.
- **CHECKPOINTS.md:** one line appended, consistent with the commit.

## Table

| # | Finding | Severity | Status |
|---|---------|----------|--------|
| R1 | A refused caller gets no explanation; `outside` count shown nowhere | Low | Left as is, listed for Tj in REVIEW_ROUND52.md (no such route is used) |
| R2 | Test misses a too-short IPv4-mapped prefix check | Low | Fixed: check added (50 checks) |
| R3 | CLAUDE.md: `NO_RELEASE=1` no longer says "merged into main"; one duplicate left; type-check recipe is prose | Low | Fixed: duplicate replaced by the merged-into-main rule; recipe stays in REVIEW_ROUND52.md |
| R4 | `APP_REFERENCE.md:6` and `HANDOFF.md:21` pointers out of date (START HERE moved; unanswered device checks) | Low | Fixed: both pointers updated |
| R5 | Report says 8 workers, the pool has 16 | Low | Fixed |

**Verdict: Ready to release.** No High or Medium findings; the Lows can be fixed now or later at the writer's choice.


**Writer's follow-up (round 52):** each finding was checked in the code and confirmed; R2 to R5 fixed as in the table, R1 left (listed for Tj).

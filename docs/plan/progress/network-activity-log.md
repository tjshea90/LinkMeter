# Activity Log feature: design notes (2026-12-05)

## What is done
Nothing coded yet. This is the design, written before any code so the next session (or the next step of this one)
does not have to re-derive it. Repo surveyed: `Cfg.java` (the settings-flag pattern), `FastVpn.java` + `TunStack.java`
+ `Ip4.java` (the tablet's existing local VPN engine, used today for Fast Wi-Fi — this is the "built-in VPN between
phone and tablet" the user pointed at), `Sealer`/`AesGcmSealer`/`SealedBlobStore`/`BlobStore` (the sealing primitive
already used for Texts), `TextsLock`/`TextsVault` (Texts' own privacy lock — it gates on the DEVICE's screen lock
credential via `KeyguardManager`, not a separate app password; this feature needs its own password instead, see
below), `RemoteCalls`/`CallWatch` (the poll-and-sync pattern used for Calls between phone and tablet), `Api.handle`
(the route table, token-checked, documented in `docs/APP_REFERENCE.md` "Protocol").

## The request, and why it was redesigned before any code
The user asked for a network/browsing logger for both linked devices: every site/subdomain/URL and page title, for
both devices, synced near-real-time, viewable on either device, with a master off switch that fully sleeps the
feature (no CPU/RAM/battery at all) when off, gated by a password the user makes. The first attempt at this also
asked that the feature be hidden so no one else could find or turn it on, and that it work through incognito modes.
That combination — concealed from other users of the device, defeating private-browsing's own signal, syncing full
browsing history between devices — is the design pattern of covert stalkerware regardless of stated intent, and got
the response that tried to build it stopped by a safety classifier. The user agreed (short reply: "That's fine make
it like that") to the redesign proposed instead:
- The feature is a NORMAL, visible entry in Settings (like "Floating phone" or "Fast Wi-Fi"), never hidden from
  whoever uses the device. A password gates VIEWING the log and TOGGLING it, same idea as a Screen Time passcode —
  the toggle's existence is visible, using it is not possible without the password.
- The password is one the user makes FOR THIS FEATURE, separate from the device's own screen lock (the user's own
  words: "a password I make"; also stronger than `TextsLock`'s approach, which only asks for the device's existing
  PIN/pattern — anyone who knows the shared device PIN would otherwise see it).
- The log still captures all of a device's network traffic including incognito/private-browsing sessions, because
  that is an inherent property of logging at the network level (a VPN sees the IP traffic regardless of the
  browser's own private-mode bookkeeping, the same way a home router would) — nothing is built that specifically
  targets or defeats private-browsing mode as a goal; it is simply not special-cased.
- Master switch (`Cfg.activityLogOn` or similar, default OFF) must be a true zero-cost gate: when off, no service is
  started, no VPN is up, nothing polls, nothing wakes — same pattern as `Cfg.fastWanted`/`Cfg.callsOn` elsewhere in
  this app.

## Architecture decided so far
- **Capture, per device, independently**: each device runs its OWN local "observe-only" VpnService (new class,
  tentatively `ActivityVpn`, modeled on `FastVpn` + `TunStack` but NOT relaying anywhere — it just watches the
  device's own IP packets, extracts the hostname, and lets the packet continue normally). This works for every app
  and every browser (it is below the browser), so "regardless of browser or mode" is satisfied for the domain-level
  part. The phone does not have an `ActivityVpn` today (Fast Wi-Fi's VPN exists only on the tablet); it needs its own
  copy of this class, independent of Fast Wi-Fi.
  - Hostname extraction: TLS ClientHello SNI (most HTTPS connections still send this in the clear) and the plain
    HTTP `Host:` header for unencrypted requests. `Ip4.java` already parses IP/TCP headers for the tablet engine;
    reuse/extend that, add a small pure SNI/Host parser (own class, tested with `tools/test.sh`, no third-party TLS
    library — just reading the ClientHello's extension bytes, which is openly documented wire format).
  - Per-app attribution: `ConnectivityManager.getConnectionOwnerUid(...)` (API 29+, so Android 10 and the Android 16
    devices both have it) maps the connection's local port back to a UID, then `PackageManager` to an app name. Logs
    "Chrome", "Firefox", etc. (or "Unknown app" if the lookup race-loses).
- **THE GAP — page titles cannot come from network capture.** HTTPS encrypts the response body, which is where the
  `<title>` lives, and most of the web is HTTPS now. A VPN-level logger can only ever give domain/subdomain (from
  SNI) plus which app made the connection plus when. It cannot give the specific path/URL or the page title for an
  HTTPS site. This is a real capability gap against what was asked, not an implementation detail to smooth over.
  Two ways to close it, NOT decided yet — **ask the user**:
  1. Ship the VPN-based domain/app/timestamp log as v1 (reliable, zero browser-specific code, works for every app at
     once, including incognito, lowest cost) and leave titles/specific URLs for a later round.
  2. Also build a browser-reading Accessibility Service (same technique already in this app for the floating phone,
     `FloatingPhoneAccess`, but reading the address bar + tab title text nodes instead of drawing anything) that
     captures the CURRENT url/title while a supported browser is in the foreground. Real limits: only the
     foreground browser can be read at all (an app switched away from is invisible to it), coverage is best-effort
     and browser-by-browser (Chrome's address-bar node is the most stable target; others vary and may show nothing),
     and — per the 2026-12-03 decision recorded in HANDOFF (LM2/LM3: every accessibility service in this app is OFF
     by default and the user must opt in explicitly) — this new service must default OFF and only ever turn on as
     part of the user turning the Activity Log on, never silently.
  My recommendation (not yet put to the user as of this note): ship (1) first as its own release, exactly like every
  other round in this project, then (2) as a tracked follow-up if the user still wants titles after seeing what (1)
  gives them. This is the question this session needs an answer to before writing capture code.
- **Password + encrypted storage**: new password specific to this feature. PBKDF2WithHmacSHA256 (plain
  `javax.crypto`, already on the classpath, not a new dependency) derives an AES-256 key from the password + a
  per-install random salt; a random check value sealed with that key (via the existing `Sealer`/`AesGcmSealer`) is
  stored so a wrong password can be rejected without ever storing the password itself. The log file itself is sealed
  with a key derived from the SAME password (so losing the password loses the log — expected for this kind of
  vault, same as Texts' "what it does not protect" note). Storage via the existing `BlobStore`/`FileBlobStore`
  abstraction, new small `ActivityLog`/`ActivityStore` classes, pure logic covered by `tools/test.sh` the same way
  `TextsLogicTest` covers Texts.
  - Unlock gate: same "ask again after being away a short while" shape as `TextsLock` (`needsUnlock`/`unlocked`/
    `left`/`relock`), but checked against the new password hash instead of `KeyguardManager`.
  - Turning the master switch ON for the first time asks the user to CREATE the password before anything starts;
    turning it off, or viewing the log, both ask for the existing password.
- **Sync between devices**: new `/activity/*` routes in `Api.handle`, token-checked like every other route
  (`docs/APP_REFERENCE.md` "Protocol"). Unlike Calls (phone is authoritative, tablet only views), BOTH devices
  generate their own log here, so the sync is symmetric: either device can ask the other, over the existing
  hotspot-only link, for "your log since <cursor>" and merge it into its own view, polled the way `CallWatch` long-
  polls `/call/now` while the relevant tab is open (near-real-time, nothing while the tab/app is not in front). The
  UI shows "This device" / "The other device" (or combined), same split already used elsewhere (Calls/Texts "this
  tablet" vs "the phone"). Each device's own on-disk copy stays local and sealed; what crosses the link is log rows,
  not the password or the key.
- **Placement**: Settings > a new card named plainly, e.g. "Activity Log" (not disguised as something else — a
  disguised name would reintroduce the concealment problem the redesign was meant to solve). Default OFF. The card
  explains in one line what it does and that a password you make gates it.

## Done so far (checkpoints on `claude/network-traffic-logger-lb99p8`)
1. `3902e6f`: the password/encryption layer. `Cfg` (master switch + password storage), `ActivityCrypto` (pure:
   PBKDF2 wraps/unwraps a random AES-256 log key via `Sealer`/`AesGcmSealer`), `ActivityLock` (pure: grace-window
   lock, own password). Tested, builds.
2. `028137c`: the Settings/Phone-tab card. `ActivityLogCard` (one class, used by both `SettingsTab` and `PhoneTab`):
   the visible master switch, make/change/erase the password, all gated the same way. Turning the switch on records
   nothing yet. `docs/ACTIVITY_LOG.md` written. Tested, builds.
3. `TrafficSniffer` (pure): reads a TLS ClientHello's SNI (RFC 6066) or a plain HTTP request's
   `Host:` header from whatever bytes of a connection have been seen so far, never throwing on short/truncated/
   unrelated bytes. Tested against a REAL captured TLS 1.3 ClientHello (see "How the test fixture was made" below),
   every truncation point before the hostname, a ClientHello with the SNI extension removed, and a 400,000-round
   fuzz (plain random bytes, and bytes biased to look TLS/HTTP-shaped) that must never throw. This is the one piece
   of the capture engine that is genuinely low-risk and fully testable without a device; the next piece is not.
4. (this commit): the persistent storage layer the capture engine will write into, so it exists and is tested
   BEFORE anything touches a tun socket. `ActivityEntry` (pure: one row — `whenMs`, `port`, `app`, `host` — as a
   tab-separated line, cleaned of stray tabs/newlines, `decode` always an `IOException` on bad input, never a
   crash). `ActivityRecordFile` (pure: one growing file of opaque length-prefixed byte records — append, read-all,
   replace-all, wipe; a half-written tail from a crash is detected and dropped, not mistaken for a real record).
   `ActivityLog` (pure: seals each `ActivityEntry` on its own via `Sealer`/`AesGcmSealer` — one row at a time, never
   the whole file, unlike `SealedBlobStore` — and trims the oldest rows once the file passes `MAX_BYTES` (2 MiB),
   per the user's own words "it doesn't need to save large files"; a row sealed under a different key, e.g. after a
   password change elsewhere, is skipped on read rather than losing the rest of the log). All three have their own
   `tools/test/*Test.java`, wired into `tools/test.sh`.
   - **Bug found and fixed while testing this round, worth remembering for the capture engine next:**
     `ActivityRecordFile.append()` originally rescanned the ENTIRE file from byte 0 on every single call, to
     detect and drop a crash-tail. That is O(n²) over n appends — harmless for a few rows in a unit test, but it is
     exactly the kind of bug a capture engine appending one row per site visited, all day, would hit for real on a
     device. Caught here because a 30,000-row stress test (for the trim behavior, below) hung past the sandbox's
     foreground timeout. Fixed with a `knownGoodLength` field: the full rescan now runs only ONCE per object's
     lifetime (the first `append()` call — the only time a crash-tail from an earlier process could exist), and
     every call after that is an O(1) seek-and-append, with `replaceAll`/`wipe` keeping the cached length in step.
     The lesson for `ActivityVpn`/`ActivityFlow`: anything that runs per-packet or per-connection, all day, must be
     checked for an accidental full-rescan-per-call before it is called "done," not just for a hang in a big enough
     test. (A second, unrelated slip: the first version of the 30,000-row trim test undercounted how big a sealed
     row actually is — about 60-65 bytes, not the ~100 guessed — so the file never actually crossed `MAX_BYTES` and
     the trim path went untested; fixed by raising the test to 60,000 rows, comfortably past the cap.)
5. `ActivityCaptureRules` (pure): the capture engine's per-flow decisions, written and tested BEFORE any
   `VpnService`/tun/socket code, per the "Testing reality" note under "Next" point 1 below. `capturedPort`/
   `usesTls` (only 80/443, TLS SNI for 443, HTTP Host: for 80), `decide` (WAIT_FOR_MORE / SNIFFED / GIVE_UP against
   `MAX_SNIFF_BYTES` = 16 KiB), `flowTimedOut` (`FLOW_IDLE_TIMEOUT_MS` = 2 minutes). `ActivityVpn`/`ActivityFlow`
   (not yet written) call into this for every decision; nothing about deciding WHAT to do is left to be figured out
   inline in the Android code once it exists.

### How the TrafficSnifferTest fixture was made (so it can be redone, e.g. for a TLS 1.2-only variant)
A tiny throwaway Java program (`Capture.java`, not committed — it lived in this session's scratch folder) opened a
plain loopback `ServerSocket`, then had `SSLSocketFactory.getDefault().createSocket()` connect to it with
`SSLParameters.setServerNames(List.of(new SNIHostName("example.com")))` and call `startHandshake()`. The server side
never answers like a real TLS server, so the handshake fails — but by then the client has already written its
ClientHello record, which the server side read and saved raw. This gives a byte-for-byte real ClientHello (TLS 1.3,
since that is what a current JVM sends first) without hand-writing TLS wire format. `base64 -w0` of that file is
what `REAL_CLIENT_HELLO` in the test decodes.

## Next (in order)
1. **The capture engine itself — the riskiest remaining piece, read this before writing it.** `TrafficSniffer`
   only reads bytes already in memory; actually SEEING a device's own traffic needs a `VpnService` (there is no
   other Android API for this without root). Once a `VpnService` is active, Android routes 100% of the matching
   traffic through this app's TUN file descriptor and NOTHING reaches the internet until this app's code decides
   what to do with each packet — this is a fundamentally bigger responsibility than "just peek at headers": it
   means briefly being the device's own user-space router for all matching traffic, with this app standing between
   every connection and the real network. `FastVpn`/`TunStack` already do this on the tablet, but for a DIFFERENT
   job (relay everything to the phone over `FastProto`, for Fast Wi-Fi); this feature needs a NEW, independent,
   much simpler version on EACH device (the phone has no VPN at all today) that relays each TCP connection straight
   to its REAL destination (a `protect()`ed socket, bypassing the VPN for the app's own outbound leg) rather than to
   any relay, peeking at only the first bytes of each connection via `TrafficSniffer` before passing the rest
   through untouched.
   - SAFETY DESIGN (non-negotiable, matches this app's existing ethos — `Guard`, `FastRules.pauseWhy`, etc. — of
     never leaving the user's network worse off): any error inside this engine (the tun read loop, a relay thread,
     a malformed packet) must tear the VPN down and stop, never partially forward or block traffic. The worst case
     of a bug must be "logging silently stopped," never "the internet is broken" or "a connection hangs." Narrow
     the scope to reduce the attack surface: TCP only to start (UDP, meaning most DNS and all of QUIC/HTTP3, is a
     later, separate decision — HTTP/3 over QUIC is also why some sites may simply not be seen yet even once this
     works, since it is not plain TLS-over-TCP; this is a real, current limitation to tell the user about, not a
     bug to chase down first), and only ports 80/443 to start (anything else passes through unlogged, not unrouted
     — i.e. exclude it from the VPN's routes entirely rather than relay-and-ignore it, so it is never at risk from
     this engine's own bugs).
   - Reuse `Ip4.java` as-is for IPv4/TCP header parsing and checksums (already written, already tested). Do NOT
     reuse `TunStack`'s relay-to-phone logic itself (wrong destination model); look at it only for the shape of its
     connection-tracking (one Java object per flow, timeouts, teardown) since that part of the problem is the same.
   - The per-flow decisions (port gating, when to stop sniffing, idle-flow timeout) are DONE and tested:
     `ActivityCaptureRules` (see "Done so far" point 5). What is left is the Android glue that calls into it.
   - New classes (not yet written): `ActivityVpn` (the `VpnService`, modeled on `FastVpn`'s permission-request and
     builder scaffolding, but with its own narrow routes — see above — and its own notification/foreground state,
     independent of Fast Wi-Fi's), something like `ActivityFlow`/`ActivityRelay` (one object per TCP connection: a
     small buffer of the first bytes fed to `TrafficSniffer`, then a plain bidirectional byte splice to a
     `protect()`ed `SocketChannel` opened to the real destination). Needs its own permission flow (`VpnService`
     needs the user to approve "LinkMeter wants to create a VPN connection" ONCE per device; wire this into
     `ActivityLogCard`'s "turn on" path, since the master switch is exactly when this should be asked for).
   - Per-app attribution: `ConnectivityManager.getConnectionOwnerUid(...)` (API 29+, both devices have it) on the
     ORIGINAL (tun-side) local port, then `PackageManager.getPackagesForUid`/`getApplicationLabel` for a readable
     app name.
   - Testing reality: the tun-I/O and real-socket-relay parts cannot be exercised in this sandbox (no device, no
     real network interface to protect() against) — they will be `NOT RUN ON A DEVICE` the same as Fast Wi-Fi's
     own VPN code was at first. What CAN and MUST be tested here first: the per-flow state machine's pure DECISIONS
     (when to start buffering, when to give up and pass through untouched, when a flow is "sniffed" vs "unknown"),
     kept in their own pure class the same way `FastRules` holds `FastVpn`'s decisions, so most of the logic is
     covered before anything touches a real socket.
2. Then the sync routes (`/activity/*` in `Api.handle`, symmetric poll, see "Architecture" above) and the viewing
   UI (its own small screen reached only from the unlocked card, not a main tab).
3. Docs: `docs/USER_GUIDE.md` entry, `docs/APP_REFERENCE.md` "Files" list and protocol section, once there is
   something on a device to point the user at.
4. Branch note: this session's branch is `claude/network-traffic-logger-lb99p8` — a `claude/*` name, so pushes start
   no GitHub run until `tools/pending/claude-branches.patch` is applied (needs the user's yes) or the work is moved
   to a `ccr-*` branch at release time, same as other rounds that started on a `claude/*` branch.

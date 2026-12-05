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

6. `ActivityStack` (pure, no Android): the capture engine itself, modeled on `TunStack`'s shape (one `Conn` per
   flow, a selector-driven event loop, timers) but with every relay-specific piece removed and a passive sniff
   side-channel added — see the three corrections under "Next" point 1 (kept there since they still explain
   WHY it is shaped this way) for the port-gating/UDP-passthrough fix and the VPN-slot conflict `ActivityVpn`
   still needs to handle. Verified for real, not just compiled: `tools/test/ActivityE2E.java` +
   `tools/test/activity_tun_bridge.py` + `tools/activity_e2e.sh` run the engine against a REAL Linux tun device
   in this sandbox (root + `/dev/net/tun`, confirmed working the same way `tools/fast_e2e.sh` already proved for
   `TunStack`), with the Linux kernel's own TCP/UDP as the "app" and loopback test servers (on the real ports 80
   and 443, since this script already needs root) as the "internet". 17 checks, 0 failed: an HTTP `Host:` header
   on port 80 is sniffed; a real `SSLSocket`-generated TLS ClientHello's SNI on port 443 is sniffed; a captured
   port that never shows a hostname within `MAX_SNIFF_BYTES` gives up cleanly without inventing one; 5
   simultaneous port-80 connections each keep their own, correct hostname (proves per-flow sniff buffers don't
   cross-contaminate); an uncaptured port is relayed byte for byte (small + 20 MB download, 10 MB upload, half-
   close, reset, reset-while-only-waiting) but is NEVER sniffed, however much data crosses it (the actual proof
   that the port-gating fix in CORRECTION 1 below works); UDP goes there and back untouched (standing in for
   DNS/QUIC — the actual proof that the mandatory-UDP-passthrough fix in CORRECTION 1 works); a refused
   connection is refused at once; and the engine holds no connection and reports no trouble once everything is
   done. `./gradlew --no-daemon assembleRelease` and `tools/test.sh` both still pass. What is left is
   `ActivityVpn` (the thin `VpnService` wrapper — genuinely `NOT RUN ON A DEVICE` until tried on a real
   phone/tablet) plus the sync routes and the viewing UI; see "Next" below, now renumbered.
7. `ActivityVpn` (both devices, each its own `VpnService` instance over the already-verified `ActivityStack`,
   modeled on `FastVpn`'s shape — permission request, `Builder`/notification, `AndroidTun`, `onRevoke` — but with
   no relay and no "wait for the phone" dependency, so no Wi-Fi `NetworkCallback` at all: it runs over whatever
   network is currently active and only needs to wait on Android's own VPN consent and CORRECTION 3's one-VPN-
   slot conflict). `NOT RUN ON A DEVICE`, as expected (the one part that genuinely cannot be, same as `FastVpn`
   at first); `./gradlew --no-daemon assembleRelease` and `tools/test.sh` both pass.
   - **DECISION, not in the original design, found while wiring this up: the log key cannot live in `Cfg` (that
     is the whole point of a user-made password distinct from the device's screen lock — see "The request, and
     why it was redesigned" above), but `ActivityVpn` needs it continuously, for as long as it runs, to seal every
     row.** Resolved as: the key is handed to `ActivityVpn.start(Context, SecretKey)` at the exact moment
     `ActivityLogCard` derives/has it (fresh from the password, or from `ActivityLock`'s own short grace-window
     cache — see below), kept in an instance field for exactly as long as the service runs, and never written to
     `Cfg`, a file, or an Intent extra (same-process `Intent`s are still marshalled through Binder, so a raw key
     there would not be safe either; a static field the service reads from at the moment it starts is). If the
     whole process dies (Android reclaiming memory — not merely `onRevoke`, which does not touch this field, since
     CORRECTION 3's conflict does not kill the process), the key dies with it: `onStartCommand` then finds none
     and simply `stopSelf()`s rather than ever guessing, resuming silently, or running a VPN that cannot write
     anywhere. `Cfg.activityLogOn` (the user's own choice) stays true regardless — `ActivityVpn.needsKeyAgain`
     is the card's own cue that the switch says on but nothing is actually being captured, and its new "Resume
     with your password" button is the only way back, deliberately: Fast Wi-Fi's own `resumeIfWanted` resumes
     itself silently after a restart because it has no secret it does not already have; Activity Log's whole
     point is that nothing about it works without the user's own password, so a cold start asks again rather
     than quietly picking up where it left off. `ActivityLock` (the card's own "do not ask again for a couple of
     minutes" grace window) now also caches the just-derived key for that SAME short window, so flipping the
     switch off and back on quickly does not pay PBKDF2 twice or ask twice — a deliberately SEPARATE, shorter
     lifetime from the service's own (minutes vs. however long the engine actually runs), on purpose: conflating
     the two would mean either re-asking for the password every couple of minutes while it is on (wrong) or
     caching the key for hours in the UI layer for no reason (also wrong). `ActivityLockTest` extended (66 checks,
     0 failed) for the cached key's own lifetime, separately from the timing checks already there.
   - Per-app attribution needed one more platform permission not foreseen in the design:
     `ConnectivityManager.getConnectionOwnerUid` (already planned) only resolves a uid; turning that uid into an
     app name via `PackageManager.getPackagesForUid`/`getApplicationLabel` needs `QUERY_ALL_PACKAGES` too on
     Android 11+, which otherwise hides most other apps' package info from this app by default (package
     visibility filtering). Added to the manifest (a normal permission, granted at install with no prompt; this
     app is side-loaded, not store-distributed, so no store policy restricts it either). Done on the engine's own
     single-threaded selector thread would stall every other connection while the Android system-service calls
     and the sealed disk write ran, so `ActivityStack.Sink.sniffed` hands off at once (no delay) to its own tiny
     single-thread `ExecutorService`, matching `Sink`'s own doc comment ("done right away while it is still
     fresh") without blocking the engine.
   - `ActivityLogCard` wired to the real thing: turning the switch on calls `MainActivity.startActivityLog`
     (Android's VPN consent question, a different one from Fast Wi-Fi's own since they are separate `VpnService`
     classes, then `ActivityVpn.start`); turning it off calls `ActivityVpn.stop`; "Turn off and erase" now also
     stops the service and deletes the on-disk log file (the TODO this comment used to carry); a new "Resume with
     your password" button appears only in the `needsKeyAgain` state above. Both `SettingsTab` and `PhoneTab` now
     keep their own `ActivityLogCard` instance and repaint it from `onShow()` (the VPN consent screen answers
     asynchronously with no callback into the card, the same gap `FastCard` already lives with for Fast Wi-Fi's
     own consent flow — fixed the same way, a short delayed repaint after dispatching, plus the tab's own
     `onShow()` repaint catching anything that lands after the tab was last open).

### How the TrafficSnifferTest fixture was made (so it can be redone, e.g. for a TLS 1.2-only variant)
A tiny throwaway Java program (`Capture.java`, not committed — it lived in this session's scratch folder) opened a
plain loopback `ServerSocket`, then had `SSLSocketFactory.getDefault().createSocket()` connect to it with
`SSLParameters.setServerNames(List.of(new SNIHostName("example.com")))` and call `startHandshake()`. The server side
never answers like a real TLS server, so the handshake fails — but by then the client has already written its
ClientHello record, which the server side read and saved raw. This gives a byte-for-byte real ClientHello (TLS 1.3,
since that is what a current JVM sends first) without hand-writing TLS wire format. `base64 -w0` of that file is
what `REAL_CLIENT_HELLO` in the test decodes.

### Design history: the capture engine's three corrections (ActivityStack + ActivityVpn, both now DONE)
Kept in full (rather than trimmed once closed) because it explains WHY `ActivityStack`/`ActivityVpn` are shaped
the way they are — read this before changing either. `ActivityStack` is "Done so far" point 6; `ActivityVpn` is
point 7. `TrafficSniffer`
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
   through untouched. The corrections below are kept in full because `ActivityVpn` still has to honor all three
   (1 and 2 by construction — `ActivityStack` already does the right thing, `ActivityVpn` just must not re-add
   port-based routes or skip UDP; 3 is the one `ActivityVpn` itself still has to implement).
   - SAFETY DESIGN (non-negotiable, matches this app's existing ethos — `Guard`, `FastRules.pauseWhy`, etc. — of
     never leaving the user's network worse off): any error inside this engine (the tun read loop, a relay thread,
     a malformed packet) must tear the VPN down and stop, never partially forward or block traffic. The worst case
     of a bug must be "logging silently stopped," never "the internet is broken" or "a connection hangs."
   - **CORRECTION (found while actually starting to write this, 2026-12-05): the "exclude anything but 80/443 from
     the VPN's routes" idea above does not exist as a real Android capability, and the fix matters a lot, so it is
     written out in full here rather than quietly patched.** `VpnService.Builder.addRoute(address, prefixLength)`
     only understands destination IP/CIDR; there is no "route this IP, but only this port" — routing has no L4
     (port) dimension at all, and a route captures EVERY protocol to that destination (TCP, UDP, ICMP) alike. Since
     catching "any website" means routing broad, arbitrary destination IPs (there is no fixed list), narrowing by
     PORT at the routing layer is simply not possible — the Builder cannot do it, no matter how the routes are
     written.
     - The real consequence if this had been built as first described: UDP (DNS lookups, QUIC on 443) to the same
       routed destinations would ALSO enter the tun device (routing does not know or care that it is UDP, not
       TCP), and with no engine code written to handle non-TCP packets, every one of them would be silently
       dropped — which breaks DNS resolution for the device, i.e. breaks the internet, exactly the one outcome
       this whole safety design exists to prevent. This would not have shown up by reading the design: it would
       have shown up as "the phone's internet stopped working" the first time someone actually tried it.
     - THE FIX: "only ports 80/443 are sniffed/logged" is an ENGINE-LEVEL decision, not a routing-level one.
       Every TCP connection that enters the tun device — whatever its port — gets the SAME direct-connect-and-splice
       treatment (open a `protect()`ed socket straight to the packet's real destination, copy bytes both ways);
       only for a captured port (`ActivityCaptureRules.capturedPort`) does the engine ALSO buffer the first bytes
       and run them through `TrafficSniffer` before starting to splice. A bug in that extra buffering/sniffing step
       (the only genuinely new code) therefore cannot affect a connection on any other port, because that
       connection never enters the buffering code path at all — the safety property the original plan wanted is
       still achieved, just at the right layer. Every UDP datagram that enters the tun device (DNS to a public
       resolver IP, QUIC, anything else) gets a plain, unsniffed, unlogged `protect()`ed datagram relay the same
       way — not optional, not "a later decision": without it DNS breaks. "No capture for UDP yet" (the real,
       user-facing limitation from the original plan) still holds; it just means no sniffing/logging of UDP
       traffic, not "UDP packets vanish."
   - **CORRECTION 2 (found at the same time, GOOD news, now DONE — see "Done so far" point 6): this sandbox
     genuinely has `/dev/net/tun` and root** (`tools/fast_e2e.sh` proves it: it already runs `TunStack` end to
     end against the Linux kernel's own TCP/UDP as "the app" and real local test servers as "the internet"). So
     the new engine did NOT have to be `NOT RUN ON A DEVICE` the way this note first assumed — it got the SAME
     real end-to-end test treatment as `TunStack` (`tools/test/ActivityE2E.java` + `tools/test/activity_tun_bridge.py`
     + `tools/activity_e2e.sh`, modeled on `tools/test/FastE2E.java`/`tools/test/fast_tun_bridge.py`/
     `tools/fast_e2e.sh`), proving real TCP/UDP traffic really is captured, sniffed and spliced correctly, before
     anything is left waiting on an actual Android device. Only the thin `VpnService` wrapper itself
     (`ActivityVpn`: permission request, `Builder`, notification, wiring a real `ParcelFileDescriptor` into the
     engine) stays genuinely untestable here, exactly like `FastVpn`'s own wrapper around `TunStack`.
   - Reuse `Ip4.java` as-is for IPv4/TCP header parsing and checksums (already written, already tested). Do NOT
     reuse `TunStack`'s relay-to-phone logic itself (wrong destination model: it connects to a FIXED relay address
     and sends a `FastProto` "hello" header once connected, telling the relay the real destination; this engine
     has no relay, so every connection target is the packet's OWN destination IP:port, with no header of any kind
     — plain bytes from the very first byte); look at `TunStack` only for the SHAPE of its connection-tracking
     (one `Conn` object per flow, states, a selector-driven event loop, timers for idle/connect, flow control
     windows both ways) since that part of the problem — be a believable TCP peer to the app's own kernel TCP
     stack on the tun side — is genuinely the same. Drop what is relay-specific and not needed here: `FastProto`'s
     framing, the "known servers, answer the SYN early" optimization (no second hop to a relay to hide the latency
     of, so there is nothing to optimize away), `KnownServers`, QUIC-blocking and DNS-interception (this engine
     does not try to be clever about DNS/QUIC at all — it just relays UDP plainly, see above).
   - **CORRECTION 3 (found at the same time, a real platform conflict on the TABLET only): Android allows only
     ONE active VPN at a time, system-wide.** The tablet already has Fast Wi-Fi's own VPN (`FastVpn`); if
     `ActivityVpn` calls `Builder.establish()` for its OWN separate VPN while Fast Wi-Fi is on, Android revokes
     whichever VPN was there first to give the new one the slot — the two would otherwise fight over it (each
     coming back and shoving the other off in turn) every time the user has both features switched on at once.
     The PHONE has no existing VPN feature today, so this conflict does not exist there at all; it is tablet-only.
     THE FIX, reusing a pattern this app already has and already trusts rather than inventing a new one: `FastVpn`
     already treats "another VPN app took the slot" as an ordinary, survivable event (`onRevoke`,
     `FastRules.afterRevoke`/`revokedWords`: a few quiet retries, then it asks the user for the OK again rather
     than fighting forever) — because from Android's point of view, `ActivityVpn` revoking `FastVpn` IS exactly
     that case, whether the "other VPN app" is a stranger's app or this app's own second feature makes no
     difference to the platform or to the existing logic. So `ActivityVpn` needs the MIRROR of that same
     already-tested behavior (retry a few times on being revoked, then ask, never fight forever) rather than any
     new conflict-resolution design — whichever of the two the user turned on more recently keeps the slot, and
     the other one says plainly that another VPN (Fast Wi-Fi) has it right now, with the usual "give the OK to
     come back" the user already recognizes from Fast Wi-Fi's own card. Worth telling the user plainly once there
     is something to try: on the tablet, only one of Fast Wi-Fi and Activity Log can capture traffic at a time;
     on the phone both can run together since there is nothing there to contend with yet.
   - The per-flow decisions (port gating, when to stop sniffing, idle-flow timeout) are DONE and tested:
     `ActivityCaptureRules` (see "Done so far" point 5), and so is everything else: the engine itself,
     `ActivityStack` (point 6), and the `VpnService` wrapper, `ActivityVpn` (point 7, including this
     correction's own fix — `onRevoke`/`FastRules.afterRevoke` reused directly, not a new conflict design).
   - Per-app attribution: `ConnectivityManager.getConnectionOwnerUid(...)` (API 29+, both devices have it) on the
     ORIGINAL (tun-side) local port, then `PackageManager.getPackagesForUid`/`getApplicationLabel` for a readable
     app name. Lives in `ActivityVpn` (Android-only), called right when `ActivityStack`'s `Sink` fires.

## Done so far (continued)
8. The sync routes, `/activity/*` in `Api.handle` — symmetric, unlike Calls/Texts (which only ever go phone-to-
   tablet): this one route runs on BOTH devices, un-gated by `if (phone)`, because both devices generate their own
   log and either may ask the other for it. `ActivityApi` (pure, modeled on `CallApi`'s shape — a `Backend`
   interface so it is tested over a real socket with a fake device, `ChangeGate` for the long poll): one route,
   `/activity/log?since=<lastWhenMsSeen>&wait=<secs>`, answers this device's OWN rows newer than `since`, oldest
   first, capped at `MAX_ROWS` (500) so one answer can never be unbounded — a poller that falls behind still
   catches up in order on the next request (`since` = the last row's own `whenMs`) rather than jumping to the
   newest and silently skipping a gap. `ActivityJson` (pure) is the wire shape. `RemoteActivity` (pure, modeled on
   `RemoteCalls`) is the client side, one method, used to ask the PEER for its log the exact same way.
   - **DECISION (not in the original design, found while wiring this): what a device can even answer with.** The
     architecture note below ("what crosses the link is log rows, not the password or the key") means the
     SERVING device must decrypt its OWN rows locally before anything crosses the wire — there is no way for a
     device to hand over sealed bytes the other device could ever open (each device's log key is independently
     random, `ActivityCrypto`, not derived from the password the same way on both devices even if the user picks
     the same password for both). The only key a serving device ever has without a person physically unlocking it
     there is `ActivityVpn`'s own resident one (see "Done so far" point 7) — so a route answers with the real
     rows when that device's capture is actually running, and `locked:true` (not an error, not a quietly empty
     list) the moment it is not, rather than ever accepting a password or a key over this link to make up the
     difference. In the normal case (the point of this whole feature: log both devices, view either from either)
     both devices run their capture continuously, so `locked` is simply "that device turned its own logging off
     right now" — a real, and good, security property: nobody can read a device's history remotely unless that
     device is actively choosing to run its own logging (or someone unlocks it there), the same floor local
     viewing already has. `ActivityVpn.runningLog` (new, static, set in `up()`/cleared in `tearDown()` right next
     to the existing `log` field it mirrors) and `ActivityVpn.onRowAppended` (new, static, called once right
     after `sink` appends a row, wiring the gate without the server-side code needing to know anything about the
     engine) are the only two seams `ActivityService` (new, the Android glue, modeled on `CallService`/
     `SmsService`) needed to add to `ActivityVpn` for this.
   - `tools/test/ActivityApiTest.java` (new, wired into `tools/test.sh`): 15 checks, 0 failed — locked while off,
     locked-but-wanted in the needsKeyAgain state, rows filtered and ordered correctly by `since`, the `MAX_ROWS`
     cap keeps the OLDEST of what is new (so paging forward never loses a row) and the very next poll (`since` =
     the last `whenMs` returned) gets exactly the rest, the long poll wakes on a new row well before its own
     timeout and otherwise holds for close to the full wait, an unknown `/activity/` route is a 404, a wrong token
     is refused the same way every other route already is.
   - `./gradlew --no-daemon assembleRelease` and `tools/test.sh` both still pass (35,593 checks total, 0 failed).
   - `NOT RUN ON A DEVICE`: whether a poll from one real device actually reaches the other over the hotspot link
     and the UI (not yet built) actually repaints from it — the wire protocol itself is proven against a real
     socket, the same way Calls'/Texts' own protocol tests are.

9. The viewing UI, `ActivityLogView` (new) + a "View the log" button on `ActivityLogCard` (new): a plain
   full-size `Dialog` (not a new tab, not a change to `MainActivity`'s own tab-switching, since this is reached
   from either of two different tabs — Settings on the tablet, the phone's own screen — and needs nothing from
   them once open), reached only from the card once unlocked (reuses `ActivityLock`/the card's own `unlock()`
   dialog exactly the way the switch itself does — no new password UI). Two tabs inside it, "This device" /
   "The other device":
   - "This device" reads `ActivityVpn.file(act)` via a fresh `ActivityLog.readAll()` every few seconds using
     `localKey` — the key THIS unlock just derived, held only for as long as the dialog is open, never
     `ActivityVpn.runningLog`'s resident key — so it keeps working even while the master switch is off, per the
     requirement in the old point 1 above.
   - "The other device" uses `RemoteActivity.rows(since, wait)` against the peer (`Net.peerHost`/`Net.peerToken`,
     same pairing link Calls/Texts/Files already use), really long-polling in a loop on its own thread for
     near-real-time news; shows the answer's `locked`/`wanted` flags as a plain sentence ("off on the other
     device" / "needs its password again there") instead of ever looking like an empty history, and
     `TextsTab.explain`/`FileBrowser.noPeer` for a reachability problem, the same wording Calls/Texts/Files
     already give the user for the same kinds of failure.
   - Rows show newest first: hostname, then "app · time · :port" (`TextTime.stamp`, the same clock format Texts'
     own conversation list uses). A `ListView`/`BaseAdapter` (this app's existing list idiom, e.g. `TextThread`),
     not a new dependency.
   - `./gradlew --no-daemon assembleRelease` and `tools/test.sh` both pass (no new offline test: this class is
     Android UI, the same category `ActivityLogCard`/`FastCard` already are, exercised by `tools/preview.sh`
     instead — see below).
   - `NOT RUN ON A DEVICE`: whether the dialog actually looks and scrolls right, whether polling both sides at
     once while the dialog is open is light enough on the Go tablet, and the real cross-device poll itself (the
     wire protocol is proven in `ActivityApiTest`; a real phone asking a real tablet, or back, is not).

10. Docs: `docs/USER_GUIDE.md` (a new "Activity Log" entry in section 2, a "Round of 2026-12-05" testing ask in
    section 5) and `docs/APP_REFERENCE.md` ("Protocol" describes the symmetric `/activity/*` route, "Files" lists
    every Activity Log class). This closes v1 (domain-level) of the feature as designed in this file's own
    "Architecture decided so far" above: password/switch, capture, sync, viewer, docs — all written and tested
    offline. Nothing Claude-owned is open for v1.

11. **Round 2, the user's own request (2026-12-05, after v1 shipped as v0.2.220): "Allow me to erase logs without
    turning off the feature. Find a way to capture page titles and full urls."**
    - "Erase the log (keep it on)": a new quiet button on `ActivityLogCard`, password-gated like the others, that
      empties the stored history without touching the password or the master switch. Goes through the running
      `ActivityVpn`'s own live `ActivityLog.wipe()` rather than deleting the file out from under it — a plain
      delete would desync `ActivityRecordFile`'s cached file-length (`knownGoodLength`) and corrupt the next row
      appended after it; this is a real bug avoided, not a hypothetical one.
    - Titles/full URLs: THE GAP this file flagged back when v1 shipped (network capture cannot read them; HTTPS
      hides the page) is now closed with option 2 from that same section: a second, browser-reading Accessibility
      Service. `ActivityEntry` gained optional `title`/`path` fields (both `""` for a plain network-only row,
      backward-compatible with an on-disk log from before this round — a 4-field line still decodes). New pure
      class `BrowserPageInfo` (`tools/test/BrowserPageInfoTest.java`, 28 checks) finds the url bar node by its
      resource id (`:id/url_bar`, Chrome's own stable id, matched by suffix so any Chrome channel or another
      browser that happens to use the same id works too) at any depth, capped on BOTH depth and total nodes
      visited — a real web page's own accessibility tree can expose thousands of nodes and each one is its own
      Binder round-trip into the browser's process, so a wide tree costs exactly as much as a deep one and this
      may run on a low-RAM Go tablet; reads the title from a `TYPE_WINDOW_STATE_CHANGED` event's own announced
      text (how a browser tells a screen reader a page finished loading); turns whatever text was found into a
      best-effort domain, refusing to guess on text with no dot (Chrome's empty-omnibox placeholder has none).
      New Android service `ActivityTitleAccess` feeds all this into the SAME `ActivityLog` the network capture
      writes to — restricted, in `res/xml/activity_title_access.xml`, to a short list of known browser packages
      (Android itself then delivers it no other app's events at all), listening for `typeWindowStateChanged`
      ONLY, never `typeWindowContentChanged` (fires on every scroll/DOM update — the wrong trade for this
      tablet). New `Cfg.activityTitlesWanted` is the user's own separate "yes, do this" inside the app, off by
      default; the card's new toggle prompts the user to also switch the service on in Android's own
      Accessibility settings (same `AccessPrompt`-style flow `FloatingPhoneAccess` already uses) rather than ever
      doing that for them. Even with both on, a row is only ever written while the Activity Log itself is on and
      holds its own resident key — same gate the network capture obeys, so the password and the key still never
      cross into this path either. `ActivityLogView`'s rows now show the title/full URL when present, read
      exactly as before when not. `tools/test.sh` green (new: `ActivityEntryTest`'s title/path cases,
      `BrowserPageInfoTest`, `ActivityTitleAccessConfigTest`), `./gradlew assembleRelease` OK.
    - `NOT RUN ON A DEVICE`, and said plainly rather than oversold: what a browser's url bar node actually exposes
      to accessibility — the real full address, or an elided, domain-only form some Chrome versions show at rest
      — is the browser's own choice; this reads whatever is there. Best-effort, Chrome-primary, exactly as this
      file's own "THE GAP" section recommended when the choice to defer it was made.

## Next (in order)
1. **Branch note — DONE, closed.** `claude/network-traffic-logger-lb99p8` had no GitHub run at all (a `claude/*`
   name the pipeline didn't know). The user said "Fix it" (2026-12-05): applied
   `tools/pending/claude-branches.patch`, confirmed a run fires on the branch, then said yes twice more — to hand
   -merge the whole branch into `main` (`git push origin HEAD:main`, fast-forward), and then to force a release
   since the merged commit's `[no-release]` tag had suppressed one. Result: **v0.2.220 is live**
   (https://github.com/tjshea90/LinkMeter/releases/tag/v0.2.220), containing all of Activity Log v1 plus the CI
   fix. `tools/pending/` deleted (its patch is merged). Nothing left to flag about this branch.
2. **Round 2 (erase-while-on, titles/URLs) is written and tested offline (point 11 above); not yet released.**
   Still to do before it ships: run `tools/preview.sh` (the Robolectric UI suite) to confirm the card's two new
   rows (the "Erase the log" button, the titles toggle) render without breaking anything else on the Settings/
   Phone tab, then checkpoint. The last round's own checkpoint pattern applies: `NO_RELEASE=1` for each coherent
   layer, a plain `tools/checkpoint.sh` only for the closing save (which publishes a release this time, since
   there is no `.github/`-touching change to hold it back — unlike the branch-fix round).
3. **The real gate, for BOTH rounds at once: a device report.** Nothing in this feature, v1 or round 2, has run
   outside this sandbox. Once round 2 ships, give the user ONE combined testing ask (not two separate rounds of
   "please go test it") covering: password/switch, the VPN capture, erase-while-on, the sync routes, the viewer,
   and — the new, genuinely uncertain part — whether Android's Accessibility settings actually show
   "LinkMeter Activity Log (page titles and URLs)", whether switching it on actually works, and critically,
   WHAT THE OMNIBOX TEXT Chrome's own accessibility node actually contains on a real device (the full address, or
   just the domain) — this file's own "THE GAP" section and `ActivityTitleAccess`'s class doc both say this is
   genuinely unknown without a real device, not a confidence gap to paper over. WHAT THE DEVICES SHOW OUTRANKS
   EVERYTHING ELSE HERE.

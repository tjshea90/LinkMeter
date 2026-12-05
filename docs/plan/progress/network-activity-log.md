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

## Next (in order)
1. Get the user's answer on the open question above (v1 domain-only vs. building the accessibility title-capture
   alongside it) before writing capture code — it changes the size of the task a lot.
2. Once answered: `Cfg` flag + the password-creation/unlock UI + `ActivityStore` (pure + tests) first, since
   everything else depends on it compiling. Checkpoint (`NO_RELEASE=1`) once that alone builds and tests pass.
3. Then the per-device capture engine (`ActivityVpn` + SNI/Host parser + UID lookup), pure parser covered by
   `tools/test.sh`, VPN glue covered the way `FastVpn`/`TunStack` already are (`tools/fast_e2e.sh`-style, adapted).
4. Then the sync routes + the viewing UI (new tab or a Settings sub-screen; not decided which — probably its own
   small screen reached only from the unlocked Settings card, not a main tab, to stay out of the way of normal use).
5. Docs (`docs/ACTIVITY_LOG.md`, `docs/USER_GUIDE.md` entry), `docs/APP_REFERENCE.md` "Files" list entry.
6. Branch note: this session's branch is `claude/network-traffic-logger-lb99p8` — a `claude/*` name, so pushes start
   no GitHub run until `tools/pending/claude-branches.patch` is applied (needs the user's yes) or the work is moved
   to a `ccr-*` branch at release time, same as other rounds that started on a `claude/*` branch.

# Activity Log

A per-device log of the sites a device visits (domain and app, not full pages), kept because the user asked to keep
their own history on both the phone and the tablet, viewable on either device, gated by a password they make.

## Why it looks the way it does

The first version of this request also asked that the feature be hidden so no one else could find or turn it on,
and that it work through incognito browsing. That combination — concealed from other users of a device, defeating
private-browsing's own signal, syncing full browsing history between two devices — is the design pattern of covert
stalkerware, independent of intent, and the response that tried to build it was stopped by a safety classifier. The
user agreed to build it differently instead, and that is what exists here:

- **Never hidden.** The master switch is a normal, visible card in Settings (tablet) and the phone's own screen
  (phone), named plainly "Activity Log" — not disguised as anything else. Anyone who opens Settings sees that the
  feature exists; a password is needed to actually turn it on or off, to change what it records (both small switches), or to see
  what was logged, the same idea as a Screen Time passcode. (Until v0.2.351 the notification had a "Turn off" button and the
  page-titles switch did not ask. Android's own VPN switch, Force stop and a restart can still end it: no app can prevent that.)
- **The user's own password, not the device's screen lock.** Made for this feature alone
  ({@link ActivityCrypto}), so that knowing the device's shared PIN is not enough to see or touch this log. There is
  no recovery: losing the password loses the log, the same trade Texts' own vault makes.
- **Incognito/private browsing is still seen, but nothing targets it.** Once capture is built (see "Status" below)
  it will work at the network level, below any one browser, so it necessarily sees private-mode traffic the same
  way a home router would — that is a side effect of where it looks, not a feature built to defeat private
  browsing.

## What v1 can and cannot record

A VPN-level capture (the only way to watch every app and every browser at once, planned but not yet built — see
"Status") can only ever read:
- the domain/subdomain a connection is going to (from the TLS ClientHello's SNI, or a plain HTTP `Host:` header),
- which app made the connection (`ConnectivityManager.getConnectionOwnerUid`),
- when.

It **cannot** read page titles or specific URL paths, because HTTPS encrypts the response body those live in, and
most of the web is HTTPS. The user chose (2026-12-05) to ship this domain-level log first, with titles/paths as a
possible later round using a separate, browser-reading Accessibility Service (foreground-browser-only, best-effort,
most reliable on Chrome) — see `docs/plan/progress/network-activity-log.md` for the full design and the trade-off.

That later round is now built: `ActivityTitleAccess`, a second accessibility service, reads a supported browser's own
address bar and announced page title while it is in the foreground, and records them alongside the plain domain
(the "Also capture page titles and full URLs" toggle in the card, separate from the master switch, off by default).
It cannot read any other app's screen (Android restricts which packages it even hears from, see "Files" below), and
what the url bar's text actually contains — the real full address or an elided, domain-only form — is the browser's
own choice and version-dependent, not something this can promise beyond what a real device turns out to show.

## Status (2026-12-05)

Built and tested, on both devices: the password/master-switch lifecycle, hostname sniffing, the log's own
storage, the capture engine (verified end to end against a real Linux tun device, not just compiled), the
`VpnService` wrapper around it, the sync routes between devices, and now the viewer. Everything the design called
for is written; what is left is trying it on a real phone and tablet and the user-facing docs.
- `Cfg` (`activityLogOn`, `activityPasswordSet`, `activitySalt`, `activityIterations`, `activityWrappedKey`,
  `setActivityPassword`, `clearActivityPassword`): each device's own master switch (off by default) and the small
  stored blob a password unlocks.
- `ActivityCrypto` (pure): a random AES-256 "log key" is wrapped under a PBKDF2-derived key made from the user's
  password; checking or changing the password only ever touches this small wrapped copy, never a log. Reuses the
  existing `Sealer`/`AesGcmSealer`.
- `ActivityLock` (pure): the same "ask again after being away a short while" shape as `TextsLock`, but gated on
  this feature's own password instead of the device's screen lock.
- `ActivityLogCard`: the Settings/PhoneTab card itself — the switch (wired to `ActivityVpn.start`/`stop` through
  `MainActivity.startActivityLog`'s VPN-consent step), the "no password yet" / "on" / "needs your password again"
  / "off" line, make a password, change it, "turn off and erase" (also stops the service and deletes the on-disk
  log), and "Resume with your password" for the one case `needsKeyAgain` covers (see `ActivityVpn`'s own class
  comment).
- `TrafficSniffer` (pure): reads a TLS ClientHello's SNI or a plain HTTP `Host:` header from raw connection bytes,
  tested against a real captured ClientHello and a large fuzz; this is what the capture engine will feed each new
  connection's first bytes through.
- `ActivityEntry`/`ActivityRecordFile`/`ActivityLog` (pure): the log's own storage — one sealed row per visited
  site, appended to a crash-safe file, trimmed back under a 2 MiB cap (oldest rows first) once it grows past that,
  since the user asked for a log, not a growing archive ("it doesn't need to save large files"). This is where the
  capture engine will write each row it observes.
- `ActivityCaptureRules` (pure): the capture engine's own per-flow decisions (which ports are captured, when to
  give up looking for a hostname, when an idle connection times out), written and tested before any of the
  Android/`VpnService` code that will call into it.
- `ActivityStack` (pure, no Android): the capture engine itself — reads tun packets, relays every TCP connection
  straight to its own destination regardless of port, and additionally buffers+sniffs only a captured port
  (80/443) through `TrafficSniffer` before splicing; relays all UDP plainly and unconditionally (DNS/QUIC must
  never be dropped). Verified against a REAL Linux tun device in this sandbox (root + `/dev/net/tun`), not just
  compiled: `tools/activity_e2e.sh` (`tools/test/ActivityE2E.java` + `tools/test/activity_tun_bridge.py`), 17
  checks, 0 failed.
- `ActivityVpn` (both devices): the `VpnService` wrapper, modeled on `FastVpn`'s shape (permission request,
  `Builder`/notification, `AndroidTun`, `onRevoke`) but with no relay and no Wi-Fi dependency — it runs over
  whatever network is active. The log key lives only in memory for as long as the service runs, handed to it by
  `ActivityLogCard` at the moment the password derives it, never stored; `ActivityVpn.needsKeyAgain` is the
  card's cue when the switch is on but the process was restarted and the key is gone (its "Resume with your
  password" button is the only way back — deliberately, see the class's own comment for why). Per-app
  attribution: `ConnectivityManager.getConnectionOwnerUid` + `PackageManager` (needs `QUERY_ALL_PACKAGES` on
  Android 11+, now in the manifest), done off the engine's own thread so a slow lookup never holds up other
  connections. `NOT RUN ON A DEVICE` (the one part that genuinely cannot be, same as `FastVpn`'s own wrapper at
  first).
- `ActivityApi`/`ActivityJson`/`RemoteActivity`/`ActivityService` (sync): the `/activity/*` routes, symmetric —
  unlike Calls/Texts this runs on both devices, since each generates its own log and either may ask the other.
  One route hands back a device's own rows newer than a cursor, oldest first, long-polled for near-real-time news
  the same way `/call/now` already is. A device answers `locked:true` instead of its rows whenever it holds no
  decrypt key right now (its own capture is actually running, the only source of one without someone unlocking it
  locally) — the password and the key never cross this link, by design, so there is no other way for it to
  answer. `NOT RUN ON A DEVICE` (the wire protocol is proven against a real socket; a real poll between two real
  devices is not).
- `ActivityLogView` (the viewer): a "View the log" button on the card, once unlocked, opens a full-size screen
  with "This device" (read locally, a key this unlock derived) and "the other device" (`RemoteActivity`, polled
  near-real-time), newest rows first; a row with a title/full URL shows them, a plain domain-only row reads exactly
  as it always has. `NOT RUN ON A DEVICE` (the dialog itself; the wire protocol it uses is already proven).
- "Erase the log (keep it on)" (`ActivityLogCard`): password-gated like every other button here, but touches only
  the stored history — the password and the master switch are left exactly as they were. Goes through the running
  `ActivityVpn`'s own live `ActivityLog.wipe()` rather than deleting the file, so a running capture engine's cached
  file-length never desyncs (see that method's own class comment for why a plain delete would be a real bug here).
- `ActivityEntry`/`BrowserPageInfo`/`ActivityTitleAccess` (titles/URLs round, closes the gap above): `ActivityEntry`
  gained optional `title`/`path` fields (both `""` for every network-only row, which is backward-compatible with an
  on-disk log written before this round — a 4-field line still decodes). `BrowserPageInfo` (pure) finds the url bar
  node by its resource id at any depth, with a hard cap on both depth AND total nodes visited (not just depth: a
  real web page's accessibility tree can expose thousands of nodes, and each one looked at is its own Binder round-
  trip into the browser's process — a wide tree costs exactly as much as a deep one, and this may run on a low-RAM
  Go tablet), reads the page title from a `TYPE_WINDOW_STATE_CHANGED` event's own announced text (how a browser
  tells a screen reader a page finished loading), and turns whatever text was found into a best-effort domain.
  `ActivityTitleAccess` (Android, a second accessibility service, `res/xml/activity_title_access.xml`) feeds that
  into the SAME `ActivityLog` the network capture writes to, restricted by Android itself to a short list of known
  browser packages, and listens for `typeWindowStateChanged` only — never `typeWindowContentChanged`, which fires
  on every scroll and DOM update and would cost far more for no real gain. Off by default, same rule as everything
  else here: the user must BOTH switch it on in Android's own Accessibility settings AND turn on the card's own
  "Also capture page titles and full URLs" toggle (`Cfg.activityTitlesWanted`); even then it only ever writes while
  the Activity Log itself is on and holds its own resident key, same gate the network capture obeys. `NOT RUN ON A
  DEVICE`: what a browser's url bar node actually exposes to accessibility — the real full address, or an elided,
  domain-only form — is the browser's own choice and version-dependent; this reads whatever is there, promising
  nothing more than a real device can show.

**Not built on a device yet.** Everything the design called for is written and tested offline; nothing in
`docs/USER_GUIDE.md` points here yet, on purpose, until it has actually run on a phone and a tablet.

## Files

Pure (tested by `tools/test.sh`): `ActivityCrypto`, `ActivityLock`, `TrafficSniffer`, `ActivityEntry`,
`ActivityRecordFile`, `ActivityLog`, `ActivityCaptureRules`, `ActivityStack`, `ActivityApi`, `ActivityJson`,
`RemoteActivity`, `BrowserPageInfo`.
Android (built by `./gradlew assembleRelease`; not yet exercised on a device): `ActivityLogCard`,
`ActivityLogView`, `ActivityVpn`, `ActivityService`, `ActivityTitleAccess` (`res/xml/activity_title_access.xml`); the
card is added from `SettingsTab.buildActivityLog` (tablet) and `PhoneTab.buildActivityLog` (phone).
Tests: `tools/test/ActivityCryptoTest.java`, `tools/test/ActivityLockTest.java`,
`tools/test/TrafficSnifferTest.java`, `tools/test/ActivityEntryTest.java`, `tools/test/ActivityRecordFileTest.java`,
`tools/test/ActivityLogTest.java`, `tools/test/ActivityCaptureRulesTest.java`, `tools/test/ActivityApiTest.java`,
`tools/test/BrowserPageInfoTest.java`, `tools/test/ActivityTitleAccessConfigTest.java`,
plus the real end-to-end test `tools/test/ActivityE2E.java` (run by `tools/activity_e2e.sh`, not by
`tools/test.sh` — it needs root and `/dev/net/tun`, same as `tools/fast_e2e.sh`).
Design/plan notes: `docs/plan/progress/network-activity-log.md` (read with
`tools/progress.sh --show network-activity-log`).

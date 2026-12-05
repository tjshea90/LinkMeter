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
  feature exists; a password is needed to actually turn it on or off, or to see what was logged, the same idea as a
  Screen Time passcode.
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

## Status (2026-12-05)

Built and tested: the password/master-switch lifecycle, hostname sniffing, the log's own storage, and now the
capture engine itself (verified end to end against a real Linux tun device, not just compiled) — everything
except the Android `VpnService` wrapper around that engine.
- `Cfg` (`activityLogOn`, `activityPasswordSet`, `activitySalt`, `activityIterations`, `activityWrappedKey`,
  `setActivityPassword`, `clearActivityPassword`): each device's own master switch (off by default) and the small
  stored blob a password unlocks.
- `ActivityCrypto` (pure): a random AES-256 "log key" is wrapped under a PBKDF2-derived key made from the user's
  password; checking or changing the password only ever touches this small wrapped copy, never a log. Reuses the
  existing `Sealer`/`AesGcmSealer`.
- `ActivityLock` (pure): the same "ask again after being away a short while" shape as `TextsLock`, but gated on
  this feature's own password instead of the device's screen lock.
- `ActivityLogCard`: the Settings/PhoneTab card itself — the switch, the "no password yet" / "on" / "off" line, make
  a password, change it, and "turn off and erase" (which currently only erases the password; once a real log
  exists on disk, erasing it there too belongs in the same place — see the comment in `resetAll()`).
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

**Not built yet: `ActivityVpn`, the thin `VpnService` wrapper, so turning the switch on currently records
nothing.** It remembers that it is on, and the next round makes it actually watch the network (a per-device
observe-only `VpnService` modeled on the existing `FastVpn`, wiring a real tun file descriptor into the
already-verified `ActivityStack`), plus the sync between devices and the screen that shows the log. Nothing in
`docs/USER_GUIDE.md` points here yet, on purpose — there is nothing to try on a device until `ActivityVpn` exists.

## Files

Pure (tested by `tools/test.sh`): `ActivityCrypto`, `ActivityLock`, `TrafficSniffer`, `ActivityEntry`,
`ActivityRecordFile`, `ActivityLog`, `ActivityCaptureRules`, `ActivityStack`.
Android (built by `./gradlew assembleRelease`, not yet exercised on a device): `ActivityLogCard`; its card is added
from `SettingsTab.buildActivityLog` (tablet) and `PhoneTab.buildActivityLog` (phone).
Tests: `tools/test/ActivityCryptoTest.java`, `tools/test/ActivityLockTest.java`,
`tools/test/TrafficSnifferTest.java`, `tools/test/ActivityEntryTest.java`, `tools/test/ActivityRecordFileTest.java`,
`tools/test/ActivityLogTest.java`, `tools/test/ActivityCaptureRulesTest.java`, plus the real end-to-end test
`tools/test/ActivityE2E.java` (run by `tools/activity_e2e.sh`, not by `tools/test.sh` — it needs root and
`/dev/net/tun`, same as `tools/fast_e2e.sh`).
Design/plan notes: `docs/plan/progress/network-activity-log.md` (read with
`tools/progress.sh --show network-activity-log`).

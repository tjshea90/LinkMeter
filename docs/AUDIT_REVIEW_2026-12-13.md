# Verdicts: the merged audit of LinkMeter 0.2.302 (round 45, 2026-12-13)

Every claim was checked against the code. Nothing was run on a device. Pre-release review: `docs/PRERELEASE_REVIEW_v0.2.303.md`.

## Fixed (the claim was right)
- 1 Run app black after the surface was recreated: `surfaceDestroyed` now clears `started` (`AppStream`).
- 2 Same-tab tap rebuilt the tab: the bar button ignores a tap on the tab shown (`MainActivity`; `showTab` itself still rebuilds for permission results and `openTab`).
- 3 Stale refusal: the refusal code is now per start (a local holder), not one field (`AppStream.startVideo`).
- 5 "Send again" sent a new cid: `TextThread` keeps the cid of each bubble and reuses it when that bubble is sent again.
- 6 (server half) An in-flight duplicate now gets the outbox id, not "" (`SmsApi`); the short window before the id exists stays (review #6).
- 8 Fast Wi-Fi rollback: a failed switch clears the mode, removes a late group and switches a hotspot that was on back on (`FastDirect.rollback`).
- 9 Profile watchdog: armed also when the first write fails (`RemoteProfile`).
- 10 Sound: `stopSound()` when the picture reconnects; the first picture of the reconnect starts a fresh one. No read timeout added (a quiet app is silent).
- 11 Touch channel: the keyboard-line reader marks the channel dead when the phone ends the line (`CtlChannel`).
- 12 Decoder failure: the drain thread closes the stream, so a still screen ends and reconnects with the decoder's reason (`VideoStream`).
- 14 Replace: rename first; the old file is deleted only if the rename failed (`DiskStore`).
- 15 `holdCpu` refresh moved above the still-screen `continue` (`Screen`).
- 21 A failed `SmsOutbox.save()` removes the entry from memory.
- 22 Remote thumbnails: a network error is tried again later, not remembered as "none" (`Thumbs.remote`).
- 23 Negative Content-Length: clamped to 0 where it is parsed (`Http`).

## Not changed, with the reason
- 4 "Stop on a refusal also after one working video": declined. After a drop the phone can answer 409 or 4xx for a moment while the old session ends; round 43 made reconnects wait and retry on purpose, and `VideoRetry` already ends a run of reconnects that show nothing. Stopping at once would bring back "Tap here" after one drop.
- 7 Secret sent to the gateway of any Wi-Fi: left open. The tablet cannot tell the phone's hotspot from a router without a new identity check (a signed challenge on both ends, with old/new phone-tablet mixes), and first pairing needs the first request. A device test and a protocol decision come first. A typed host (Settings) already avoids it.
- 13 Unsigned Bluetooth replies, 16 public debug key, 17 `/apk` answers before `pm install`: documented and owner decisions, as the audit says.
- 24 Two request codes both 11: not a bug (different callbacks); a change to 12 would clash with `REQ_ACTIVITY_VPN` (review #1).
- 18, 19, 20, 25 to 27 and the Speed, Efficiency and Features lists: "not re-traced" by the audit; not changed without a device to measure on.
- 9 of the audit's device tests are still to be run by the user (the audit's section 9).

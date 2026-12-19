# Pre-release review for v0.2.321 (round 54: TikLive's phone helper brought back from the tablet)

Reviewer: ONE fresh-context review session that did not write the code (the CLAUDE.md rule), given only the diff `ca7281f..ece62c9`, the repo
and the user's words. Its full report (file:line, scenario and suggested fix for each finding) was summarised here by the writing session.
Every finding was then read again in the code before anything was changed (the user's rule "Do not assume correctness").
Checks after the fixes: the whole app type-checks with javac (android-all 14 + Shizuku 13.1.5 jars, exit 0); `tools/test.sh` exit 0
(TikLiveWakeRulesTest 46 checks). NOT RUN ON A DEVICE.

| Id | Sev | Verdict (checked in the code) | What was done |
| :- | :- | :- | :- |
| R1 | High | Confirmed: a Standby switches the tablet's Wi-Fi off with the hotspot (`Cfg.wifiFollow` default true, TabletWifiRules); the job switched the hotspot on and said DONE without the tablet on it. | Step 3 of `TikLiveWakeJob.steps`: when the phone was not reached over the hotspot, `TabletWifi.onQuietly` (already / direct / Shizuku, never a panel), then a bounded 45 s wait for `Net.phoneHost`; the text says whether the tablet joined. When the Wi-Fi cannot be switched quietly the answer carries `tabletWifi=off` and TikLive (in front) opens Android's Wi-Fi panel. |
| R2 | Medium | Confirmed: in airplane mode `hotspot_on` over Bluetooth is answered "later" (`cutsLink`), the job took the 200 as "on" and sent the wake at once, while ending airplane mode may restart Bluetooth. | The wake is sent FIRST, before any radio change; after a "later" answer the job watches the phone's status (every 3 s, 90 s at most) and words the hotspot line from what the status showed. |
| R3 | Medium | Confirmed: no exclusion with the pocket return. | The pocket return wins: no wake job starts while it is RUNNING/SENT, and a running job stops before the wake and before the hotspot when it starts. `PocketJob` is unchanged. |
| R4 | Medium | Confirmed as a design gap. LEFT OPEN, reason: the phone's hotspot is the tablet's internet for every app, not only TikLive; switching it off (or Standby) when TikLive closes would cut the tablet's other apps, and TikLive's helper already rests by itself. The Launcher's pocket return and the Home tab's Standby remain the ways to put the phone's radios to rest. Raised to the user as a choice. | Written in docs/TIKLIVE_WAKE.md. |
| R5 | Medium | Confirmed: the rule ignored `air`, so airplane mode the user chose could be ended with nobody pressing anything. | `TikLiveWakeRules.hotspotStep`: airplane mode is ended only when LinkMeter itself put the phone there (new phone status flag `airlm`: `Saved.airplaneByUs`, set by DeepSleep.sleep when it ends in airplane mode, or the timed airplane mode; forgotten when airplane mode is seen off). Otherwise the job says the phone is in airplane mode and switches nothing. An older phone app (no `airlm`) counts as the user's own. Tested. |
| R6 | Low | Confirmed: a timeout read as "update TikLive". | Wait raised to 9 s (the foreground queue allows 10 s); no answer in time = `TIMEOUT`, its own words. Tested. |
| R7 | Low | Confirmed: an Error, or a failed thread start, left RUNNING for ever. | `finally` turns a RUNNING state into FAILED; the thread start is guarded. |
| R8 | Low | Confirmed (the path is longer now too). | Wake lock 300 s. |
| R9 | Low | Confirmed. | Fixed by R2's order: an "unknown action" from an older phone ends the job before any radio is touched. |
| R10 | Low | Confirmed; acceptable: TikLive keeps trying its own helper and reads only the text. | Not persisted; noted in docs/TIKLIVE_WAKE.md. |
| R11 | Low | Confirmed. | `hotspotStep`: a silent `hs` with airplane mode on counts as off (still only out of LinkMeter's own airplane mode). Tested. |
| N1 | note | TikLive's side: `LinkMeterLink.call` catches IllegalArgumentException (unknown authority) and a null answer. | (TikLive repo) |
| N2 | note | Not real: TikLive's helper binds the wildcard address (`new InetSocketAddress(PORT)`), so a start during airplane mode listens on the hotspot when it comes up. | none |

Verdict: ready to release once CI builds green; R4 left open with the reason above.

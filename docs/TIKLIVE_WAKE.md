# TikLive's phone helper, brought back from the tablet (round 54, 2026-12-19)

THE USER SAID (2026-12-19, in the TikLive request): "The major feature which is not currently working is to automatically and remotely
turn on the tiklive phone helper when needed, but also turn off the tiklive helper On the phone when tiklive Is not in use on the tablet
... This feature must persist even when the phone goes to airplane mode and back or when the tablet turns off." And: "To build the remote
link, linkmeter may be used in conjunction with tiklive on either the phone or tablet or both, and you have permission to update linkmeter
if needed. Regardless of the method, make sure nothing is wasteful on either the phone or tablet batteries and that the apps properly
sleep when not in use".

TikLive (github.com/tjshea90/TikLive, `com.tj.tiklive`) is the user's own app: a tablet player and a phone helper (port 8833). Its helper
rests with only a tiny listener while TikLive is closed on the tablet, and TikLive wakes it when it opens. Two cases it cannot handle alone:
its helper's process is gone (Android ended it), or the phone's hotspot is down (the phone came back from airplane mode, or LinkMeter's
Standby). LinkMeter already reaches the phone in both cases (its always-on service, its Bluetooth link), so it carries the wake-up.
NOT RUN ON A DEVICE.

## The path
1. TikLive (tablet) opens and asks its helper `/wake`. No answer at all on the first try: it calls LinkMeter's door ONCE per opening.
2. `TikLiveBridge` (this app, tablet; provider `com.tj.linkmeter.tiklive`, exported; only `call()`): the caller must own `com.tj.tiklive`
   AND carry TikLive's pinned certificate (`TikLiveWakeRules.PINNED`, checked by `LauncherIdentity.accepts(pkg, pins, ...)`). Methods
   `wake_start` (starts ONE job, answers at once: ok, state, text, already) and `wake_state` (state IDLE/RUNNING/DONE/FAILED, text).
3. `TikLiveWakeJob` (tablet, own thread, wake lock 150 s at most): the phone's status `/s` through `Reach` (hotspot first, Bluetooth when
   the tablet is not on the hotspot; "not pressed", so a tablet whose Bluetooth is off keeps it off). If the phone was reached over
   Bluetooth and says `hs` = off: `hotspot_on` (the Home tab's own action) so the tablet can join again. Then `/act tiklive_wake`.
4. `tiklive_wake` (phone, `Actions.run` -> `TikLiveWake.ask`): one explicit ordered broadcast to `com.tj.tiklive/.WakeReceiver`
   (`FLAG_INCLUDE_STOPPED_PACKAGES | FLAG_RECEIVER_FOREGROUND`), waits 5 s for its answer: started / running = done; off (switched off
   in TikLive on the phone), not-phone, not-allowed (Android refused a background start: TikLive must be allowed to run in the background),
   no answer (TikLive too old) = the action's error, in words (`TikLiveWakeRules.said`).
5. TikLive keeps trying `/wake` itself (about 2.5 minutes in all while LinkMeter helps) and loads Browse again once the phone answers.

## Battery
Nothing new runs while TikLive is not being opened: no timer, no listener, no poll, on either device. The phone gets one broadcast per
opening of TikLive that found the helper gone; the tablet one short job (one status request, maybe `hotspot_on`, one action).

## Tests
`tools/test.sh`: `TikLiveWakeRulesTest` (the hotspot decision, TikLive's answers, the two pinned doors never open for each other).
The whole app type-checks with javac (android-all 14 + Shizuku 13.1.5 jars); CI is the real build.

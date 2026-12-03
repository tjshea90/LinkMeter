# LM1 design notes (2026-12-03, branch ccr-08246583-9xx85y), read with HANDOFF.md RESUME HERE block

## Facts checked in code (no device)
- res/xml/floating_phone_access.xml asks for NO events, NO window content, NO flags: the service costs nothing per event.
- FloatingPhoneAccess.onServiceConnected starts FloatingPhoneController WITHOUT looking at Cfg.floatOn; controller.start() takes a CallWatch hold
  (watch.start() = one long /call/now request to the phone, back-off to 120 s) even with the switch OFF. FIX 1 = LM1b-1.
- Any enabled accessibility service keeps AccessibilityManager.isEnabled() true for every app: Compose apps (YT Lite) then walk their semantics tree
  (docs/perf in the YT Lite repo: 30-55 % of busy looks). This service alone adds NO event mask, so on its own it changes nothing for other apps
  while the launcher's service is also on; both must be off for a Compose app to get the saving.
- Manifest already declares WRITE_SECURE_SETTINGS (phone side, Shizuku); `pm grant com.tj.linkmeter android.permission.WRITE_SECURE_SETTINGS` works on the tablet too.

## Design
1. Dormant controller: controller holds the CallWatch only while FloatRules.wantsWatch(floatOn, pinned) (syncHold() in update(); stop() releases only if holding).
2. Opt-in "Accessibility on demand" (Cfg.floatOnDemand, default OFF; works only when the app holds WRITE_SECURE_SETTINGS; else the card says how to grant and nothing changes):
   - pure AccessList (add/remove/contains for the colon list, short and long component forms) + FloatServiceRules.wantOn(floatOn, callsWatch, callOn, pinned, textOpen, sinceBusyMs) with LINGER 90 s; JVM tests in tools/test + tools/test.sh.
   - glue FloatAccessToggle (canToggle, enable, disable with read-back and one retry; never touches other services; writes ACCESSIBILITY_ENABLED=1 only when enabling).
   - FloatingPhone.demand(c) called from sync(), from a CallWatch listener while the app is in front, and from the controller's update(); showNow() enables the service first and remembers pendingShow, consumed in onServiceConnected.
   - trade said in plain words: no pop-up for a call that starts while the app is closed (only calls seen while LinkMeter is open, or Show the phone now).
3. Tests: tools/test.sh (pure), FloatingPreviewTest if it still builds, ./gradlew --no-daemon assembleRelease. Closing save = plain tools/checkpoint.sh (publishes v0.2.N). Answer: CPU ~0 per event, RAM = the app process, long-poll fix, negligible alone; real saving only with the launcher's service also off.

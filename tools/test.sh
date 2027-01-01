#!/usr/bin/env bash
# All the offline tests: the phone-settings decisions, the Sleep / Wake button rules and steps, the H.264 header fix, the H.264
# picture cutter and the release pipeline's safety gate.
# (The rest of the app can only be compiled by GitHub Actions; there is no Android SDK here.)
# Exits non-zero if anything fails: the release pipeline uses that to decide whether a build is good.
set -u -o pipefail
cd "$(dirname "$0")/.." || exit 1
fail=0
out=$(mktemp -d)
echo "== ProfilePlan (the phone's remote-session settings)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/ProfilePlan.java tools/test/ProfilePlanTest.java || fail=1
java -cp "$out" com.tj.linkmeter.ProfilePlanTest || fail=1
echo "== Battery saver (SaverPlan: switches on only while the tablet is here, an Off choice always wins, the saver follows the tablet's real use of the hotspot, only numbers and known names reach the shell, a profile of the older version is still put back, the Screen tab's timeout is never overwritten; the real shell lines against a fake phone)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/SaverPlan.java app/src/main/java/com/tj/linkmeter/ProfilePlan.java tools/test/SaverPlanTest.java || fail=1
java -cp "$out" com.tj.linkmeter.SaverPlanTest || fail=1
echo "== Android's own Battery saver as an option of the saver (SystemSaver: off unless asked, believed only when Android itself says it is on, the original stored before anything is written, put back at once when the hotspot went away, only numbers and null reach the shell; the real sequence against a fake phone)"
javac -proc:none -encoding UTF-8 -d "$out" app/src/main/java/com/tj/linkmeter/SaverPlan.java app/src/main/java/com/tj/linkmeter/SystemSaver.java tools/test/SystemSaverTest.java || fail=1
java -cp "$out" com.tj.linkmeter.SystemSaverTest || fail=1
echo "== The Screen tab at rest (ScreenPace: once the phone's screen has been off two minutes or nobody touched the tab for half an hour the tablet may sleep and the tab asks every 15 s; a touch or the phone's screen coming on ends the rest at once; round 55: pictures mode asks a phone whose screen is off no faster than the screen question, 3 s or 15 s at rest, not every 1.2 s)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/ScreenPace.java tools/test/ScreenPaceTest.java || fail=1
java -cp "$out" com.tj.linkmeter.ScreenPaceTest || fail=1
echo "== App size on the tablet (AppSizing: native dp width, picture capped to the tablet pixels)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/AppSizing.java tools/test/AppSizingTest.java || fail=1
java -cp "$out" com.tj.linkmeter.AppSizingTest || fail=1
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/MirrorSizing.java tools/test/MirrorSizingTest.java || fail=1
java -cp "$out" com.tj.linkmeter.MirrorSizingTest || fail=1
echo "== Apps that stay on the phone's own screen (RealScreenRules: Novig, Polymarket, ProphetX and Kalshi always, whatever was saved before, the user's own words, letters and digits only so Draft Kings = draftkings, short words ignored, bounded; every other app keeps its display)"
javac -proc:none -encoding UTF-8 -d "$out" app/src/main/java/com/tj/linkmeter/RealScreenRules.java tools/test/RealScreenRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.RealScreenRulesTest || fail=1
echo "== Video reconnects (VideoRetry: a growing wait of 0.6 to 5 s, back to 0.6 s after 30 s of video, pictures only after starts that show nothing, and back to video by itself after 20, 40, 80 s and every 2 minutes)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/VideoRetry.java tools/test/VideoRetryTest.java || fail=1
java -cp "$out" com.tj.linkmeter.VideoRetryTest || fail=1
echo "== Phone screen at 60 Hz while shared (MirrorRatePlan: reading dumpsys display, the commands, putting back only what is still ours)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/MirrorRatePlan.java tools/test/MirrorRatePlanTest.java || fail=1
java -cp "$out" com.tj.linkmeter.MirrorRatePlanTest || fail=1
echo "== PIN typing (UnlockTry, round 46: only a PIN typed on a lit lock screen that stayed locked counts as wrong; a dark screen or slow wake does not)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/UnlockTry.java tools/test/UnlockTryTest.java || fail=1
java -cp "$out" com.tj.linkmeter.UnlockTryTest || fail=1
echo "== Run app switch truth and the Probe's last videos (AppShown, VideoRing; round 44)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/AppShown.java tools/test/AppShownTest.java || fail=1
java -cp "$out" com.tj.linkmeter.AppShownTest || fail=1
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/VideoRing.java tools/test/VideoRingTest.java || fail=1
java -cp "$out" com.tj.linkmeter.VideoRingTest || fail=1
echo "== An idle app stays visible (DisplayAwakeRules, round 61: the app's own display no longer falls asleep one screen timeout after the last touch; the lock alone costs one look every 4 s on a still picture and nothing on a moving one, a refused or useless lock is made good by signals, a phone put to sleep on purpose is left alone; an hour of simulated phones)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/DisplayAwakeRules.java tools/test/DisplayAwakeRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.DisplayAwakeRulesTest || fail=1
echo "== Phone video packets (PacketCutter: bytes are sent when the pipe goes quiet or a pile builds up, nothing lost, nothing polled)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/PacketCutter.java tools/test/PacketCutterTest.java || fail=1
java -cp "$out" com.tj.linkmeter.PacketCutterTest || fail=1
echo "== H.265 pictures (HevcNals: key picture and parameter-set detection)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/HevcNals.java tools/test/HevcNalsTest.java || fail=1
java -cp "$out" com.tj.linkmeter.HevcNalsTest || fail=1

echo "== Texts catch up after a failed fetch (FetchDue, round 51: news from the phone stays due until an answer asked for after it is shown; 3 s, doubling, at most 30 s)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/FetchDue.java tools/test/FetchDueTest.java || fail=1
java -cp "$out" com.tj.linkmeter.FetchDueTest || fail=1

echo "== The shared clipboard (ClipRules, round 50: the helper's lines survive every text, a damaged line is refused, too long is sent without its text, the tablet never sends back what came from the phone, a sensitive copy is never shown)"
javac -proc:none -encoding UTF-8 -d "$out" app/src/main/java/com/tj/linkmeter/ClipRules.java tools/test/ClipRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.ClipRulesTest || fail=1
echo "== The Screenshot button (ShotRules, round 62: a picture goes where the phone keeps its own screenshots, in the same kind of file and with Samsung's kind of name; a damaged answer of the helper is refused; an app that does not allow screenshots is never saved as a black picture)"
javac -proc:none -encoding UTF-8 -d "$out" app/src/main/java/com/tj/linkmeter/ShotRules.java tools/test/ShotRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.ShotRulesTest || fail=1

echo "== Phone sound for apps (SoundRules: silence is not sent, late sound is dropped)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/SoundRules.java tools/test/SoundRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.SoundRulesTest || fail=1

echo "== The phone lets go when the tablet is gone (GuardRules: a stream and its wake lock lease end when the tablet has been silent, the panel is never switched on under a sleeping phone)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/GuardRules.java tools/test/GuardRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.GuardRulesTest || fail=1

echo "== Closing and tidying what LinkMeter has open on the phone, first, before it rests (TidyRules: connections, then apps, then a system screen, then the settings an app session changed, then the panel and the screen timeout, then a read-back; one failing or throwing step never stops the next; 'done' only when nothing is held; every combination)"
javac -proc:none -encoding UTF-8 -d "$out" app/src/main/java/com/tj/linkmeter/TidyRules.java app/src/main/java/com/tj/linkmeter/SwitchWords.java tools/test/TidyRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.TidyRulesTest || fail=1

echo "== Bluetooth stays available (BtKeepRules: switched on again a few seconds after it went off, only with the user's switch on and Shizuku ready, 30 s / 2 min / give up after three failures, left alone after a person switches it off right again, at most six switch-ons an hour, whole days of simulated phones)"
javac -proc:none -encoding UTF-8 -d "$out" app/src/main/java/com/tj/linkmeter/BtKeepRules.java tools/test/BtKeepRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.BtKeepRulesTest || fail=1

echo "== Why the app ended, in words (ExitWords: Android 17's memory-limit kill by its own number and by the older REASON_OTHER description, every other reason keeps its words)"
javac -proc:none -encoding UTF-8 -d "$out" app/src/main/java/com/tj/linkmeter/ExitWords.java tools/test/ExitWordsTest.java || fail=1
java -cp "$out" com.tj.linkmeter.ExitWordsTest || fail=1

echo "== Shizuku on Android 17 (ShizukuRules: a hint only on Android 17 or later, only for a Shizuku not numbered above the official 13.6.0, nothing for one that works; the Probe's block of Shizuku facts)"
javac -proc:none -encoding UTF-8 -d "$out" app/src/main/java/com/tj/linkmeter/ShizukuRules.java tools/test/ShizukuRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.ShizukuRulesTest || fail=1

echo "== How long Fast Wi-Fi keeps the phone's CPU awake after the last byte (WakeTail: the full 30 s only after a burst that was real use, 8 s after keep-alive chatter, so an idle tablet cannot hold the phone awake for ever)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/WakeTail.java tools/test/WakeTailTest.java || fail=1
java -cp "$out" com.tj.linkmeter.WakeTailTest || fail=1

echo "== How many failed events the Fast Wi-Fi relay shrugs off before it stops (ErrorBudget: one broken connection must not end the tablet's other connections, a loop that fails again and again must not spin the phone)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/ErrorBudget.java tools/test/ErrorBudgetTest.java || fail=1
java -cp "$out" com.tj.linkmeter.ErrorBudgetTest || fail=1

echo "== The tablet's worker pools (Pools.single: one thread, jobs in order, the idle thread ends and the next job starts it again)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/Pools.java tools/test/PoolsTest.java || fail=1
java -cp "$out" com.tj.linkmeter.PoolsTest || fail=1

echo "== Video bitrate on a weak link (BitrateGovernor: slow writes lower it quickly, calm seconds raise it slowly, within the chosen limit)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/BitrateGovernor.java tools/test/BitrateGovernorTest.java || fail=1
java -cp "$out" com.tj.linkmeter.BitrateGovernorTest || fail=1
echo "== Late pictures (VideoQueue, round 47: a picture that waited over 0.25 s to be sent makes the phone jump to a keyframe instead of staying late; never a keyframe dropped unless a newer one waits)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/VideoQueue.java tools/test/VideoQueueTest.java || fail=1
java -cp "$out" com.tj.linkmeter.VideoQueueTest || fail=1
echo "== Run app numbers (RunStatsText, round 47: what the tablet and phone show about the video and the Wi-Fi, and one likeliest reason)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/RunStatsText.java tools/test/RunStatsTextTest.java || fail=1
java -cp "$out" com.tj.linkmeter.RunStatsTextTest || fail=1
echo "== One clean picture when the shared screen settles (SettleKeyframe: real change, then a small picture 90 ms after it = a keyframe; never while it moves, never for a cursor or spinner alone, at most one a second; keyframes told from the header in front)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/SettleKeyframe.java tools/test/SettleKeyframeTest.java || fail=1
java -cp "$out" com.tj.linkmeter.SettleKeyframeTest || fail=1
echo "== Screen quality presets (QualityPresets: which preset four numbers are, and the chip's order including the user's own Custom numbers)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/QualityPresets.java tools/test/QualityPresetsTest.java || fail=1
java -cp "$out" com.tj.linkmeter.QualityPresetsTest || fail=1
echo "== Phone address field (PhoneAddress: only a complete IPv4 address or nothing is ever stored, and the line under the field says which one is in use)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/PhoneAddress.java tools/test/PhoneAddressTest.java || fail=1
java -cp "$out" com.tj.linkmeter.PhoneAddressTest || fail=1
echo "== The tablet's Wi-Fi follows the phone's hotspot (TabletWifiRules: on only after a settled Hotspot on, off only after a settled Hotspot off or Standby, never for a switch that did not move, never when it already is so or is not known, never a Wi-Fi that carries another network, no claim without a read-back; every combination)"
javac -proc:none -encoding UTF-8 -d "$out" app/src/main/java/com/tj/linkmeter/TabletWifiRules.java tools/test/TabletWifiRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.TabletWifiRulesTest || fail=1
echo "== Hotspot off puts the phone to sleep, Hotspot on wakes it (DeepSleepRules: the four steps in order; location off only if it was on; airplane mode only while the Bluetooth link is up and kept only if Bluetooth stays up, otherwise switched off again, and the words say so when it cannot be; the screen is always tried; waking ends airplane mode first and never starts the hotspot in it; every combination against simulated phones)"
javac -proc:none -encoding UTF-8 -d "$out" app/src/main/java/com/tj/linkmeter/SwitchWords.java app/src/main/java/com/tj/linkmeter/DeepSleepRules.java tools/test/DeepSleepRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.DeepSleepRulesTest || fail=1
echo "== The Phone tab's rules (PhoneTabRules: which banner wins, the battery current in words, a switch the phone does not report is 'not known', the update only over the hotspot)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/PhoneTabRules.java tools/test/PhoneTabRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.PhoneTabRulesTest || fail=1
echo "== The Signal tab's rules (SignalRules: the 4G or 5G switch and the chip never claim what the phone did not say, an out-of-date carrier list is not 5G, no scan while a comparison runs, no comparison over Bluetooth, what Keep says)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/RadioState.java app/src/main/java/com/tj/linkmeter/SignalRules.java tools/test/SignalRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.SignalRulesTest || fail=1
echo "== Searching for a network again (SearchFollow: done only when the phone said so, a silent phone is the restart and not a failure, a failed restart says why, giving up claims nothing)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/SearchFollow.java tools/test/SearchFollowTest.java || fail=1
java -cp "$out" com.tj.linkmeter.SearchFollowTest || fail=1
echo "== The phone's own screen (PhoneScreenRules: the chip never says Ready for a phone nobody can use, the one attention card, the Bluetooth line and its button, what is missing, Boot assist needs the start after a restart, the questions that guard a stray tap)"
javac -proc:none -encoding UTF-8 -d "$out" app/src/main/java/com/tj/linkmeter/PhoneScreenFacts.java app/src/main/java/com/tj/linkmeter/PhoneScreenRules.java app/src/main/java/com/tj/linkmeter/SystemSaver.java app/src/main/java/com/tj/linkmeter/SaverPlan.java tools/test/PhoneScreenRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.PhoneScreenRulesTest || fail=1
echo "== PhonePower (the Sleep / Wake button rules)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/PhonePower.java app/src/main/java/com/tj/linkmeter/PowerOrder.java tools/test/PhonePowerTest.java || fail=1
java -cp "$out" com.tj.linkmeter.PhonePowerTest || fail=1
echo "== PowerOrder (the phone drops Run app's Wake that a later Sleep overtook on the way; the words the tablet sends)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/PhonePower.java app/src/main/java/com/tj/linkmeter/PowerOrder.java tools/test/PowerOrderTest.java || fail=1
java -cp "$out" com.tj.linkmeter.PowerOrderTest || fail=1
echo "== PowerSequence (the phone's Sleep / Wake steps, against a simulated phone)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/PowerSequence.java tools/test/PowerSequenceTest.java || fail=1
java -cp "$out" com.tj.linkmeter.PowerSequenceTest || fail=1
echo "== Bands (RadioState: the carrier list, whether 5G is really in use, the words for what the phone is using)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/RadioState.java tools/test/BandToolsTest.java tools/test/SurveyCommandTest.java || fail=1
java -cp "$out" com.tj.linkmeter.BandToolsTest || fail=1
echo "== Scan command (the real shell command, against a 400 KB fake dump, the way Android's shell runs it)"
java -cp "$out" com.tj.linkmeter.SurveyCommandTest || fail=1
echo "== 5G leg (NrLeg: the note an older version left is forgotten when nothing can have been switched off, the one sentence the old actions answer)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/NrLeg.java tools/test/NrLegTest.java || fail=1
java -cp "$out" com.tj.linkmeter.NrLegTest || fail=1
echo "== Network types memory (TypesFlag: remembered only just before a real write, kept as the first mask, forgotten as soon as the phone is exactly as it was; a whole fair comparison leaves nothing behind)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/TypesFlag.java tools/test/TypesFlagTest.java || fail=1
java -cp "$out" com.tj.linkmeter.TypesFlagTest || fail=1
echo "== Fair comparison of two settings (LeverRun: each round's order is a fair coin, a sign-test verdict, a setting counts only when the phone really took it, 5G always put back; simulated phones)"
javac -proc:none -cp "$out" -d "$out" app/src/main/java/com/tj/linkmeter/LeverRun.java tools/test/LeverRunTest.java || fail=1
java -cp "$out" com.tj.linkmeter.LeverRunTest || fail=1
echo "== Phone codes (TypingFilter: the remote keyboard never types * or #, over all 65,536 characters)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/TypingFilter.java tools/test/TypingFilterTest.java || fail=1
java -cp "$out" com.tj.linkmeter.TypingFilterTest || fail=1
echo "== Run app's keyboard (RemoteField: Enter does the phone field's own action, the tablet keyboard mirrors the phone field's kind, passwords are exact letters with no learning, every malformed line from the phone refused, the picture moves up just enough to keep the field above the keyboard and never more; TypingFilter.hexText keeps emoji whole and never types * or #)"
javac -proc:none -encoding UTF-8 -d "$out" app/src/main/java/com/tj/linkmeter/RemoteField.java app/src/main/java/com/tj/linkmeter/TypingFilter.java tools/test/RemoteFieldTest.java || fail=1
java -cp "$out" com.tj.linkmeter.RemoteFieldTest || fail=1
echo "== Swipe in from the right edge opens the Run app's panel, every other touch there reaches the app (EdgeSwipe)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/EdgeSwipe.java tools/test/EdgeSwipeTest.java || fail=1
java -cp "$out" com.tj.linkmeter.EdgeSwipeTest || fail=1
echo "== Touches and keys held while the Run app's touch connection comes back, then sent in order (HeldLines: only fresh ones, only whole touches)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/HeldLines.java tools/test/HeldLinesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.HeldLinesTest || fail=1
echo "== Round 42: the Run app's app drawer (DrawerModel: every app once, the apps opened from the tablet that are still on the phone, a launcher's search order) and the side panel's columns (PanelFit)"
javac -proc:none -encoding UTF-8 -d "$out" app/src/main/java/com/tj/linkmeter/DrawerModel.java tools/test/DrawerModelTest.java || fail=1
java -cp "$out" com.tj.linkmeter.DrawerModelTest || fail=1
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/PanelFit.java tools/test/PanelFitTest.java || fail=1
java -cp "$out" com.tj.linkmeter.PanelFitTest || fail=1
echo "== The Run app's recent apps, newest first, for Recents and the in-stream picker (RecentApps)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/RecentApps.java tools/test/RecentAppsTest.java || fail=1
java -cp "$out" com.tj.linkmeter.RecentAppsTest || fail=1
echo "== Phone animations off while an app is shown (MotionPlan: written down before changed, a scale never set is deleted again, a scale the user changed meanwhile is left, only the three known keys and numbers reach the shell)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/MotionPlan.java tools/test/MotionPlanTest.java || fail=1
java -cp "$out" com.tj.linkmeter.MotionPlanTest || fail=1
echo "== What an app session reads about the phone, in one shell call (PhoneReadings: the known key lines only, the status as before)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/PhoneReadings.java app/src/main/java/com/tj/linkmeter/MotionPlan.java tools/test/PhoneReadingsTest.java || fail=1
java -cp "$out" com.tj.linkmeter.PhoneReadingsTest || fail=1
echo "== Where an app came up after a switch (DisplayTop: here, on the phone's own screen, not started, or unknown)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/DisplayTop.java tools/test/DisplayTopTest.java || fail=1
java -cp "$out" com.tj.linkmeter.DisplayTopTest || fail=1
echo "== An app that waits on the phone while the tablet is elsewhere (HoldRules: how long, when it can be shown again as it is, what a return does)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/HoldRules.java app/src/main/java/com/tj/linkmeter/ScreenPace.java tools/test/HoldRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.HoldRulesTest || fail=1
echo "== The touch line is tried again quietly, and said only when touch really stays away (TouchLineRules)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/TouchLineRules.java tools/test/TouchLineRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.TouchLineRulesTest || fail=1
echo "== The remote keyboard's text (TypingMirror: the phone's text is kept equal to the tablet's typing field whatever the keyboard does in it: tapped letters, glide typing, corrections, suggestions, re-opened words, a moved cursor, pasted text, emoji, line breaks; over 120,000 random keyboard steps)"
javac -proc:none -encoding UTF-8 -d "$out" app/src/main/java/com/tj/linkmeter/TypingMirror.java tools/test/TypingMirrorTest.java || fail=1
java -cp "$out" com.tj.linkmeter.TypingMirrorTest || fail=1
echo "== Phone codes (tripwire: the app dials nothing and can place no call or USSD; typed text and keys only through the guarded routes; no digit, *, # or call key; the document lists no dial code)"
python3 tools/test/test_dial_paths.py || fail=1
echo "== Every /screen route is passed on by Api.handle (a handler the router never reaches answers unknown request)"
python3 tools/test/test_screen_routes.py || fail=1
echo "== Boot automation (BootNames, Subnet, BootPlan: the tablet hotspot's name and password, where to look for the phone, what the phone does by itself after a restart)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/BootNames.java app/src/main/java/com/tj/linkmeter/Subnet.java tools/test/BootNamesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.BootNamesTest || fail=1
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/BootPlan.java tools/test/BootPlanTest.java || fail=1
java -cp "$out" com.tj.linkmeter.BootPlanTest || fail=1
echo "== The request head's deadline (Http.read: a head that trickles in, or never comes, is given up at its deadline instead of holding a request thread for hours; the body keeps the usual wait per read, however long after)"
javac -proc:none -encoding UTF-8 -d "$out" app/src/main/java/com/tj/linkmeter/Json.java app/src/main/java/com/tj/linkmeter/Http.java tools/test/HttpHeadTest.java || fail=1
java -cp "$out" com.tj.linkmeter.HttpHeadTest || fail=1
echo "== Find the phone on the tablet's hotspot (PhoneFinder, over the loopback network with fake phones: the right secret, other services, black holes, empty subnets)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/Json.java app/src/main/java/com/tj/linkmeter/Http.java app/src/main/java/com/tj/linkmeter/Client.java app/src/main/java/com/tj/linkmeter/PhoneFinder.java tools/test/PhoneFinderTest.java || fail=1
java -cp "$out" com.tj.linkmeter.PhoneFinderTest || fail=1
echo "== Start the phone after a restart (BootFlow: the order of the steps, never strands the tablet, never claims success it has not seen; simulated tablets and phones on a virtual clock)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/BootFlow.java tools/test/BootFlowTest.java || fail=1
java -cp "$out" com.tj.linkmeter.BootFlowTest || fail=1
echo "== Bluetooth link (LinkAuth, RemoteRoutes, LinkServer, LinkClient over a real connection: only requests signed by the paired tablet are served, once; no replay; the secret is never sent; only the small routes; garbage and silence end the connection; a hotspot state nobody can tell is never 'off'; the tablet's connection does not give way to a stranger's; only the phone's own Bluetooth address is taken)"
javac -proc:none -encoding UTF-8 -d "$out" app/src/main/java/com/tj/linkmeter/Json.java app/src/main/java/com/tj/linkmeter/Http.java app/src/main/java/com/tj/linkmeter/Client.java \
  app/src/main/java/com/tj/linkmeter/LinkAuth.java app/src/main/java/com/tj/linkmeter/RemoteRoutes.java app/src/main/java/com/tj/linkmeter/LinkServer.java \
  app/src/main/java/com/tj/linkmeter/LinkClient.java app/src/main/java/com/tj/linkmeter/BtAddr.java tools/test/LinkProtocolTest.java || fail=1
java -cp "$out" com.tj.linkmeter.LinkProtocolTest || fail=1
echo "== What the phone answers after a switch (SwitchWords: 'is on', 'is off', 'restarted' only when the phone's helper said OK; a switch that did not move is always a failure; 'not known' claims nothing; Standby is done only when the hotspot AND the screen went off)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/SwitchWords.java tools/test/SwitchWordsTest.java || fail=1
java -cp "$out" com.tj.linkmeter.SwitchWordsTest || fail=1
echo "== Staying awake (Holds: one connection or action cannot switch the wake lock off under another, a short hold cannot cut a long one short, and every hold runs out by itself; a pretend wake lock on a virtual clock)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/Holds.java tools/test/HoldsTest.java || fail=1
java -cp "$out" com.tj.linkmeter.HoldsTest || fail=1
echo "== Which route a request takes (Reach: the hotspot first, Bluetooth only when the hotspot route cannot connect; never sent twice; a status read never switches the tablet's Bluetooth on, a press may; the Screen tab's repeated question never goes over Bluetooth; an action gets at least a minute over Bluetooth; fake routes on a virtual clock)"
javac -proc:none -encoding UTF-8 -d "$out" app/src/main/java/com/tj/linkmeter/Json.java app/src/main/java/com/tj/linkmeter/Http.java app/src/main/java/com/tj/linkmeter/Client.java \
  app/src/main/java/com/tj/linkmeter/RemoteRoutes.java app/src/main/java/com/tj/linkmeter/Reach.java tools/test/ReachTest.java || fail=1
java -cp "$out" com.tj.linkmeter.ReachTest || fail=1
echo "== Who may talk to the phone's server (PeerRules: the hotspot, Wi-Fi Direct, tethering, link-local, private IPv6 and loopback only; the mobile network's side, the carrier's shared space and the internet are closed before a byte is read)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/PeerRules.java tools/test/PeerRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.PeerRulesTest || fail=1
echo "== The status's signal line (CellRead, round 55: the 'dumpsys telephony.registry' shell only when Android gave no answer or may not be asked, never in airplane mode; Android's own 'none' is the answer; a deep-sleep visit of the tablet over Bluetooth starts no shell)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/CellRead.java tools/test/CellReadTest.java || fail=1
java -cp "$out" com.tj.linkmeter.CellReadTest || fail=1
echo "== What the status reads again (ReadAgain, round 55: the install log at most once a minute instead of at every status, at once after an install came back, a copy from the future is read again)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/ReadAgain.java tools/test/ReadAgainTest.java || fail=1
java -cp "$out" com.tj.linkmeter.ReadAgainTest || fail=1
echo "== Is the Bluetooth link ready? (LinkState: the tablet says 'Ready' only when the phone's address is stored, a call to it was answered, the latest call did not fail and the phone says it is listening; an address a call has proved is not replaced by what a status says; one failed call after the link had worked puts no card on Home; a phone that answers 'I do not know this tablet' takes the proof away)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/BtAddr.java app/src/main/java/com/tj/linkmeter/LinkState.java tools/test/LinkStateTest.java || fail=1
java -cp "$out" com.tj.linkmeter.LinkStateTest || fail=1
echo "== What became of a switch the phone only answered with 'Sent' (FollowUp: 'is on' / 'is off' only for what the phone's status reported; a phone that stops answering is said to have stopped answering; otherwise 'not confirmed yet')"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/FollowUp.java app/src/main/java/com/tj/linkmeter/WarpRules.java app/src/main/java/com/tj/linkmeter/SwitchWords.java tools/test/FollowUpTest.java || fail=1
java -cp "$out" com.tj.linkmeter.FollowUpTest || fail=1
echo "== How often Home asks the phone (PollPace: over Bluetooth every 15 s in the first minute after a press, then once a minute, and not at all after five minutes; misses lengthen the wait; over the hotspot it never stops, and time spent on the hotspot is not counted against Bluetooth)"
javac -proc:none -cp "$out" -d "$out" app/src/main/java/com/tj/linkmeter/PollPace.java tools/test/PollPaceTest.java || fail=1
java -cp "$out" com.tj.linkmeter.PollPaceTest || fail=1
echo "== Why Home has no status (Trouble: a phone that answered is never called unreachable; 'After a phone restart' only when it did not answer at all; the card and its button are there whenever the tablet has stopped asking or Bluetooth was tried)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/Trouble.java tools/test/TroubleTest.java || fail=1
java -cp "$out" com.tj.linkmeter.TroubleTest || fail=1
echo "== Safety net (GuardPolicy: when the phone undoes LinkMeter's changes by itself: never fights the user, always acts when data stays down)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/GuardPolicy.java tools/test/GuardPolicyTest.java || fail=1
java -cp "$out" com.tj.linkmeter.GuardPolicyTest || fail=1
echo "== Safety check (SafetyReport: never says 'nothing is changed' while something is; every combination)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/SafetyReport.java tools/test/SafetyReportTest.java || fail=1
java -cp "$out" com.tj.linkmeter.SafetyReportTest || fail=1
echo "== Best spot for the phone (SignalHunt: the 10 s average, the upload score, the beep, marked spots)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/SignalHunt.java tools/test/SignalHuntTest.java || fail=1
java -cp "$out" com.tj.linkmeter.SignalHuntTest || fail=1
echo "== Phone info screen (MenuScan: a screen name is checked before the phone opens it, nothing that suggests erase, reset, IMEI, NVRAM, flash or unlock; Android's own Phone info screen is tried first)"
javac -proc:none -d "$out" app/src/main/java/com/tj/linkmeter/MenuScan.java tools/test/MenuScanTest.java || fail=1
java -cp "$out" com.tj.linkmeter.MenuScanTest || fail=1
echo "== File manager core (paths, kinds, sorting, clipboard, DiskStore) and the transfer engine (copy, move, clashes, cancel, failures, against a model)"
FM=app/src/main/java/com/tj/linkmeter
javac -proc:none -d "$out" $FM/FsEntry.java $FM/FsPath.java $FM/FileKind.java $FM/FileSort.java $FM/FsFormat.java $FM/Clip.java \
  $FM/Store.java $FM/DiskStore.java $FM/TransferEngine.java tools/test/FilesCoreTest.java tools/test/TransferEngineTest.java || fail=1
java -cp "$out" com.tj.linkmeter.FilesCoreTest || fail=1
java -cp "$out" com.tj.linkmeter.TransferEngineTest || fail=1
echo "== File protocol (the real server code and the real client over a real socket: every route, an old app, the engine across the wire)"
javac -proc:none -cp "$out" -d "$out" $FM/Json.java $FM/Http.java $FM/Client.java $FM/FsJobs.java $FM/FsSearch.java $FM/FsApi.java $FM/FsHttp.java $FM/RemoteStore.java \
  $FM/PeerLink.java tools/test/JsonTest.java tools/test/FsProtocolTest.java || fail=1
java -cp "$out" com.tj.linkmeter.JsonTest || fail=1
java -cp "$out" com.tj.linkmeter.FsProtocolTest || fail=1
echo "== Texts, pure parts (phone-number keys, merging the phone's messages with the tablet's log, the MMS encoder read back by an independent decoder)"
javac -proc:none -encoding UTF-8 -cp "$out" -d "$out" $FM/PhoneNumbers.java $FM/Sms.java $FM/SmsPreview.java $FM/SmsMerge.java $FM/MmsPdu.java $FM/MmsFit.java $FM/TextTime.java $FM/SmsResults.java tools/test/SmsPureTest.java || fail=1
java -cp "$out" com.tj.linkmeter.SmsPureTest || fail=1
echo "== Texts protocol (the real server code and the real client over a real socket against a fake phone: privacy, permissions, lists, threads, sending, files, the outbox log)"
javac -proc:none -encoding UTF-8 -cp "$out" -d "$out" $FM/ChangeGate.java $FM/SmsJson.java $FM/SmsOutbox.java $FM/SmsStaging.java $FM/SmsApi.java $FM/SmsHttp.java $FM/RemoteSms.java $FM/ChatLog.java $FM/ChatMerge.java \
  tools/test/SmsProtocolTest.java || fail=1
java -cp "$out" com.tj.linkmeter.SmsProtocolTest || fail=1
echo "== Texts protocol 2 (waiting for news instead of asking every 3 s, paging back through a conversation, search, delete and mark read, over a real socket)"
javac -proc:none -encoding UTF-8 -cp "$out" -d "$out" tools/test/SmsV2Test.java || fail=1
java -cp "$out" com.tj.linkmeter.SmsV2Test || fail=1
echo "== Code texts on Android 17 (OtpSmsRules, round 68: Android keeps some of them from apps for three hours; the switch that allows LinkMeter is looked at once when Texts wakes up, set with one command, and never asked about again once it is known; nothing at all before Android 17, a refusal is not repeated, a command that hangs is tried three times at most)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/OtpSmsRules.java tools/test/OtpSmsRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.OtpSmsRulesTest || fail=1
echo "== Chats (RCS) from the messaging app's notifications, round 56 (ChatLog: what the phone keeps, numbered, capped, removed ones stay removed, read on the phone = read; ChatMerge: one person is one conversation, a text the database has is never shown twice; TextsIdle: Texts on the phone sleep 90 s after the last request; SmsApi protocol 4: lists, conversations, answering a chat through its reply button or as a text, mark read, search, delete, an older phone)"
javac -proc:none -encoding UTF-8 -cp "$out" -d "$out" $FM/TextsIdle.java tools/test/ChatsTest.java || fail=1
java -cp "$out" com.tj.linkmeter.ChatsTest || fail=1
echo "== Calls, the rules (CallRules: what may be dialed, over every short string of the keypad's characters: no emergency number and no # or inner * ever passes; how a number is shown while typed; the keypad's letters; which contacts a typed number finds; the call log's grouping; the timer words; the wire form of everything; what the headset card says and offers in every state)"
javac -proc:none -encoding UTF-8 -cp "$out" -d "$out" $FM/ContactBook.java $FM/Calls.java $FM/CallTracker.java $FM/CallRules.java $FM/CallJson.java $FM/HeadsetRules.java tools/test/CallsLogicTest.java || fail=1
java -cp "$out" com.tj.linkmeter.CallsLogicTest || fail=1
echo "== The headset's volume (VolumeRules: the buttons only ever mean the headset, one press is one to three steps and never a jump to full loudness, a volume is believed only when the phone read it back, Android's own refusal to go louder is told, an old phone is told apart; every combination against a second way of working it out; the wire form)"
javac -proc:none -encoding UTF-8 -cp "$out" -d "$out" $FM/VolumeRules.java tools/test/VolumeRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.VolumeRulesTest || fail=1
echo "== Calls protocol (the real server code and the real client over a real socket against a fake phone: nothing dials while the switch is off, nothing dials unless the number passed the guard, the long poll waits for news, an old phone and a stranger are told apart)"
javac -proc:none -encoding UTF-8 -cp "$out" -d "$out" $FM/VolumeRules.java $FM/CallApi.java $FM/RemoteCalls.java tools/test/CallApiTest.java || fail=1
java -cp "$out" com.tj.linkmeter.CallApiTest || fail=1
echo "== The floating phone and the headset's battery (BtBattery: a level only when Android gave 0 to 100, from the shell's answer or the Bluetooth dump, never another device's; BatteryRules: bands, lamps and words for every level; FloatRules: when the widget shows, what its green and red buttons do for every combination, that it always stays on the screen; TabletHeadsetRules: which headset the tablet's switch is about, what its card says, an asked switch is never claimed as done; HandOverRules: the headset is connected to one side at a time, the other side always lets go BEFORE the connect, a call's sound is never pulled away)"
javac -proc:none -encoding UTF-8 -cp "$out" -d "$out" $FM/BtBattery.java $FM/BatteryRules.java $FM/FloatRules.java $FM/MiniLists.java $FM/MiniTextRules.java $FM/TabletHeadsetRules.java $FM/HandOverRules.java tools/test/FloatingLogicTest.java || fail=1
java -cp "$out" com.tj.linkmeter.FloatingLogicTest || fail=1
echo "== Accessibility on demand (AccessList: the app puts only its own entry into Android's list of enabled accessibility services and takes only its own out, short and long spelling, every other entry untouched; FloatServiceRules: the service is on only while a call shows, the card was asked for or a call ended 90 s ago, the floating phone listens to the phone only where it can use it, and since round 55 only while the tablet's screen is on (also the texting card's watch and the card's clock); every combination)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/AccessList.java $FM/FloatServiceRules.java tools/test/FloatServiceRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.FloatServiceRulesTest || fail=1
echo "== Accessibility is off by default (A11yOffRules: the floating phone's accessibility service switches ITSELF off once, at its first connect after the update that made off the default, never where the app manages it, never again once the app has looked at a service that was off or the user went through the prompt; every sequence of up to six events from a new install and from the user's old install; the prompt's words)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/A11yOffRules.java tools/test/A11yOffRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.A11yOffRulesTest || fail=1
echo "== The floating phone's accessibility configuration (AccessConfigTest: it asks for no events and declares no feedback type, so Android lists it to no other app and Compose apps skip their screen-reader work; a service that asks for events must declare a feedback type or the system delivers none)"
javac -proc:none -encoding UTF-8 -d "$out" tools/test/AccessConfigTest.java || fail=1
java -cp "$out" com.tj.linkmeter.AccessConfigTest || fail=1
echo "== Activity Log's own accessibility configuration (ActivityTitleAccessConfigTest: the opposite shape on purpose -- reads window content, asks for typeWindowStateChanged only (never the noisy typeWindowContentChanged), declares a feedback type, restricted to a browser package list)"
javac -proc:none -encoding UTF-8 -d "$out" tools/test/ActivityTitleAccessConfigTest.java || fail=1
java -cp "$out" com.tj.linkmeter.ActivityTitleAccessConfigTest || fail=1
echo "== Fast Wi-Fi's ready sockets (SocketPool: made ahead on a helper, handed out without waiting, never more than its size, a failing or slow maker never wedges or delays it, close() closes everything and nothing is made after it)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/SocketPool.java tools/test/SocketPoolTest.java || fail=1
java -cp "$out" com.tj.linkmeter.SocketPoolTest || fail=1
echo "== Fast Wi-Fi's known servers (KnownServers: a server is known only after the phone reached it, only for the time that is believed, forgotten at once when asked, memory bounded to the least recently used)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/KnownServers.java tools/test/KnownServersTest.java || fail=1
java -cp "$out" com.tj.linkmeter.KnownServersTest || fail=1
echo "== Texts, the tablet's side (text-message counter, tapback texts, quick replies, pins/archive/delete/drafts, the saved copy, the conversation list, the rows of a conversation)"
javac -proc:none -encoding UTF-8 -cp "$out" -d "$out" $FM/BlobStore.java $FM/FileBlobStore.java $FM/TextsLocal.java $FM/TextsCache.java $FM/ReadAsks.java $FM/SmsLength.java $FM/SmsReactions.java \
  $FM/SmartReply.java $FM/SmsPreview.java $FM/ThreadListRules.java $FM/ThreadRows.java $FM/ThreadMerge.java $FM/Sealer.java $FM/AesGcmSealer.java $FM/SealedBlobStore.java $FM/TextsLock.java $FM/OtpCodes.java $FM/ContactBook.java $FM/LinkLog.java $FM/TimedLink.java $FM/EmojiText.java \
  tools/test/TextsLogicTest.java || fail=1
java -cp "$out" com.tj.linkmeter.TextsLogicTest || fail=1
echo "== Texts round 4 (a sent text gives way to the phone's copy at the right moment and never twice; the conversation that keeps its newest message in sight, the jump button's number)"
javac -proc:none -encoding UTF-8 -cp "$out" -d "$out" $FM/SentCopies.java $FM/ChatFollow.java $FM/ThreadListRules.java $FM/ThreadRows.java $FM/SmsReactions.java $FM/EmojiText.java tools/test/TextsRound4Test.java || fail=1
java -cp "$out" com.tj.linkmeter.TextsRound4Test || fail=1
echo "== Translating texts (Translation: cut for the services and put back exactly, MyMemory's and Google's real answers and their 'used up' and picture-puzzle replies, texting shorthand, Spanish made right for Mexico: coger, chaqueta, zapatillas and the rest; TranslateFlow: what Send does while a conversation is translated)"
javac -proc:none -encoding UTF-8 -cp "$out" -d "$out" $FM/Translation.java $FM/TranslateFlow.java tools/test/TranslationTest.java || fail=1
java -cp "$out" com.tj.linkmeter.TranslationTest || fail=1
echo "== Fast Wi-Fi packets and relay protocol (Ip4: IPv4/TCP/UDP/ICMP read and written with checksums checked by a plain reference sum, a real Linux SYN's options; FastProto: the key from the pairing secret, the relay's hello, UDP headers, the relay never reaches a private address, the VPN's 46 routes cover exactly the public addresses, never the mobile data interface)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/Ip4.java $FM/FastProto.java tools/test/FastCodecTest.java || fail=1
java -cp "$out" com.tj.linkmeter.FastCodecTest || fail=1
echo "== Fast Wi-Fi's relay asleep (SelectorRest, round 65: Android's selector wakes for ever for a dead socket nobody waits for; with real sockets and Android's way of waiting the relay uses no processor time in any of nine everyday states of a connection, and each still ends the way it should with every byte)"
. tools/lib-androidpoll.sh
javac -proc:none -encoding UTF-8 -d "$out" $FM/Ip4.java $FM/FastProto.java $FM/FastRelayCore.java $FM/SelectorRest.java $FM/WakeTail.java $FM/ErrorBudget.java $FM/PowerReport.java tools/test/FastQuietTest.java || fail=1
if android_poll "$out/androidpoll"; then
  java $ANDROID_POLL -cp "$out" com.tj.linkmeter.FastQuietTest 700 || fail=1
else
  fail=1
fi
echo "== Fast Wi-Fi card and checks (FastRules: never 'on' unless the VPN is up, the one thing to do first, nothing claimed about a phone that was not heard, what a check of the phone's relay means, the speed words; every combination)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/Ip4.java $FM/FastProto.java $FM/FastRules.java tools/test/FastRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.FastRulesTest || fail=1
echo "== Activity Log password (ActivityCrypto: the right password recovers the log key, a wrong password/salt/iteration count or a damaged stored copy never does, changing the password re-wraps the same log key without touching it, nothing leaks the plain key into the stored bytes)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/Sealer.java $FM/AesGcmSealer.java $FM/ActivityCrypto.java tools/test/ActivityCryptoTest.java || fail=1
java -cp "$out" com.tj.linkmeter.ActivityCryptoTest || fail=1
echo "== Activity Log screen lock (ActivityLock: asks the first time, not again within the grace window after leaving, asks again once it has passed, relock() always asks at once)"
javac -proc:none -d "$out" $FM/ActivityLock.java tools/test/ActivityLockTest.java || fail=1
java -cp "$out" com.tj.linkmeter.ActivityLockTest || fail=1
echo "== Activity Log traffic sniffer (TrafficSniffer: a real TLS 1.3 ClientHello's SNI is read, every truncation before the hostname ends gives up nothing, no server_name extension gives up nothing, an HTTP request's Host: header is read and its port stripped, a cut-off header line gives up nothing, a large fuzz of random and TLS/HTTP-shaped bytes never throws)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/TrafficSniffer.java tools/test/TrafficSnifferTest.java || fail=1
java -cp "$out" com.tj.linkmeter.TrafficSnifferTest || fail=1
echo "== Activity Log entry format (ActivityEntry: encode/decode round-trips, a stray tab or newline in the app name is cleaned instead of corrupting the host field, too few fields/non-numeric when or port/empty/random binary all fail as an IOException, never a crash)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/ActivityEntry.java tools/test/ActivityEntryTest.java || fail=1
java -cp "$out" com.tj.linkmeter.ActivityEntryTest || fail=1
echo "== Activity Log, titles/URLs (BrowserPageInfo: finds the url bar by resource id at any depth, text over contentDescription, nothing past the depth guard, titleFromEventText's joining and null/empty handling, hostOf's scheme/no-scheme/port/placeholder/bad-input cases)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/BrowserPageInfo.java tools/test/BrowserPageInfoTest.java || fail=1
java -cp "$out" com.tj.linkmeter.BrowserPageInfoTest || fail=1
echo "== Activity Log append-only file (ActivityRecordFile: records come back in the order they were appended, a half-written tail from a crash is excluded from reading and dropped by the next append, that drop happens once per object even on a brand new object's very first append, a bogus huge length stops reading cleanly, replaceAll holds exactly what it is given, wipe really removes the file)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/ActivityRecordFile.java tools/test/ActivityRecordFileTest.java || fail=1
java -cp "$out" com.tj.linkmeter.ActivityRecordFileTest || fail=1
echo "== Activity Log storage (ActivityLog: rows round-trip through sealing, a row sealed under a different key is skipped on read without losing the rest, the file trims back under its size cap once it grows past it, keeping the newest rows and dropping the oldest)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/Sealer.java $FM/AesGcmSealer.java $FM/ActivityCrypto.java $FM/ActivityEntry.java $FM/ActivityRecordFile.java $FM/ActivityLog.java tools/test/ActivityLogTest.java || fail=1
java -cp "$out" com.tj.linkmeter.ActivityLogTest || fail=1
echo "== Activity Log capture decisions (ActivityCaptureRules: only ports 80/443 are captured, which sniffer each uses, sniffing waits/succeeds/gives up correctly against the byte cap, an idle flow's timeout)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/ActivityCaptureRules.java tools/test/ActivityCaptureRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.ActivityCaptureRulesTest || fail=1
echo "== Activity Log sync routes (ActivityApi: a device with no key resident answers locked instead of an error or an empty-looking history, since filters correctly and in order, MAX_ROWS caps one answer without losing anything, the long poll wakes on a new row, an unknown route and a stranger are told apart; the real server and client code over a real socket)"
javac -proc:none -encoding UTF-8 -cp "$out" -d "$out" $FM/ChangeGate.java $FM/Sealer.java $FM/AesGcmSealer.java $FM/ActivityCrypto.java $FM/ActivityEntry.java $FM/ActivityRecordFile.java \
  $FM/ActivityLog.java $FM/ActivityJson.java $FM/ActivityApi.java $FM/RemoteActivity.java tools/test/ActivityApiTest.java || fail=1
java -cp "$out" com.tj.linkmeter.ActivityApiTest || fail=1
echo "== Activity Log read from where the last read ended (round 60 F7/F8/F9: every answer holds the old read-everything answer, and more only as rows never given before, over random appends, out-of-order times, trims, wipes and two askers; a catch-up opens each row about once; a held ask with nothing new reads nothing twice; the viewer's own read sees a rewrite or a wipe)"
javac -proc:none -encoding UTF-8 -cp "$out" -d "$out" $FM/ActivityLocalRead.java tools/test/ActivityCursorTest.java || fail=1
java -cp "$out" com.tj.linkmeter.ActivityCursorTest || fail=1
echo "== Pocket return for the Launcher app (PocketRules: the phone's six steps in a fixed order, a phone that cannot be reached ends the run at once, one failing step never stops the next, the tablet's Wi-Fi is released only for an accepted sleep order and before any waiting, 'done' only when the status showed hotspot off + airplane on + screen off, the wait is bounded; LauncherIdentity: only com.tj.launcher with its pinned certificate may ask; every combination against simulated phones)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/PocketRules.java $FM/SystemSaver.java $FM/SaverPlan.java $FM/LauncherIdentity.java tools/test/PocketRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.PocketRulesTest || fail=1
echo "== TikLive's phone helper brought back from the tablet (TikLiveWakeRules, round 54: the hotspot is switched on only when the phone was reached over Bluetooth and says it is off, TikLive's answers in words, only com.tj.tiklive with its pinned key may ask and the two doors never open for each other)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/TikLiveWakeRules.java $FM/LauncherIdentity.java tools/test/TikLiveWakeRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.TikLiveWakeRulesTest || fail=1
echo "== The headset mic rests with the tablet's screen (HeadsetMicRules, round 55: the call mode is let go two minutes after the screen went off when no app records, kept while one records or when Android cannot say, never asked for while resting, asked for at once when the screen comes on; whole simulated nights)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/HeadsetMicRules.java tools/test/HeadsetMicRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.HeadsetMicRulesTest || fail=1
echo "== The phone's hotspot coming back is seen at once (WifiBackRules, round 55: only a Wi-Fi network that joined after the listening began is news; Home takes one look over the hotspot only, never Bluetooth, and a stopped Home stays stopped when the phone is not there; the listeners end only a wait after failures; Home's chain simulated through Standby, a missing link, another network and a day of hotspot restarts)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/WifiBackRules.java $FM/PollPace.java $FM/FollowUp.java $FM/WarpRules.java $FM/SwitchWords.java tools/test/WifiBackRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.WifiBackRulesTest || fail=1
echo "== Hotspot on, the tablet's half (JoinRules, round 72: from the press on somebody looks for the hotspot all the time, and it ends at the join, a refusal, a dark screen or two minutes; never more looks than Android 10 grants an app; whole presses simulated against Android's own waits)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/JoinRules.java tools/test/JoinRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.JoinRulesTest || fail=1
echo "== The WARP switch for the phone's 1.1.1.1 app (WarpRules, round 72: on only when the VPN that is up is 1.1.1.1's and carries the traffic, another VPN is never called WARP, a press that came to nothing is a failure with its reason, only a plain component name reaches the shell; its follow-up)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/WarpRules.java $FM/SwitchWords.java $FM/FollowUp.java tools/test/WarpRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.WarpRulesTest || fail=1
echo "== LinkMeter's own power report (PowerReport)"
javac -proc:none -encoding UTF-8 -d "$out" app/src/main/java/com/tj/linkmeter/PowerReport.java tools/test/PowerReportTest.java || fail=1
java -cp "$out" com.tj.linkmeter.PowerReportTest || fail=1
echo "== The compile after an install (SpeedRules, round 67: once per install, three tries at most, only on Android 9 to 11, never a debug build, an uncompiled app's small file is not taken for a compiled one)"
javac -proc:none -encoding UTF-8 -d "$out" $FM/SpeedRules.java tools/test/SpeedRulesTest.java || fail=1
java -cp "$out" com.tj.linkmeter.SpeedRulesTest || fail=1
echo "== SpsFix (the H.264 header fix, against real x264 streams and ffmpeg)"
tools/test-spsfix.sh || fail=1
echo "== AnnexBFramer (cuts the phone's H.264 stream into whole pictures, against real x264 streams and ffprobe)"
tools/test-framer.sh || fail=1
echo "== Paint check (a picture must never be drawn with a translucent Paint: it once dimmed the tablet's picture)"
python3 tools/test/test_paint_alpha.py || fail=1
echo "== Theme switch (Battery saver or the dark theme must not rebuild the main screen, and nothing in the app looks different at night, round 70)"
python3 tools/test/test_theme_switch.py || fail=1
echo "== Release decision (the pipeline's safety gate, taken from .github/workflows/build.yml)"
python3 tools/test/test_release_decision.py || fail=1
if [ "$fail" -ne 0 ]; then
  echo "OFFLINE TESTS FAILED"
fi
exit "$fail"

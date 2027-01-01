# LinkMeter: app reference (moved out of HANDOFF.md on 2026-11-11, word for word)

The reference sections of the old `HANDOFF.md`: how the app is built, what was probed on the user's phone, the Screen tab's design and
field test, how releases and the automatic merge work, safety, the sandbox, the protocol, the privileged layer, design decisions, risks
and the list of files. Several sections are dated 2026-11-08 or 2026-11-09 and were written before the tracks of 2026-11-10: where one
disagrees with `HANDOFF.md` (DECISIONS TAKEN; the old START HERE block is now in `docs/HANDOFF_ARCHIVE.md` section 0) or with the code, the newer one wins. Search with `grep -n`; do not read it whole.

## State (what is done and what is not)

All code compiles and builds green in CI. "Where things stand" says what the user has actually confirmed on the
devices; anything it does not list as confirmed is "written and built, not field-tested". The Confidence column is the
older estimate, kept for the unconfirmed rows.

| Feature | Where | Needs | Confidence |
|---|---|---|---|
| Battery, cell signal, tablet Wi-Fi meters | HomeTab, Status | none | high |
| "Hotspot off" puts the phone to sleep (hotspot, location off if on, airplane mode only while the Bluetooth link is up and kept only if Bluetooth stays up, screen off); "Hotspot on" ends airplane mode first; Location on/off in the Phone tab | DeepSleepRules (pure), DeepSleep, PhoneLocation, Actions, RemoteRoutes.cutsLink, Status (`loc`, `deep`, `dres`), FollowUp, HomeTab (`askOff`), SettingsTab, ControlTab, Cfg.deepSleep | Shizuku | LOW until field-tested (see `docs/DEEP_SLEEP.md`) |
| "Hotspot on": the press asks the phone and gets the tablet onto the hotspot at the same time (round 72: Android's Wi-Fi settings open at the press when the tablet's Wi-Fi is off and close by themselves once it has joined; with the Wi-Fi on, LinkMeter's own looks where Android allows them; ends on join, refusal, Stop, dark screen, leaving, two minutes) | JoinRules (pure), HotspotJoin, HomeTab (`turnOn`, `canTurnOn`, `paintTurning`), MainActivity (`REQ_JOIN`, `heldOverPause`, `joinOver`), Net.joined, TabletWifi | none (location permission only for looking without the settings) | MEDIUM: tried on a simulated Android 10 tablet, not on the real one (`docs/WIFI_FOLLOWS_HOTSPOT.md`, last section) |
| The tablet's own Wi-Fi goes off after Hotspot off / Standby (only after the phone's switch was confirmed, and never while the tablet is on another network); the Home cards offer Switch Wi-Fi on also for an unreached phone (`Trouble.wifiFirst`) and Wi-Fi settings for a hotspot not joined; Android 10 refuses apps, so it tries the direct call, Shizuku on the tablet, then opens Android's Wi-Fi switch for one tap, reading the state back each time | TabletWifiRules (pure), TabletWifi, HomeTab (`settleWifi`), Trouble, SettingsTab, Cfg.wifiFollow | none (a Shizuku on the tablet that LinkMeter is allowed in would make it silent; no tablet button asks for that) | LOW until field-tested |
| WARP switch: Cloudflare's 1.1.1.1 app on the phone, on and off, with its true state (`docs/WARP.md`) | WarpRules (pure), WarpHelper (`ShellMain warp on\|off`, `vpn-owner`), Warp, Actions (`warp_on`, `warp_off`), RemoteRoutes.cutsLink, Status (`warp`), FollowUp, HomeTab (`paintWarp`, `warpPressed`) | Shizuku on the phone; WARP connected once by hand in its app | MEDIUM: the mechanism tried on a simulated Android 17 phone with a stand-in app, the real 1.1.1.1 app and One UI not |
| One-time pairing (no numbers) | Api.pair, Cfg tokens | tap "Pair tablet" on phone once | high |
| Always-on phone service, boot start | SenderService, BootReceiver | none | medium (Samsung may kill it: set battery Unrestricted) |
| Speed test (phone's mobile data, gauge GUI) | SpeedTest, SpeedTab, SpeedView | none | medium (uses speed.cloudflare.com endpoints) |
| File manager both ways | Files, FilesTab | phone: All files access; tablet: storage permission | medium |
| Airplane on/off, hotspot off, power off, screen off | Actions | Shizuku | medium |
| Battery saver profile (auto when tablet connects) | Eco | Shizuku | medium |
| Force 4G / allow 5G | Actions.setNr | Shizuku | LOW until probed (two routes, see below) |
| Cell survey | Cells.survey (parses `dumpsys telephony.registry`) | Shizuku | LOW until probed (text format unverified) |
| Band lock | Cells.applyBands, ShellMain | Shizuku + modem cooperation | EXPERIMENTAL (the modem acknowledged a request; whether it obeys is checked by the tab now) |
| Bands tab: every carrier in use, "was the lock obeyed", "Find the best upload" | RadioState, BandCheck, SweepPlan, BandSweep, SweepLink, BandsTab, Cells.survey, SpeedTest (upload only) | Shizuku (dumpsys, net_lte / net_5g) | LOW until field-tested (offline tests pass) |
| Screen tab, Pictures mode (raw screencap to JPEG) and slow taps | Screen.frame, ScreenTab | Shizuku | medium |
| Screen tab, live H.264 video + live touch (first version) | Screen.video/ctl, VideoStream, CtlChannel, ShellMain inject | Shizuku (screenrecord, app_process helper) | CONFIRMED by the user: works very well |
| Screen tab, new interface (side bars, typing, number pad, Options, sharp still, header fix) | ScreenTab, RemoteLayout, TypingView, PinPad, AdvancedPanel, SpsFix | same | LOW until field-tested |
| Screen tab: exact picture cutting, restart on damage, tablet stays awake | AnnexBFramer, VideoStream, ScreenTab, Screen.video, MainActivity | same | LOW until field-tested (offline tests pass) |
| Screen tab: Sleep / Wake that checks itself, "phone is off" state, backup wake lock, busy reply | PhonePower, ScreenTab, Screen.power, MainActivity, SenderService | same | LOW until field-tested (offline tests pass) |
| Sleep, third round: power-service sleep, black "off" cover, display state and trace reported | PowerSequence, ShellMain sleep, Screen.power, ScreenTab | Shizuku (DEVICE_POWER via the shell) | LOW until field-tested (offline tests pass) |
| Phone screen kept on and dimmed during remote use, restored after | RemoteProfile, ProfilePlan, Eco | Shizuku (`settings put system ...`) | LOW until field-tested (logic tested offline) |

## Where things stand (latest, replaces the old "open issue" note)

Working on the user's devices: pairing, Home meters, Speed test (download ok; upload is limited by the user's weak
carrier uplink, not the test), Files, Restore everything (verified), ShellMain telephony helper (Read lock info shows
real values), band lock (the modem ACCEPTED a lock request), Probe, Prepare phone, and (confirmed 2026-11-08) updating
the phone from the tablet: "Update phone from this tablet" worked, both devices were on 0.2.25 and the phone said "Success".
Also confirmed 2026-11-08: the live remote control (video + live touch, build `088cc22`) "works very well", with the
occasional fall back to Pictures and one "decoder stopped taking video" that cleared when a finger moved (see the section below).
Built, not yet confirmed on the devices: hotspot band chooser + restart, battery saver profile, Force 4G / Allow 5G via
the API route, Guard auto-undo, signal fallback through Shizuku (the "no signal" meter on Home), and everything added to the
remote screen on the unmerged branch (new interface, Options, typing, header fix, sharp still, phone screen kept on and dimmed).

Removed 2026-11-08 at the user's request: the "Set up network adb" and "Start Shizuku" buttons (Control tab), AdbClient and the
phone action `adb_tcp_setup`. They could not work on this phone: it refuses `Failed to set property 'persist.adb.tcp.port'`,
so LinkMeter cannot turn network adb on, and `adb tcpip 5555` from a computer only lasts until the next reboot. After a phone
restart Shizuku still has to be started the usual way (computer over USB, or the tablet-hotspot trick: join the phone to the
tablet's hotspot once so it reconnects by itself).

Open items, in order:
1. Field test the new remote screen interface and the phone-settings session, see "Remote screen control".
2. Bands tab: grid of LTE (29) and NR (27) band buttons, a status card with Keep / Clear and a countdown, "Now using" (every
   carrier) and a check whether a lock was obeyed, and "Find the best upload" (a measured comparison). Needs a field test: does
   this modem obey locks (the run says), which setting gives the best upload (the user's goal is better indoor upload; the phone
   sat on LTE band 66 with sinr about 4; try 13, 5, 2, 4; 5G UW upload is near 0).
3. Speed test servers: Cloudflare first, then Hetzner (ash-speed) and OVH as fallbacks after HTTP 429 and timeouts
   hit the user's connection. The two fallbacks are unverified. Upload exists on Cloudflare only.
4. Ask the user what his BandLock app already does to change bands.
5. Keep HANDOFF.md current; run `tools/checkpoint.sh` after each change.

## Probe results from the user's phone (first real data)

Paired and working over the hotspot. Shizuku runs fine on the hotspot once started from a computer over USB
with Wireless debugging OFF (wireless-debugging start dies when Wi-Fi turns off for the hotspot).
- Phone is SM-S156V (Verizon A15 5G), Android 16 (SDK 36), board mt6835 (MediaTek), "Samsung RIL v5.0".
- `cmd phone` has `get-allowed-network-types-for-users` and `set-allowed-network-types-for-users` (help gives no
  usage), plus `radio`, `restart-modem`, `cc` (carrier config). `get` prints WORDS, not a number: `LTE|LTE_CA`.
  So the phone is currently LTE-only (5G already off). Actions.parseTypes/typesText now read and write the words;
  the set command's argument form is unknown, so setNr tries the words, then the number, each with and without
  `-s 0`, and checks by reading back. The probe now also prints the set command's own usage.
- `cmd connectivity airplane-mode` works (printed `disabled`). `cmd wifi help` lists no start/stop-softap.
- `dumpsys telephony.registry`: serving cell is LTE band 5 (`mBands=[5]`), rsrp about -104, level 2,
  `isUsingCarrierAggregation=true`, ServiceState `mChannelNumber=2560` (EARFCN, band 5). Cell lists HIDE
  `mEarfcn` and `mPci` as `[****]`, so Cells.survey takes the serving channel from `mChannelNumber`.
- Force 4G first try: route A (ShellMain) failed and route B's `set-allowed-network-types-for-users` rejected
  both the word form and the decimal mask ("No valid NETWORK_TYPES_BITMASK"); its real format is still unknown.
  Before the failure the phone allowed GPRS|EDGE|UMTS|HSDPA|HSUPA|HSPA|LTE|HSPAP|GSM|LTE_CA plus NR.
- `Bands > Read lock info` (ShellMain info) showed the TelephonyManager methods exist (setAllowedNetworkTypesForReason(int,long),
  setSystemSelectionChannels(List,Executor,Consumer), ...) but every call threw a NullPointerException in
  `TelephonyServiceManager.getTelephonyServiceRegisterer()`: the app_process helper never ran the mainline
  service-wrapper setup. Fixed by calling `ActivityThread.initializeMainlineModules()` (fallback:
  TelephonyFrameworkInitializer.setTelephonyServiceManager) at the start of ShellMain.telephony(). NOT yet confirmed on the phone.
- Cell scan on the phone showed the serving cell as LTE B66 (ch 66611), not B5 (the user wants B5 indoors).
- Not yet checked on the phone: ShellMain route (`Bands > Read lock info`), band lock result, Prepare phone,
  Force 4G / Allow 5G outcome, battery saver, speed test, Files.

## Updating the phone from the tablet (new)

Control tab > "Update phone from this tablet": the tablet uploads its own installed APK (`sourceDir`) to the phone
(`POST /apk`, Updater.receive). The phone checks it is this package and not older (versionCode), then runs
`cp` + `pm install -r` through Shizuku, detached, with the result written to
`Android/data/com.tj.linkmeter/files/install.log` (shown on the Phone tab as "Last update from the tablet").
The install kills the app; BootReceiver restarts the phone service after MY_PACKAGE_REPLACED. Only the same
signing key can update, and the package name is checked, so it cannot install other apps. versionCode now comes
from GITHUB_RUN_NUMBER (versionName 0.2.N), so every CI build is newer. First install of this version on both
devices is manual; after that only the tablet needs a manual install. NOT yet tested on the devices.

## Remote screen control (Screen tab): design, protocol, risks, field test

Design copied from scrcpy: live hardware video plus a persistent touch channel, instead of one screenshot and one `input`
process per event. Everything needs Shizuku on the phone and the phone setting "Let the tablet see and control this screen"
(on by default). Nothing runs unless the tablet's Screen tab is open.

### Phone side (`Screen.java`, routed in `Api.handle`; every route needs the paired token)
- `GET /screen/video?w=<px>&br=<bit/s>`: a long reply. Headers `X-Size: <phoneW>x<phoneH>` and `X-Video: <w>x<h>` (both video
  sides are multiples of 16). Body = packets `[int32 big-endian length][length bytes of Annex-B H.264]`. A negative length means
  "the next -length bytes are a UTF-8 message" (why video could not start; it ends the stream). Length 0 is ignored.
  Source: `exec screenrecord --output-format=h264 --size WxH --bit-rate N - 2>/data/local/tmp/linkmeter-screenrecord.err`
  started through `Priv.spawn`. screenrecord stops after 3 minutes, so it is restarted (the stream then carries new SPS/PPS
  and a keyframe). Packets are cut by timing only as a hint: after a read, what has been read so far is sent when the pipe
  stays empty for 3 ms (12 ms if the packet is already over 3000 bytes: big pictures can arrive in pieces with gaps), or when
  2 MB have piled up. A packet may hold several pictures or half of one: the tablet treats the packets as a byte stream and
  finds the pictures itself (`AnnexBFramer`). A watcher thread ends screenrecord when the tablet closes the
  connection. Two quick failures in a row send the screenrecord error text and end the stream.
- `GET /screen/ctl`: a long connection. The tablet sends lines `d x y`, `m x y`, `u x y` (finger down, move, up, in the phone's
  pixels), `k code` (keys in `Screen.KEYS`: home, back, volume, power, menu, recents, sleep, wake, arrows, enter, tab, escape,
  backspace, delete, page and home/end keys), `t <hex>` (typed text, 4 hex digits per character, at most 60 characters per
  line), `p` (keepalive, every minute, also renews the session lease). The phone feeds them to `ShellMain inject`, a helper
  started with `app_process` as the shell user: touches become `MotionEvent`s through `InputManager.injectInputEvent` (a few
  ms each instead of a new `input` process), text becomes the key events the system keyboard map gives for each character
  (characters it has no key for are skipped; newline is Enter). The helper is started with `exec`, lives only while a touch
  connection is open, and a connection that ends while a finger is down lifts the finger. A silent connection is dropped after
  3 minutes.
- `GET /screen/frame?w=&q=`: Pictures mode and the sharp still. `screencap` raw (16-byte header: width, height, format,
  dataspace, then RGBA) is scaled and sent as JPEG; it falls back to `screencap -p` into a file. One-shot actions
  `/screen/tap|swipe|key|text|pin` are the slow path used when the touch channel is not up. `/screen/on` and `/screen/off` wake and
  sleep the phone and CHECK it (`Screen.power` runs `PowerSequence`): Sleep = power service (`ShellMain sleep`, `?nodoze=1` skips
  the Always-On Display), sleep key 223, power key 26 last; Wake = key 224, then 26; each is checked with `isInteractive()` and
  the power key is only used after a one-second look. Reply `{"ok":true,"out":..,"on":<awake now>,"ds":<display state>,"how":<what
  was tried>}`, or 409 `{"err":"The phone did not wake up / stay asleep: <how>","on":..,"ds":..,"how":..}`. `/screen/state`
  answers `{"on":..,"locked":..,"prof":..,"ds":..,"vn":"<app version>"}` and is polled every 3 s while the tab is
  open (it also renews the session lease). The phone's server (`SenderService`) has 16 workers and no queue; when all are busy it
  answers 503 "busy" (it used to hang up silently). The video and touch connections each hold a worker for as long as they are open.
- `POST /screen/profile?keep=<ms>&dim=<0..255 or -1>` starts or updates the phone-side session, `POST ?end=1` ends it, `GET`
  says what it is doing. See "The phone while the remote screen is open".

### Tablet side
- Layout (`RemoteLayout`): the picture in the middle and a 56 dp column of buttons on each side, so no button is ever over the
  picture. Left: Apps (recents), Home, Back, volume up and down, and at the bottom the speed numbers. Right: Type, Wake/Sleep,
  Unlock (lit when the phone is locked), Options, Full/Exit. On the user's tablet (600x973 px) a portrait phone picture leaves
  unused room on both sides anyway. A header with the picture mode, the quality preset and the status line is shown except in full
  screen and while typing. Icons are drawn in code (`Icons`, looked at with `tools/test/IconSheet.java`).
- Full screen: system bars hidden WITHOUT the "layout" flags (they stop the window shrinking when the keyboard opens) and hidden
  again when the window regains focus. Back leaves full screen.
- Typing: Type hides the tab bar and header, swaps the right column for Done, Enter, Backspace, Tab and arrow keys, and opens
  the tablet's keyboard on an invisible `TypingView` that forwards characters (as `t` lines) and keys (`k` lines) as they are
  typed. Since 2026-11-11 the field is a normal text field by default, so glide typing and suggestions work (Options > Keyboard: "Suggestions and glide typing"; off = the old exact mode: a visible-password field without suggestions; a second check, "Incognito", off by default, adds `IME_FLAG_NO_PERSONALIZED_LEARNING`, which keyboards show as their incognito mode). The field is an honest editor (see "Typed text goes wrong with some keyboards" below); `TypingMirror` keeps the phone's text equal to it. `RemoteLayout` keeps the picture at the size it had and anchored at the top, so only
  the bottom of it, where the phone's own keyboard and navigation bar are, goes under the tablet's keyboard. Closing the
  keyboard with its own Back button ends typing mode by itself. A physical keyboard works too. Only characters the phone's
  keyboard map has a key for can be typed (Latin letters, digits, punctuation).
- PIN: an in-app number pad (`PinPad`), so unlocking never needs the keyboard. Sent once to `/screen/pin`, never stored.
- Tapping the picture of a sleeping phone wakes it (an option).
- Video (`VideoStream`): a MediaCodec decoder on the SurfaceView, every decoded buffer released at once. The packets go
  through `AnnexBFramer`, which hands the decoder exactly one picture (access unit) per input buffer, with its parameter sets
  and SEI in front: a picture ends where an AUD / SPS / PPS / SEI starts after a slice, or where a slice with
  `first_mb_in_slice == 0` starts (the first bit after the NAL header byte is 1). The last picture of a burst has no successor,
  so the phone's packet end releases it unless its last NAL unit is a bare start code or a stub slice; if that guess was
  wrong the stream is reported damaged (a continuation without a start code, or a slice that is not the first of its
  picture) and restarted, instead of showing mixed-up blocks until the next keyframe. A cut filler or end-of-sequence NAL
  unit is not damage (no picture is lost). With "tuning" (default): the SPS is rewritten by `SpsFix` so the
  decoder is told pictures come out in order and few are kept, and low-latency hints are set (including MediaTek-unknown
  vendor keys, which are ignored if unknown); a decoder that refuses the hints is started plain. In Automatic mode, if pictures
  arrive but the decoder shows none for 8 s, the tab retries once without tuning before falling back to Pictures. If the decoder
  stops taking input for 3 s the stream restarts (clean keyframe). A lost stream reconnects quietly after 0.6 s and the last
  picture stays on screen; after 3 failures a note appears.
- Sharp still: when no video packet has arrived for 450 ms, one JPEG (at least 720 px wide, quality 75) is fetched from
  `/screen/frame` and shown over the video, so a screen that stopped changing never depends on the decoder letting go of its
  last pictures. It goes away 120 ms (or 4 packets) after the screen moves again. Both views fit the phone's own shape, so
  touches map exactly.
- Pictures mode: JPEGs one after another (at most N per second if set). If video shows no picture within 8 s or the phone
  refuses, the tab uses Pictures for that visit and says why (the saved choice stays).
- Options panel (`AdvancedPanel`, drawn inside the app over the picture): mode, quality preset (Saver / Fast / Balanced / Sharp /
  Custom), video width, video bitrate limit, pictures width / quality / per second, sharp still on or off, speed numbers, low-delay
  tuning (Automatic / Always / Never), decoder choice, how long to keep the phone's screen on, phone brightness, sleep on leave,
  tap to wake, "Put the phone's screen settings back now", and an Information box with "Copy this information" (decoder, stream
  header before and after the fix, rates, last problem, phone settings, and the app version on the tablet and on the phone:
  the phone says its version in the `vn` field of `/screen/state`, builds before 0.2.47 do not, and then the box says "version
  not reported (older build)", the usual sign that the phone was not updated) for bug reports. Settings are in `ScreenPrefs`.
  The video bitrate is the phone's encoder TARGET (`--bit-rate`); busy screens can briefly go above it (the Information box
  shows the peak of the last 10 s).
- (2026-12-08: the built-in engine below DOES have a frame-rate cap; the next sentences describe the screenrecord path only.) A frames-per-second CAP for live video does not exist with screenrecord: `screenrecord` has no option for it (only size and bit rate), and the
  encoder's frame rate follows the phone's display. What would unlock it (and a hard bitrate cap, live bitrate changes, on-demand
  keyframes, and frames repeated while the screen is still): an encoder of our own inside `ShellMain` (a virtual display plus
  `MediaCodec` with `max-fps-to-encoder`, `repeat-previous-frame-after`, CBR), the way scrcpy does it. It needs hidden display
  APIs that cannot be tried in the sandbox, so make it an opt-in engine that falls back to screenrecord on any error.

### The phone while the remote screen is open (`RemoteProfile`, decisions in `ProfilePlan`)
- On entering the tab the tablet sends `/screen/profile?keep=<ms>&dim=<level>`: the phone makes sure `screen_off_timeout` is at
  least `keep` (default 2 min; unchanged if it is already longer) and sets `screen_brightness_mode=0` and `screen_brightness` to
  the chosen level (default 0, the lowest). The tablet's picture is not dimmed: it comes from the screen contents.
- On leaving the tab (or the app going to the background) it sends `?end=1` and the phone puts the settings back.
- Safety (the user's own settings): the originals are saved before anything changes; a setting is only put back if it still has
  the value we gave it (a value the user changed by hand meanwhile is kept); if the tablet disappears (no request for 60 s and no
  stream open) the phone restores by itself; a service restart restores anything left over; the tablet sends begin and end
  through one ordered queue so "end" can never overtake "begin".
- The battery saver (`Eco`) also sets a 15 s screen timeout. While a session owns the timeout Eco leaves it alone and remembers
  the original; when the session ends the timeout goes back to Eco's value if Eco is on. Both take the `Eco.class` lock.
- If the phone ignores `settings put system screen_brightness` (Samsung may use another key) the Options panel shows what the
  phone kept ("Brightness is ... (it was ...)"). Brightness 0 may be clamped to the phone's minimum or look black on an AMOLED
  panel; "Very low" is the next choice.

### Tests (offline, in this sandbox)
`tools/test.sh` runs: `tools/test/ProfilePlanTest.java` (the phone-settings decisions: explicit scenarios plus 5000 random
begin / change / end stories that must give the phone back exactly as it was), `tools/test/PhonePowerTest.java` (the Sleep / Wake
button rules: stale answers are not believed, failures revert, a lost reply is corrected later; 3000 random stories),
`tools/test/BandToolsTest.java` (carrier-list parsing, "was the lock obeyed", the plan) and `tools/test/BandSweepTest.java` (the
band comparison run against simulated phones on a virtual clock: whatever happens, including a stop at any moment, the phone ends
with no band lock and 5G as before; six deliberate breakages are caught), `tools/test/PowerSequenceTest.java` (the phone's Sleep / Wake steps against a simulated phone on a virtual clock: slow phones,
a phone that wakes by itself, Always-On Display, methods that do nothing; the power key must never undo a job on a phone that
follows within 1.8 s; four deliberate breakages are caught) and
`tools/test-spsfix.sh` (SpsFix against real
x264 streams of many kinds, checked by ffmpeg's own header parser and decoder) and `tools/test-framer.sh`
(`tools/test/AnnexBFramerTest.java` + `test_framer.py`: AnnexBFramer against ffprobe's picture boundaries on real x264 streams
and against streams built by hand; fed as pictures, merged, in odd pieces, byte by byte, without hints, with hints inside start
codes, with false hints in the middle of pictures (every wrong picture must be followed by a damage report), joined mid-picture,
with junk in front, and fuzzed) and `tools/test/test_paint_alpha.py` (a static check: a Paint that draws a bitmap must never be
given a colour or alpha, the bug that dimmed the picture). Android code itself can only be compiled by CI.

### Field test (the user does this with both devices in hand; this sandbox cannot)
1. Put the same build on both devices (install on the tablet, then Control > Update phone from this tablet). Open Screen.
2. The phone's brightness should drop and its screen should stay on for 2 minutes; the picture on the tablet stays normal. Leave
   the tab: brightness and the timeout should go back to what they were (check the phone's Display settings).
3. Options > Information: note the decoder name and the stream line (profile, reorder, buffer) before and after. Report them.
4. Move around, stop, wait: the picture should stay correct when the phone's screen goes still (the sharp still shows after
   about half a second). Leave the phone alone for a minute and touch it again.
5. Type: tap Type, type in a phone text field with the tablet keyboard, use Enter and Backspace; check the picture stays big and
   the left column stays usable; close the keyboard with its own Back button.
6. Full screen: the phone's own navigation bar must be visible and tappable; try the PIN pad on a locked phone.
7. Options: change width and bitrate, watch the speed numbers; try another decoder; try Pictures mode and its speed limit.
8. After leaving the tab, check on the phone (Shizuku shell or Probe) that nothing lingers:
   `ps -A | grep -E "screenrecord|app_process"` should show no screenrecord and no `ShellMain inject`.
9. Garbled picture: load a heavy page on the phone (the screenshot showed a page with a "Page is loading" overlay while a
   download ran), scroll, switch apps quickly. The picture must not stay full of mixed old/new blocks. Options > Information:
   "Video restarts because a picture arrived damaged" should be 0 or small, and "Phone app:" must say "same as this tablet".
   If a restart happens the status line says "Picture damaged: restarting the video for a clean one…" and a sharp still covers
   the picture for about a second.
10. The tablet's screen: open Screen, leave the tablet untouched for longer than its screen timeout (the phone can be changing
   meanwhile): it must stay on and bright. Switch Options > "Keep this tablet's screen on and bright" off and it should dim
   as before. Leaving the tab hands the screen back to Android's timeout.
11. Sleep and Wake, ten times each, in Live video and in Pictures mode, WITH THE PHONE IN SIGHT: after Sleep the status line
   says "Putting the phone to sleep…", then within about three seconds the picture turns BLACK with "The phone's screen is off.
   Tap Wake." and the phone's own display is dark (with Options > "Sleep turns the phone's display fully off" on, even if it has
   an Always-On Display). Wake brings the picture back within a couple of seconds. Touching the picture just after Sleep must not
   wake the phone. If a press fails a toast says why: write it down, with the Information lines "Phone says: .." and "Last
   Sleep/Wake: .." (they list what the phone tried and how long it took).
12. The picture dimming (the real report): in Live video, stop moving until the sharp still takes over, TAP the picture, stop
   again, and again. The still must look as bright as the live picture every time (before the fix it came back at half brightness
   after the first such tap). The same in Pictures mode. If the picture still looks dimmer after a pause, Options > Information
   and the top of Options (builds) help: also try Options > "Show a sharp still picture" off to see whether the still is the cause.

### Likely trouble spots, with the remedy to try
- The picture still sticks until the screen changes: look at Information (does the stream line say "reorder 0, buffer 1" after
  the fix?), try the other decoder in Options, try "Never" and "Always" for tuning. Next ideas: replay the first keyframe with a
  changed `idr_pic_id` to push the decoder, or the own-encoder engine (frames repeated while the screen is still).
- Smeared or garbled picture after fast motion or a page load: was a picture split or merged by the phone's 3 ms timing guess;
  fixed by `AnnexBFramer` (see above). If it still happens: Information > "Video restarts ..." counts the cases the framer
  noticed; garbage WITHOUT restarts means the decoder itself drifted (try another decoder, try tuning "Never"), or the
  phone's encoder emits something the framer reads wrongly (multi-slice pictures sent in arbitrary slice order, redundant
  pictures). A restart loop shows as "the video keeps arriving damaged" and Pictures mode.
- A hiccup every 3 minutes: the screenrecord restart. Expected; could be hidden by starting the next one early.
- The phone is rotated while streaming: the stream keeps the size it started with, so the picture and the touch mapping go wrong
  until the tab is left and re-entered. Fix if it matters: restart the stream when the phone's size changes.
- Typed text goes wrong with some keyboards, or a keyboard offers no glide (swipe) typing: `TypingView` is a real text field for the
  keyboard (v0.2.157 on; the version before it said "no text around the cursor" and never reported the cursor, and set
  `IME_FLAG_NO_PERSONALIZED_LEARNING`, which SwiftKey shows as incognito). Its `Conn` is a full `BaseInputConnection(view, true)` on a
  text of its own: the system's editing code does every edit, `*` and `#` are removed before they reach the text (`TypingFilter`), and
  after the outermost batch of edits ends `TypingMirror.sync` brings the phone's text up to date (Backspace the end of the old text that
  is gone, type the new end; a line break is the Enter key; the phone's cursor is taken to be at the end of what this field typed) and
  `InputMethodManager.updateSelection` tells the keyboard the cursor and the draft, as a TextView does. Backspace or Delete beyond the
  field's own text goes to the phone as it is, but only while the field is empty. Cursor and control keys (arrows, Home, End, Tab,
  Escape, Page) go to the phone and start the field over (empty text, `TypingMirror.reset`). The text keeps itself short (above 1,500
  characters the oldest part is dropped at a space; the phone keeps it). Tests: `tools/test/TypingMirrorTest` (185,000 checks, 120,000
  random keyboard steps incl. cursor moves, selections, re-opened words, emoji, line breaks, shortening) and, with the system's own
  editing code, `PreviewTest.typingFieldAllowsGlide` and `typingFieldFollowsAnyKeyboard` (run `tools/preview.sh --tests ...`; not part
  of the pipeline). WHAT THE KEYBOARD DID: Options > Information has a line "Keyboard: <keyboard app>, Type field <field>; ... composing N,
  committed N, ..." (counts and settings only, never what was typed): if a glide leaves `composing` and `committed` at 0 the keyboard
  sent nothing (it switched glide off for this field); if they count up the keyboard did write and the fault is further on.
  GLIDE TYPING (SwiftKey, field reports 2026-11-11): first the field was declared a visible password with no suggestions (keyboards
  switch glide off for both); then the incognito flag and the text that always read back as empty. NOT VERIFIED on a device.
- screenrecord refuses on this Samsung build (the status line will say what it printed): the last resort is the own-encoder engine.

## Android 17 (API 37) review (2026-12-09; the phone got Android 17; NOT RUN ON A DEVICE)

Method: Google's pages "Behavior changes: all apps" and "Behavior changes: apps targeting Android 17" (fetched 2026-12-09), the
Android Developers Blog on ADB Wi-Fi 2.0, the Shizuku issue tracker, and every place the app touches the platform (manifest, `Priv`,
`ShellMain`, `Cells`, `PanelPower`, `ScreenEncoder`, `BtServer`, `CrashNote`). This sandbox has no Android 17 and no phone, so what follows
is reading, not testing.

- **targetSdk stays 34, compileSdk 34 (deliberately).** Apps that target 37 must hold the new `ACCESS_LOCAL_NETWORK` permission for
  incoming AND outgoing TCP on the local network: that is exactly the phone to tablet link (port 8765 over the hotspot), so raising the
  target would put a permission question in front of the core feature (and Android says apps targeting 36 or lower get local network
  access implicitly and should NOT declare it: the manifest does not). Raising the target would also bring the RFCOMM `read()` change
  (returns -1 on a closed socket instead of an exception; `LinkClient`, `Http.readHead` and `LinkServer` already treat -1 as the end,
  so that part is ready), edge-to-edge and other UI rules, and platform 37 is not installed here (android-29, 34 and 36 are; AGP 8.7.3).
  An app that targets 34 installs and runs on Android 17 as before. Decide the target together with a phone to test on.
- **Memory limits (all apps).** Android 17 ends an app whose memory is far beyond other apps' on a phone of that size. The phone
  process does little while idle, and its streams end when the tablet is gone (`StreamGuard`); nothing here was measured. If
  it ever happens: `ApplicationExitInfo` says `REASON_MEMORY_LIMITER` (17, from 17 QPR2) or `REASON_OTHER` with "MemoryLimiter:AnonSwap"
  (17.0 and 17.1). `CrashNote` now gives both their own words through `ExitWords` ("stopped by Android 17's memory limit ..."), shown
  on the tablet's Phone tab as "Last time the app ended". The service is START_STICKY, so the door comes back by itself.
- **Bluetooth.** Autonomous re-pairing, `EXTRA_PAIRING_CONTEXT`: irrelevant, the link is an insecure RFCOMM socket (no bond needed) and
  every request is signed. The RFCOMM -1 change: see above. Audit of the door and the new keep-on guard: docs/REMOTE_LINK.md "Staying
  reachable while the phone sleeps".
- **Cleartext.** `usesCleartextTraffic` is to be deprecated: the app sets neither it nor a network security config, and its plain
  HTTP between the two devices runs on raw sockets (`Client`, `SenderService`), which that policy does not govern. Nothing to change.
- **Foreground service.** `SenderService` is type `specialUse` (no timeout; only data-sync and media-processing types have one).
- **ADB Wi-Fi 2.0 (Android 17).** The system now turns wireless debugging off on a network the user has not allowed and on again on
  an allowed one (trusted networks are told apart by SSID and BSSID). Boot assist (`BootAssist`, wireless debugging after a restart
  so Shizuku can start) therefore needs the phone's home Wi-Fi to be a network the user has allowed once on Android 17. It cannot
  answer that question itself. If Shizuku is not running after a restart: open Wireless debugging once while connected to the home Wi-Fi.
- **Shizuku is third-party and not part of this app, and it IS affected by Android 17 (round 25: docs/SHIZUKU_ANDROID17.md).** What this app needs of it (a
  shell for `svc`, `cmd`, `settings`, `pm`, `am`, `dumpsys`, `wm`, `input`) is unchanged on Android 17 as far as the documentation says; what broke is Shizuku
  itself: the official 13.6.0 (last official release) calls the hidden `IPackageManager.getInstalledPackages(long, int)` whose return type Android 17
  changed (`ParceledListSlice` to `PackageInfoList`), in its server (handing its connection to apps, loading its allowed list) and in its manager (an empty list of
  apps). Read from the forks' sources, not seen on a phone. The build to install if Shizuku does not work after the update: thedjchi's v13.7.0-thedjchi (same
  package name, the only stable release with the fix; maintenance paused since 2026-07-14); fallback Cinnazuku. `ShizukuRules` puts one sentence about this on the
  "Shizuku is not running" card, only on Android 17+ and only for a build not numbered above 13.6.0; the Probe starts with a Shizuku block (`Priv.facts`). The older
  note in this bullet (issue #2180 is about ROOT mode) is only what a search snippet said; the issue's text was not readable.
  If a command of ours is changed or removed in Android 17 the Safety check / the Probe on the phone shows which one answers "not found" (`Actions` reports every command's output).
- **Code texts are kept from apps for three hours (all apps, whatever they target; found 2026-12-22, round 68; read in Android's source, NOT SEEN ON THE PHONE: whether Samsung's build holds them back is not known).** The texts in "web" form (last
  line `@example.com #123456`, new in 17) and those ending in an app's 11-character code (since 16 QPR2) are left out of every answer of the
  messages database, and the conversation's line of text is blank (Android's source: TelephonyProvider `ProviderUtil.getOtpWhereFilter`,
  `MmsSmsProvider`). Ordinary code texts are hidden only from apps that target 37: one more reason to stay at 34. An app is exempt when its app
  op `READ_OTP_SMS` is allowed (`SmsManager.isAppTrustedForSmsOtp`; no permission behind it, the shell may set it). `OtpSmsRules` (pure;
  `OtpSmsRulesTest`) and `OtpSms` set it through Shizuku: in `SmsAccess.grant`, in `Actions.setup` ("optional", only with Texts on), and for a
  phone set up earlier once when the tablet starts using Texts (`SmsService.serve`, the request that wakes `TextsIdle`), on its own thread;
  then `SmsStore.readAgain` makes the tablet read its list again. One look per visit until the answer is known in this process, no timer. The
  Probe prints the switch after `RUN_ANY_IN_BACKGROUND`. Refused, or no Shizuku: as before (such a text comes after three hours, and until then
  the list may show the text before it with the new time). NOT done: `RECEIVE_SENSITIVE_NOTIFICATIONS`, the same for notifications (codes sent as
  RCS chats): it would open the hidden text of EVERY app's notifications to LinkMeter's listener, and it is not new in Android 17.
- **Not verified (needs the phone):** every Shizuku command listed above, the hidden-API reflection in the shell-user process
  (`ShellMain`, `ScreenEncoder`: they run in the shell user's process, outside the app's own hidden-API limits, and try more than one way), the screen
  stream, sound for apps, calls. Ask the user to run the Phone tab's Safety check and one Screen tab session after installing.
- Android 18 note (not now): implicit read/write URI grants for `ACTION_SEND` / `ACTION_SEND_MULTIPLE` / `ACTION_IMAGE_CAPTURE`
  intents stop in Android 18.

- Round 25 class (2026-12-09): `ShizukuRules` (pure; `ShizukuRulesTest`) words the Android 17 advice about the installed Shizuku build and the Probe's Shizuku block;
  `Priv.managerVersionName / facts` read the facts; `PhoneScreenRules.attentionText(a, f)` adds the hint to the Shizuku card (`PhoneScreenFacts.shizukuHint`, set in `PhoneTab.readFacts`).
- Round 24 classes (2026-12-09): `BtKeepRules` (pure; `BtKeepRulesTest`) decides when the phone's Bluetooth is switched on again; `BtServer.keepWatch / keepRun /
  userAsked` do it; `ExitWords` (pure; `ExitWordsTest`) puts Android's process-exit reasons, including Android 17's memory limit, into words for `CrashNote`.

## Releases and the automatic merge (`.github/workflows/build.yml`)

Three jobs run on every push to `main` or `ccr-*` (and on manual runs):
- `build`: Gradle `assembleRelease`. The APK is renamed `LinkMeter-<version>.apk`, and its `versionName` is read back with
  `aapt2` and must equal the release version (so `gradle.properties` and the workflow cannot drift apart).
- `test`: `tools/test.sh` (ffmpeg is installed first): the phone-settings tests, the H.264 header tests, and the tests of the
  merge gate below.
- `release`, only if both passed, one at a time: the step "Decide what to do" works out two answers.
  - Merge (only for a `ccr-*` branch): the commit must be a fast-forward of `main` (main must not have moved, and must not
    already contain it), must not touch `.github/`, `app/debug.keystore` or the `applicationId` line of `app/build.gradle`,
    and its message must not contain `[no-merge]` or `[wip]`. Then `git push origin HEAD:main`. That push is made with the
    workflow's own token, which by GitHub's rule does not start another run, so there is one release per commit.
  - Release (after a merge, or for a push to `main`): only if something under `app/`, `gradle/`, `build.gradle`,
    `settings.gradle` or `gradle.properties` changed since the previous release tag, and the message has no `[no-release]`.
    Tag `v<version>`, title `LinkMeter <version>`, assets `LinkMeter-<version>.apk` and the same file as `LinkMeter.apk` (so
    `https://github.com/tjshea90/LinkMeter/releases/latest/download/LinkMeter.apk` is always the newest), notes = the commit
    subjects since the previous release.
- Version: `versionBase` in `gradle.properties` (0.2 now) plus the workflow's run number is both `versionName` and
  `versionCode` (so numbers skip when runs release nothing, and always rise). Raise `versionBase` for a bigger step.
- Markers in the head commit's message: `[no-release]` (merge, no release; `NO_RELEASE=1 tools/checkpoint.sh` adds it),
  `[no-merge]` or `[wip]` (neither), `[skip ci]` (GitHub's own: nothing runs at all, not even the merge, so avoid it now).
- Manual runs (Actions > build-apk > Run workflow, or the MCP `actions_run_trigger` with `ref` and string inputs):
  `dry_run` (only report, and test that main could be pushed), `rehearse` (makes a DRAFT release with the real APK and
  deletes it at once, merges nothing: use it after changing the release step), `force_release`.
- A change to the workflow is never merged by the pipeline (the workflow's token may not change workflow files, and nothing
  tests a workflow but running it). Merge it by hand with the user's say-so (`git push origin HEAD:main` once the branch run is
  green), rehearse first, then watch the run on `main`.
- `tools/test/test_release_decision.py` runs the real "Decide what to do" script, taken out of the workflow file, in
  throwaway git repositories (24 cases). Change the gate only together with that test. `actionlint` (`pip install
  actionlint-py`) lints workflow files.
- Proof (2026-11-08, checked on GitHub, not just in the run log): the hand merge of this branch into `main` made release
  `v0.2.46` (assets `LinkMeter-0.2.46.apk` and `LinkMeter.apk`, notes from the commit subjects, old `latest` release and tag
  deleted). Then the first FULLY automatic cycle: a plain push (`97fd7b8`, the phone-app-version line in the Information box) to
  the session branch fast-forwarded `main` and published `v0.2.47` with nothing done by hand; the pipeline's own push to `main`
  started no second run, so there is one release per commit. A docs-only push is merged but releases nothing (the decision
  tests cover it; the push that recorded this proof is the live example).
- The unnumbered `latest` release of the old pipeline was deleted by the first numbered release (`v0.2.46`); the step
  `gh release delete latest ... || true` in the workflow can be removed afterwards.
- If `main` moved so a branch is not a fast-forward, the run says so in its summary; look at what is on `main`, then merge by
  hand. Actions on Node 20 print a deprecation warning (GitHub forces Node 24); bump their versions when it becomes an error.

## Safety: getting the phone back if a change breaks mobile data

The user asked for this explicitly (a band lock must never leave the phone unrecoverable). Layers:
1. `Actions.restoreAll` = "Restore everything": clears the band lock, puts network types back to what they were
   before LinkMeter first changed them (Saved.java; else the usual default 840583 = 2G/3G/4G + 5G), restores the
   hotspot band, battery saver, turns airplane mode off and mobile data on. Every step is independent. Buttons: phone
   Phone tab (top, works with no tablet and no internet), tablet Control tab and Bands tab, and a "Restore" action on
   the phone's LinkMeter notification. "Restart modem" (`cmd phone restart-modem`) is the stronger second step.
2. Band lock auto-reverts after 2 minutes unless the tablet taps "Keep the lock" (Cells.armRevert).
3. `Guard` watches mobile data for 10 minutes after any band lock or 4G/5G change; if the active network is not
   validated for 2 minutes in a row it runs `Actions.restoreRadio` and posts a notification.
4. Without Shizuku (e.g. after a reboot) the dialogs and the Phone tab show the manual steps (`Actions.MANUAL`) and a
   button opens the phone's mobile network settings. Network types persist across reboot; a band lock probably does not.
NOT yet tested on the phone. First real test should be done with the phone in hand.

## Working in this sandbox (what is blocked)

- No Android SDK: only GitHub Actions compiles. `tools/ci.sh "msg"` commits, pushes, waits and prints errors.
- `gh run list|view --repo tjshea90/LinkMeter` works (REST); GraphQL commands (`gh release view`) do not;
  use `gh api repos/tjshea90/LinkMeter/releases/tags/latest`.
- Hooks block curl/wget, `git config` of the identity, and `rm -rf`. WebFetch cannot open GitHub pages or
  AOSP source. Do not try to route around these.
- Commits end with the Co-Authored-By and Claude-Session trailer lines given by the session reminder.
- `.simple-workflow/` (plugin notes) is gitignored on purpose.
- Cloud sessions are bound to one `ccr-*` branch and must not push to `main` themselves: the pipeline merges good builds and
  releases them (see "Releases and the automatic merge"). Every run attaches the APK as a run artifact.
- Check CI with the GitHub MCP tools (`actions_list` with `workflow_runs_filter.branch`, `get_job_logs` with `failed_only`);
  `tools/ci.sh` does the same with `gh`, which worked read-only here but is not the sanctioned route.
- `javac` exists but there is no Android jar. `cd app/src/main/java && javac -proc:none -d <scratch> <files>` still finds
  syntax errors and misspelled app-internal names: ignore errors whose `symbol:` is an Android, org.json or Shizuku class.
- Offline tests: `tools/test.sh` (see "Remote screen control"; it also tests the release pipeline's merge gate). This sandbox has `ffmpeg` with libx264 and the `trace_headers`
  filter, which is how SpsFix is checked against real streams and ffmpeg's own parser. Pure logic should live in classes
  without Android imports (SpsFix, ProfilePlan, Icons) so it can be tested here. To look at the icons:
  `javac -d <scratch> app/src/main/java/com/tj/linkmeter/Icons.java tools/test/IconSheet.java` then
  `java -cp <scratch> com.tj.linkmeter.IconSheet <scratch>/sheet.png` and open the PNG.
- CI compiles but cannot see a route, a permission or a lock that is simply missing. Trace each new feature end to end
  (tablet request -> `Api.handle` -> handler -> reply -> tablet parse) before calling it done.
- Keep one session's context small: a session that read and wrote about 970K tokens died of "Prompt is too long".
  Checkpoint, update this file, and continue in a fresh session instead of pushing on.

## Protocol (plain sockets, HTTP/1.0 style, port 8765)

Header `X-Token: <32 hex>`. The tablet's token is its own secret; the phone keeps the secrets of
paired tablets. Phone endpoints: `/s` (status), `/pair` (POST, only while the 2-minute Pair window
is open), `/act?name=` (POST), `/probe`, `/speed/{start,stop,status}`, `/cells`, `/band?set=`,
`/band/keep`, `/bandinfo`, `/apk` (POST, tablet-driven update), `/speed/start?only=up` (upload-only test), `/cells` (cell list plus
`carriers`, `display`, `ca`, `bws`, `nr`, `cfgRaw`), and the screen routes
`/screen/{state,frame,video,ctl,profile,tap,swipe,key,on,off,text,pin}` (see "Remote screen control").
Every route except `/pair` is checked against the paired token in `Api.handle` before the router's `switch`, and a route that
`Screen.serve` (or any handler) knows but the `switch` does not list answers 404: add new routes in both places.

Actions (`/act?name=`): `eco_on`, `eco_off`, `screen_off`, `setup`, `net_get`, `net_lte`, `net_5g`
(answer immediately), and `airplane_on`, `hotspot_off`, `poweroff` (answer first, run 0.8 s later
because they cut the link). `airplane_off` also exists.

Fast Wi-Fi (2026-11-12, `docs/FAST_WIFI.md`): a second port, **8767 (TCP and UDP)**, the relay (`FastRelayCore`, started by `FastRelay`
in the phone's service); its own small protocol (`FastProto`: a 27-byte hello with a key derived from the pairing secret, then raw
bytes; UDP datagrams with a 16-byte header). `/s` carries `"fast":{...}`; action `fast_allow` switches the phone's "Let the tablet use
Fast Wi-Fi" on. An older phone app has neither: the tablet's card says to update it.

Activity Log (2026-12-05, `docs/ACTIVITY_LOG.md`): the one route here that is symmetric — both roles answer it, unlike every other
route above, since each device runs its own capture and either may ask the other. `/activity/log?since=<lastWhenMsSeen>&wait=<secs>`
answers THIS device's own rows (when, app, host, port, and — since the titles/URLs round — optionally title/full url too) newer than
`since`, oldest first, capped at 500, long-polled like `/sms/stamp`.
`{"wanted":bool,"locked":bool,"rows":[...]}`: `locked` means this device currently holds no key to decrypt its own log with (its
capture is off, or on but waiting for the password again after a restart) — never an error, and never silently empty rows pretending
to be "nothing happened."

## The privileged layer (read before touching Priv/Actions/ShellMain)

1. `Priv.run(cmd)` runs a shell command via Shizuku (`Shizuku.newProcess` by reflection, because
   it is private in the API). Output ends with a `[rc=N]` marker that Priv strips.
2. `ShellMain` is started as the shell user with `app_process` (`Cells.shellMain`). It builds a
   fake context for package `com.android.shell` and calls the telephony system APIs by reflection:
   `getAllowedNetworkTypesForReason`, `setAllowedNetworkTypesForReason`,
   `setSystemSelectionChannels` (band lock). It is kept by R8 (see proguard-rules.pro).
3. 4G toggle tries route A (ShellMain `nt-get`/`nt-set`) then route B
   (`cmd phone get/set-allowed-network-types-for-users`). It reads the current bitmask, changes
   only the 5G bit (1<<19) and verifies by reading back. It refuses to write if the read looks wrong.
4. Band lock auto-reverts after 2 minutes unless the tablet taps "Keep the lock".

## First things to do on real devices (in this order)

1. Phone: install, choose Phone, Start, then in Shizuku allow LinkMeter. Tablet: install, choose
   Tablet; on the phone tap Pair tablet (2 min), open the tablet app. Home should show the meters.
2. Tablet > Control > **Prepare phone** (grants all-files access, battery exemption, phone permission).
3. Tablet > Control > **Probe phone**, copy the result. It lists `cmd phone help`, the network-type
   commands, the telephony.registry cell lines and baseband properties. Use it to finish whatever
   did not work: the 4G toggle, the cell survey parser, band lock.
4. Tablet > Bands > **Read lock info** prints which `setSystemSelectionChannels` / allowed-network
   methods this phone's telephony class really has (ShellMain `info`).
5. Check: Speed test, Files both ways, Force 4G then Allow 5G, Battery saver on/off (settings must
   return to their originals), Hotspot off.

## Design decisions

- No UI libraries. Only dependencies: Shizuku api and provider (provider pulls AndroidX).
- Pull model: the tablet asks, the phone answers. The phone has no timers; its accept thread sleeps.
  Tablet polls every 5 s (2/5/15 s in Settings), only while Home is showing, backs off to 15 s
  when the phone is unreachable.
- Eco profile only turns off background Wi-Fi/BLE scanning, Always-on display, Bluetooth, shortens
  screen timeout and makes sure tether offload is enabled. It never touches mobile data, radio, or
  CPU speed. Every value is saved first and restored (also 10 min after the tablet disappears).
- Raw sockets avoid cleartext-traffic rules. targetSdk 34 (no forced edge-to-edge), minSdk 29.
- Release APK is signed with the fixed key in `app/debug.keystore` (password `android`) so builds
  install as updates.
- Android 10 tablet storage: `requestLegacyExternalStorage` + READ/WRITE_EXTERNAL_STORAGE. Android 16
  phone: MANAGE_EXTERNAL_STORAGE ("All files access").

## Known risks and unknowns

- Shizuku stops when the phone reboots; it must be restarted (adb or wireless debugging). Wireless
  debugging needs a Wi-Fi network, and the user has none at home, so expect the adb-from-computer route.
- `Shizuku.newProcess` is found by name and 3 parameters. If a Shizuku update changes that, every
  privileged action reports "Shizuku could not start the command".
- Hotspot off is done by turning airplane mode on for 3 seconds then off (no direct command known).
  Check that the hotspot really stays off on this phone.
- Cell survey parses the text of `dumpsys telephony.registry`. If it shows "No cells were listed",
  the raw text is returned in `raw`; adjust the regexes in Cells.parse.
- A tablet whose app lost INTERNET at the socket level (EPERM seen in the user's launcher log) shows
  a clear message. Cause unknown.
- Some tablets or phones may block `adb`-less app_process use; ShellMain errors are shown as text.

## Files

app/src/main/java/com/tj/linkmeter: Cfg (prefs, trust), Http/Client (sockets), Api (router), SenderService (service),
BootReceiver, Status, Priv/Actions/Eco/Cells/ShellMain/Saved/Guard/Notice (privileged and safety), SpeedTest, Files, Net,
Call (tablet helpers), Updater (tablet-driven phone update), Ui, MeterView, SpeedView, Tab,
HomeTab/SpeedTab/BandsTab/ControlTab/FilesTab/SettingsTab/PhoneTab/ScreenTab, MainActivity.
Deep sleep: DeepSleepRules (the steps and the fail-safe, pure), DeepSleep and PhoneLocation (what the phone does for each step).
Fast Wi-Fi: Ip4, FastProto, FastRules, TunStack (tablet engine), FastRelayCore (phone relay) are pure; FastRelay (phone glue),
FastVpn (tablet VpnService), FastCard (Home card), FastTile (quick settings tile); tests FastCodecTest, FastRulesTest, tools/fast_e2e.sh
(real Linux tun), uipreview FastPreviewTest.
Activity Log (`docs/ACTIVITY_LOG.md`): pure: ActivityCrypto (PBKDF2 wraps/unwraps a random AES-256 log key), ActivityLock (grace-window
unlock, this feature's own password), TrafficSniffer (TLS SNI / HTTP Host: from raw bytes), ActivityEntry/ActivityRecordFile/ActivityLog
(one sealed row per site visited, trimmed under a size cap), ActivityCaptureRules (which ports, when to give up, idle timeout),
ActivityStack (the capture engine — every TCP connection relayed straight to its own destination, only a captured port also sniffed;
all UDP relayed plainly, never dropped), ActivityApi/ActivityJson (the symmetric /activity/* route), RemoteActivity (either device's
client for the other's rows), BrowserPageInfo (titles/URLs round: finds a browser's url bar node by resource id, depth- AND node-
count-capped; reads the title from a window-state-changed event's own text; best-effort domain from whatever text was found).
Android: ActivityVpn (the VpnService wrapper, both devices, no relay, no Wi-Fi dependency), ActivityService (the /activity/* glue),
ActivityLogCard (the Settings/PhoneTab card: master switch, "Erase the log (keep it on)", the titles/URLs opt-in toggle),
ActivityLogView (the viewer dialog, "this device" read locally + "the other device" via RemoteActivity), ActivityTitleAccess (a
second accessibility service, restricted to known browser packages, off until switched on both in Android's own Accessibility
settings and inside the card). Tests: ActivityCryptoTest, ActivityLockTest, TrafficSnifferTest, ActivityEntryTest,
ActivityRecordFileTest, ActivityLogTest, ActivityCaptureRulesTest, ActivityApiTest, BrowserPageInfoTest, ActivityTitleAccessConfigTest,
plus the real end-to-end tools/activity_e2e.sh (tools/test/ActivityE2E.java + activity_tun_bridge.py, real Linux tun, like
tools/fast_e2e.sh).
Calls (2026-11-16, `docs/PHONE_CALLS.md`): pure: Calls (model), CallRules (the dial guard, number display, keypad letters, contact search, recents
grouping, timer words, the notices), CallTracker (Android's ring/off-hook/idle into calls), CallJson, CallApi (the /call/* routes over a Backend),
RemoteCalls (the tablet's client), HeadsetRules (what the headset card says and offers). Phone: CallBackend (Telecom, audio, call log; contacts through
the SAME SmsBackend as Texts, `SmsService.backend`), CallService, CallAccess (permissions, Shizuku grant), HeadsetLink (read, pair, connect through
ShellMain `bt-connect` / `bt-disconnect`), Menus.bluetoothSettings, the Calls card in PhoneTab. Tablet: CallWatch (one long poll /call/now while the app
is in front), CallBanner (strip on every tab), CallsTab (Keypad | Recents | Contacts, the chip), DialPad, InCallView, HeadsetPanel, CallsViews,
Icons HANDSET/HANGUP/KEYPAD/CLOCK/PERSON/HEADSET/ARROW_OUT/ARROW_IN/MIC/MIC_OFF; Texts links: TextsTab.nameForNumber/rememberName/openWith/callPerson,
the Call button in TextThread. Tests: CallsLogicTest, CallApiTest, test_dial_paths.py (rewritten), uipreview CallsPreviewTest + PretendCalls,
mutate_dial.py, mutate_calls_glue.py.
Tablet Wi-Fi with the hotspot: TabletWifiRules (the rules, pure), TabletWifi (Android's Wi-Fi manager, Shizuku, the Wi-Fi switch screen).
Remote screen, phone: Screen (routes), PowerSequence (Sleep / Wake steps), RemoteProfile and ProfilePlan (screen kept on and
dimmed, restored), ShellMain `inject` and `sleep`.
Bands: BandsTab (the tab), SweepLink (its real HTTP calls), BandSweep (the run, pure), SweepPlan, BandCheck, RadioState (all pure).
Remote screen, tablet: ScreenTab (the tab), RemoteLayout, BarColumn, BarButton, Icons (layout and buttons), TypingView, PinPad,
AdvancedPanel, ScreenPrefs (settings), PhonePower (Sleep / Wake button rules), VideoStream, AnnexBFramer (cuts the stream into pictures), SpsFix (decoder),
CtlChannel, AspectSurfaceView, PhoneScreenView.
Tools: `tools/checkpoint.sh` (log, commit, push with retries), `tools/ci.sh` (same, then watches the build with gh),
`tools/handoff-check.sh` (warns when this file is stale), `tools/test.sh` (offline tests, including
`tools/test/test_release_decision.py` for the release pipeline's merge gate, and `tools/test-framer.sh` for the picture cutter).
`CHECKPOINTS.md` is the append-only log they write.

## Texts (rebuilt 2026-11-11, see docs/TEXTS_OVERHAUL.md)

Phone: `SmsApi` (protocol 2: `/sms/stamp?since=&wait=` waits up to 25 s for news and is woken by `ChangeGate`, `/sms/thread?before=`
pages back and returns `more` and `who` (names of a group's people), `/sms/search`, `/sms/delete`, `/sms/read`), `SmsStore` (a
ContentObserver on the messages and contacts databases bumps a counter; one scan per change is shared by list, header and search;
batched picture-message queries; LIMIT in the sort order with a fallback; delete and mark read through `Priv.run` as the shell user, then
checked by looking again). An old phone says `"v":1`: the tablet then asks every 3 s and has no search, delete or mark read.
Tablet: `TextsTab` (list, search, select, pin/archive/delete with Undo, menu, settings, two panes from 720 dp, the long-polling thread
`linkmeter-texts-poll`, the saved copy shown first), `TextThread` (bubbles in groups, reactions folded into their message, quick
replies, drafts, optimistic send, load earlier on scroll, delete/forward/copy/details), `TextsViews`/`IconButton`/`Icons` (pieces).
Pure and tested: `TextsLocal` (the tablet's choices), `TextsCache` (saved copy), `BlobStore`/`FileBlobStore`, `ThreadListRules`,
`ThreadRows`, `ThreadMerge`, `SmsReactions`, `SmartReply`, `SmsLength`, `ChangeGate`, `OtpCodes` (the one-time code in a text),
`Sealer`/`AesGcmSealer`/`SealedBlobStore` (AES-GCM files: envelope `0xA7 0x01 IV ciphertext tag`, the blob's name as AAD, plain JSON from
before sealing is still read), `TextsLock` (when to ask for the screen lock: 2 minutes of grace). Security glue on the tablet:
`TextsVault` (the Keystore key `linkmeter.texts.v1`, `wipe`, `deviceSecure`; `testKey` is the seam for the pictures),
`MainActivity.confirmDeviceCredential` (KeyguardManager question, answered in `onActivityResult`, REQ_UNLOCK) and `applySecure` with
`Tab.secure()` (FLAG_SECURE, changed only when the tab in front changes), `TextsViews.show`/`closeAll` (every Texts dialog goes through
them so the lock can close them, previews included), `TextsViews.pill`/`copyCode` (the Copy code button), `TextsViews.messageMenu`
(a message's menu with the emoji row; `EmojiText`: the six quick replies and "only emoji" for big bubbles). Round 2 (field report of
2026-11-11): `ContactBook` (the phone's contacts as ONE read: number -> name by the last ten digits; before it a conversation list made
one contacts query per person), `SmsStore` watches the contacts quietly (a changed name, not every touch, wakes the tablet) and its safety
look is one small query; the tablet reads with 3 threads (`net`) and changes with 1 (`out`), waits `RemoteSms.READ_MS` = 45 s, 8 s to
connect (`PeerLink`), asks a timed-out read once more (`RemoteSms.read`), says `TextsTab.SLOW`; `LinkLog`/`TimedLink` keep the last 40
requests (route, time, result) for Texts menu > Connection details. Protocol 3 (state `"v":3`, `"cw"`): `POST /sms/contact` {name,
number} saves a contact or renames the one with the number (`SmsStore.saveContact`, needs `WRITE_CONTACTS`, asked with the others in
`SmsAccess.ASK` and given by the Shizuku grant; the account is the one most contacts live in, Google first), `/sms/contacts?limit=` lists
up to 1000. The tablet's names: `TextsLocal` names (`setName`/`display`/`settle`: a tablet-only name always wins, a phone-confirmed one wins
while the phone has none or for 10 minutes), `ContactDialog`, the Contacts screen in `TextsTab`. Attachments: `AttachPreview` (large
thumbnails through `Thumbs`, the full screen preview: `ZoomView`, `PdfRenderer` pages, text, details), cards in `TextThread.showChips`. The grey line of the list (round 3, 2026-11-12):
the database's `snippet` is empty for a picture message without a subject, so `SmsStore.fillPreviews` reads the newest message of the
conversations with an empty snippet (3 batched queries, busy conversations asked again, nothing kept between scans; rules in the pure
`SmsPreview`), and `ThreadListRules.preview` says "New message" / "Message", never "No messages", for a conversation that has messages;
`SmsStoreListTest` (the real `SmsStore` over SQLite) and `python3 tools/mutate_preview.py`. Translation into Spanish (Mexico) (2026-11-12, `docs/TRANSLATE.md`):
pure `Translation` (pieces under MyMemory's 500 bytes, MyMemory `es-MX` with `onlyprivate=1` first and Google's free endpoint as the
fallback, their answers, shorthand, the Mexican safety layer `toMexican`) and `TranslateFlow` (Send translates, the Spanish goes into the
box to be checked, the next Send sends it); `Translator` (HTTPS, one thread, logged without the words), `TextsLocal.isTranslated`, the strip
and the menu entries in `TextThread`; `TranslationTest`, `TextsPreviewTest` (pretend translator `Translator.testEngine`),
`python3 tools/mutate_translate.py`. Round 4 (the user's report of 2026-11-12, `docs/TEXTS_OVERHAUL.md` "Round 4"): `TextThread.resume`
(called by `TextsTab.onShow`: `pause` set `paused` when the app went away and nothing cleared it, so the open conversation ignored every
answer after the screen went off or a photo was picked, and "Sending…" stayed); the send result updates its bubble whatever happened;
`SentCopies` (pure: a just-sent bubble gives way to the phone's copy, found as a new message of mine with the same words or by the page
asked for after the phone recorded it); `reloadGen`/`appliedGen` (an older answer never undoes a newer one); `TextsTab.sendQueue` (texts
go one after the other, Send never waits); a recent text that says "Sending…" makes the conversation ask again every 5 s for up to 3
minutes. `ChatList` (a ListView that follows its newest message: stack from the bottom, the last row pinned after every layout by moving
the rows in the same layout; your own finger, seen in `dispatchTouchEvent`, stops it: Robolectric's `ShadowAbsListView` swallows
`setOnScrollListener`, so the touch is watched too) with the pure `ChatFollow` and the jump button (`Icons.CHEVRON_DOWN`, a count of new
texts). The Texts button's number: `BarButton.setBadge` (lit icon, red number), `MainActivity.setBadge`/`updateWatches`,
`Tab.watchWhileHidden` (true while the app is in front and another tab is shown), `TextsTab.watchLoop` (state once, the stamp's waiting
request, the list on a change; counted by the pure `ThreadListRules.badge`). Reactions: `SmsReactions.textFor`/`quote`/`previewOf`/`same`
(mine sent as the iPhone's words for the six classic ones, "Reacted X to" for the rest, "Removed ... from" to take back; Spanish iPhone
words, "X to “…”" and "Removed X from" read), the reaction row on any message (`TextsViews.messageMenu`, `emojiGrid`, `EmojiText.MORE`),
`ThreadRows.pill`/`mine` and `TextThread.showReactions`. The list's newest line: `ThreadListRules.Known`/`preview(t, hide, k)`/`needsWords`,
`TextsTab.noteNewest`/`askForWords` (rows without words get their newest messages asked for, 6 at a time). Tests:
`tools/test/TextsRound4Test.java` (in `tools/test.sh`), `TextsRound4PreviewTest` in `tools/uipreview` (open, keyboard, scroll up, jump,
send after the app was away, two in a row, the badge, reactions both ways, the list's newest line), `python3 tools/mutate_texts4.py`.
Why no encrypted channel for `/sms/*`: see
`docs/SAFETY.md` section 10 ("What is NOT encrypted"). The pictures: `tools/preview.sh --tests
"com.tj.linkmeter.TextsPreviewTest"` (`PretendSms` puts the real `SmsApi` behind a fake database; `TextsTab.testLink` is the seam).



## Built-in video engine and apps on the phone shown on the tablet (2026-12-08, NOT RUN ON A DEVICE)
- Phone: `ScreenEncoder` (started by `ShellMain stream mirror|new W H KBPS FPS [DPI]` as the shell user through `Cells.mainCommandExec`)
  makes a MediaCodec H.264 encoder with an input surface (CBR, `max-fps-to-encoder`, `latency`, repeat of the last picture after 1 s of a still
  screen, keyframe every 4 s), a VirtualDisplay on that surface (`mirror`: the phone's own screen, 2 ways; `new`: a display of its own, trusted,
  flags reduced step by step), and writes `LMSTREAM <displayId> <w> <h>\n` then packets `[int32 length][one whole picture, with SPS/PPS in front
  of a keyframe]`. Stdin: `k` keyframe, `b <bps>` bitrate; its end ends the stream. `BuiltInVideo` starts it and checks the first picture (9 s for
  the first line, 6 s for the first picture); `Screen.video` forwards the packets through `pumpBuiltIn` (one write per picture, send buffer 128 KB,
  `BitrateGovernor` sets the bitrate from how long each write took). Query: `eng=1` (built-in for the phone's screen, falls back to
  screenrecord; header `X-Engine: built-in` or `screenrecord (the built-in engine failed: ...)`), `fps`, `smart=0|1`, and for an app
  `app=<package>&w&h&dpi` (X-Size is then the app display's own size; no fallback: the reply is 409 with the reason).
- `GET /screen/apps`: `{"apps":[{"n":label,"p":package,"u":lastUpdateTime}],"ic":1}` of the launcher apps ("u", "ic" since round 42). `GET /screen/appicon?p=<package>&px=<24..192>` (round 42): the app's icon as a PNG for the Run app drawer (404 when the app is gone). `/screen/ctl?app=1`: touches for the app display only
  (`Screen.appDisplay`; the touch helper gets `D <id>` before the first line for a new display and stamps events with `InputEvent.setDisplayId`).
- Tablet: `AppStream` (picker + full-screen Dialog with `AspectSurfaceView`, `VideoStream`, `CtlChannel`, `TypingView`, the same 56 dp bar),
  started from the Screen tab's "Run app" button, which stops the tab's own video meanwhile.
- Tests: `PacketCutterTest`, `BitrateGovernorTest` (offline). Everything that needs hidden Android APIs can only be seen on the phone.
- Phone screen while an app is shown on the tablet (2026-12-08): two independent options chosen on the tablet, sent as `dark=1` and `panel=1` on the
  app video request and applied by the PHONE (`Screen.video` -> `AppDark.start/stop`; the tablet never has to remember to undo them).
  `BlackoutActivity` = black, lowest brightness, closes at once unless allowed (`allow()`), double-tap to leave; opened with `am start` in
  `Menus.openBlackout`. `PanelPower` (helper command `panel on|off`) = display panel only (`SurfaceControl.setDisplayPowerMode`, else `cmd display
  power-off 0`), the device stays awake. `AppDark` keeps the off state in SharedPreferences `appdark` and restores: 3 s after the last app video ends,
  at app start (`recover`, retried for 5 min), on any Wake (`Screen.powerNow`), and `GET /screen/appdark?restore=1` (tablet side-panel button "Phone
  screen on"). `GET /screen/appdark` = `{"s":status,"black":bool}`.
- scrcpy round (2026-12-09): `PanelPower` follows scrcpy's `Device.setDisplayPower` (all physical displays; DisplayControl via
  `com.android.internal.os.ClassLoaderFactory` + `SYSTEMSERVERCLASSPATH` on Android 14+; Honor/Android 14 built-in display only; no Android 15
  `requestDisplayPower`). `panel-hold` = scrcpy's CleanUp: stays alive, switches the panel on when its stdin ends. `Screen.serve` holds the
  dimmed screen lock for any `app=` or `panel=1` video and calls `AppDark.stop` in its `finally`. `panel=1` also works for the phone's own shared
  screen (the Screen tab option "Switch the phone's screen panel off while its screen is shared"); `dark=1` (black screen) is for apps only.
  Encoder repeats the last picture after 0.5 s (sharpens after a scroll); mirror mode ends the stream when the phone rotates (the tablet
  reconnects). Tablet decoder shows only the newest ready picture.

## The phone lets go when the tablet is gone: StreamGuard (2026-12-09 twenty-second round, NOT RUN ON A DEVICE)

Why (field report: the phone, put to rest by the Launcher's "pocket return" with ~20% battery, was dead in the morning): a video, sound or touch
connection of the tablet was believed to last "while the tablet is there", but nothing noticed when the tablet was NOT there (its Wi-Fi switched off
by pocket return, airplane mode, a crash): the phone's threads read with no time limit (`SO_TIMEOUT 0`, no keep-alive), so the connection stayed
"open" for ever and with it the dimmed SCREEN wake lock (acquired for 6 hours), the panel held off, the app running on its own display, the changed
location and text size, `RemoteProfile`'s long screen timeout (it waits for `Screen.openStreams() == 0`). Nothing was left to let the phone sleep.
- `GuardRules` (pure, `GuardRulesTest`, with mutation checks): `LEASE_MS` 4 min (no sign of the tablet at all), `TICK_MS` 20 s, `LOCK_MS` 90 s;
  `tick(streams, idleMs)` = END / RENEW / CLOSE_ALL; `panelMayBeSwitchedOn(displayState)`.
- `Presence` (phone): the tablet's last sign of life: `Api.handle` (every request that passed the pairing check, hotspot or Bluetooth),
  `RemoteProfile.seen()`, every line on the touch connection, the end of a video.
- `StreamGuard` (phone): `/screen/video`, `/screen/audio` and `/screen/ctl` register their socket (`open`/`close` in `Screen.serve`). (1) TCP keep-alive
  (idle 20 s, 3 probes 10 s apart) and `TCP_USER_TIMEOUT` 45 s are set on the socket (`Os.setsockoptInt` through `ParcelFileDescriptor.fromSocket`;
  Linux numbers 4, 5, 6, 18): the kernel fails a blocked read or write of a vanished tablet within about a minute. (2) A watcher thread that exists only
  while a connection is open looks every 20 s and, when `Presence` is older than 4 minutes, closes every connection (each stream's own `finally` then
  runs: `AppDark.stop`, `AppSession.end`, `Awake.workDone`, the helper process is destroyed, the virtual display and the app on it are removed).
  (3) The video's dimmed screen lock is `StreamGuard.holdScreen`: a 90 s lease the watcher renews only while a stream is open and the tablet is heard;
  `release` in the video's `finally`. (4) `Actions.perform` for `hotspot_off`, `hotspot_off_deep` and `standby` calls `StreamGuard.releaseAll()` first
  (the tablet is putting the phone to rest and its own Wi-Fi is about to go off without closing anything). Tablet: `AppStream.beat` asks
  `/screen/state` once a minute while its picture runs (the touch connection's "p" line does the same; the Screen tab's state poll too).
- `AppDark` no longer holds any wake lock after a video (it used to hold `SCREEN_DIM_WAKE_LOCK` for 40 minutes). `PanelPower.on()` (used by the
  panel-hold helper's restore, its shutdown hook and `ShellMain panel on`) switches the panel on ONLY when Android's display state is on
  (`DisplayManagerGlobal.getDisplayInfo(0).state`): a phone that fell asleep while the panel was held off is not lit again from outside.
- The phone's status has `holds` (always present): what LinkMeter keeps on the phone for the tablet ("2 open video/sound/touch connection(s), 1 screen
  lock(s) kept awake; the panel is held off; text size changed"), "" = nothing, the phone can sleep. The tablet's Phone tab shows it under "Last update
  on the phone" as "LinkMeter holds nothing on the phone: it can sleep." or "LinkMeter is holding on the phone: ...".
- REMOVED in the same round: the keeper (a shell process on port 8766 that restarted the app for the tablet; its classes, the Settings card, the
  tablet's automatic restart, `ShellMain keeper`, `Menus` start commands, `MainActivity` `lm_start`; `KeeperGone.stopOld` tells a keeper process
  that an older version left running to quit, once per service start, one refused loopback connect when there is none) and the Screen tab's 5 GHz
  swap (`BandSwap`, `BandRules`, `/screen/band`, the option; `BandLeftover.undoOnce` puts back a band that an older version left swapped, once).
  `hotspot-band`, `hotspot-info`, `hotspot-restart` and the Phone tab's band chooser are older and stay.
- Not known until a device runs it: that the kernel accepts the keep-alive numbers on every socket here (the watcher does not depend on them), that
  closing the stream really removes the app's display on this phone, how the phone behaves after a real pocket return with an app shown.

## Closing and tidying before the phone rests: PhoneTidy (2026-12-09 twenty-third round, NOT RUN ON A DEVICE)

Why (the user, 2026-12-09, about the Launcher's "Back to custom" tile = pocket return): the tile must put the phone to rest in a logical order, close the
phone apps LinkMeter opened, and leave only the Bluetooth door awake, so that no step can prevent the next. Before this round nothing closed an app LinkMeter
had opened (an app shown on the tablet runs on a display of its own; ending the display does not end the app's process, its connections or its notifications),
and what a session had changed (text size, density, location, the held-off panel, the screen timeout) came back only when a stream's own thread noticed
that the tablet was gone, i.e. in the middle of the sleep: a panel restored after the screen went off, a setting put back after the sleep had switched
location off.
- `TidyRules` (pure, `TidyRulesTest`: 3,646 checks, every combination of 9 things that may be open or go wrong, 4 mutants caught) is the order: 1. the
  tablet's picture / sound / touch connections closed (`StreamGuard.releaseAll`) and their clean-up waited for (`Screen.openStreams()` to 0, at most 6 s);
  2. every app LinkMeter opened closed (`am force-stop`, only an app with a launcher icon, never LinkMeter / Shizuku / the system: `Screen.mayClose`); 3. the
  phone's home screen if LinkMeter opened a system screen on the phone's own display (`Menus.goHome`, by component name like every `am start` here; a home
  screen that cannot be shown is not a failure); 4. `AppSession.restoreNow` (text size, density, location, NOW instead of 5 s after the last video);
  5. `AppDark.restore` (black screen, held-off panel; the sleep then switches the screen off); 6. `RemoteProfile.end` (screen timeout and brightness of a remote
  session); 7. read-back: `Status.holds` must be empty, else the words say what is still held and the result is not "done". A step that fails or throws never
  stops the next; every app is tried.
- `OpenedApps` (phone, SharedPreferences `opened_apps`): the packages written down by `Screen.launchOnDisplay` once the phone said they started (at most 12),
  and a note that a system screen was opened (`Menus.menuOpened`, the Bluetooth settings screen in `HeadsetLink.settings`). `Status.holds` lists them
  ("1 app opened for the tablet").
- `PhoneTidy` (phone) is the real phone behind it, and also opens a REST WINDOW of 90 s: `Screen.serve` answers 409 "The phone is going to rest" to every
  `/screen/*` request except the power routes, `/screen/state`, `/screen/profile` and `/screen/appdark`, so that a tablet that tries again a moment after its
  connections were closed cannot light the screen, type the stored PIN and start the app again in the middle of the sleep. "Hotspot on" (`hotspot_on`,
  `boot_hotspot_on`) ends the window at once (`PhoneTidy.wake`).
- Where it runs: (a) the new `/act` name `phone_tidy` (the tablet's first pocket-return request, `PocketRules.TIDY`: the hotspot still carries the answer, the
  words are the real result; an older phone app answers "unknown action" and the step is skipped without a word); (b) as step 0 of `DeepSleepRules.sleep`
  (`DeepSleep.tidy`), again, for anything opened meanwhile and for the Phone tab's own Hotspot off (deep); (c) first in `Actions.standby`. Plain `hotspot_off`
  only calls `StreamGuard.releaseAll` as before. The delayed actions hold the processor 210 s (was 150 s) for the longer sequence; the tablet's pocket job holds
  its wake lock 260 s (was 200 s).
- The whole pocket return, in the order it runs (tablet = `PocketRules` + `PocketJob`, phone = `Actions` + `DeepSleepRules`): `phone_tidy` -> `wifi_off` ->
  `eco_auto_on` -> `hotspot_off_deep` [phone: tidy again, hotspot off, location off, airplane mode on only while Bluetooth stays up, screen off] -> wait for the
  phone's status (hotspot off, airplane on, screen off) -> `eco_android_keep` (Android's Battery saver, only after the hotspot is down) -> `screen_off` if the
  screen is on -> Android's saver read back (`psm`) and asked again up to 3 times. The Launcher (`PocketReturn`) switches the tablet's own Wi-Fi off when the
  phone accepted the sleep order and leaves the tablet's Bluetooth on while the job runs; it needed no change.
- Not known until a device runs it: that `am force-stop` of the app is enough on this phone (its notifications go with it), how long the tidy takes with a real
  app shown (the Launcher's `SENT_CAP_MS` of 25 s only matters if tidy + Wi-Fi + saver take longer than that: then the tablet's Wi-Fi goes off a little early and
  Bluetooth carries the rest), whether the phone's own home app answers `Menus.goHome`.

## Run app: an app that waits, which app is in front, quiet touch retries (2026-12-28, round 74)

The story, the causes and the limits: `docs/RUN_APP_PAUSE_R74.md`. The parts:
- `GET /screen/video?...&keep=<seconds>` (tablet, only when it wants the app kept; phone caps it, `HoldRules.seconds`, at most 30 min). X-Caps of the answer: `hold` = this phone keeps the
  app when the picture ends, `kept` = this is the app that waited. `HeldApp` (phone) keeps at most one; `HoldRules` (`HoldRulesTest`) has the times and what may be shown again.
- Helper lines on `ScreenEncoder`'s input ("new" only): `h <seconds>`, `r <kbps> <fps> avc|hevc 0|1`; packet lengths `HELD` -3, `RESUMED_AVC` -4, `RESUMED_HEVC` -5. `DisplayAwake.sleep()` puts the waiting
  app's display to sleep (only one with a sleep of its own), else Android would count the phone as in use for one more screen timeout.
- `POST /screen/appclose?app=X&end=1`: the window was closed, nothing may wait. `StreamGuard.releaseAll` ends a waiting app too; `Status.holds` and the Probe say when one waits.
- `GET /screen/top` -> `{"top":package,"n":name}` ("" when it cannot be told): the app in front on the shown display (`DisplayTop.owner`). The touch line's X-Caps has `top` when the phone knows it.
  Asked only when the drawer, Last app or Recents is used.
- `TouchLineRules` (`TouchLineRulesTest`): when a lost or refused touch line is tried again and when it is said. Run app and the Screen tab.

## Run app: an idle app stays visible, Close app switches the phone off (2026-12-22, round 61, NOT RUN ON A DEVICE)

- `DisplayAwake` / `DisplayAwakeRules` (`DisplayAwakeRulesTest`), in the video helper, only for a display of its own (`stream new`): a dim screen lock for exactly that display, a look every 4 s on a still
  picture, a wake when it is found asleep while the phone is awake. The `LMSTREAM` line has a 7th field (1 lock held, 0 refused, -1 mirror); a packet length of -2 (`ScreenEncoder.WOKEN`) means "was
  asleep, woken" (counted in the Probe's "Last videos"). Why: `StreamGuard.holdScreen`'s lock holds only the phone's own screen since Android 16/17. The story: `docs/RUN_APP_IDLE_R61.md`.
- Close app: `AppStream.end` sends `/screen/appclose` and always a Sleep (`PhonePower.sleepAfterApp`), and tells the tab that opened it `closed(done)`. `ScreenTab.sharingOff` (set by `closeSharing`) then keeps
  its video, pictures and state questions off and lets the tablet sleep until Wake / a tap (`openSharing`), another app (`pauseForApp`) or `onShow`.

## The Screenshot button of the Screen tab and Run app (2026-12-22, round 62, NOT RUN ON A DEVICE)

Design, limits and device checks: `docs/SCREENSHOT.md`. `POST /screen/shot[?app=1]` -> `Screen.shot` -> the touch helper's line `s ID DISPLAY jpg|png`
(`ShellShot`, `IWindowManager.captureDisplay` as the shell user) -> `PhoneShot` saves it in the phone's own Screenshots folder through the media database.
Decisions and texts: `ShotRules` (tested). Never a LinkMeter display for the phone's own screen; an app that does not allow screenshots is never saved.

## Run app: PIN, wake, sizing (2026-12-09 fifteenth round, NOT RUN ON A DEVICE)

- PIN: `PhonePin` (phone, SharedPreferences `phonepin`: pin, wrong-try count) is set by `PUT /screen/pinsave` (4 to 16 digits, empty = forget; `GET /screen/pinstate`
  = `{"pin":"none|saved|failed","locked":bool}`). `Screen.unlockIfSaved` (typed only when the keyguard is locked and `PhonePin.mayType`: after two wrong tries in a row it
  stops until the PIN is saved again) runs after every successful Wake (`Screen.power`: the Sleep/Wake button, Home tab, tap on the picture) and BEFORE every app video
  (`Screen.video`, app mode: wake, unlock, then the app display). Tablet: `ScreenPrefs.phonePin` (Cfg `phonePin`), box in the Screen options ("Phone PIN"), `PinSync` sends
  it (on Save, and once per run of the tablet app in `AppStream.pick` / `ScreenTab.pressPower`). `AppStream.pick` also sends Wake at once, while the user picks the app.
  The app video read timeout is 45 s (wake + unlock + app start can take 15 s).
- Sizing: `AppSizing` (pure, `AppSizingTest`): the app display's density gives it the SAME dp width as the tablet's own apps (`picture px * tabletDpi / stage short px`, 600 px at
  170 dpi = 565 dp), scaled by Options > "App size" (`ScreenPrefs.appSizePct`: 85/100/115/135). The old rule (a fixed 360 dp phone layout) made apps 1.57 times too big and
  cut text off. The picture is never wider than the tablet's pixels (rounded up to 16: 608 for 600) so less is encoded and sent.
- Panel off while an app is shown is now ON by default (`ScreenPrefs.appPanelOff`).
- Density and location while an app is shown (2026-12-09 seventeenth round, NOT RUN ON A DEVICE): `AppSession` (phone). `dens=1` + `dpi` on the app video request: `wm density <dpi>` on the phone itself
  (text of some apps follows the phone's density, not the display's), `loc=1`: `PhoneLocation.set(true)`. Both written down in prefs `appsession` first and undone 5 s after the last app
  video (`Screen.serve` finally -> `AppSession.end`) and by `AppSession.recover` at the service start. `/screen/location[?on=1|0]` is the side bar's Location button. Tablet: `AppStream` (`locOn`, `locBtn`,
  Kalshi/Novig match on package + label), options in `AdvancedPanel`, prefs `appDens`, `appLocAuto`.
- Wake / Sleep order on the phone (rounds 31-32, NOT RUN ON A DEVICE): `Screen.power` and `Screen.powerNow` carry out ONE Wake or Sleep at a time, the PIN included (`Screen.POWER`,
  a `ReentrantLock`; after 20 s of waiting it goes ahead without the lock, so a stuck Shizuku call cannot use up the 16 request threads, and says so in the answer's `how`). Run app's
  Wake and Sleep (`AppStream` -> `PhonePower.wake/sleep(RUN, pick)`) carry `o=<the tablet app's run token>&g=<AppStream.PICK_GEN>`; `PowerOrder` (pure, `PowerOrderTest`) drops a
  Wake whose pick number is lower than that of a Sleep from the same run already carried out (a Cancel's Sleep that overtook the Wake on the way; the answer has `"skipped":true`).
  Requests without both words (Screen tab buttons, Home, older tablet apps) are neither compared nor remembered; an older phone app ignores the words. The Probe's second block,
  "the last Wakes and Sleeps, oldest first" (`Screen.powerLog`, last 8), shows when each came, where from, how long it waited for the one before, and what happened.

- Blur that stays (round 33, NOT RUN ON A DEVICE): after `BitrateGovernor` has taken the rate under 70% of the choice and it is back at 90% or more, `Screen.pumpBuiltIn` asks the encoder for one keyframe (`BuiltInVideo.keyframe()`, "k"; at most one per 8 s): the screen is drawn clean once instead of waiting for the 20 s keyframe. The Probe's block "the last built-in video's bitrate" (`Screen.videoLog`) says how low the rate went and how often it changed. Black apps are apps with a secure window (FLAG_SECURE): that is not worked around on purpose.
- Blocks and blur on a screen that settled (round 37, NOT RUN ON A DEVICE): the owner's phone encoder never sharpens what stopped moving (a still screen's repeats come out as ~30-byte skipped pictures), so `SettleKeyframe` asks for one keyframe when the screen settles after real change (a picture of <= 800 bytes at least 90 ms after one bigger; change worth one picture's share of the bitrate, at least 4000 bytes, since the last keyframe; at most one per second). `Screen.pumpBuiltIn` runs it for every built-in stream, also with Smart bitrate off; the Probe's video block has a "Clean pictures" line. Test: `SettleKeyframeTest`.

## Apps that stay on the phone's own screen (2026-12-09 twenty-sixth round, NOT RUN ON A DEVICE)

ROUND 77 (2027-01-01, `docs/OWN_SCREEN_R77.md`): Polymarket, ProphetX and Kalshi as Novig, and not only from Run app.
- THE LIST: `RealScreenRules.DEFAULT_WORDS` = novig, polymarket, prophetx, kalshi, always on it whatever the tablet has saved (`withDefault`, used by `ScreenPrefs.realScreenWords`); the user's own words come behind them.
  Where the text below says that the default is `novig`, or that an empty list gives every app a display, this replaces it.
- THE SCREEN TAB with the built-in engine: `ScreenTab` sends the list (`&rw=`; without it, an older tablet, the phone takes the four). The engine's helper (`ScreenEncoder`, mirror only) has a `FrontWatch`: a listener
  for Android's task changes (any word from it means "look again", nothing runs on a clock), then one look at the tasks that can be seen on display 0. One of the apps in front: the mirror display is released at once
  (`ownCame`), packet length `OWN_SCREEN` (-6), the helper ends, `Screen.videoRun` ends the video with the words `OwnScreen.OPENED`, and the tablet asks again at once (`ScreenTab.videoEnded`; an older tablet through its usual
  wait). Found in front at the helper's start: no display is made, and the same request goes on with screenrecord.
- WHILE IT IS IN FRONT: screenrecord, as for `?launch=`; the phone's panel, when Run app or the panel option left it off, is switched on (`AppDark.restore`); a waiting Run app display (`HeldApp`) is closed. `OwnScreen.Watch` runs the small helper `ShellMain own-watch`, which ends when none of
  the apps was in front for 30 s (`FrontWatch.GONE_MS`: a code fetched from the mail app is no leaving); the video then ends with `OwnScreen.LEFT` and the next one is the built-in engine's. A new request within 10 s of the last one begins with screenrecord (`OwnScreen.now`).
- RUN APP opens such an app as its icon does (`Menus.openOnScreen`, MAIN + LAUNCHER after the name, as `openOnDisplay`): one that is open comes forward as it was, at every reconnect too.
- NOT COVERED, on purpose (small job): a link tapped in an app of Run app that opens one of the four on that app's display; the pictures mode and the "screenrecord" engine choice need nothing (they make no display).
- NOTHING IS HIDDEN from these apps: they can still read what Android tells any app (developer options, debugging, Shizuku installed, an accessibility service). This only leaves out the extra display.

THE USER SAID: Run app made Novig reject the phone's location (spoofing / remote control); the ordinary remote control of the phone's screen did not. "Make Novig always open on the
phone, on the phone screen, nothing that could trigger spoofing or remote detection; other apps keep Run app."
- CAUSE (by reading, not seen on the device): Run app (`Screen.video` app mode) runs the app ON a virtual display made by `ScreenEncoder.newDisplay`: `DisplayManager.createVirtualDisplay("LinkMeter", ...)`
  with `VIRTUAL_DISPLAY_FLAG_PUBLIC` (+ trusted / own display group / always unlocked on Android 13+), so Android lists it to every app and the app's own window is on a display that is not the phone's.
  Around it Run app also changes the phone (system `font_scale` by default, density if asked, location, panel off by default, REMOTE_SUBMIX audio capture). Even the built-in MIRROR engine
  (`ScreenEncoder.mirrorDisplay`) makes a DisplayManager virtual display ("LinkMeter", the second way is PUBLIC | AUTO_MIRROR). Only the old `screenrecord` path registers no display with Android.
- DESIGN: an app is a "real screen app" when a word of Options > "Apps that stay on the phone's own screen" (`ScreenPrefs.realScreenWords`, Cfg `realScreenWords`, default `novig`) is part of its package
  or label, letters and digits only, 3 or more letters (`RealScreenRules`, pure, `RealScreenRulesTest`, 40 checks, 9 mutants caught). The picker marks them "(on the phone's own screen)".
  Tablet `AppStream` (field `real`): GET `/screen/video?launch=<pkg>&w=<picture width capped to the tablet's pixels>&br=...&eng=0&smart=0[&loc=1]` (no `app=`, so no display of its own; the 45 s
  header timeout in `VideoStream` covers `launch=` too), touches over `/screen/ctl` WITHOUT `app=1` (the phone's own display, the Screen tab's path), Back = key 4 on the phone, the side panel
  without "Phone screen on", the Sound button off until pressed (no audio capture unless asked), no density / text size / black screen / panel off, no "what the phone did" toast.
  Phone `Screen.video`: `launch` (sanitised, `mayClose` rule: an app with a launcher icon, never LinkMeter / Shizuku) -> wake, `unlockIfSaved`, `AppSession.begin(c, 0, loc, 0)` only for `loc`,
  `showOnScreen` -> `Menus.openOnScreen` (`am start -n '<component>'`, NO `--display`, same tripwire shape as every `am start`), `OpenedApps.app` (the pocket return closes it); the picture is
  ALWAYS screenrecord for `launch` (`eng` is forced off on the phone: `final boolean eng = !onScreen && ...`), the phone's screen is kept lit by the dimmed screen lock (`StreamGuard.holdScreen`,
  like an app display) under the Screen tab's own dim profile (the tab stays under the dialog; `pauseForApp` only stops its streams). A reconnect sends `launch` again (wake + unlock + bring the app
  to the front: harmless). `AppStream.onDamaged` now gives up after 6 restarts in 30 s (the recorder path cuts pictures by guess).
- NO MIRROR DISPLAY NEXT TO IT (found by tracing the Screen tab, which sits under the Run app dialog): `ScreenTab.appShown` (set by `pauseForApp`, cleared by `resumeAfterApp`) makes `startVideo` / `startPictures` refuse
  while an app is shown (before, the tab's poll could restart its OWN built-in mirror video when the phone woke or the surface was made, and that makes a "LinkMeter" display); `BuiltInVideo.LIVE` /
  `awaitNone(4000)`: `Screen.video` waits for any built-in helper (the Screen tab's, stopped a moment ago) to be gone before it opens a `launch` app.
- Close app = `POST /screen/appclose` (force-stop) as before. The Probe (tablet Control > More > "Probe phone") now ends with `dumpsys display` (the displays Android lists: run it WHILE an app is shown:
  a "LinkMeter" virtual display must NOT be there for a real-screen app) and the developer / ADB / mock-location switches an app can read.
- COST: the phone's screen is on (dimmed) while the app is shown, and the picture is the phone's own portrait shape, not a tablet-shaped layout (narrow on a wide tablet). Not offered here: panel off
  (it alters the display power; unproven), a landscape rotation (Novig may not rotate), the built-in engine (a display). If the picture lags, lower "Pictures width" / bitrate in the Screen options.
- IF NOVIG STILL REFUSES THE LOCATION in this mode, the suspects left, most likely first: (a) the old built-in engine was used by the Screen tab that worked before (then Run app's display was not the
  cause; read the Probe's `dumpsys display` while Novig shows); (b) the auto location switch (turn off Options > "Turn the phone's location on by itself for Kalshi and Novig" and switch location on by hand);
  (c) developer options / USB or Wi-Fi debugging / Shizuku running (the Probe prints the switches; Shizuku needs wireless debugging only to START): stop Shizuku and Novig is shown on the
  phone only; (d) touches injected by the shell helper (`ShellMain inject`; the Screen tab's touch is the same code); (e) the hotspot / VPN of the tablet.
- ASK THE USER (after installing the release on BOTH devices): open Run app, pick Novig (the list says "(on the phone's own screen)"): does it open on the phone's screen and show on the tablet, can they touch
  and type, is the location accepted? Run Probe while it is open and send the `dumpsys display` and switch lines. Is Kalshi (still on a display of its own) fine? If other apps need the same, add a word in
  Options.

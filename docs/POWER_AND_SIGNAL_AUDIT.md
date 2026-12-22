# Power, speed and signal audit (2026-12-10/11, twenty-eighth round)

**The user's words:** Android 17 on the phone (Galaxy A15) said LinkMeter is draining battery ("this is ok if it is using battery well").
Seven asks: audit battery / CPU / RAM on both devices without losing speed or function; audit Fast Wi-Fi for the fastest possible 2.4 GHz
link even with LinkMeter's saver and Android 17's Battery saver on; research boosting cell and Wi-Fi signal and build it if possible; make
unused features sleep; keep the phone's screen off as much as possible; let the whole app sleep while the tablet's hotspot is not
connected (only the Bluetooth door awake); audit everything for bugs.

**How:** the code was read (not run on a device: this sandbox has no phone). Every claim below says what was read. What could only be
guessed is marked NOT MEASURED. Notes of the work: `tools/progress.sh --show power-audit`.

## 1. What Android 17's message can and cannot mean

- Android 17 has no new rule about foreground services or wake locks that would single LinkMeter out. What exists is Google Play's
  *wake lock* quality rule (since 2026-03-01: a partial wake lock held two hours or more, on average, with the screen off, in more than
  5 % of sessions) and Android's ordinary Battery usage page. LinkMeter is side-loaded, so the Play rule does not apply, but it names the
  one thing that matters here: **a partial wake lock held while the screen is off.** A foreground service alone does not keep the CPU
  awake, and does not by itself cost much; wake locks, radios and CPU work do.
  Sources: [Behavior changes: all apps (Android 17)](https://developer.android.com/about/versions/17/behavior-changes-all),
  [Battery technical quality enforcement](https://android-developers.googleblog.com/2026/03/battery-technical-quality-enforcement.html),
  [How to optimize common wake lock use cases](https://developer.android.com/blog/posts/battery-technical-quality-enforcement-is-here-how-to-optimize-common-wake-lock-use-cases).
- So the audit went through **every wake lock, timer, receiver, thread and radio the app can hold**, on the phone first.

## 2. The phone: what was read and what it costs

| Part | What it does while nobody uses it | Verdict |
|---|---|---|
| `SenderService` | accept thread sleeps in `accept()`; pool threads die after 20 s; no timer, no wake lock | fine |
| `BtServer` (Bluetooth door) | passive RFCOMM listener; wake lock only per connection, bounded; keep-on guard has a timer only after Bluetooth went off | fine |
| `Status` (what the tablet polls) | one sticky-broadcast read, a few settings reads; no shell command except `dumpsys telephony.registry` at most every 15 s and only when Android gives no signal reading | fine |
| `Radios.watch` | one receiver for the hotspot state, nothing between changes | fine |
| `Eco` (LinkMeter's saver) | one alarm that does not wake the phone, only while the profile is on | fine |
| `Guard`, `BootAssist`, `RemoteProfile`, `AppDark` | handlers that run only while something LinkMeter changed is still in place, and only while the CPU is awake anyway (`postDelayed` is uptime based) | fine |
| `CallService`, `HeadsetLink` | listen to broadcasts only if the user switched calls on; a 3 s watchdog only while a call is on | fine |
| `FastRelay` / `FastRelayCore` | one selector thread asleep in the kernel; wake lock only while traffic flows | **fixed, see 3** |
| `StreamGuard` | 90 s leased SCREEN_DIM locks renewed only while a stream is open and the tablet is heard | fine |
| `Screen.rawCapture` | kept `raw` (a byte array the size of the screen, about 10 MB) and `full` (a bitmap, another 10 MB) in memory for ever after the last picture | **fixed: RAM** |

**RAM fix.** `Screen.frameDone` frees both buffers 20 s after the last picture (`FRAME_KEEP_MS`); a run of pictures or the sharp still of the
video keeps them, an idle phone does not carry about 20 MB for nothing. Android 17 also ends apps whose memory is far beyond others
(`docs/APP_REFERENCE.md`, "Android 17 (API 37) review"), so this matters beyond the battery.

**Hotspot not connected (ask 6).** With no hotspot and no stream the phone app holds: the notification, the 8765 accept thread, Fast Wi-Fi's
selector thread, the Bluetooth door, the AP-state receiver. All of them sleep in the kernel; none has a timer. Nothing was found that
should be switched off while the hotspot is off, and closing the listening sockets would break the link over any other Wi-Fi (home Wi-Fi,
Wi-Fi Direct) for a saving too small to measure. NOT MEASURED: the process's own memory; the only lever left is Android's, and the
RAM fix above removed the one big thing LinkMeter itself held.

## 3. Fast Wi-Fi: the one real battery waste, and the speed levers

**The waste.** `FastRelayCore` kept the phone's CPU awake (a partial wake lock) until 30 s after the last relayed byte, whatever the byte
was. A tablet that only idles, with its apps keeping connections alive with a few hundred bytes every half minute, therefore held the
phone's processor awake all night: the pattern the Android 17 message describes. The tail is now chosen by what the burst was
(`WakeTail`, pure, `WakeTailTest`):

- a burst of 48 KB or more (a page, a video, a download, a call) keeps the full **30 s**, exactly as before: nothing a person does is slower;
- a burst of less (keep-alives, a push check, a name lookup) is over **8 s** after its last byte. The next little packet wakes the phone
  the way any message wakes a sleeping phone (Android's own push connections rely on that);
- a thin stream that goes on (a voice call) adds up to the threshold within seconds and gets the full tail.

The simulation in the test: 300 bytes every 25 s for an hour held the phone awake all of the hour before; it is now 8.2 s of every 25 s.
NOT MEASURED on the phone: the current in mA with the two values (the Phone tab shows the battery current; compare an idle hour of Fast
Wi-Fi before and after).

**Speed levers added (the user said speed first, even with both battery savers on):**

- **Tablet Wi-Fi radio kept out of power save while Fast Wi-Fi's VPN is up** (`FastVpn.holdWifi`: `WIFI_MODE_FULL_HIGH_PERF`; Android 14 and
  newer know only the low-latency mode, which the code uses there). Wi-Fi power save lets the radio doze between the access point's beacons
  (about 100 ms apart), which adds up to a beacon interval to the first packet that comes back after a quiet moment: that is what a page
  feels. The VPN is only up while the tablet's screen is on and unlocked (`FastRules.pauseWhy`), so this costs nothing while the tablet
  rests; the lock goes with the VPN (`tearDown`). NOT MEASURED.
- **The phone's relay thread runs at display priority while traffic flows** (`FastRelay.busy` on the relay's own thread; back to the
  ordinary priority when the traffic is over). With the screen off and Android's Battery saver on, ordinary background threads of the phone
  compete for the same cores; a relayed packet no longer waits behind them. NOT MEASURED.

**Already in place, re-read, left alone (nothing to gain without a measurement):** `TCP_NODELAY` on both ends; the 10,000 byte MTU inside
the tablet; 64 KB relay buffers and kernel TCP autotuning (setting a socket buffer by hand would switch autotuning OFF: deliberately not
done); pooled prepared sockets on the tablet; known servers opened at once; QUIC refused so TCP carries the traffic; DNS through the
phone's resolver; the phone's Doze allow-list and "active" standby bucket (set by "Prepare phone" / "Allow everything", `Actions.setup`),
which is what keeps Android's Battery saver from putting the foreground service to sleep. The data path moves about 2 Gbit/s on the
sandbox; the 2.4 GHz air (30 to 50 Mbit/s) is the limit, not the code (`docs/FAST_WIFI.md`, audit of 2026-11-26).

**What Android's Battery saver does that LinkMeter cannot undo.** Samsung's own power saving modes cap the CPU (about 70 % / 50 %) and can
limit background network of apps that are not exempt. The exemptions are done (allow-list, standby bucket, foreground service, partial
wake lock while relaying). The CPU cap itself is Samsung's and only goes with the mode; the relay needs a few percent of one core at
2.4 GHz speeds, so the cap does not limit it. (Round 65: true only while no connection was half dead; one such connection kept the relay at a
whole core. Found on the phone, fixed: `docs/FAST_WIFI.md`, "The relay that never slept".)

## 4. The screen (ask 5)

Read: `Screen`, `AppDark`, `PanelPower`, `RemoteProfile`, `ScreenTab`, `AppStream`, `StreamGuard`. What already keeps the phone's screen off:
panel off while a screen or app is shared (stays off while the tablet is still using the phone; never lights a sleeping phone), a dimmed
lease only while a stream is open, the Screen tab's Sleep when it is left (if it woke the phone), Hotspot off / Standby / pocket return
(tidy first, then sleep).

**The gap found and closed:** **Run app never put the phone back to sleep when it ended.** The tablet woke the phone and typed its PIN
for the app, but on close only the app was stopped; the phone waited for its own screen timeout (lit, or held by the last lease). Now
`AppStream.pick` reads `/screen/state` once before it wakes the phone, and `AppStream.end` sends the same Sleep as the Screen tab **only
if the phone was asleep when the app was asked for** (`wokeIt`) and the option "Turn the phone's screen off when I leave" is on (it is
by default). A phone somebody is holding is never put to sleep.

Not done on purpose: a phone-side "sleep when the last stream ends" for every feature. The phone cannot tell whether somebody touched
it since, and putting a phone to sleep under a person's hands is worse than a screen that lasts one timeout.

## 5. The tablet

Read: `MainActivity` (every tab's `onHide` stops its ticks; the Bluetooth link closes when the app leaves the front), `PollPace` (over
Bluetooth: 15 s for the first minute, then every minute, stops after five minutes), `ScreenPace` (the Screen tab rests when the phone's screen
is off), `FastVpn` (VPN paused with the screen off; retries use handlers that run only while the CPU is awake), `TunStack` (a reader thread
and one engine thread, both asleep until a packet comes; `selectNow` only when packets wait), `ActivityTitleAccess` (one event type, only
browser packages).

Changed: the Screen tab's still-picture check ran every 200 ms whenever the tab was shown, also in pictures mode where it had nothing to
look at; it is now 1 s outside video mode. Everything else on the tablet was already event-driven. The tablet's own features that cost
battery are the ones the user switches on: Fast Wi-Fi (VPN), Activity Log (VPN), Keep the headset mic on (Bluetooth SCO), the floating
phone, Screen tab (screen kept on by design).

## 6. Signal: what is possible (ask 3)

**No software can amplify a radio signal.** Signal strength is set by the antenna, the transmit power the regulator allows, the distance
to the tower or the access point and what is in between; an app, Shizuku, developer options and hidden settings can change none of that.
Apps that claim to "boost" cell signal are reported to do nothing of the kind
([SlashGear](https://www.slashgear.com/1300656/signal-booster-cell-phone-apps-scam/)); only a hardware booster adds signal. What software can
do is choose the better of what already exists, and keep the phone from making it worse:

| Lever | State |
|---|---|
| Better cell / band | Band locks were built and **removed in 2026-11**: the phone did not obey them (evidence in `docs/HANDOFF_ARCHIVE.md`). The Signal tab keeps the honest tools: 4G or 5G with a fair comparison, search again, best spot (placement helper), Phone info screen. |
| Phone placement | `SignalHunt` / the Signal tab's best-spot helper: the one lever with a big effect (a window, height). |
| Hotspot band | The old manual 2.4 / 5 / Either choice stays (the user's decision of round 23). |
| **Hotspot channel (new)** | A 2.4 GHz hotspot picks its channel from what the PHONE hears at start; the tablet (the other end) may hear a different street. Channels 1, 6 and 11 are the three that do not overlap. Phone > More > "Channel": Auto / 1 / 6 / 11 (`ShellMain hotspot-channel`: `SoftApConfiguration.Builder.setChannel`, read back; "Auto" sets the band again, which clears a fixed channel; the original band is written down first so "Restore everything" puts everything back). EXPERIMENTAL: Samsung may keep its own channel (the answer says so), and nothing was run on the phone. How to use: restart the hotspot, open the Speed tab, try 1, 6, 11; keep the best. |
| Wi-Fi power save (tablet) | Added while Fast Wi-Fi is up (section 3). |
| Radio scans | The saver already turns off background Wi-Fi and Bluetooth scanning during hotspot use (`Eco`). |
| Bluetooth next to 2.4 GHz | A Bluetooth headset on the tablet shares the 2.4 GHz radio and slows Wi-Fi while it streams audio. Physical; the only cure is 5 GHz or wired audio. Said here so it is not mistaken for a LinkMeter fault. |
| Channel width | The AOSP hotspot HAL has a maximum-channel-bandwidth limit ([AOSP change](https://android.googlesource.com/platform/hardware/interfaces/+/7f620e3a8%5E%21/)), but the setter's availability on Samsung's build could not be confirmed from public pages; 2.4 GHz hotspots are normally 20 MHz already. Not built. |
| Carrier aggregation, antenna tuning, `cmd phone` carrier-config overrides | Not reachable from the shell in a way that raises throughput; the carrier's tethering cap is a network-side rule, and Fast Wi-Fi is the answer to that. Not built: it would be a guess that could break calls. |

## 7. Bug hunt (ask 7)

- Full `tools/test.sh` green (including the new `WakeTailTest`), `assembleRelease` OK.
- Found by reading and fixed: the three wastes above (RAM, wake lock tail, Run app screen), the still tick.
- Looked for and not found: spinning loops (`selectNow` only with packets waiting), unbounded wake locks (all leased), receivers that outlive
  their service (`SenderService.onDestroy` unregisters Eco, Radios, BootAssist, BtServer, FastRelay), per-request threads in a hot path.
- Still unknown and only the phone can answer: see the questions at the top of HANDOFF.md (twenty-eighth round).

## 8. How to read the next report

The tablet's Phone tab > More > "Probe phone" now ends its power section with: the wake locks held right now, Android's own account of the
app's CPU / wake lock / radio use (`dumpsys batterystats`), whether the app is on the Doze allow-list, its standby bucket and the background
switch. If Android 17 shows the message again, send that block together with Settings > Battery > LinkMeter (foreground and background time).

# Fast Wi-Fi: the tablet's internet through LinkMeter on the phone, without the hotspot's speed cap

**The user's request (2026-11-12):** "Currently my mobile carrier has a 5mbit/s hotspot speed cap. I called the company and asked if
I could develop a hotspot link app which allows faster hotspot speeds. I am approved to do so until the testing period is over. Build
into linkmeter a way to share the mobile data over wifi just like the hotspot already does, but with unlimited internet speed. This may
require a VPN or custom wifi settings to share internet over wifi without using the hotspot. Figure out the best way to accomplish
this, using my 2.4ghz wifi band. [...] Research and build an efficient, battery optimal wifi internet tether that allows maximum speed
for the tablet from the phone mobile data. Figure out how to use the best protocols and methods so pages and services load normally on
the tablet and nothing breaks. Include a toggle and easy way to turn this feature on and off and easy toggle switch to change between
regular hotspot and the new wifi internet sharing feature. If I toggle one or the other, automate the switching so I have to do as
least manual steps as possible [...] One app that does this is called netshare. Research how to implement its methods or better methods
into this app. The goal is fast internet speed on the tablet, efficient battery usage of the phone and tablet without waste, and
websites and apps and services load normally and behave normally."

Then, while the work began, a screenshot of a web answer: "Method 1: Local Proxy App + VPN (No Root Required) [...] Install a proxy
app on your phone (PairVPN or Every Proxy) [...] Connect the tablet to the hotspot as usual [...] PairVPN: the phone is the server, the
tablet the client [...] all tablet data routes directly through the phone's main data connection."

**Status:** see the boxes at the end. Notes of the work: `tools/progress.sh --show fast`.

## Why the hotspot is slow and what gets around it (research)

The carrier sees two kinds of traffic from the phone. Tethered traffic (the hotspot) is told apart by: the packets' TTL (one lower
after the phone forwards them), a separate tethering APN on some carriers, and packet inspection (Verizon's prepaid brands are reported
to use it). Only that traffic gets the 5 Mbit/s cap. Traffic that an APP ON THE PHONE sends is the phone's own: normal TTL, the normal
APN, made by the phone's own network stack.

So every no-root method (NetShare, PdaNet+, PairVPN, Every Proxy) does the same thing: an app on the phone opens the internet
connections ITSELF on behalf of the other device, and the other device sends its traffic to that app over Wi-Fi instead of through the
phone's tethering. Their pieces:
- NetShare / PdaNet+ "Wi-Fi Direct hotspot": the phone makes a Wi-Fi Direct group (a Wi-Fi network named DIRECT-xx that ordinary
  devices can join; Android serves it "local only": addresses but no routing to the internet), and runs an HTTP proxy on it
  (192.168.49.1). The client either types the proxy into its Wi-Fi settings (only browsers and apps that honour a proxy use it) or runs
  the same app as a VPN client that captures ALL apps' traffic and sends it to the proxy.
- PairVPN: a VPN client on the tablet and a server app on the phone, over the normal hotspot.
- Every Proxy: only the proxy; the client types it into its Wi-Fi settings.

LinkMeter already runs on both devices and already trusts the pair (the pairing secret), so it does the best of these itself, with no
other app:
1. **Phone: a relay** (`FastRelay`) inside the service that is always running. For each connection the tablet asks for, it opens a
   real connection to the internet from the phone (so it is the phone's own traffic) and passes the bytes both ways. UDP (calls, games,
   time) the same way. Name lookups (DNS) are answered by the phone's own resolver (Android's `DnsResolver`), so they use the phone's
   DNS, its cache and its Private DNS.
2. **Tablet: a VPN** (`FastVpn`, Android's `VpnService`) that captures every app's traffic (not only browsers: everything works as on
   a normal network) and a small TCP/IP engine written for it (`TunStack`) that turns each app connection into a relay connection.
3. **The Wi-Fi between them**: stage 1 uses the phone's ordinary hotspot (as PairVPN does: the tablet stays on the network it knows,
   switching is instant, nothing new to join); stage 2 adds a Wi-Fi Direct group on 2.4 GHz so the hotspot (and Android's tethering)
   can be completely off, as NetShare does.

Better than NetShare: every app is covered (VPN, not a proxy setting); no second app and no typing of addresses; the relay is
authenticated (only the paired tablet can use it, NetShare's proxy is open to anyone who joins); DNS is the phone's own; the switching
is automatic.

## How it is made fast and light (the decisions)

- **Big packets inside the tablet.** The VPN interface has a 10,000-byte MTU (as NetGuard uses), so apps hand the engine segments of
  up to ~10 KB instead of 1.5 KB: about seven times fewer packets for the slow tablet CPU to touch. The packets never leave the
  tablet: between the tablet and the phone the relay uses ordinary TCP sockets, which the kernels (and the Wi-Fi hardware) handle.
- **The engine only does what a local link needs.** Between the engine and the app there is no loss and no reordering, so the TCP
  in `TunStack` is small: handshake (MSS and window scaling), in-order data with honest windows both ways, a simple retransmit as a
  safety net, half-close and reset passed through. Flow control is end to end: when an app reads slowly, its window closes, the engine
  stops reading from the relay socket, the phone stops reading from the internet.
- **QUIC (HTTP/3 over UDP 443) is refused by default** with an immediate "port unreachable", so Chrome, YouTube and others use
  TCP at once. Relayed TCP costs far less CPU on both devices than relaying QUIC packet by packet (big kernel-handled streams instead of
  ~1.3 KB datagrams through Java), which saves battery and gives more speed on the tablet's slow CPU. Corporate networks block QUIC all
  the time; every app falls back. A setting allows it.
- **No polling, no timers when idle.** Both sides sleep in the kernel until a packet comes. The phone holds a partial wake lock only
  while relayed traffic flows (released after a short idle time), so it can still sleep between bursts; without it the phone's CPU
  would keep suspending in the middle of a download.
- **Only the internet goes through the VPN.** Private addresses (the phone itself, the hotspot network, Wi-Fi Direct's 192.168.49.x)
  are left out of the VPN's routes, so LinkMeter's own control of the phone, the Screen tab and Files go straight over Wi-Fi as
  before; the relay sockets are also protected from the VPN.
- **IPv4 in the VPN, IPv6 blocked inside it** (Android blocks a family the VPN does not configure, and the tablet's resolver then
  only hands out IPv4 addresses): nothing can leak around the relay. The phone connects to IPv4 addresses (through the carrier's
  464XLAT if the network is IPv6-only, which Android 16 does in the kernel).
- **Authenticated relay.** Every relay connection starts with a key derived from the pairing secret (HMAC-SHA256); the phone accepts
  relay traffic only from a private address on its Wi-Fi side and only with a key of a paired tablet. Without pairing nothing is relayed.

## The relay protocol (version 1, phone port 8767, TCP and UDP)

TCP, tablet to phone, once at the start of each connection (27 bytes): `"LMF"` + version `0x01`; 16 bytes key; command `0x01` (connect
IPv4); 4 bytes address; 2 bytes port (big-endian). The phone answers ONE byte: `0` connected, `1` refused, `2` unreachable or timed
out, `3` not allowed (bad key, bad address). After `0` the connection carries the app's bytes both ways; a half-close is passed on as a
half-close, an error as a reset.

UDP, tablet to phone: 8 bytes key prefix, 2 bytes flow (the app's source port), 4 bytes address, 2 bytes port, then the payload.
Phone to tablet: 2 bytes flow, 4 bytes address, 2 bytes port (where the answer came from), then the payload. Address `0.0.0.0` port 53
means "DNS: answer this query with the phone's resolver". The phone keeps one UDP socket per flow (endpoint-independent, like a good
home router: calls and games work), closed after 2 minutes of silence.

The phone's status (`/s`) carries `"fast":{"v":1,"port":8767,...}` so a tablet knows the phone can relay; an older phone app has no
such field and the tablet says to update the phone.

## Files

Pure (no Android, tested in `tools/test`): `Ip4` (IPv4/TCP/UDP/ICMP packets and checksums), `FastProto` (the relay protocol, keys,
which interfaces and addresses may use it, the VPN's route list), `TunStack` (the tablet's engine, plain Java NIO), `FastRelayCore`
(the phone's relay, plain Java NIO). Android glue: `FastRelay` (phone: starts the core in the service, DNS, wake lock), `FastVpn`
(tablet: the VpnService). The end-to-end test runs the real engine and relay in the sandbox on a REAL Linux tun device with the Linux
kernel's own TCP/UDP as the app (ordinary sockets talking through the tun): `tools/fast_e2e.sh` (needs root and /dev/net/tun; skipped
otherwise).

## How it is switched (stage 1)

- Tablet, Home > "Internet for this tablet": **Hotspot | Fast Wi-Fi** (`FastCard`, words in `FastRules.card`). Fast Wi-Fi asks Android's
  VPN question the first time (`MainActivity.startFastWifi`, `VpnService.prepare`), then starts `FastVpn`. The card offers the one thing
  to do first when there is one: Android's OK, "Turn the hotspot on" (Home's own Hotspot on, with its follow-up), "Allow it on the
  phone" (action `fast_allow`). It shows the speed every 2 s while Home is open.
- The quick settings tile `FastTile` (bolt icon) and the notification's **Turn off** switch it from anywhere. `Cfg.fastWanted` keeps the
  choice: `BootReceiver` starts it again after a restart or an update; `START_STICKY` after Android stopped the service.
- `FastVpn` puts the VPN up only after a **ping** to the phone's relay answered OK (port open AND key known), takes it down when the
  Wi-Fi goes or the relay fails 3 times in a row or the engine stops (so the tablet's apps use the Wi-Fi directly again: the normal
  hotspot), and looks again at every Wi-Fi change and after 30 s, 1, 2, 4, 5 minutes.
- Phone: `FastRelay` starts with the service (`SenderService`), status `"fast":{v,port,allowed,on,err,conns,flows,up,down,seen}` in
  `/s`, the switch "Let the tablet use Fast Wi-Fi" on its own screen (`PhoneTab.buildFast`, `Cfg.fastAllowed`, default on).
- Settings > Fast Wi-Fi: "Steer apps to their faster way" (QUIC refused, `Cfg.fastBlockQuic`, default on).

## Stays on until the user switches it off (2026-11-15)

The user's words: "the fast wifi toggle keeps turning off by itself. If I turn on fast wifi, make it stay on until I turn it off."
FOUND BY READING THE CODE, NOT SEEN ON A DEVICE: the tablet's choice `Cfg.fastWanted` was cleared by `FastVpn.onRevoke()` too, which Android
calls when ANOTHER VPN app becomes active (or Android's VPN settings or a lost consent take LinkMeter's VPN away); the service stopped, nothing
brought it back, and with the service gone but the choice on the card read "starting..." for ever. Now:
- **Only the user clears the choice**: "Hotspot" on Home, the tile while it is on, the notification's "Turn off" (`FastVpn.stop(c, by)`),
  and "No" to Android's VPN question (`MainActivity`: Android's own `VpnService.prepare` answer counts, not the "cancelled" of an older question).
- **Android takes the VPN away** (`FastVpn.onRevoke`): the choice stays, the VPN is down (the tablet uses its Wi-Fi as before), and
  `FastRules.afterRevoke` decides: COME_BACK (Android still allows it: tried again after 2 s, at most 3 revokes in 10 minutes) or ASK (Android's OK is
  gone, or another VPN app keeps taking over: state PERMISSION, the card says why and has **Give the OK**; the tile says "Needs your OK" and a tap gives it).
- **The service is gone while the choice is on** (the app was stopped): `FastVpn.resumeIfWanted` (called by `MainActivity.onResume`, the Home card and
  the tile) starts it again, or, when Android's OK is gone, makes the card ask. `BootReceiver` and `START_STICKY` stay as they were.
  NOT POSSIBLE: a FORCE-STOPPED app (Android's "Force stop", some "sleeping apps" lists) runs nothing until it is opened again.
- **What changed it** is kept (`Cfg.fastLog`, `FastRules.remember`, six lines, newest first) and shown in Settings > Fast Wi-Fi, "What changed it lately": who
  switched it off (Home, the tile, the notification), what Android did to the VPN, a service started again. IF THE USER SAYS IT TURNED OFF AGAIN: ask for
  those lines first.
- Tests: `FastRulesTest` (`staysOn`), `FastPreviewTest` (the real `FastVpn` service gets `onRevoke`; the notification's Turn off; answering No; the service gone;
  the Settings lines), `python3 tools/mutate_fast.py pure revoke` (+ "history", "card: the") and `python3 tools/mutate_fast_keep_glue.py` (12 breakages of the glue, all caught; run it in a git worktree). The pretend answer of Android's VPN question is `FastPreviewTest.ShadowVpn`.
- NOT KNOWN UNTIL THE TABLET TRIES: which of these really switched it off by itself on the user's tablet (the history will say).

## Paused on the lock screen and in the custom launcher, back by itself in Quickstep (2026-11-15)

The user's words: "the VPN notification line in the notification panel is showing up on the lock screen ... Never automatically turn off fast wifi mode
if I turned it on and I'm inside quickstep launcher. Turn off the fast wifi if necessary if I go to the lock screen so that it doesn't show up in the
notification panel. The VPN bar ... should never show up at any time on any lock screen or in custom launcher. If I had fast wifi turned on then go to
the lock screen, then go back to quickstep launcher, automatically turn back on fast wifi mode in linkmeter if possible."
CAUSE (read in the code of both apps, NOT seen on a device): since v0.2.183 LinkMeter put its VPN back 2 s after every revoke (at most 3 in 10 minutes), while the
Launcher app's "no VPN on the lock screen" switch (`VpnOff`, Launcher v0.9.10) revokes any VPN at screen off. After the third revoke both gave up and the VPN
stayed up, so Android's own row "Device connected to ..." showed on the lock screen.
- **One rule, written by the Launcher, read here.** The Launcher publishes the word `Settings.Global tj_launcher_world`: `quickstep` (an unlocked Quickstep session:
  a VPN may run) or `quiet:<why>` (why = custom launcher, screen off, lock screen, unlock not decided yet: no VPN row may show). Only the Launcher (and adb) can write it,
  anyone can read it. Missing word = the Launcher says nothing: LinkMeter then uses its own two facts (screen off, `KeyguardManager.isKeyguardLocked`) and never
  waits for the word. An unknown word means "may run" (fail open).
- **The choice stays** (`Cfg.fastWanted`): the VPN is only held DOWN. `FastRules.pauseWhy(screenOn, keyguardLocked, world)` is the one pure answer (null = may run;
  else the reason). State `FastVpn.State.PAUSED`: grey card "Fast Wi-Fi is paused: <why>. Your choice is kept, and it comes back by itself ..." without a button, tile "Paused until Quickstep", the tablet uses
  its Wi-Fi as before. The Launcher's revoke at screen off therefore ends in PAUSED, not in the 2 s put-back fight; pauses are not counted as revokes.
- **Never asks while paused**: while PAUSED LinkMeter never calls `VpnService.prepare` (that would take the VPN slot from another VPN app and can show Android's dialog on the lock screen).
- **Comes back by itself**: a receiver (screen off / on, user present), a `ContentObserver` on the word, and a level look every 30 s while paused call
  `resumeIfWanted`; when the gate opens (unlocked, word `quickstep` or missing) and Android's OK still holds, the VPN starts again and the history says
  "Fast Wi-Fi came back by itself (the tablet is unlocked in Quickstep)". If Android's OK is gone the card asks as before.
- **Needs the adb grant on the Launcher** (WRITE_SECURE_SETTINGS) to publish the word; without it the custom launcher cannot be signalled (lock screen and screen off
  still work through LinkMeter's own facts and the Launcher's revoke).
- Tests: `FastRulesTest` (`pausedWorld`: every combination, the words, the PAUSED card), `FastPreviewTest` (`FastVpn` locked / screen off / word quiet: nothing
  asked, no VPN service; gate opens: VPN back, history line; revoke while locked is not counted; choice kept), `python3 tools/mutate_fast.py pure` (16 breakages of the
  pause rule) and `python3 tools/mutate_fast_keep_glue.py` (11 more; run it in a git worktree).
- NOT KNOWN UNTIL THE TABLET TRIES: the real lock screen without the row; the return time after an unlock (Launcher's decision of "unlock decided" comes
  a few hundred ms after the PIN); whether Samsung's keyguard reads `isKeyguardLocked` the same way. ASK THE USER for Settings > Fast Wi-Fi > "What changed it lately".

## Stage 2: the phone's own Wi-Fi (hotspot off), as NetShare does it

Settings > Fast Wi-Fi > "Fast Wi-Fi's Wi-Fi": **The phone's hotspot** (stage 1, the default) or **Its own Wi-Fi**. With its own Wi-Fi:
- Pressing **Fast Wi-Fi** on Home sends `fast_direct_on`: the phone switches its hotspot off (the direct way only, never the airplane
  blip), its Wi-Fi on (Shizuku), and makes a Wi-Fi Direct group `DIRECT-LM-LinkMeter` on **2.4 GHz** with a fixed password
  (`FastDirect`, `Cfg.fastDirect`). Android serves such a group "local only" (addresses, no forwarding, no tethering at all), so the
  tablet's internet can only go through the relay, which is the point. The answer is "Sent" (it ends the hotspot the request came over).
- The tablet learned the network's name and password from the phone's status (`fast.ssid`, `fast.pass`, kept in `Cfg.fastSsid/Pass`)
  and SUGGESTS it to Android (`TabletDirect`, `WifiNetworkSuggestion`: Android 10 lets an app suggest a network, not add one); Android
  joins it by itself (the first time it asks "Allow suggested Wi-Fi networks?": Yes). The tablet asks for a scan 5 and 15 s later so it
  joins sooner. `FastVpn` sees the new Wi-Fi, pings the relay at 192.168.49.1 and puts the VPN up. Picking it once in Wi-Fi settings
  works as well. While the tablet is joining, Home's banner says so (over Bluetooth) instead of "the hotspot is off".
- Pressing **Hotspot** sends `fast_direct_off`: the group goes, the hotspot comes back (Home's own Hotspot on), the tablet's VPN stops and
  Android joins the hotspot again by itself. **Every hotspot button** (on, off, deep, Standby) ends the mode first, so they always mean
  the normal hotspot; Fast Wi-Fi then simply continues over the hotspot (the card offers "Use its own network" to go back).
- The mode survives a restart of the phone's service (the group is made again); if Android takes the group away, it is made again a few
  times (3, 6, 9, 12, 15 s later). Android 13+ wants "Nearby Wi-Fi devices" for a group: Allow everything grants it through Shizuku.

## Audit of 2026-11-26 (the user: "i use the fast wifi and it seems to work well. Audit it and see if it can be made even faster or more efficient")

What was read: the whole pipeline in the code, `TunStack` (tablet engine), `FastRelayCore` (phone relay), `FastVpn` and `FastRelay` (the Android glue), `FastProto`. What was measured: `tools/fast_e2e.sh` on a real tun
(download 2.1 to 2.6 Gbit/s, upload 1.7 Gbit/s on the sandbox).

**Finding 1, speed of the data path is not the limit.** The engine moves about 2 Gbit/s here; the tablet's CPU is perhaps 20 times slower, which still leaves about 100 Mbit/s, well above what 2.4 GHz Wi-Fi gives (30 to 50
Mbit/s). Copies, checksums, the 10,000-byte MTU, window sizes (256 KB per direction) and one thread per side are all fine for that. No change was made to the byte path, on purpose: it would add risk for no speed.
**What a page feels is the cost of OPENING a connection**, and that is where the time went:

**Finding 2 (changed), every new connection stopped the whole engine for two binder calls.** `FastVpn.prepareSocket` called `VpnService.protect(socket)` and `Network.bindSocket(socket)` for every relay socket, on the
engine's one thread. Each is a call into Android's system services (about a millisecond or more on a Go tablet), and a page opens dozens of connections: every other connection (and every packet of a running download) waited
meanwhile. NOW `SocketPool` (pure, `tools/test/SocketPoolTest.java`) keeps up to 8 prepared, unconnected sockets, made on a helper thread (`fast-sockets`) and refilled after each one is taken; `link.tcp()` takes one without
waiting and makes its own only when none is ready. Nothing runs while idle (the waiting sockets are not connected: a file descriptor each and nothing else). The pool is started with the VPN and closed with it.

**Finding 3 (changed), every connection waited for the phone to reach the server before the app was answered.** The engine answered the app's SYN only after the phone said the server was reached: the app's first bytes
(the TLS hello) left one Wi-Fi round trip plus one mobile round trip later than on a normal network. NOW `KnownServers` (pure, `KnownServersTest`) remembers the address and port of every server the phone reached in the last
10 minutes (512 at most, least recently used out first); a new connection to one of them is answered to the app at once (`TunStack.open`, `Conn.early`), its first bytes wait in the engine, the relay hello and the app's bytes
go out as soon as the relay socket is up, and the phone's one-byte answer is read before anything else (`answerEarly`; `awaitAnswer`). A server the phone did NOT reach (never, not lately, or it failed) is still answered only
after the phone reached it, so a refused or unreachable server looks like one. A server that was known and then fails (the phone says refused or unreachable, no answer, or the connect deadline) ends the connection with
a RESET and is forgotten at once, so its next connection waits again. The relay protocol is unchanged (the phone already read the hello and then waited for the server before reading more), so only the TABLET needs the new
release. Switch: Settings > Fast Wi-Fi > "Open known servers at once" (`Cfg.fastEarly`, default on; `TunStack.early(false)` for the running engine). Expected gain: one Wi-Fi round trip plus one mobile round trip per
connection to a server that was already used, which is most of a page's connections. NOT MEASURED ON A DEVICE.
The price: an app that connects to a known server that has gone sees "connected, then reset" where it used to see "refused". Apps treat both as a failed connection. An app that tries a second address of a host only when the
first CONNECT fails (Happy Eyeballs on a host with several addresses, one dead) would not move on after the reset; that is why only servers that worked a minute ago are answered early, and why the switch exists.

**Tests:** `tools/fast_e2e.sh` (28 checks; new: a known server is answered at once while the phone is still waiting for it (1 ms), an unknown server still waits (801 ms), a known server that has gone ends with a reset at once and
is refused again after that); `python3 tools/mutate_fast.py e2e early` (5 breakages, all caught). NOT COVERED, on purpose: an app that closes its side before the relay hello is out (the loopback cannot reach that moment;
the guards `c.hello == null` in `TunStack.data` and the hello branch of `event` were checked by reading).

**Looked at and left alone (with the reason):**
- The phone holds a partial wake lock until 30 seconds after the last relayed byte (`FastRelayCore.QUIET_MS`). A shorter time would save phone battery after bursts, but the phone's Wi-Fi may not wake its CPU for the next packet:
  that needs a measurement on the phone (battery current with 30 s and with 10 s), not a guess.
- No Wi-Fi lock on the tablet. On Android 10 the low-latency mode only works for an app in front, and the high-performance mode keeps the radio out of power save all the time: more tablet battery for a few milliseconds.
- A pool of CONNECTED relay sockets would also save the tablet-to-phone connect, but it would need the phone to keep idle connections (its hello timeout is 10 s) and a timer on both devices while idle: it breaks the rule
  "nothing runs while idle". The early answer already hides that round trip for known servers.
- The phone checks the paired keys for every new connection and datagram (`FastRelay.keys`): a preferences read, microseconds, left as it was so that a forgotten tablet is out at once.
- QUIC refused by default, IPv4 only, the route list, the authentication of the relay: unchanged and sound.
- DNS goes to the phone's resolver per question (`getActiveNetwork` + `rawQuery`): small, cached by Android on both sides.

## The relay that never slept (round 65, 2026-12-22)

**What the user saw:** LinkMeter's power use on the phone (Android 17): 41 min 33 s running, 30 min 16 s of processor time, 29 min 00 s of it in the thread `fast-relay`; 1.4 GB carried.
**The cause, in one sentence:** Android's `Selector` reports a dead socket for ever even when nothing is asked of it, so ONE connection whose far end had gone kept the relay's
thread running round and round with nothing to do, for as long as the connection stayed: about half a minute for a kept-open one the server had closed (the tablet's engine then gives it up),
as long as the app does not read for one whose buffers are full (a paused video or download).
**What is proven and what is inferred:** the fault, its cause and the fix are shown by tests with Android's own way of waiting. That it is what ran on the user's phone is inferred: 29 min 00 s of
relay processor time against 32 min 06 s in which the relay kept the phone awake is a thread that never slept, and no other way for this loop to spin was found (two readings, one of them the review's).

- Android always uses Java's old poll(2) selector (`DefaultSelectorProvider`, on purpose: its own comment says why). There a key with `interestOps(0)` stays in the list given to the
  kernel (`AbstractPollSelectorImpl.putEventOps`), and poll(2) reports POLLHUP / POLLERR whether asked or not. `SocketChannelImpl.translateReadyOps` then finds nothing the key wants, so
  `select()` returns 0 at once, again and again. The sources of Android 10, 16 and 17 are the same here (compared file by file). Java on a computer (11 and newer) takes such a key out
  of the list, so every earlier test and audit was clean.
- When the relay wants nothing from a dead socket: the server closed and then reset while the app keeps its side open (web servers and carriers do this to kept-alive connections all the time);
  the app gave up while the phone was still connecting; a reset reached a connection whose 64 KB buffer was full (a paused video, an app that does not read); both sides closed and the last bytes wait.
- The tablet's engine (`TunStack`) and the Activity Log's engine (`ActivityStack`) had the same fault.

**The fix: `SelectorRest`** (pure). When `select()` came back 3 times in a row with nothing to do, the keys nobody wants anything from are cancelled (that takes them out of the list);
`want()` registers a socket again the moment something is wanted from it, and a dead one then ends its connection exactly as before. Nothing is added to a normal turn but two counters, and
nothing about speed, buffers, timeouts or the protocol changed.

**Measured** (`tools/test/FastQuietTest.java`: real sockets, the relay thread's own processor time from /proc while nothing moves), percent of ONE core:

| One connection in this state | v0.2.343 | now |
| :- | -: | -: |
| the server closed, then reset; the app keeps its side open | 100 | 0 |
| the tablet asleep with full buffers, the server resets | 98 | 0 |
| the app closed its side, then reset; the server says nothing | 100 | 0 |
| the app gives up while the phone is still connecting | 100 | 0 |
| the server stalls an upload, the app resets | 100 | 0 |
| both sides closed, the last bytes wait for the tablet / for the server | 98 / 98 | 0 / 0 |
| a video's pace (2 MB/s) while two dead connections hang about | 100 | 0 |
| 40 quiet, healthy connections | 0 | 0 |

(Java 8's `PollSelectorProvider`, which is Android's own source, on the sandbox.)

**On real Android** (Google's x86_64 emulators on GitHub's runners, 2026-12-22; the same test as a dex under `app_process`, each state watched for 3 s), the relay thread's percent of one core:

| | v0.2.343 | now |
| :- | -: | -: |
| Android 17 (image 37.2, the phone's version) | 68 to 89 in 6 of the 7 states, 73 at a video's pace; 7 of 32 checks fail | 0 in every state; 32 of 32 pass |
| Android 16 | 58 to 86 in all 7 states, 83 at a video's pace; 8 of 32 fail | 0 in every state; 32 of 32 pass |
| Android 10 (the tablet's version) | 39 to 98 in 6 of the 7 states, 98 at a video's pace; 7 of 32 fail | 0 in every state, 0.7 at a video's pace; 32 of 32 pass |

(Where one state did not spin, the last bytes had already left the relay's buffer in that run: the state was not reached.) The garbage collector's thread ran along with the spin at 2 to 3 % of the relay's own
time, as in the user's report (33 s against 29 min, 1.9 %): each empty turn throws away a small object. The relay on the phone used 70 % of a core over the whole 41 minutes.
A download costs the same as before: 0.5 to 0.7 ms of processor time per MB on the sandbox.

**How it is kept fixed:** `tools/test/androidpoll` puts Android's way of waiting into a computer's Java (17 or newer); `tools/test.sh` runs `FastQuietTest` with it (it fails on the old code), and so do
`tools/fast_e2e.sh` and `tools/activity_e2e.sh` (new checks for the tablet's engine and the Activity Log's). `python3 tools/mutate_fast.py e2e quiet`: 3 breakages, all caught. ANY new loop over a
`Selector` in this app needs a `SelectorRest`.
**On the phone:** "LinkMeter's power use" now says how often the relay woke and how often for nothing. NOT RUN ON A DEVICE: that sentence and the `fast-relay` line after an hour's use are the proof.

## Tests

- `tools/test.sh`: `FastCodecTest` (packets against a plain reference checksum, a real Linux SYN, the key against Python's HMAC, the
  hello and ping, SERVFAIL, the 46 routes against a million addresses, interfaces) and `FastRulesTest` (the card in every combination,
  the probe words, speeds, the phone's line).
- `tools/fast_e2e.sh` (root + /dev/net/tun; the sandbox has both): the real engine and relay on a real Linux tun with the kernel's TCP
  as the app, 22 checks: ping, 200 MB down and 100 MB up byte for byte (about 2 Gbit/s on the sandbox: the tablet's CPU is perhaps
  20 times slower, still well above its 2.4 GHz Wi-Fi), 96 downloads at once, half-close, a server that speaks first, refused and reset
  connections (also to an app that is only waiting), UDP, DNS, QUIC and DNS-over-TLS refused at once, nothing left open.
- `tools/preview.sh --tests "com.tj.linkmeter.FastPreviewTest"`: 12 scenarios: the Home card in each state and what its buttons send
  (also the phone's own network: switching it on and off, the banner while the tablet joins it), the Settings card (pictures
  `tools/uipreview/out/fast-*.png`). `LinkProtocolTest` knows that `fast_direct_on`/`off` answer first over Wi-Fi.

## Status

- [x] Stage 1: relay + VPN over the hotspot, toggle on Home, quick settings tile, automatic start (the release number is in HANDOFF).
- [x] Stage 2: Wi-Fi Direct link on 2.4 GHz with the hotspot off, automatic switching (the release number is in HANDOFF).
- Deliberate breakages: `python3 tools/mutate_fast.py`: 26 of 26 pure (packets, protocol, card) and 11 of 11 of the engine and the
  relay against the real tun are caught (two gaps found that way were closed with new checks: a compressed name in a DNS question, a
  reset that must reach an app that is only waiting).
- NOT KNOWN UNTIL THE DEVICES TRY: the real speed (the tablet's CPU and its 2.4 GHz Wi-Fi are the limits: 2.4 GHz single-stream Wi-Fi
  gives roughly 30 to 50 Mbit/s); whether Total Wireless also slows the phone's own traffic while the hotspot is on (then stage 2,
  with the hotspot off, is the answer); whether this Samsung lets an app keep a Wi-Fi Direct group while the screen is off; whether
  the tablet (Android 10 Go) joins a suggested network that has no internet of its own (if not: pick DIRECT-LM-LinkMeter once in its
  Wi-Fi settings, then it joins by itself); whether this tablet's Wi-Fi can use 5 GHz at all (2.4 GHz is used, as asked).

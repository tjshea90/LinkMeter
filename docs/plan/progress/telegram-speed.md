# Telegram downloads slowly on the tablet (2026-12-22): studied, NOTHING CHANGED in LinkMeter

Asked: Telegram downloads at 1 MB/s or less on the tablet through LinkMeter while everything else gets about 5; it is faster on the phone itself.

CONFIRMED 2026-12-22: the user updated Telegram on the tablet and it is fast now. The cause was the old Telegram, not LinkMeter. CLOSED.

DONE. No code was touched, no release. Nothing is half done.

## What was found
- Telegram for Android (public source, DrKLO/Telegram, read up to 13.4.6) asks for a file in parts and waits for the answers.
  - Before 13.0.2 (October 2026): 4 parts at a time: 4 x 32 KB for a file under 10 MB, 4 x 128 KB for a bigger one, over 2 connections.
    Its speed is therefore that amount divided by the round trip to Telegram's servers, however fast the line is.
  - From 13.0.2: up to 2 MB at a time over 2 connections (Premium: 16 MB over 8).
  - Files go over TCP, IPv4 when the device has it: "QUIC refused" and "IPv4 only" in Fast Wi-Fi do not touch it.
  - Telegram also has a limit of its own for accounts without Premium (error FLOOD_PREMIUM_WAIT; the app then shows "Download speed limited").
- Measured with the real TunStack and FastRelayCore in three Linux network namespaces (tablet, phone, server) with a link emulator between them:
  Wi-Fi 42 Mbit/s, mobile 60 Mbit/s. MB/s on the phone itself / tablet on a plain uncapped hotspot / tablet on Fast Wi-Fi:

  | round trip | one ordinary download | old Telegram, file < 10 MB | old Telegram, bigger file | new Telegram |
  | :- | :- | :- | :- | :- |
  | 60 ms | 6.9 / 4.8 / 4.9 | 1.9 / 1.8 / 1.7 | 6.3 / 4.8 / 4.8 | 6.9 / 4.9 / 4.9 |
  | 150 ms | 6.2 / 4.6 / 4.5 | 0.8 / 0.8 / 0.8 | 2.9 / 2.7 / 2.7 | 6.4 / 4.4 / 4.6 |
  | 150 ms, 0.05 % loss | 1.4 / 1.1 / 1.9 | 0.7 / 0.8 / 0.8 | 2.3 / 2.0 / 2.4 | 5.4 / 2.6 / 3.7 |

  With a poor 2.4 GHz link (40 ms of silence every 100 ms, some loss) Fast Wi-Fi was as fast as the plain hotspot or faster in every pattern.
  The engine had 0 go-backs, 0 timeouts and 0 zero windows, also with a slow app. It adds about 2 ms to a round trip.
- So the engine and the relay are not what holds Telegram back. The cause was an older Telegram on the tablet (confirmed by the update,
  see the top; the old version number was not given). The measurements themselves were not run on the devices.

## If it comes back
1. Compare the version at the bottom of Telegram's Settings on both devices (13.0.2 or newer is wanted on the tablet).
2. If both are new: was the Fast Wi-Fi card on Home "on" during the download? Paused or off means the plain hotspot with the carrier's cap, for every app.
3. If it was on: the real Wi-Fi round trip and the tablet's CPU are what the emulator could not show.
Do not raise DOWN_MAX, UP_MAX or BUF for this: the windows are not what limits it.

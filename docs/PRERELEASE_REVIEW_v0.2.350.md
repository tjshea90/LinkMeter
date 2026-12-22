# Pre-release review, round 67 (speed profile without a restart: `SpeedUp`, `SpeedRules`, `gradle/speed-profile.gradle`)

Guards the first release after v0.2.345 (expected v0.2.350). One fresh-context reviewer read the full diff (`git diff ef36933 e599b6c`; ef36933 = v0.2.345 + documents), Android 10's own
sources for the compile, and the emulator logs. **No High, no Medium, five Low; nothing found can stop a service or break an update.** What was changed afterwards is small and listed here.

| | Severity | Finding | What was done |
| :- | :- | :- | :- |
| 1 | Low | The Gradle script said the release workflow checks the finished APK; LinkMeter's workflow has no such step | Comment corrected. The release's APK is checked by hand: `java tools/SpeedProfile.java check APK`. (A step in the workflow would touch `.github/`: only with the user's yes) |
| 2 | Low (wording) | On the tablet the process never ends while file sharing, Fast Wi-Fi, the floating phone or the headset mic is on, so the machine code is used only after the tablet's next restart | Said so in `SpeedUp`, `HANDOFF.md` and to the user. No code: ending the process is what must not be done |
| 3 | Low | "When anything fails the app runs as before" is not quite true: a compile that breaks off (full disk) costs a slower start until the next try or the nightly job | Comment corrected; `SpeedUp` does not start a compile with less than 100 MB free, as Android's nightly job |
| 4 | Low | A correction in `tools/SpeedProfile.java` alone would never be released (the release step looks at `app/`, `gradle/` and the build files) | Note at the head of `gradle/speed-profile.gradle` |
| 5 | Low (comment) | Android refuses the request from an app since version 12, not 14 | Comment corrected; the code stops at Android 11 anyway |

**Checked and found right by the reviewer:** nothing of ours runs before the services are back; Android 10 does not end, freeze or notify an app it compiles, and makes new files instead of changing the ones in use;
the guard against two calls, a process killed at any point, a power cut, a hanging `cmd`; at most three tries per install; no wake lock, no broadcast held; on Android 17 only the version check runs; the profile files, read
with a second reader; no protocol change, so old and new versions mix.

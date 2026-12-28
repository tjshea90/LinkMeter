# Round 74 (2026-12-28): wrong start errors, app switching, pause an app

THE USER SAID (2026-12-28 21:26Z): "For Linkmeter app, it works well, but a lot of time I get errors when screen or app sharing first starts, such as an error that the touch doesn't work or that app is already started, but the apps open and work fine anyway, so it d send the error is wrong. Also when I try to switch between apps, linkmeter thinks a different app is open on screen than the app which is actually open, which makes me not able to actually switch apps. Finally, I need a way to keep the app open at certain screens and waiting temporarily even if I switch tabs on my tablet. For example, if I open an app which needs email verification code, then switch tabs on my tablet to check the outlook email app for the verification, then go back to linkmeter, the app has closed and I can't enter my verification code. Figure out a way I can temporarily pause apps on screen exactly as they are for this reason, but it must have safeguards that it automatically closes after some time so that it doesn't waste the phone or tablet battery if I forget to close the app"

Branch: claude/runapp-pause-r74 from main = e4c2aae (v0.2.365 + docs).
Real devices: tablet Android 10 Go 2 GB (MT8168, armv7); phone Galaxy A15 SM-S156V, Android 17, One UI 9.
Sandbox: dl.google.com 403 (no Google Maven), no /dev/kvm; Maven Central works. Previews without Gradle: /mnt/project-files/linkmeter/local-preview/.

## Done
- (start) branch made, no other branch has unmerged LinkMeter work newer than main.

## In the middle of
- reading AppStream, AppSession, Screen, ScreenTab, ShellMain to find the causes.

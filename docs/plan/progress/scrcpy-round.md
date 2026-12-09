# scrcpy round (2026-12-09)
User asked: clone scrcpy (done: /home/user/genymobile/scrcpy, shallow), adopt best techniques into screen sharing AND app sharing, and
make the regular phone screen shareable with the phone screen off.
## Findings so far (read from scrcpy server code)
- DisplayControl (Android 14+): class loader via com.android.internal.os.ClassLoaderFactory (NOT android.app.), classpath = env SYSTEMSERVERCLASSPATH, then Runtime.loadLibrary0(dc,"android_servers"). MY PanelPower used wrong class+path -> FIX.
- setDisplayPower: all physical displays (getPhysicalDisplayIds/Token via SurfaceControl, or DisplayControl on 14+ when SurfaceControl lacks it); Honor Android14 workaround -> builtin display only; do NOT use Android15 requestDisplayPower (broken).
- CleanUp: separate setsid app_process watchdog reads stdin pipe; on EOF restores display power -> adopt as long-lived panel helper (stdin EOF => panel on).
- Encoder format: color range limited, KEY_PRIORITY 0, latency 1, max-fps-to-encoder, I_FRAME 10s, repeat-previous-frame-after 100ms, Looper.prepare in encoder thread (Meizu), alignment from codec caps, downsize retry (2560,1920,1600,1280,1024,800), reset on display rotation/size change (DisplayMonitor), virtualDisplay.setSurface on reset (app survives).
- New display flags add PRESENTATION and TOUCH_FEEDBACK_DISABLED(1<<13); setDisplayImePolicy; startApp via ActivityOptions.setLaunchDisplayId.
- Workarounds: fillConfigurationController (Samsung, Android12+), fillAppInfo (not ONYX), fillAppContext.
- Mirror also has SurfaceControl.createDisplay fallback; keepActive userActivity thread; powerOn on start.
## Plan
1 fix PanelPower per scrcpy + watchdog 2 panel off also for regular mirror (query panel=1 on non-app video, wake lock) 3 encoder adopt flags/looper/color range/repeat/rotation reset 4 app display flags+IME 5 tests+docs+checkpoint

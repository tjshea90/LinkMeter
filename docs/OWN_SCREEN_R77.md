# Round 77: Polymarket, ProphetX and Kalshi stay on the phone's own screen, as Novig does

THE USER SAID (Tj, 2027-01-01 22:42Z), word for word:

> For linkmeter app, I just want a couple small changes. Be careful not to affect the rest of the code except these changes. Be careful not to break or slow anything down in the app. You may do a lighter testing than normal when finished because this is a small job:
> 1) for polymarket and prophetx and kalshi apps On the phone , whether I open them using the run app feature or on the screen sharing in linkmeter, always open and use them on the phone's own screen just like novig app already does. Open them in such a way that the phone thinks only the phone itself is using these apps, with no screen sharing connection. The reason for this is not to circumvent any rules or policy, it is just so that I can use my own accounts on these apps without getting them accidentally blocked. Novig already mostly does this in linkmeter. No matter which way I open any of these apps, open them on the phone screen only with as much running only on the phone as possible and the least amount of tricks or cloning or advanced screen sharing methods that may trigger a wrongful alert to the app. The apps should basically be used as much on the phone side as possible, with only my touch control going through linkmeter. This may require the phone screen to stay on but dimmed while using these apps

LIMIT FOR THIS ROUND: the plain way that exists for Novig, nothing else. Nothing is added that hides, fakes or blocks what an app can read about the phone
(screen sharing, remote touch, location, developer switches, Shizuku). Small change; no other improvements; faults seen nearby are named, not fixed.

## What was there (v0.2.373, read in the code)
- Run app: an app whose name or package holds a word of the tablet's list (`ScreenPrefs.realScreenWords`, default "novig") is opened with `/screen/video?launch=`:
  on the phone's own screen, picture by Android's `screenrecord`, no display of LinkMeter's on the phone. Every other app gets a display of its own.
- Screen tab (screen sharing): with the built-in engine (the default) the phone makes a mirror display ("LinkMeter") and an encoder. An app opened by hand there,
  Novig too, runs beside that display. Only the `screenrecord` engine and the pictures mode make none. So for the screen sharing Novig did NOT have it yet.

## The apps (names read on 2027-01-01)
| App | Android package | Name in the store | Read at |
|---|---|---|---|
| Novig | us.novig.app | Novig: Prediction Market | appgoblin.info |
| Polymarket | com.polymarket.android | Polymarket | appbrain.com, appgoblin.info |
| ProphetX | com.prophetxsweepstake | ProphetX Prediction Market | appgoblin.info, appbrain.com |
| Kalshi | com.kalshi.mobile | Kalshi: Trade Sports & Events | similarweb.com |
The words are `novig`, `polymarket`, `prophetx`, `kalshi`: each is in the package itself. "prophetx", not "prophet" (other apps are called Prophet).

## Design
1. The four words are always on the tablet's list, whatever was saved there before (`RealScreenRules.withDefault`, used by `ScreenPrefs.realScreenWords`): the
   user's own words stay behind them. The phone's own check (`Screen.launchRefusal`) uses the same default list.
2. Screen tab with the built-in engine: the phone's helper (`ScreenEncoder`, mirror only) watches which app is in front on the phone's own screen (`FrontWatch`:
   Android tells it when the apps in front change; no clock, no question while nothing changes). When one of the listed apps comes to the front it lets the
   mirror display go at once and ends; found in front at the start, the display is never made. The tablet asks again by itself and gets the `screenrecord`
   picture, as for Novig in Run app. While that runs, a small helper watches the same way and, half a minute after the last listed app has left the front, ends
   the video, and the next one is the usual engine again.
   Half a minute (`FrontWatch.GONE_MS`), not a few seconds: a code fetched from the mail app is no leaving, and no display comes and goes around it.
3. An app that waits for the tablet on a display of its own (`HeldApp`) is closed then, as it is when Novig is opened from Run app.
4. The phone's panel, when Run app or the experimental panel option left it off, is switched on for such an app (`AppDark.restore`).
5. Run app opens such an app as its icon does (`Menus.openOnScreen`: MAIN + LAUNCHER, as `openOnDisplay` since round 44), so one that is open already comes
   forward as it was and does not get a second first screen on top.

## State
Released as v0.2.376 on 2027-01-02, 00:07Z. What was tested and what was not: HANDOFF.md, entry of round 77. Review: `docs/PRERELEASE_REVIEW_v0.2.376.md`.
Not covered, older than this round: a link tapped inside another app of Run app can open one of the four on that app's display.

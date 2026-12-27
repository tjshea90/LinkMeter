# Before the release of v0.2.364: the Instrument look (round 73)

The user's order (2026-12-27): "build the instrument look for linkmeter. This should be a skin ONLY. It should not change or affect any features or code dealing with
features or functions of the app. [...] If it cannot be done without affecting the features and performance of the app is it is now, then do not build it. The gui update
must include all the features already in the app, and not change any functionality or break or slow anything in the app down. This update must be cosmetic only."

Compared with: the released v0.2.362. How: `tools/lookcheck/README.md`.

## Is it only the look?

- **Screens.** Every picture the preview tests draw (614 screens and states of the tablet, the phone and the floating cards, about 55,000 views), old against new: the same
  views, words, order, enabled or not, pressable or not, and the same own values. The only difference: one screen that shows measured milliseconds. The one new view is the
  ring on Home (`HotspotDial`); the three meters of Home stand side by side instead of one above the other. No button became smaller to hit, no text is cut off more.
- **Code.** 940 compiled classes in both versions. With the new colour numbers put into the old source, 897 are byte for byte the same. In the others only methods that build or
  draw views differ (the list: `tools/lookcheck/bytecode.py`). No request, timer, thread, listener, saved setting, permission or manifest entry changed (the manifest names the
  app's own theme, which only gives colours to the Android theme it had).
- **Tests.** Type-check, the offline tests (122 sections) and all 344 preview tests: the same known failures as v0.2.362 and no other (typingFieldAllowsGlide,
  typingFieldFollowsAnyKeyboard, theTextsButtonCountsNewTexts; homeAsksInOneChain and WarpPreviewTest.overBluetoothTheAnswerIsTheResult only when many run side by side, in both versions: the second,
  run nine at once, failed 3 of 9 on v0.2.362 and 0 of 9 on the look). The WARP one passed in the last run, on the final code (340 of 344). Two checks were adapted:
  the preview check "which choice is on" looks for white instead of dark on blue, and `test_theme_switch.py` follows the app's theme to the Android theme it is made from (stricter
  than before).

## Is it as quick and as light?

Simulated devices on GitHub (3 tablets with Android 10, 2 GB, low-memory mode; 3 phones with Android 17), each in the order old, new, new, old; branch
`claude/instrument-look-r73-check`, run 52116545309 on the final code (7b82189; only the dot below changed after it). Middle values, lowest and highest in brackets:

| | v0.2.362 | the look |
| :- | :- | :- |
| Tablet: a walk through all nine screens with scrolling, processor time | 9.8 s (8.3 to 14.6) | 8.8 s (7.5 to 11.2) |
| Tablet: the same, frames that took too long, of about 1540 | 671 (186 to 1191) | 244 (2 to 852) |
| Tablet: the same, 95 of 100 frames within | 21 ms (18 to 30) | 19 ms (10 to 25) |
| Tablet: memory after the walk | 42.7 MB (36.7 to 44.3) | 42.2 MB (39.8 to 43.5) |
| Tablet: Home left alone for 45 s | 9 frames, 125 ms | 9 frames, 105 ms |
| Phone: a walk with scrolling, processor time | 1.48 s (1.32 to 1.65) | 1.21 s (1.04 to 1.41) |
| Phone: the same, frames that took too long, of about 200 | 21 (10 to 46) | 13 (11 to 35) |
| Phone: memory after the walk | 29.9 MB | 29.6 MB |
| Phone: Home left alone for 45 s | 22 frames, 195 ms | 22 frames, 150 ms |
| Tablet and phone: behind another app, and with the screen dark, 40 s each | 0 to 10 ms | 0 to 10 ms |
| Crashes, warnings in the log | 0 | 0 |

An earlier run (52111253433, before the review's fixes) said the same: tablets 14.3 s before and 11.2 s with the look, phones 1.6 s and 1.35 s.
It is lighter because outlines and lines cover far less of the screen than the filled boxes did.

START, measured on its own because the table above could not settle it. First answer (run 52120304504, 12 starts a turn, 6 turns each): phones 850 ms before, 745 with the look; tablets
SLOWER with the look: 541 to 588, 793 to 823, 645 to 655 ms. Cause (run 52122301295, seven versions in turn on four tablets, with Android's own times of the first frame): not the
layout (the same), but the drawing of the first picture. Android 10 needs one small graphics program for every kind of shape, and a real circle, the little dot in front of
"Hotspot" at the top, was a kind the old look did not use: about 20 ms. FIXED: the dot is a rounded square whose corners are a hair short of round (`Look.Dot`); it looks the same.
Middle of the four tablets in that run: 0.2.362 775 ms, the look with the circle 790, with the new dot 770. The fixed version old against new again: run 52125897586, 14 turns of 12 starts
on each of four tablets and four phones:

| Cold start to the first picture | v0.2.362 | the look |
| :- | :- | :- |
| Tablets | 671, 554, 540, 949 ms | 669, 547, 541, 937 ms: the same or a little faster |
| Tablets, processor time of the start | 765, 635, 622, 1038 ms | 737, 602, 613, 1007 ms |
| Phones (three; the fourth was still running) | 1062, 992, 741 ms | 980, 911, 692 ms: about 8% faster |

App-lab's six ordinary runs (starts, breaks, old settings kept, both roles, three sets of settings) on the final code: all green, no crash. Pictures of every tab on the simulated
tablet and phone were looked at (folder `shots/` on the check branch): everything as in the previews, the thin letters of the big numbers are there on plain Android 10 too.

## The review (one reviewer with a fresh context, the diff, the repo and the user's order)

"Is this change cosmetic only? Yes." 0 High, 2 Medium, 6 Low. All are real (checked in the code) and fixed:

1. Medium: Screen tab > Options > "Text size in apps": the chosen default lost the line under it (the row aligned baselines and cut the two-line choice off). FIXED: choices in a row are as tall as the tallest (`Ui.weightTall`).
2. Medium: Activity Log window: hard to see which device is shown, its blue is white now. FIXED: shown as a choice with the line under it.
3. Low: fields in dialogs, the drawer's search field and chips and the information box had almost no visible edge. FIXED: outlined; a pressed chip is lighter.
4. Low: the press on dark round buttons was weaker than before. FIXED: dark ones get light, coloured and white ones get dark.
5. Low: screen readers got card headings in capitals. FIXED: they get the words as written.
6. Low: the ring could say "Off" and "tablet connected" with Fast Wi-Fi's own network. FIXED: "reached over Wi-Fi".
7. Low: the Calls tab's notice stood left of the title. FIXED.
8. Low: the ring's small words touched the ticks from text size 1.3. FIXED.

Also taken from its notes: outlines a little brighter (3.4:1 on the background), a smaller ring when the tablet is held sideways, and (own finding while looking at the pictures again) chosen lines in Files and Texts stand out more.

## Not checked

The real tablet and phone. Samsung's own switches and questions on Android 17 may keep some of Samsung's shapes. Whether the tablet's Android has the thin letters the big numbers use: without them it shows the regular weight.

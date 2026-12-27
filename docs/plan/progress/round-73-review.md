# Review of round 73 (Instrument look), running notes
Started 2026-12-27. Diff: 9d972e0..b2ea481 (app part saved as app.diff here).

## Hypotheses to check (not findings yet)
- H1 Look.dress(sw) is called after setChecked(on): new StateListDrawables get no state until the next refreshDrawableState (window focus...). An ON switch built while the window has focus may look disabled/off.
- H2 PressFeedback: 0x59000000 over the new, darker CARD_HI: hardly visible press on dark round IconButtons.
- H3 Ui.Choice: padding no longer reset to 3dp by InsetDrawable (underline has no padding): long choices may wrap/cut.
- H4 headings: setAllCaps -> accessibility text becomes capitals (mTransformed).
- H5 MeterView requestLayout when rows 2<->3 change; small paint size fixed at construction (fontScale config change?).
- H6 Home ring 204dp pushes "Turn the hotspot on" below the fold in landscape.
- H7 notifications/tiles that use Ui.ACCENT/GREEN etc.
- H8 selected == current row same colour in Texts (wide).
- H9 ListView divider in Texts.

## Checked and refuted
- H1 REFUTED: View.dispatchAttachedToWindow marks the drawable state dirty and evaluates it, so a new Switch gets its look when attached, also in a window that already has the focus (own test R73StateTest).
- H3 REFUTED for every previewed screen: no Button changed its height between old and new (own comparison grow.py over 613 screens); choices keep 12 dp padding now instead of 3 dp but nothing wraps.
- H6 CHECKED: landscape 973x523 px (565 dp minus status 24 and nav 48): "Turn the hotspot on" fully visible (392..443 px, content ends at 461); portrait 413..464 of 896. OK. (R73ShapesTest, pictures w/out/r73-land-*.png)
- View-tree comparison re-run by me: 613 screens in both, 612 identical, 1 differs only by ms timings; nothing smaller to hit.
- H4 CONFIRMED (Low): heading() setAllCaps(true): the accessibility node text is "INTERNET FOR THIS TABLET" now, was "Internet for this tablet" (R73SpokenTest). Spoken/automation text changed; fix: setContentDescription(s) in heading().
- H2 CONFIRMED but small (Low): PressFeedback 0x59000000 over CARD_HI: surface contrast rest/pressed 1.23 -> 1.11 on Mute/Headset/Phone screen/Message/volume +-/Text (R73PressTest, p/press.png). Icon dims in both. Fix: light tint (Ui.PRESS) when the button's background is dark.
- F1 CONFIRMED (Medium/Low): ActivityLogView.java:211-212 (not changed by the round): "This device | The other device" was blue text = chosen. Now ACCENT is plain white: the chosen one looks like any ordinary outlined button (same as "Close" beside it) and only the other one is greyer. Picture p/log.png. Fix: Ui.paintChoice(thisBtn, !other); Ui.paintChoice(otherBtn, other).
- Screen tab / Run app side panel buttons with a mode on: clear (tile 1.60:1 against 1.31:1 before), picture p/bars.png.
- F2 CONFIRMED (Medium): Options panel of the Screen tab, "Text size in apps": the chosen "As on this tablet" (the default) has NO underline, all the unchosen ones have one. AdvancedPanel.choice() row is baseline-aligned; the two-line label is pushed down and its bottom (with the line) is cut off by the row. Real tablet shape (600 px, 170 dpi, text 1.2). Picture p/opt-choice.png (old: tile clearly lighter). Fix: row.setBaselineAligned(false) in choice().
- F3 CONFIRMED (Low): AppDrawer (drawer of the phone's apps): search field, chips, "Close all" have CARD (#101214) on Look.FLOAT: 1.04:1 (old 1.13:1 over black): shapes practically gone. Picture p/drawer.png. Fix: CARD_HI or an outline (Look.outlined(..UNLIT)) there. Same: AdvancedPanel Information box CARD on 0xF2101214.
- PIN pad, options panel otherwise fine (p/pin.png, p/opt1..3.png).
- Contrast (contrast.py): all text >= 5:1; DIM on CARD_HI 6.44 (comment says 6:1: true). Button edge EDGE on BG 2.82:1 (below 3:1, but text identifies the button; the old filled button had 1.24:1 to its card). White on CALL_GREEN 3.52, on END_RED 4.25.
- F4 (Low, looks): Calls tab notice (card() has no side padding now, the tab's own margin is only 12 dp): headline and text start left of the title "Calls" and 12 px from the edge; everywhere else 22 dp. p/ca.png
- F5 (Low, words of the new ring): Fast Wi-Fi with "Its own Wi-Fi": hs=false and reached over Wi-Fi: ring says "HOTSPOT / Off / tablet connected" (HomeTab.paintDial, picture fast-direct-joining). Contradicts itself.
- Looked at so far (pairs old/new): Home all states, Speed, Signal (8), Phone tab (20), Settings (8), Calls (24), Texts (25), floating phone (14), Fast Wi-Fi (12), phone app (12), dialogs (6). No unreadable text found in them.
- Tests changed: test_theme_switch.py stricter than before (follows the app style to Android's dark theme, all parents checked); AndroidSaverPreviewTest.selected(): == FG, unchosen are DIM: as strict.
- WarpPreviewTest failed once in the 11-in-parallel run (r73.log); run alone by me 3 x: 6 of 6 pass. Not a regression.
- Files tab with selected files (list, grid): own pictures p/files.png: chosen rows, ticks, side switch readable. Clean.
- Offline tests (tools/test.sh in a copy): all pass. Type-check OK. PreviewTest#homeAsksInOneChain passes alone in both versions.
- Android's themes: Theme.DeviceDefault.NoActionBar's alertDialogTheme already is Theme.DeviceDefault.Dialog.Alert on 10 and 14, so LookDialog changes colours/corner only.
- Colour comparisons as logic: only PressFeedback (getCurrentTextColor()==ON_ACCENT) and Ui.paintChip (GREY/DIM): fine.
- F1/F2 fixes tried in a copy (copy/fix): both work (p/opt-fix.png, p/log-fix.png). MeterView: 6 StaticLayouts at opening Home (3 of them 1 px wide, from the baseline-aligned row measuring children unspecified first), 0 at later looks. Negligible.
- Speed gauge with 84 and 1312 Mbps, text 1.2 and 1.3: fine (p/speedrun.png).
- Switch: AOSP 10 and 14 have no splitTrack; drawn whole (p/swz.png). Samsung's own Switch style not checkable; sw.setSplitTrack(false) in Look.dress would be a safe extra line (could-not-check list).
- F6 (Low/Medium, group with F3): text fields inside dialogs: CARD_HI #1C1F21 on the new dialog background #17191B = 1.06:1 (phone, Android 14's #1A1B20: 1.04), was 1.34 (tablet) and 1.28 (phone). ContactDialog.java:40, ActivityLogCard.java:401. p/contact.png: "Name" (editable) and "Number" (fixed) hardly differ. Fix: Look.outlined(c, Ui.CARD_HI, Look.EDGE, r).
- Dialogs drawn by me (sort, rename, attach, keyboard test, make a password): readable (p/dlgs.png, p/dlgk.png).
- F7 (Low, not at the user's text size 1.2): HotspotDial: `room` 160 dp is wider than the space between the ticks at the lower line (156 dp): from text size 1.3 "reached over Bluetooth"/"phone in airplane mode" touch the ticks (at 1.2: 146 of 156 dp, fine). Fix: room = getHeight() - dp(56).
- Meters at 1.3 with the longest words: fine (p/font.png).

## Last checks (after the context was compacted)
- Popup menu of Files (R73PopupTest, p/popup.png): same grey box and white words as in v0.2.362, readable. Clean.
- Windows of their own (Dialog, AppStream, AttachPreview, drawer): PressFeedback never worked there, old and new alike; the drawer's own pressed colour (AppDrawer.java:425) belongs to F3.
- White accent and Android's own widgets: no picker, no SectionIndexer (so no letter bubble), links keep their underline (TextThread.java:1772). Clean.
- Look/Ui/new views: no shared static drawable, only typefaces; nothing above API 29. Clean.
- Ring: guarded (fHotspot/banner null), getters without side effects, not for screen readers. Clean.
- Home's first screen (R73FoldTest): portrait 600x973: every button seen before without scrolling is still seen, Home 51 px shorter, Switches row 47 px higher. Landscape with a card under the ring: "Hotspot | Fast Wi-Fi" 526..577 of 538 px: needs a short scroll now (note only).
- Outline EDGE #555A5C: 2.82 on BG, 2.68 on CARD, 2.5 on dialogs. #62676A gives 3.44 / 3.28 / 3.08-3.00 (Look.java:26, one number). Note N1.
READY: hand back.
- CALL_GREEN / END_RED carry icons (3.52 and 4.25, over the 3:1 for icons); checked InCallView.endButton and DialPad for words on them.
FINAL ORDER for the report: 1 choice() row (Medium), 2 Activity Log device choice (Medium), 3 fields and chips (Low), 4 press tint (Low), 5 capitals for screen readers (Low), 6 ring "Off / tablet connected" (Low), 7 Calls notice margin (Low), 8 ring text at 1.3+ (Low). Notes: EDGE, landscape, MeterView.
- Correction: the big in-call buttons (InCallView.java:158-161, label 18 sp bold) DO have words: white on red 4.25 (before 4.41), on green 3.52 (before 3.41). At text size 1.2 that is large bold text (needs 3:1): passes. Note only.

# Three directions for a new look (round 72, 2026-12-27): pictures only, nothing of this is in the app

The owner asked for a look "polished like an expensive app and not like a generic ai built app", still snappy, and wants to pick from pictures BEFORE
anything is built. So: **build none of these until the owner has picked one.**

| | Direction | What sets it apart | Class |
|---|---|---|---|
| 1 | Instrument | black, white type, hairlines instead of cards, one ring of fine ticks that shows the hotspot's state; colour only for "live" (jade) and "waiting" (amber) | `DesignLine` |
| 2 | Paper | warm white, dark ink, the state said in one large serif sentence, one deep green | `DesignPaper` |
| 3 | Console | large keys, a key that is on is lit whole (orange for the hotspot, cream for the rest); all of Home on one screen without scrolling | `DesignConsole` |

- Drawn with Android's own views and flat shapes at the tablet's real size and text size (600x973, 170 dpi, text 1.2): no shadow, blur, gradient, picture or
  library, so none costs speed or memory that the present look does not cost. The colours and sizes are in the classes (contrast of text checked: 4.9:1 or better).
- To check when one is built: the tablet's Android 10 Go may lack the light and the serif typefaces (it then shows Roboto regular). 1 and 2 would carry their
  own small font file in that case (Roboto Light, Noto Serif: free licences; a font is not a library, but say it to the owner).
- The pictures the owner got: project folder `linkmeter/designs/`. To draw them again: copy these files into the preview project's test folder
  (`tools/uipreview/app/src/test/java/com/tj/linkmeter/`) and run `DesignSheet` like the other previews.
- What every direction has in common, for the building: one hotspot button with three states (Turn on, Stop while it is starting, Turn off), WARP and Fast Wi-Fi as switches
  right under it, explanations cut to one short line each (the long ones move behind an "About this" line), numbers and states bigger than their names.

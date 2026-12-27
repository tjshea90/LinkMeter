# Did only the look change? (round 73)

Three checks for a change that may touch nothing but the look. "Old" is the last release's source, "new" the branch.

1. **Every screen says and offers the same.** `Dump.java` writes one line for every view of a screen: its class, whether it is visible, enabled, clickable, its
   words, its spoken words, its own fields, its size in dp. Copy it next to the preview tests (`tools/uipreview/app/src/test/java/com/tj/linkmeter/`, in a copy,
   not in the repo) and call `Dump.tree(v, name)` right after each `v.draw(...)` in `PreviewTest`, `FloatingPreviewTest`, `FloatingExtrasPreviewTest` and
   `VolumePreviewTest`. Run the previews of both versions, then `compare.py OLD/trees NEW/trees`: anything said, offered, ordered or enabled differently is
   listed, and every button that became smaller than 48 dp and every text that is cut off more.
2. **No code that works was touched.** Compile both with `javac -g:none`; `bytecode.py OLDCLASSES NEWCLASSES` lists every method whose instructions differ. Colours are
   compiled into every class that uses them, so first give a copy of the old source the new numbers in `Ui.java`: what is still listed was changed by hand.
3. **As quick and as light.** On simulated devices, old and new in the order A B B A: `check/look_speed.py` on the branch `claude/instrument-look-r73-check`.

Result for the Instrument look: `docs/PRERELEASE_REVIEW_v0.2.364.md`.

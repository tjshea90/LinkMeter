# Pre-release review of v0.2.314 (round 50: shared copy and paste)

One fresh-context reviewer (CLAUDE.md), given only the diff since v0.2.312 (66f9bd4), the repository and Tj's ask: "For linkmeter app,
make a way for me to share copy and paste between phone and tablet, for example, i want to copy a link from the run app feature which is
showing me the phone screen, but paste it into the tablet". It traced both directions end to end and the old/new version mixes (X-Caps
`clip`). Verdict: design sound, nothing breaks touch input, keyboard lines, Run app, the Screen tab or older/newer pairs; no High.
Every finding was checked in the code before any change ("Do not assume correctness").

| Id | Severity | Finding | Checked | What was done |
|----|----------|---------|---------|---------------|
| R1 | Medium | `ClipRules.shouldSend` refused a text equal to the last shared one before looking at the copy's time, so the same link copied again on the tablet days later (after other phone copies the tablet never saw) was silently never sent. | True (ClipRules.java, the `lastShared` test came first). | With a copy time the time alone decides; the text decides only when Android gives no time. The echo of a phone copy is still stopped because taking it moves `clipSeenTs` past the tablet's own set. Test case added. |
| R2 | Medium (privacy) | A phone copy marked sensitive (password, code) still went to the tablet in full on the automatic fetch, which then only discarded it; the doc said it never left by itself. | True (`Screen.clip` sent `k.text` for kind `s`). | The phone leaves the text out of a non-`fresh` answer for kind `s`; the tablet sees only the kind and says to use the button. The button (`?fresh=1`) still brings it. |
| R3 | Medium (a guess) | `ShellClip.args` could not fill a maker's extra `boolean`/`long` parameter, so a ROM with only such a shape would have no clipboard at all. | Plausible, not checkable without the A15. | Plain AOSP shapes are still preferred; a shape with a boolean (false) or long (0) more is used only when there is none. The error now lists the phone's own `*PrimaryClip` shapes, so a failure can be read from the button's message. |
| R4 | Low | A saved `clipSeenTs` ahead of the clock (tablet clock jumped back) would stop automatic sending until the clock passed it. | True. | Clamped to now when more than 60 s ahead. |
| R5 | Low | The helper kept reading every phone copy after the last listening touch line closed (Android's "pasted" message, text kept for nobody). | True. | New helper line `c u` when the last listener goes; the helper stops reading changes until the next `c w`. Doc corrected. |
| R6 | Low | Helper answers carry no request number (a late CLIPSET after a 4 s timeout could answer the next POST; a watch line during `c g` is taken as its answer). | True. | Not changed: one request at a time (`CLIP_REQ`), a late answer can only report a set that did happen or cause one extra fetch; no text is lost or misrouted. |
| R7 | Low | Echo race: a report in progress clears `lastSet`, so the tablet's own set can come back as one extra notice. | True. | Not changed: costs one GET; `shouldTake` stops it (the tablet has that text), no loop. |
| R8 | Low | Tablet waited 10 s, the phone may need its helper start (10 s) plus the 4 s read. | True. | Tablet waits 16 s for `/screen/clip`. |
| R9 | Low | An older phone (404) or Screen control off (403) may cut the upload of a long text, giving a socket error. | True. | The error now adds "the phone's LinkMeter may be older, or its Screen control is off". |
| R10 | Low (docs) | The doc claimed the phone's message shows on the tablet in Run app, and the R2 claim. | True. | `docs/CLIPBOARD.md` corrected. |

Not defects (reviewer's notes): a tablet copy from a password manager has no sensitive mark on Android 10, so its first 40 characters show
in the "Copied to the phone" message (now said in the doc); the Run app panel has up to 14 buttons and shrinks them to fit.

Checks after the fixes: the whole app compiles with javac against Robolectric's android-all 14 and the Shizuku 13.1.5 jars (Gradle cannot
reach dl.google.com here; the pipeline build is the real one, and the pre-fix step built green as run 313); `tools/test.sh` exit 0
(`ClipRulesTest` 114 checks). Not run on a device.

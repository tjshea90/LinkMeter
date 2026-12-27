# Round 73: the Instrument look, a skin only (Tj, 2026-12-27)

Limits (Tj's words): "skin ONLY ... should not change or affect any features or code dealing with features or functions ... If it cannot be done without affecting the features and performance of the app as it is now, then do not build it ... must include all the features already in the app, and not change any functionality or break or slow anything".

- 12:30Z start. main = 9d972e0, nobody else has pushed since v0.2.362. Compare version: tag v0.2.362 = 1d62996.
- The whole app draws through `Ui.java` (colours, cards, buttons, switches, choices, chips) plus about 25 small View classes that draw themselves. No layouts in XML, no pictures.
- 12:50Z DECISION: it can be done as a skin. Plan: (1) `Look.java` (new: hairline, underline, dot, pill, switch drawables, the three typefaces) and new tokens + pieces in `Ui.java`; (2) the self-drawing views (MeterView, SpeedView, BatteryIconView, VolumeBarView, BarButton, IconButton, PressFeedback, FileIcon); (3) hard colours in the other screens; (4) Home: the ring (`HotspotDial`, only draws what Home already knows, repainted only where Home repaints) and the three meters side by side; (5) theme accent for dialogs and fields. All words, order, listeners, requests, timers stay.
- Proof wanted before release: every preview test of v0.2.362 passes unchanged (except ones that check a colour); a dump of every screen's view tree (class, text, description, enabled, clickable, size) old against new; bytecode of all non-screen classes identical; speed/memory/battery old against new on the simulated tablet and phone.
- Baseline pictures of v0.2.362's screens: /home/claude/rob/wall/out (622).

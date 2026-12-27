# Round 73: the Instrument look, a skin only (Tj, 2026-12-27)

Limits (Tj's words): "skin ONLY ... should not change or affect any features or code dealing with features or functions ... If it cannot be done without affecting the features and performance of the app as it is now, then do not build it ... must include all the features already in the app, and not change any functionality or break or slow anything".

- 12:30Z start. main = 9d972e0, nobody else has pushed since v0.2.362. Compare version: tag v0.2.362 = 1d62996.
- The whole app draws through `Ui.java` (colours, cards, buttons, switches, choices, chips) plus about 25 small View classes that draw themselves. No layouts in XML, no pictures.

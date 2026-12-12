# LinkMeter Run app hub - merge of 5 plans (task thread, 2026-12-12)
- Repo tjshea90/LinkMeter. Latest release v0.2.275 (280415e, round 38). Branch claude/run-app-deck = plan doc only (746772b).
- My branch: claude/runapp-phone-hub (from 746772b). Clone /home/claude/linkmeter (shallow).
- Read all 5 docs (Claude Phone Deck plan, Mica Run Shell plan, Mica review F1-F15 of v0.2.274, Gemini Hub plan, Gemini review F1-F12).
- Bottom keyboard cause (my reading, unverified on device): KeyboardWatch popup is an ATTACHED panel window; on Android 10 an attached window whose parent is the IME target gets vf = mDock (no IME), so the watch likely never sees a keyboard on the tablet (API 29) and the pan uses a 40% guess, capped at the guess: a bottom-edge field ends under a keyboard taller than 40%. Dialog also has FLAG_FULLSCREEN, which makes adjustResize ignored.
- Fix plan: clear FLAG_FULLSCREEN (status bar hidden by SYSTEM_UI_FLAG_FULLSCREEN), SOFT_INPUT_ADJUST_RESIZE, read root insets systemWindowInsetBottom on API<30; bottom-zone rule pans the whole keyboard + gap; remember measured height.
- Next: write docs/RUN_APP_HUB_PLAN.md, then milestones.
- 18:50 keyboard fix + Enter fix (k 66 s = Shift+Enter) written, tests green. Tj added (via relay, their own words attached): Enter in screen share, sent texts counted as new, Novig full screen on tablet but stays on phone's own screen (no change to how Novig runs; phone-side wm size/density = ask Tj first).

# Round 33 (user report after v0.2.261: black apps, blur, file picker in a shown app)
- Black apps = FLAG_SECURE: no bypass built (decision, see HANDOFF).
- Blur (Screen tab, blocky, stays): BitrateGovernor.takeKeyframe + Screen.videoLog in the Probe. DONE, tested (28 checks, 4 mutants).
- Picker (phone app's own picker, choice ignored): cause not found by reading; Probe prints resumed activity per display. Needs a Probe from the user.
- [x] code [x] tests [x] build [x] HANDOFF/APP_REFERENCE  [x] closing checkpoint 9d41f8b: CI green, released as v0.2.262

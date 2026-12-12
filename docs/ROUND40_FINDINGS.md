# Round 40: the three v0.2.279 reviews, merged

Sources (all in this repo): **C** = `docs/REVIEW_v0.2.279.md` (Claude's review), **G** = `docs/review-inputs/v0.2.279/GEMINI_release_review.md`,
**M** = `docs/review-inputs/v0.2.279/MICA_audit.md`. Each item was checked against the code before it was fixed; "needs device" means
the code fix is in, but only the A15 + tablet can show the effect.

## Fixed in round 40

| Item | Sources | What was wrong (checked in code) | What round 40 does |
|---|---|---|---|
| H1 | C | Any ending video request reset the shared app display to 0, so the live Run app lost touch after a Wi-Fi drop; an old encoder could stay. | `APP_DISPLAY` is an `AtomicInteger` cleared only by compareAndSet of its own display; the newest app stream wins (`LiveApp`): the old one is ended and waited for (its settings restore too) before the new one opens anything. A head write that fails closes the new display. |
| Novig after a display app | G B3, M A3.1 | Switching to Novig started it while the 5 s restore of font, density, keyboard and animations was still pending. | `AppSession.restoreBeforeRealScreen` restores at once, before Novig opens. |
| M2 | C | A phone restart before Shizuku was ready left the changed settings: one try only. | `AppSession.recover` retries every 15 s for 5 minutes. |
| M5 / S1 | C, G S1 | About 7 extra shell commands per start and reconnect for the animations, 11-13 in all. | One read of every setting (`PhoneReadings`), one write-and-read-back call for animations, skipped when they are already ours (`MotionPlan.allOurs`). |
| Journal order, isolated restore | M A3.2, A3.3 | The originals were written down after the change; one failing restore step stopped the others. | Journal first, then write; each restore step runs on its own and reports. Restore accepts either mode's value as ours (mode-change race). |
| M4 / Shift+Enter | C M4, G B2, M A2 | The Run app's keyboard path dropped the Shift of the tablet's Enter, so chat boxes sent instead of new line. | `RemoteKeyboard.key(code, shifted)`; `RemoteField.enterShifted`: new line in a multi-line field, the field's action elsewhere. |
| Keyboard leftovers | G B6, G C2 | A restarted phone keyboard replayed an old "show"; late field info was not passed on; typing with no app display reached the phone's own screen. | `lastState` reset on destroy; re-sent on a changed field; no keyboard once the session ended; app touch line drops everything while no app display. |
| M3 / switch confirmed | C M3, M A1, C L5 | Home/Recents said "opened" even when Android brought the app up on the phone's own screen. No guard against two quick switches. | Phone reads where the app is (`DisplayTop`, up to 2 s) and answers an error when it is on the phone's screen or not there; tablet keeps the old app and drops stale answers (generation counter). Phone refuses Novig-type apps itself. Needs device. |
| B1 rotation keyboard | G B1 | The keyboard watch kept the upright height after turning sideways: a phantom keyboard. | Reset on a width change; the inset baseline resets on an orientation change. Needs device. |
| Recents list | G B4, M A9, C Q4 | Recent apps were listed twice in Home; a closed app stayed in Recents. | Listed once; Close app removes it. |
| App list speed | M A8, G S2 | Every Home opened re-read every app's name; every key in the search lowercased everything. | Phone keeps the list while the same apps are installed (10 min at most); the tablet works out the search keys once. |
| SMS cap | G B7, M A7 (part) | Past 2000 unread received texts, threads beyond the cap lost their unread mark. | Counts that hit the cap are not used: the database's own marks stay. |
| Sound button | G G1 | Always drawn muted. | Speaker with waves when on (lit), crossed out when off. |
| Touch line blip | M A11, C L4 | Home during a short reconnect force-stopped the app (old-phone fallback). | The tablet remembers the phone switches in place and waits for the line instead. |
| Held taps | M A4 (a, b, part of c) | No retry after a failed connect's pause; held lines cleared on a failure; held keys could land in the next app. | Retry when the pause ends; held lines survive one failure (still dropped after 2.5 s); cleared on a switch. |
| Edge hold | G B5 | Releasing a held edge touch sent every held move in one millisecond (a fling); held copies leaked on close. | Only the press and the newest held move are sent; cleaned on detach. |
| L1 | C | Switching to Novig: the old view's end ran after the new view's start. | New view posted after the old dismiss. |
| Q1-Q3 | C, G C3, M A12 | Javadocs above the wrong methods. | Moved. |

## Left for later, with the reason

| Item | Sources | Why not now |
|---|---|---|
| M1 Enter in screen share | C | Tj asked for Enter = new line. The real fix (read the phone's focused field type) needs the A15 to learn the `dumpsys input_method` format. The bar's Enter still sends a plain Enter. Owner choice if a toggle is wanted. |
| A4 (c) phone-side queue | M | Queuing touches on the phone while the display comes up changes the touch protocol; the start window is short. Next round with Route 1. |
| A7 badge arithmetic, L8 | M, C | Needs a tablet-side "seen" model change and a device to see the phone app's own badge. |
| A5 edge delay, G2 hub drawer, G3 flip, icon grid, L9 panel | M, G, C | GUI work (owner asked for a cool, light look): its own round after these fixes are confirmed on the device. |
| L2 / Route 1, L7 close all, A9 resident apps | C, M | The persistent session design (Route 1) is the real fix; deferred by the hub plan. |
| L3 lost first taps | C | Needs acks on the touch line (protocol change). |
| L6 decoder clock, G4 panning, P1/L10 popup watch, P3 | C, G | Battery and smoothness work that needs measuring on the tablet first. |
| P2 partial wake lock | G | Touches the settled battery rules: owner decision. |
| A6 keyboard insets, A10 Novig nits | M | Needs device to see what goes wrong. |
| Q5 split AppStream, Q6 | C | Refactor only; after the GUI round. |
| S3 pre-warm injector | G | Small gain, needs timing on the device. |

# Pre-release review, round 68 (code texts on Android 17: `OtpSmsRules`, `OtpSms`)

Guards the first release after v0.2.350 (expected v0.2.351). One fresh-context reviewer read the full diff (`git diff 65128ce 9b18a63`; 65128ce = v0.2.350), Android 17's compiled framework
and the source of its messages database, and ran the tests, a type-check against Android 14 and 17, 17 mutations of its own and a simulation of the order of events.
**No High, no Medium, three Low; no code change was needed.**

| | Severity | Finding | What was done |
| :- | :- | :- | :- |
| 1 | Low (docs) | Nothing said that this is not confirmed on the phone: whether Samsung's Android 17 holds these texts back at all is not known | Said so in `HANDOFF.md`, `docs/APP_REFERENCE.md`, `docs/SAFETY.md` and `docs/USER_GUIDE.md`, with the check for the user |
| 2 | Low (wording) | `docs/SAFETY.md`: after "Reset app preferences" the switch is set again only once LinkMeter on the phone has started again (one process looks until it knows, then never again) | Wording corrected. No code: that reset also takes back all-files access, and Android then ends LinkMeter by itself |
| 3 | Low | Rare orders in which the tablet is not told that the switch went on: (a) the floating phone's texting card as the very first use on a slow link (it asks for its list beside the first stamp; the same gap for ordinary new texts exists in v0.2.350), (b) the switch set by "Allow texts access" or Prepare phone while Texts is already open on the tablet and Shizuku was off when it was opened, (c) a phone that has not allowed contacts, where nothing is watched | Left as it is. It can happen once per phone, at the moment the switch goes on; the next text, or opening Texts again, ends it. A fix would be more code on a path that works |

**Answers with evidence (short):**
- **A phone that does not hold the texts back:** one command sets an unused switch, one more reading of the list. **That does not know the switch:** Android's answer is an error that counts as "none": no command, never asked again in
  this process; Prepare phone lists it as not needed. **That refuses it:** one command per start of the app, texts as in v0.2.350. **Shizuku ends in the middle:** tried again at a later visit, three times at most.
- **Work:** no timer, loop, wake lock or wait; nothing while Texts is not in use (the badge look `bg=1` and downloads never start it). Shizuku off for days: one short thread and one question to Android each time Texts wakes up.
- **Side effects of the switch on Android 17:** none found: no permission behind it, no service watches it (every `startWatchingMode` of the framework listed), nothing ends or restarts the app.
- **Reach:** every query of `SmsStore` on `content://sms` and on the conversations passes the check that the switch opens. In the simulation the Texts tab was never left on the old list (0 of 8,400 random orders).
- **v0.2.350:** nothing replaced; the one line changed on an existing path (`IDLE.begin`) only keeps its answer now.

**Not checked:** a device, an emulator, Samsung's own messages database. The R8 build is CI's.

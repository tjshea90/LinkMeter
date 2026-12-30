# Review before the release after v0.2.369 (round 76, the audit fix list F1-F42)

(The number is the pipeline's run number and is only known when it has run; this file guards the first release made from round 76.)

One separate reader that did not write the code read the FULL diff since v0.2.369 (`git diff bc41614 -- app tools`) with the code around it and
`docs/AUDIT_R76.md`, without the writer's reasoning, and ran the offline tests (130 runs, 0 failed). Result: **no High, no Medium, four Low**;
F1-F20 and F22-F42 in order, F21 incomplete in one case (L1). Each finding was read again in the code before anything was changed.

- **L1 REPAIRED** (`SmsStore.rawThreads`). Real: when the phone's conversations view cannot be read, the fallback's short list counted as "every
  conversation was seen", so an old conversation still opened empty, as in v0.2.369. "Seen all" is now only said when the view was read to its end.
- **L2 REPAIRED** (`SmsStore.header`). Real: with a conversation open that is not among the newest 300, every change of the phone's messages cost
  three scans (100, 300, all). Such a conversation is remembered while it stays that far down, and one scan of all answers all three looks. What is
  left (one longer scan per change, only while such an old conversation is open, only on a phone with more than 300) is the price of it opening at all.
  Tests: `SmsStoreListTest.anOldConversationOpensWithItsMessages`, `whatIsNotThereIsNotLookedForAgainAndAgain`.
- **L3 LEFT, with the reason** (`LeverLink.fiveGOff`, F29). An answer that says neither "5G is off" nor "5G is allowed" ends the comparison after four
  tries, where the audit's text says "treat it as today". Today means "take 5G as on and switch it on at the end", which is the fault F29 is about; and
  a phone whose network types cannot be read cannot be switched by `Actions.setNr` either, so there was nothing to compare.
- **L4 LEFT, no fault** (`FastVpn`, F10). Android's own always-on VPN setting cannot bring Fast Wi-Fi up while it is off in LinkMeter. The start
  command already ended the service in that case in v0.2.369; round 76 only asks again before the first attempt.

The reader found no change of layout or wording, except sentences for failures that used to end the app or be hidden (F1, F4, F13, F19, F28). Two
things behave differently on purpose: the texting card stays where it is being read when somebody else's text comes (F11), and the pictures view of
the phone's screen is black until its first new picture after coming back to it (F38).

Not verified by anyone, because it needs the two devices: real Wi-Fi Direct timing (F26, F27), Android 17's side of F16, F20 and F28, the panel
helper's end (F7), losing the sound output (F13), the time of a full scan on a phone with more than 300 conversations (F21), and every gain in
seconds, memory or battery (calculated in the audit, not measured).

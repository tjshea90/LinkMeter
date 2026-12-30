> **STATE OF THIS REVIEW (kept current by the third session, from 2026-12-29 23:25Z).** 369 is the number the next build-apk run would give the release; rename this file if the
> release gets another. "What was done about each finding" comes first; everything below the line "# Review of round 75" is the reviewer's report, word for word. Its paths under
> /home/claude/ were on a sandbox disk that is gone; what was kept of them is in `docs/plan/progress/r75-review/`.

# What was done about each finding
Each one was read in the code first, then shown by a test that fails on 29dc087's code, then repaired. "Before" below = that code.

- **R1 REPAIRED** (`FsPath.same`, `FsPath.isSameOrUnder`, `TransferEngine.doRoot`). Real: before, "cut in /trip, paste into /Trip, Replace" left 0 of 3 files with "Moved 3 files", and 22 of 600 random stories
  lost something. Now the engine takes two spellings for one folder: a cut does nothing ("skipped"), a copy makes "name (1)", a folder does not go into itself (the phone's own copy job, `DiskStore.copyTree`, says no as
  well, so an older tablet is covered too). Tests: `TransferEngineTest.otherSpellings` and `randomSpellings` (a stand-in for a storage that ignores capitals), `FilesCoreTest`.
- **O1 REPAIRED** (`TransferEngine.uniqueIn`). Real: before, "Keep both" of IMG_1.JPG beside img_1.jpg left only the new one. Capitals make no difference now, and for names with accents or other special letters the storage
  itself is asked. An ordinary name costs exactly as many questions as before (3, tested). Tests: `otherSpellings`.
- **R6 REPAIRED** (`TransferEngine.uniqueIn`). Real: before, 10,002 questions after the link died; now 1 per file, and the job ends with the reason. Test: `deadLinkWhileNaming`.
- **O2 REPAIRED with R6**: the search for a free name is one function now for both (`FsPath.freeName`: no answer ends it), used by the engine and by sending a file to the other device (`Attach.run`),
  where the same fault could make "Sending..." hang when the hotspot dropped at the wrong moment.
- **R2 REPAIRED** (`TextsTab.showMessage`, `emptyDetail`). Real, all three ways. A conversation that a message takes the place of is closed: what was typed is kept as its draft (not when texts were switched off, then
  nothing of them stays), and "Try again" / "Check again" bring the list. Built narrower than the suggestion: a New message or Contacts screen is not a conversation, it still comes back with what was typed. Tests:
  `Round75PreviewTest.theListComesBackAfterThePhoneWasAway`, `theListComesAfterTextsWereSwitchedOn`, `theListComesAfterTextsWereOffAndOnAgain`, `aNewMessageWaitsWhileThePhoneIsAsked`.
- **R3 REPAIRED** together with **N1** (below) (`TextsTab.forward`, `openThread`, `startNewWith`, `emptyDetail`, `resetScreen`, `showNew`). Real: before, Alex's box held Sam's words. A forward that is given up (Back, another tab, a new
  message instead) is forgotten. Test: `aForwardThatWasGivenUpIsForgotten`.
- **R4 REPAIRED** (`TextThread.putNew`). Real. Test: `twoTextsInOneGoKeepTheDraft`. (Since N1 no screen puts two texts in one after the other any more; the function is right by itself.)
- **R5 REPAIRED** (`AppStream.startSound`). Real: before, the sound was asked for 4 more times under "Tap here to try again". Test: `noSoundIsAskedForAfterThePictureGaveUp`.
- **R7 REPAIRED** (`ActivityLogCard.passwordQuestion`: both questions are a `TypeDialog`). Real. Test: `thePasswordQuestionsTakeTheirKeyboardAlong` (also: Back, Save, a wrong and the right password).
- O3: left as it is, with the reviewer's own reason: no harm, the text is refused with a sentence that says why, and v0.2.367 does the same.

## The look at the repairs (a second fresh reader, only the diff 29dc087..f-repairs; report: `docs/plan/progress/r75-review/REPAIRS_REVIEW.md`)
It ran the app's real classes itself (60,000 file stories, 40,000 with a dying link, 530 random stories on the real texts screen): all nine faults are gone, and it found ONE new fault:
- **N1 (Medium) REPAIRED.** "Forward" opened the New message screen with an EMPTY box: choose somebody, Send: "Write the message first." The empty box is old (v0.2.367 has it too: since the New message screen became one screen, nothing put the words in);
  the only way round was Back and open the conversation, where the words then stood, and that is what R3's repair took away. Now the words stand in the New message box: choose who, Send, done; an unsent draft of that person comes back into the
  box. Sideways, a conversation tapped in the list beside it still gets the words, as they stand in the box. Tests: `aForwardGoesOut`, `aForwardGoesToAConversationTappedInTheList`; the reader's own programs run on the final code as well.
- The final code against v0.2.367 on simulated devices (about 60 jobs, all judged one by one): `docs/plan/progress/r75-review/README.md`, "Results of the final code". Nothing slower, nothing heavier, no crash; `Round75PreviewTest` 10 of 10.

# Review of round 75 (v0.2.367 6fab995 .. 95e404d), separate fresh-context reviewer

Reviewed copy: /home/claude/lm-review (95e404d), beside /home/claude/lm-old (v0.2.367). 2026-12-29. The writer's own notes (notes/round-75.md) were not read.
Status: DONE. All 2,341 lines of the app diff read three times with their callers and the other device's side; all 46 items judged; what could be run here was run
on BOTH versions. Not on a device. "PROVED" = run here; the throwaway tests are under /home/claude/work/rev (list at the end).

Verdict: all 46 items repair or save something that is really there in v0.2.367, and in ordinary use none of them breaks or slows anything that worked (the new rough edges are R4, R6
and the wider R3, all rare). 41 do what they say, completely. Five are not complete
(F4, F5, F11, F15 and F2's side branch), and F10 opens a new way into an older data-loss fault (R1). A second older data-loss fault (O1, "Keep both") sits in a function this round
changed and costs one word to repair. Every suggested fix below was tried in a throwaway copy (/home/claude/work/rev/fixed): type check, the project's own file tests, the
preview tests and my own stories pass there.

## Findings

### R1  High by its effect (files gone, no error), rare by its way in. TransferEngine.java:401 and :395, FsPath.java:86
A folder that is reached under two spellings ("/documents" and "/Documents": shared storage ignores capitals) is taken for two folders.
- What happens: cut files in "/documents", open "/Documents", "Paste here". The app asks: "a.pdf" already exists, with the same size and date
  on both lines, so "Replace" (and "Do this for the rest") looks harmless. The engine writes each file over itself and then deletes "the original": every chosen file is gone, "Moved 3 files", no error. "Keep both" and "Skip" lose nothing.
  A copied folder pasted into itself under the other spelling: the phone's own copy job (DiskStore.copyTree) copies it into itself again and again (2 files became 540,
  541 folders deep) until "File name too long", or until the storage is full (the job then removes what it made).
- Ways in: NEW with F10: Cut files; go up; rename their folder to other capitals (refused before with "already exists"); open it; Paste here: the clipboard (Clip)
  still holds the old spelling. Older: the chips Documents / Music / Movies / Pictures / Downloads always open the standard spelling, also when the real folder is
  called "documents".
- New or old: the engine's blindness is older (v0.2.367 lost files here too, a folder even with "Keep both"; F1 repaired that part); the way in through the app's own
  rename is new.
- Sure: PROVED. The engine on both versions with a storage that ignores capitals (rev/files/Twin.java, TwinCopy.java); and through the real Files tab of 95e404d (RevFilesTest; a link stands for the
  old spelling that shared storage keeps alive): two videos cut in "trip", the folder renamed to "Trip" and opened, Paste here, the question ("Already there: 18 B, Dec 29, 2026 22:11 / Being copied:
  18 B, Dec 29, 2026 22:11"), "Do this for the rest", "Replace": no file is left, the line says "Moved 2 files (36 B)."
- Smallest safe fix (tried, 2 lines): doRoot: `boolean selfCopy = sameStore && FsPath.clean(destTop).equalsIgnoreCase(srcRoot);` and FsPath.isSameOrUnder:
  `return p.regionMatches(true, 0, d, 0, d.length()) && (p.length() == d.length() || p.charAt(d.length()) == '/');`
  Then: "1 skipped" / "a folder can't be put inside itself", nothing lost.

### R2  Medium. F4 is not complete. TextsTab.java:713 showMessage()
Calls > Message works now, but when the question about the phone's state then fails or says "off" / "no permission", showMessage() drops the conversation
(`open = null`) and leaves `detailShown = true` with the dead conversation still in `detail`.
- (a) Nothing of the texts loaded yet (no saved copy) and the phone does not answer: "Texts / No answer… / Try again". "Try again" works: the dead conversation is
  shown again. A text sent there does go out (the phone records it) but says "Sending…" for ever, so the user may send it twice; a new incoming text does not
  appear; the old error line stays; until Back.
- (b) Texts are switched off on the phone (the default of a new phone): Calls > Message > "Texts are switched off" > switched on > "Check again": only "Pick a
  conversation", no list, no header, until Back.
- (c) Older way in, the same on v0.2.367: a conversation is open, the phone's owner switches texts off and later on again, "Check again": as (b).
- New or old: in v0.2.367 (a) and (b) crashed (NullPointerException, the F4 fault itself), so this is better than before, but not right. (c) is older.
  With the saved copy (on by default) and texts long since on, (a) is not reached.
- Sure: PROVED on both versions (RevTextsTest d4b, d4c, d7).
- Smallest safe fix (tried), in showMessage() in place of `open = null; openKey = "";`:
  `if (open != null && (state == null || state.on)) open.pause();` (keeps what was typed; not when texts were switched off, then nothing of them may stay)
  `open = null; openKey = ""; contactsView = null; composing = false; detailShown = false; if (detail != null) showPlaceholder();`
  Then the list is shown in all three stories.

### R3  Medium to Low, older, made wider by F5. TextsTab.java:1595, 2682 (forwardText)
The words of a forward that was given up land in the next conversation that is opened.
- Forward a text of Sam > the New message screen > Back (or another tab). A minute later Alex is opened: the box holds Sam's words, one tap from being sent to Alex.
  The New message screen never showed the words, so nothing hints at them.
- New or old: v0.2.367 did this only when Alex had no unsent draft; with a draft the draft stayed in the box. Since F5 (putNew) it also happens with a draft, which
  is then hidden behind Sam's words until they are sent (the draft itself is not lost).
- Sure: PROVED on both versions (RevTextsTest d5, d5b).
- Smallest safe fix (tried): `forwardText = null;` in closeDetail() and in resetScreen().

### R4  Low, NEW (F5). TextThread.java:430 putNew()
putNew() called twice in one go loses an unsent draft for good.
- Alex has an unsent draft. Forward something > on the New message screen choose Alex and also type a text > Send: openThread puts the forwarded words in (draft held),
  startNewWith puts the typed text in: `heldDraft` is overwritten. The typed text is sent, the forwarded words come back, the draft is gone, also from the saved copy.
- New or old: in v0.2.367 the old draft was SENT instead of the typed text (the F5 fault). The ordinary F5 case is right now (PROVED).
- Sure: PROVED (RevTextsTest d3).
- Smallest safe fix (tried): `String old = draftNow();` instead of `input.getText().toString()`. Then the box holds the forwarded words and the draft.

### R5  Low. F15 is not complete (older). AppStream.java:1128 startSound() and :1153
A new try of the sound that is already planned (1.5 s after the sound broke) is not taken back when the picture gives up, and startSound() does not ask `gaveUp`.
- The sound breaks, then within 1.5 s the picture gives up ("Tap here to try again"): the sound is asked for again (it can play under that card), up to 4 times, then the
  toast "No sound from the phone…". The Sound button of the side panel does the same.
- New or old: v0.2.367 the same (3 more tries). F15's soundFails = 0 gives it one more.
- Sure: PROVED (RevRunAppTest d6).
- Smallest safe fix (tried): `|| gaveUp` in the first condition of startSound(). "Try again" starts the sound with its first picture as before.

### R6  Low, NEW (F2's side branch). TransferEngine.java:329-338 uniqueIn()
"Keep both" into a folder of 12,000 items or more: when the link dies while a free name is looked for, `catch (IOException) -> taken` makes the search go on.
- PROVED: 10,000 requests after the link died, Stop pressed after the 5th is not looked at; over a dead Wi-Fi each can take seconds, so the job can hang for hours.
  v0.2.367 asked once (but trusted the cut listing, which F2 rightly ended). The window is only the moment between the listing and the next answer.
- Smallest safe fix (tried): remember the exception, return false (that ends the search), and throw it after FsPath.unique: `IOException[] lost = new IOException[1]; … catch (IOException e)
  { lost[0] = e; return false; } … if (lost[0] != null) throw lost[0];`

### R7  Low. F11 is not complete (older fault, two dialogs left out). ActivityLogCard.java:451 unlock(), :519 createPassword()
The Activity Log's two password questions still use the plain dialog: Cancel, Back or a tap beside them leaves the keyboard up over the Settings (tablet) or Phone (phone) tab.
- Why: LinkMeter's window is "stateHidden", and Android 10's own code hides the keyboard for such a window only when it is opened forwards, not when a dialog closes (read in Android 10's
  InputMethodManagerService), so F11's reason is right and holds here too. Unlock and Save are fine: there the boxes are switched off, and Android hides the keyboard itself.
- Sure: PROVED (RevActivityTest f11): "Rename", Cancel: keyboard gone (v0.2.367: still up); both password questions, Cancel: still up on both versions.
- Smallest safe fix (tried; F7 and F8 still pass): `AlertDialog d = new TypeDialog(act); d.setTitle(…); d.setView(…); d.setButton(BUTTON_NEGATIVE, "Cancel", (x, w) -> { });
  d.setButton(BUTTON_POSITIVE, "Unlock" / "Save", (x, w) -> { }); TextsViews.show(d);` in both. (KeyboardTest:95, the hidden diagnosis dialog, is the same and does not matter.)

## Item by item
[run] = proved here by running, [read] = by reading with the surrounding code. F-numbers without a remark: the fix does what it says, completely, and breaks nothing.
- F1 [run] OK. A move removes only empty folders; new tablet + new or old phone: 0 files lost in 7,167 random stories each (v0.2.367's tablet lost 45 "late" files in 1,193).
  The new messages of F1 and F3 stand behind the button "What went wrong"; the line itself still says "Moved ...".
- F2 [run/read] OK: folders of 12,000 or more are refused, also from an old phone (the tablet lists folder by folder and sees the cut itself). INCOMPLETE in its side branch: R6.
- F3 [run] OK. Cost: one question more per moved file (300 files from the phone: 914 requests instead of 608, with F1's one per folder). Copies cost nothing more.
- F4 [run] INCOMPLETE: R2. The crash itself is gone.
- F5 [run] The item's own case is right (typed text sent, draft comes back). INCOMPLETE at its edges: R3, R4.
- F6 [run] OK (a real tap opens the contact's menu; v0.2.367: nothing).
- F7 [run] OK (1 min away: still open; 2 min 1 s: viewer closed, password asked; another tab for 3 min: asked).
- F8 [run] OK (Save or Unlock, then Cancel at once: nothing saved, nothing opened; v0.2.367 fails this).
- F9 [run] OK (three presses: 1 request, v0.2.367: 3; can be pressed again after the answer; the flag is always reset).
- F10 [read] OK by the rules of the kernel and MediaProvider (this kernel cannot mount a storage that ignores capitals). Killed between its two renames (milliseconds) a file would be
  called "lm-rename-…". It opens a way into R1.
- F11 [run] OK for the file name and contact dialogs. INCOMPLETE: R7 (the Activity Log's two password questions).
- F12, F13 [run] OK. F14 [run] OK: an hour later the card still says "stays open", it goes on by itself at the return, paused by hand it stays paused. Note: when Android ended LinkMeter
  meanwhile, AppStream.restore() (:315) still counts ten minutes for a real-screen app too, so its window does not come back by itself. Harmless.
- F15 [run] INCOMPLETE: R5. F16 [read] OK (looked at and taken in one step; the wake lock is always given back). F17 [read] OK (Status "scr", Eco, Warp and WarpHelper still use plain
  isInteractive(): differs only for a moment on a phone that refused to put the app's display to sleep; not a finding). F18 [read] OK.
- F19 [read] OK in both VPNs. F20 [read] OK. F21 [read] OK. F22 [run] OK. F23 [read] OK: a call mode that comes up late (6 to 11 s) is not cut off. F24 [read] OK. F25 [read] OK (at most one new
  try per 30 s and picture). F26 [run by the project's test] OK. F27 [read] OK (nothing still on the strip is swept).
- F28 [run] OK (left before the start's answer: 0 more questions; v0.2.367 goes on asking). F29 [run] OK (another app's intent: nothing; the tile's own press 40 s later: on, once; v0.2.367:
  any app could switch it on). F30 [run] OK (readable after a restart; writing and guesses refused). Tiny: names stay in files/shares.json after "Erase everything saved here".
- F31, F32 [read] OK. F33 [run] OK (touch line asked for again after a Run app window; v0.2.367: not). F34 [read] OK (all callers are off the screen's thread).
- F35 [run] OK in both engines: with the 24 MB used up by 130 connections all get every byte, a new connection downloads 3 MB and uploads 2 MB at once, about 1 GB of random transfers byte
  for byte right, no spin (25 ms of processor time in 10 s while starved, 0 turns when idle). v0.2.367: 35 of 130 connections and every new one get 0 bytes.
- F36 [run with F35] OK. F37 [read, arithmetic checked] OK. F38 [read] OK (falls back to the old way when Android gives nothing). F39 [read] OK.
- F40 [run] OK (143 reused rows all right). F41 [read] OK. F42 [read] OK (the last event is always followed by a look). F43 [run] OK: pictures of 512 screens compared; at font 1.3 better than before.
- F44 [read] OK, no old wording left in the app. F45 [read] OK. F46 [run/read] OK: the new tests test what they say.

## Older, not from this round
- O1  HIGH BY ITS EFFECT, worth fixing now because round 75 already touches this very function (one word). TransferEngine.java:321 uniqueIn(): "Keep both" REPLACES the file that is there when the
  two names differ only in capitals. "IMG_1.JPG" copied beside "img_1.jpg": the app asks, "Keep both", the case-sensitive HashSet says "IMG_1.JPG" is free, the write replaces "img_1.jpg":
  "Copied 1 file", no error, one of the two is gone. Also inside a merged folder and on a move. PROVED on both versions (rev/files/ReviewFiles.java). Fix (tried): `new
  java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER)` instead of `new HashSet<>()`. The other two places that look for a free name (FsApi.put, Attach.run) ask the storage itself and are right.
- O2  Tiny: Attach.run (Attach.java:173) has the same `catch IOException -> taken` as R6 (a link that dies in that moment: up to 9,999 more requests).
- O3  Tiny: a contact whose number is not a plain number ("*86", "+1 555 888 1234,22"; reachable since F6): "Send a text" opens "Which conversation?" and a text there says
  'Not sent: "" is not a phone number.' No harm.

## Checked and found fine
- Files: order of cleanUpSource and removeEmptyFolder; hidden ".lmpart" leftovers (the folder stays, a message, no loss); /d1/d1 to /; an old phone answers 409 to rm of a full folder; the
  phone's copy job that refuses 12,000 falls back to file by file; answers lost after rename, delete or write; seconds of a file's time equal in list and stat; DiskStore.rename on sdcardfs and
  FUSE, renameTwice; "Replace" on the same device (the 51 odd lines per fuzz run are exactly that choice).
- Android 10: both versions compiled against Android 10's own classes give the same list of newer names; the new version calls only 11 framework methods that v0.2.367 did not, all of them
  there on Android 10. Android 14 and later: no new call with another meaning.
- Screens: TypeDialog looks and cancels as before, a button's work runs before it closes, a second dialog's keyboard is not taken away; Fact's measuring; reused Contacts rows; the badge.
- Run app: own Copy and paste list with Home, the screen going off and the return; drawer.hide() at a pause; real-screen apps; HeldApp's lock, its timer against a return in the same moment;
  BuiltInVideo.close never throws.
- Engines: a released ring is always empty; the window does not depend on the array; no change of the map while it is read; no spin; budget count equals the buffers held; all closed = 0.
- VPN: switched off while starting (both); a burst of Wi-Fi events; a RuntimeException while starting is tried again with growing waits. Headset: at most one ask a minute, as before.
- Threads: SAVING before FILES everywhere in ShareProvider; HeldApp and Awake never call each other inside their locks; no new disk or network work on the screen's thread except two small
  preference writes with apply().
- Battery: nothing runs more often than before except: one look every 30 s while the Copy and paste list is open over a Run app; the engine's look for empty buffers (every 1 to 8 s, only with the
  whole budget used up); a title row now wakes a viewer that is open on the other device (F24, nobody looking: nothing). No new timer, sensor, wake lock without an end, listener or receiver.
- Siblings of the repaired faults looked for: F2 (nothing else that copies, moves or deletes takes a cut listing for whole; sizes and search count only what is listed, as before), F12 (no other dialog of its own over a Run app), F16 (the saver's alarm, Eco.java:52, also hands over to a thread
  without holding the processor: harmless, the same check runs when the screen comes on), F18 (the touch helper's input pipe is opened only once it answered, so nothing leaks there), F27 (the other cache folders
  have their own clean-up), F29 (no other extra switches anything on), F34 (every other "written down first" note already uses commit()), F44 (no old wording left).

## What was run
- Type check exit 0. The project's 22 preview test classes (350 tests on the real screens, Robolectric without Gradle): the same result class by class on v0.2.367 and 95e404d.
- My own tests: rev/robo/mine (RevTextsTest, RevRunAppTest, RevActivityTest, RevContactsTest, RevMoreTest, RevFilesTest), rev/files (ReviewFiles, Twin, TwinCopy), rev/engine/EngineStress, rev/mixed (two processes, real
  sockets, old and new versions mixed, cut links, lost answers, cancels, late files), rev/count, rev/api29, rev/robo/cmp (pictures).
- tools/test.sh was not run again by me (its log says 30 cases, 0 failed); its file tests were run on the fixed copy. fast_e2e.sh and activity_e2e.sh were not run, as asked.
- The copy with all suggested fixes: /home/claude/work/rev/fixed (diff against lm-review: `diff -r /home/claude/lm-review/app /home/claude/work/rev/fixed/app`).

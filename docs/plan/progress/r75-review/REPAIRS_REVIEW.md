# Review of the repairs of R1-R7, O1, O2 (fresh-context reviewer, 2026-12-29 23:42Z to 2026-12-30 00:12Z). DONE

Verdict: all nine faults are gone. R3's repair brings ONE new fault (N1, Medium): a forwarded text can no longer be sent on from the New message screen.

## 1. Each finding
"Run" = the app's real classes run here on both versions, before and after.
- R1 gone completely once both devices have the new app. Run: 60,000 own random stories on a store that ignores capitals: nothing lost without "Replace" (before: 920 stories lost files). Read: below the top level two paths can only be the same file when the tops are, so the one check in doRoot is enough; the app's own rename, the shortcut chips and copyTree are covered. An old tablet moving files on a new phone keeps its old fault until it is updated.
- O1 gone completely. Run (same stories, also accents written in two ways). Plain names cost the same 3 stat + 1 list; a name with accents or Cyrillic costs one stat more per "Keep both" file, nothing on ordinary copies.
- R6, O2 gone completely. Run: 40,000 stories with a link that dies at a random question: nothing lost, at most 8 questions afterwards. Attach.run by reading: the error ends that file, the next is tried.
- R2 gone completely. Run: "Try again" and "Check again" give the list; what was typed is kept as the draft; nothing is kept when texts were switched off; New message and Contacts survive a phone that is away.
- R3: the fault is gone (run: Back, another tab, "+", Calls > Message), but see N1.
- R4 gone completely. Run: the typed text goes out, the box then holds the forwarded words and the draft.
- R5 gone completely. Run: under the "Tap here" card asked 0 times (before 4), by the Sound button there 0 (before 1), with a new picture once. Read: every way back to a picture goes through startVideo(), which clears gaveUp.
- R7 gone completely. Run: Cancel, Back, Cancel while checking, wrong then right password, Save: the keyboard goes, answers as before. No other dialog with a text box is left except KeyboardTest.

530 random stories (7,420 steps) on the real TextsTab/TextThread, upright and sideways: no crash, no dead conversation, no lone "Pick a conversation", no typed words lost, no given-up forward in a box. The code before showed 8 of those faults in 100 stories.

## 2. New fault
**N1, Medium. TextsTab.java:1599 forward(), with :2702 closeDetail() / :2713 emptyDetail().**
- What the owner sees: hold a text > Forward > the New message screen opens with an EMPTY box. Choose Alex, press Send: "Write the message first.", nothing goes out. Back, open Alex: until now the forwarded words stood in his box; now they are gone. With the tablet upright (565 dp, no list beside it) that was the only way to finish a forward without first sending some other text. Sideways, tapping the conversation in the list still works.
- Why: since the one-screen New message (bc0020b) nothing puts the forwarded words into that screen's box, and startNew() (opens a conversation without a typed text) is only reached from Contacts > "Send a text". The empty box is old, also in v0.2.367; the repair closes the way round it.
- Sure: PROVED, both versions, upright and sideways (fake/src/Go.java, Forward.java).
- Smallest safe fix (tried in fixtree/, type check 0, 100 random stories clean):
  forward(): `showNew(); forwardText = text; newInput.setText(text); newInput.setSelection(newInput.length());`
  startNewWith(), after hideKeyboard(): `if (text != null) { forwardText = null; }` (the New message box says what goes; without this line the words come twice).
  Then: Alex + Send: 1 text out, his draft back in the box; a conversation tapped beside it still gets the words; after Back nothing is left.
- Tests: twoTextsInOneGoKeepTheDraft must then expect only the draft. aForwardStillArrives missed N1 because it calls startNew() by reflection, a step that screen does not have; it also passes on the old code, so the class comment "every test here failed ... except aNewMessageWaits..." is not right for it. Better: forward, choose a person, press Send, one text goes out.

Nothing else found: no new timer, request, wake lock or thread; no late callback, null or left-over state; no call missing on Android 10. The sorted name set costs about 5 ms per "Keep both" file in a folder of 12,000 on this PC, far less than listing the folder.

Not asked for by a finding: only test tooling (tools/preview.sh takes the wrapper's Gradle, a test-only line in uipreview/app/build.gradle). Nothing in the app.

Do the new tests test what they say? New TransferEngineTest on the old code: 57 failed (35 named, 22 of 600 random stories); on the repaired code 0. FilesCoreTest's new lines are right. The preview tests were read, not run: right, except the point above.

## 3. What was run
- ftest.sh (10,377 + 5,304 checks, 0 failed), type-check.sh (exit 0), tcheck.sh (compiles), FsProtocolTest (628, 0 failed).
- Own programs under /home/claude/work/review-out: mem/ (MemFuzz, MemMore), fake/ (a stand-in for Android made from the framework jar; Go, Forward, Arrives, Direct, Stories; make.sh, run.sh).
- Not run: the preview tests, a device, real shared storage, Android's own focus and keyboard behaviour (the stand-in only imitates it). Both trees are unchanged.

---
# Running notes
- R1 (read+run): engine root check now ignores capitals; deeper items can only be the same file when the roots are the same, so the root check is enough. DiskStore.copyTree too. No other caller of isSameOrUnder/same. So far: gone.
- O1 (read+run): TreeSet ignoring capitals + the name itself always counted as taken; accents: storage asked. So far: gone.
- R6/O2 (read+run): freeName lets the exception out; all callers have a catch (doRoot -> go() ends the job, makeFolder, copyFile, Attach.run). So far: gone.
Next: screens (TextsTab, TextThread, AppStream, ActivityLogCard).
- R2 (read): showMessage empties the detail pane when a conversation stood there or texts were switched off; New message / Contacts are kept as before when only the phone is away. All callers of showMessage, all setters of open/detailShown/listPane traced. So far: gone.
- R3 (read): forwardText dropped in emptyDetail (Back, showMessage), resetScreen (every rebuild = every tab change, lock, erase), start of showNew; forward() sets it after showNew(). So far: gone.
- R4 (read): putNew takes draftNow(). So far: gone.
Next: R5 AppStream.gaveUp, R7 dialogs, then throwaway programs.
- R5 (read): startSound() refuses while gaveUp; every road back to a picture goes through startVideo(), which clears gaveUp before the first frame calls startSound(). So far: gone, no silent picture found.
- R7 (read): both questions are TypeDialogs; same theme, cancel by Back / tap beside, buttons rewired after show as before; dismiss() hides the keyboard. No other dialog with a text box left except KeyboardTest. So far: gone.
- **NEW, from R3's repair (read, still to be double-checked)**: TextsTab.forward()/showNew()/closeDetail(). The New message screen after "Forward" has an EMPTY message box (nobody calls newInput.setText; since the one-screen New message, bc0020b), Send there says "Write the message first.", and startNew() (which opens a conversation without a typed text) is only reached from Contacts > Send a text. With the tablet upright (565 dp < WIDE_DP 720) the only way to finish a forward was Back > tap the conversation > the words were in its box: exactly what R3's repair ends. Now an upright forward can only be finished by typing and sending another text first. The test aForwardStillArrives calls startNew() by reflection, a step the New message screen does not have.
  Fix idea: forward(): after showNew() put the words in newInput; startNewWith(text != null): forwardText = null before openThread.
Next: throwaway programs for the file engine (own store that ignores capitals and accents' spelling), cost of TreeSet.
- Own random test of the file engine (review-out/mem/MemFuzz, own store in memory that ignores capitals and, half the time, the two ways of writing an accent): 60,000 stories, new code: 0 lost without "Replace" (old code: 920 stories lost something), and with "Replace" only what the user replaced (1 odd story read: "a (1)" made by Keep both, then replaced by a second file on the user's answer; same as ever). 40,000 stories with a link that dies at a random question: new 0 lost (old 517), at most 8 questions after the death.
- Cost: plain names the same questions (3 stat, 1 list); names with accents or Cyrillic: +1 stat per "Keep both" file, nothing for ordinary copies. TreeSet: +5 ms per "Keep both" file on this PC in a folder of 12,000 (the listing itself is far dearer). Not worth a finding.
- FsProtocolTest (real server and client code over a socket) on the repaired code: 628 checks, 0 failed. New engine tests on the OLD code: 57 failed (35 named ones, 22 of 600 random stories), as the writer says.
- Now (23:57Z): building a small stand-in for Android (review-out/fake) to run the REAL TextsTab/TextThread classes here: the forward story upright, then random screen stories on both versions. If cut off: the forward finding above already stands by reading.
- **NEW FAULT N1 PROVED by running the real TextsTab/TextThread** (review-out/fake: a stand-in for Android made from the framework jar; Go.java), upright and sideways: Forward > New message: message box "" > choose Alex > Send: toast "Write the message first.", 0 texts went out. Back > open Alex: his box holds the forwarded words on the code BEFORE the repairs, and "" on the repaired code. So a forward can no longer be finished upright without typing and sending some other text first. Medium. TextsTab.java:1599 forward(), :2706 closeDetail(), :2713 emptyDetail().
Next: random screen stories on both versions with the same stand-in; try the fix for N1 in a copy.
- Random stories on the REAL TextsTab/TextThread (review-out/fake/src/Stories.java: open, type, back, forward, +, To/Send, contacts, phone away/back, texts off/on, app away, other tab, Try again; upright and sideways; with and without texts on the phone): repaired code 330 stories, 4,620 steps: no crash, no dead conversation, no lone "Pick a conversation", no typed words lost, no given-up forward in a box. Code before the repairs, 100 stories: 2 dead conversations, 2 lone placeholders, 4 given-up forwards in a box (R2 and R3 shown to be real and gone).
Next: directed runs for R4, R5, R7 and "nothing stays when texts are switched off"; then the fix for N1 in a copy.
- Directed runs on the real classes (review-out/fake/src/Direct.java), repaired / before: R4 box and draft "the forwarded + my draft" / draft lost. R2 "Try again" shows the list / dead conversation; "Check again" shows the list / lone placeholder; New message and Contacts survive a phone that is away (both); typed words kept as draft (both); nothing kept when texts were switched off (both). R5 asked under the card 0 / 4, by the Sound button there 0 / 1, with a new picture 1 / 1. R7 keyboard after Cancel and Back in both questions: gone / still up; cancel while checking: told "no" once; wrong then right password, Save: as before.
Next: the fix for N1 tried in a copy.
- Fix for N1 tried in a copy (review-out/fixtree, type check 0): in forward() after showNew(): forwardText = text; newInput.setText(text); newInput.setSelection(newInput.length()); in startNewWith() before the loop: if (text != null) forwardText = null. Forward.java on it, upright and sideways: box holds the words, Alex chosen + Send: 1 text out, his draft back in the box; other words typed: only those go; conversation tapped beside it: words in its box, draft back after Send; Back: nothing left. (Test twoTextsInOneGoKeepTheDraft then has to expect only the draft in the box.)

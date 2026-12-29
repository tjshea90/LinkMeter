p='/home/claude/work/review-r75.md'
s=open(p,encoding='utf-8').read()
def sub(a,b):
    global s
    assert s.count(a)==1,(s.count(a),a[:70]); s=s.replace(a,b)
sub('''Verdict: no crash, no data loss and no slowdown was made by this round. 42 of the 46 items do what they say, completely. Four are not complete (F4, F5, F15, and
F2's side branch), one (F10) opens a new way into an older data-loss fault. Every suggested fix below was tried in a throwaway copy
(/home/claude/work/rev/fixed): type check, the project's own file tests, the preview tests and my own stories pass there.''',
'''Verdict: all 46 items repair something real, and none of them breaks or slows anything that worked in v0.2.367. 41 do what they say, completely. Five are not complete
(F4, F5, F11, F15 and F2's side branch), and F10 opens a new way into an older data-loss fault (R1). A second older data-loss fault (O1, "Keep both") sits in a function this round
changed and costs one word to repair. Every suggested fix below was tried in a throwaway copy (/home/claude/work/rev/fixed): type check, the project's own file tests, the
preview tests and my own stories pass there.''')
sub('''  A copied folder pasted into itself under the other spelling: the phone's own copy job (DiskStore.copyTree) copies it into itself again and again (2 files became 540,
  541 folders deep) until "File name too long", or until the storage is full.''',
'''  A copied folder pasted into itself under the other spelling: the phone's own copy job (DiskStore.copyTree) copies it into itself again and again (2 files became 540,
  541 folders deep) until "File name too long", or until the storage is full (the job then removes what it made).''')
sub('''## Item by item
''','''### R7  Low. F11 is not complete (older fault, two dialogs left out). ActivityLogCard.java:451 unlock(), :519 createPassword()
The Activity Log's two password questions still use the plain dialog: Cancel, Back or a tap beside them leaves the keyboard up over the Settings (tablet) or Phone (phone) tab.
- Why: LinkMeter's window is "stateHidden", and Android 10's own code hides the keyboard for such a window only when it is opened forwards, not when a dialog closes (read in Android 10's
  InputMethodManagerService), so F11's reason is right and holds here too. Unlock and Save are fine: there the boxes are switched off, and Android hides the keyboard itself.
- Sure: PROVED (RevActivityTest f11): "Rename", Cancel: keyboard gone (v0.2.367: still up); both password questions, Cancel: still up on both versions.
- Smallest safe fix (tried; F7 and F8 still pass): `AlertDialog d = new TypeDialog(act); d.setTitle(…); d.setView(…); d.setButton(BUTTON_NEGATIVE, "Cancel", (x, w) -> { });
  d.setButton(BUTTON_POSITIVE, "Unlock" / "Save", (x, w) -> { }); TextsViews.show(d);` in both. (KeyboardTest:95, the hidden diagnosis dialog, is the same and does not matter.)

## Item by item
''')
sub('''- F11 [read] OK for the file name and contact dialogs. The two password dialogs of the Activity Log (ActivityLogCard:451, 519) and the keyboard test (KeyboardTest:95) still use the plain
  dialog; Android 10 hides the keyboard there by itself when the password is checked, not on Cancel. Cosmetic.
''','''- F11 [run] OK for the file name and contact dialogs. INCOMPLETE: R7 (the Activity Log's two password questions).
''')
sub('''- Battery: nothing runs more often than before except: one look every 30 s while the Copy and paste list is open over a Run app, and the engine's look for empty buffers (every 1 to 8 s, only with the
  whole budget used up). No new timer, sensor, wake lock without an end, listener or receiver.''',
'''- Battery: nothing runs more often than before except: one look every 30 s while the Copy and paste list is open over a Run app; the engine's look for empty buffers (every 1 to 8 s, only with the
  whole budget used up); a title row now wakes a viewer that is open on the other device (F24, nobody looking: nothing). No new timer, sensor, wake lock without an end, listener or receiver.
- Siblings of the repaired faults looked for: F2 (no other caller takes a cut listing for whole), F12 (no other dialog of its own over a Run app), F16 (the saver's alarm, Eco.java:52, also hands over to a thread
  without holding the processor: harmless, the same check runs when the screen comes on), F18 (the touch helper's input pipe is opened only once it answered, so nothing leaks there), F27 (the other cache folders
  have their own clean-up), F29 (no other extra switches anything on), F34 (every other "written down first" note already uses commit()), F44 (no old wording left).''')
open(p,'w',encoding='utf-8').write(s)

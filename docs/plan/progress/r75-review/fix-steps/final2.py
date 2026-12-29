p='/home/claude/work/review-r75.md'
s=open(p,encoding='utf-8').read()
def sub(a,b):
    global s
    assert s.count(a)==1,(s.count(a),a[:80]); s=s.replace(a,b)
sub('''Verdict: all 46 items repair something real, and none of them breaks or slows anything that worked in v0.2.367. 41 do what they say, completely. Five are not complete''',
'''Verdict: all 46 items repair or save something that is really there in v0.2.367, and in ordinary use none of them breaks or slows anything that worked (the new rough edges are R4, R6
and the wider R3, all rare). 41 do what they say, completely. Five are not complete''')
sub('''"Paste here". The app says the files are already there; answer "Replace" (or "Replace all"). The engine
  writes each file over itself''','''"Paste here". The app asks: "a.pdf" already exists, with the same size and date
  on both lines, so "Replace" (and "Do this for the rest") looks harmless. The engine writes each file over itself''')
sub('''0 files lost in 7,167 random stories each (v0.2.367's tablet lost 45 "late" files in 1,193).''',
'''0 files lost in 7,167 random stories each (v0.2.367's tablet lost 45 "late" files in 1,193).
  The new messages of F1 and F3 stand behind the button "What went wrong"; the line itself still says "Moved ...".''')
sub('''The project's 22 preview test classes (about 350 tests on the real screens, Robolectric without Gradle)''','''The project's 22 preview test classes (350 tests on the real screens, Robolectric without Gradle)''')
open(p,'w',encoding='utf-8').write(s)

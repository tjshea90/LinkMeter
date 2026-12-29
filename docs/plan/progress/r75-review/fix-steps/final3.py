p='/home/claude/work/review-r75.md'
s=open(p,encoding='utf-8').read()
def sub(a,b):
    global s
    assert s.count(a)==1,(s.count(a),a[:80]); s=s.replace(a,b)
sub('''- Sure: PROVED on both versions with a storage that ignores capitals (rev/files/Twin.java, TwinCopy.java). The screen steps were read, not run.''',
'''- Sure: PROVED. The engine on both versions with a storage that ignores capitals (rev/files/Twin.java, TwinCopy.java); and through the real Files tab of 95e404d (RevFilesTest; a link stands for the
  old spelling that shared storage keeps alive): two videos cut in "trip", the folder renamed to "Trip" and opened, Paste here, the question ("Already there: 18 B, Dec 29, 2026 22:11 / Being copied:
  18 B, Dec 29, 2026 22:11"), "Do this for the rest", "Replace": no file is left, the line says "Moved 2 files (36 B)."''')
sub('''rev/robo/mine (RevTextsTest, RevRunAppTest, RevActivityTest, RevContactsTest, RevMoreTest)''','''rev/robo/mine (RevTextsTest, RevRunAppTest, RevActivityTest, RevContactsTest, RevMoreTest, RevFilesTest)''')
open(p,'w',encoding='utf-8').write(s)

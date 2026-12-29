base='/home/claude/work/rev/fixed/app/src/main/java/com/tj/linkmeter/'
def sub(f, old, new, n=1):
    p=base+f; s=open(p,encoding='utf-8').read()
    assert s.count(old)==n, (f, s.count(old), old)
    s=s.replace(old,new); open(p,'w',encoding='utf-8').write(s)
# R1
sub('TextsTab.java','''        messageMode = true;
        open = null;
        openKey = "";
        endPoll(); // review R8
''','''        messageMode = true;
        if (open != null) {
            open.pause(); // its draft is written down
        }
        open = null;
        openKey = "";
        contactsView = null;
        composing = false;
        detailShown = false;
        if (detail != null) {
            showPlaceholder();
        }
        endPoll(); // review R8
''')
# R2
sub('TextsTab.java','''        contactsView = null; // the Contacts screen, if that is what was open, is gone
        hideKeyboard();
''','''        contactsView = null; // the Contacts screen, if that is what was open, is gone
        forwardText = null; // forwarding was given up
        hideKeyboard();
''')
# R3
sub('TextThread.java','''        String old = input.getText().toString();
        heldDraft = old.trim().isEmpty() ? null : old;
''','''        String old = draftNow();
        heldDraft = old.trim().isEmpty() ? null : old;
''')
# R4
sub('AppStream.java','''        if (sound != null || soundMuted || !prefs.appSound() || !open || paused) {
            return;
        }
        final String host = Net.phoneHost(act);''','''        if (sound != null || soundMuted || !prefs.appSound() || !open || paused || gaveUp) {
            return;
        }
        final String host = Net.phoneHost(act);''')
# R5 + O1
sub('TransferEngine.java','''            Set<String> taken = new HashSet<>();
            FsEntry d = dst.stat(dir);''','''            Set<String> taken = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            FsEntry d = dst.stat(dir);''')
sub('TransferEngine.java','''                    return FsPath.unique(name, isDir, n -> {
                        if (taken.contains(n)) {
                            return true;
                        }
                        try {
                            return dst.stat(FsPath.join(dir, n)) != null;
                        } catch (IOException e) {
                            return true;
                        }
                    });''','''                    IOException[] lost = new IOException[1];
                    String free = FsPath.unique(name, isDir, n -> {
                        if (taken.contains(n)) {
                            return true;
                        }
                        try {
                            return dst.stat(FsPath.join(dir, n)) != null;
                        } catch (IOException e) {
                            lost[0] = e;
                            return false; // ends the search
                        }
                    });
                    if (lost[0] != null) {
                        throw lost[0];
                    }
                    return free;''')

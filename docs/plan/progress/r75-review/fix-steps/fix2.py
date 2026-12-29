p='/home/claude/work/rev/fixed/app/src/main/java/com/tj/linkmeter/TextsTab.java'
s=open(p,encoding='utf-8').read()
old='''        if (open != null) {
            open.pause(); // its draft is written down
        }
        open = null;
        openKey = "";
        contactsView = null;
'''
new='''        if (open != null && (state == null || state.on)) {
            open.pause(); // what was typed is kept (not when the phone's owner switched texts off: nothing of them stays here)
        }
        open = null;
        openKey = "";
        contactsView = null;
'''
assert s.count(old)==1
open(p,'w',encoding='utf-8').write(s.replace(old,new))

b='/home/claude/work/rev/fixed/app/src/main/java/com/tj/linkmeter/'
def sub(f, old, new):
    p=b+f; s=open(p,encoding='utf-8').read(); assert s.count(old)==1,(f,s.count(old),old[:60]); open(p,'w',encoding='utf-8').write(s.replace(old,new))
sub('ActivityLogCard.java','''        AlertDialog.Builder b = new AlertDialog.Builder(act).setTitle("Activity Log").setView(Ui.scroll(act, col))
                .setNegativeButton("Cancel", null);
        b.setPositiveButton("Unlock", null); // wired below: a wrong password must not close the dialog
        AlertDialog d = TextsViews.show(b);
''','''        AlertDialog d = new TypeDialog(act);
        d.setTitle("Activity Log");
        d.setView(Ui.scroll(act, col));
        d.setButton(AlertDialog.BUTTON_NEGATIVE, "Cancel", (x, w) -> { });
        d.setButton(AlertDialog.BUTTON_POSITIVE, "Unlock", (x, w) -> { }); // wired below: a wrong password must not close the dialog
        TextsViews.show(d);
''')
sub('ActivityLogCard.java','''        AlertDialog.Builder b = new AlertDialog.Builder(act).setTitle("Activity Log").setView(Ui.scroll(act, col))
                .setNegativeButton("Cancel", null);
        b.setPositiveButton("Save", null);
        AlertDialog d = TextsViews.show(b);
''','''        AlertDialog d = new TypeDialog(act);
        d.setTitle("Activity Log");
        d.setView(Ui.scroll(act, col));
        d.setButton(AlertDialog.BUTTON_NEGATIVE, "Cancel", (x, w) -> { });
        d.setButton(AlertDialog.BUTTON_POSITIVE, "Save", (x, w) -> { });
        TextsViews.show(d);
''')

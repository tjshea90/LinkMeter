package com.tj.linkmeter;

import static com.tj.linkmeter.PreviewTest.*;

import android.app.AlertDialog;
import android.widget.EditText;
import java.io.File;
import java.lang.reflect.Method;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

/** R1 through the real Files tab: Cut, rename the folder to other capitals, open it, Paste here, Replace. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, qualifiers = "w565dp-h916dp-port-170dpi")
public class RevFilesTest {
    static void say(String s) { System.out.println("REV " + s); }
    static Object call(Object o, String n, Class<?>[] t, Object... a) throws Exception { Method m = o.getClass().getDeclaredMethod(n, t); m.setAccessible(true); return m.invoke(o, a); }
    static void slow() throws Exception { for (int i = 0; i < 4; i++) { Thread.sleep(200); settle(); } }
    static FsEntry entry(FileBrowser b, String name) { for (FsEntry e : b.shown) if (e.name.equals(name)) return e; return null; }
    static String names(FileBrowser b) { StringBuilder sb = new StringBuilder(); for (FsEntry e : b.shown) sb.append(e.name).append(' '); return sb.toString().trim(); }

    @Test
    public void r1_cutRenamePasteReplace() throws Exception {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
        File root = Files.root();
        File dir = new File(root, "trip"); dir.mkdirs();
        java.nio.file.Files.write(new File(dir, "a.mp4").toPath(), "the only copy of A".getBytes());
        java.nio.file.Files.write(new File(dir, "b.mp4").toPath(), "the only copy of B".getBytes());
        pretendPhone("wifi", true, true);
        MainActivity a = tablet(); settle();
        a.openTab(Tab.FILES); slow();
        FilesTab f = a.tabOf(FilesTab.class);
        FileBrowser b = (FileBrowser) call(f, "cur", new Class<?>[0]);
        if (b.side != FileBrowser.THIS) { java.lang.reflect.Field s = FilesTab.class.getDeclaredField("side"); s.setAccessible(true); s.set(f, 0); b = (FileBrowser) call(f, "cur", new Class<?>[0]); }
        call(f, "openDir", new Class<?>[] {String.class}, "/trip"); slow();
        say("r1 in " + b.path + ": " + names(b));
        call(f, "selectAll", new Class<?>[0]);
        call(f, "copyOrCut", new Class<?>[] {boolean.class}, true); settle();
        call(f, "openDir", new Class<?>[] {String.class}, "/"); slow();
        FsEntry e = entry(b, "trip");
        call(f, "askRename", new Class<?>[] {FsEntry.class}, e); settle();
        AlertDialog d = RevActivityTest.question();
        java.util.ArrayList<EditText> box = new java.util.ArrayList<>(); RevActivityTest.boxes(d.getWindow().getDecorView(), box); box.get(0).setText("Trip");
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); slow();
        say("r1 renamed: on the disk now " + java.util.Arrays.toString(root.list()) + " (toast: " + org.robolectric.shadows.ShadowToast.getTextOfLatestToast() + ")");
        if (new File(root, "Trip").isDirectory() && !new File(root, "trip").exists()) // this disk minds capitals: the old spelling is kept alive as shared storage does it
            java.nio.file.Files.createSymbolicLink(new File(root, "trip").toPath(), java.nio.file.Paths.get("Trip"));
        call(f, "openDir", new Class<?>[] {String.class}, "/Trip"); slow();
        say("r1 opened " + b.path + ": " + names(b));
        call(f, "paste", new Class<?>[0]); slow();
        d = RevActivityTest.question();
        if (d == null) { say("r1 no question asked; left: " + java.util.Arrays.toString(new File(root, "Trip").list()) + "; line: " + HoldAwakePreviewTest.get(f, "xferText")); return; }
        StringBuilder words = new StringBuilder(); RevTextsTest.texts(d.getWindow().getDecorView(), words);
        say("r1 the question: " + words);
        java.util.ArrayList<android.widget.CheckBox> all = new java.util.ArrayList<>(); checks(d.getWindow().getDecorView(), all); all.get(0).setChecked(true);
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); slow(); slow();
        say("r1 after Replace, for the rest too: files left " + java.util.Arrays.toString(new File(root, "Trip").list()) + "; the line says: " + HoldAwakePreviewTest.get(f, "xferText"));
    }
    static void checks(android.view.View v, List<android.widget.CheckBox> out) { if (v instanceof android.widget.CheckBox) out.add((android.widget.CheckBox) v); if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) checks(((android.view.ViewGroup) v).getChildAt(i), out); }
}

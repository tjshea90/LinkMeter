package com.tj.linkmeter;

import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.TextView;
import java.io.File;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/** One line for every view of a screen: what it is, what it says, whether it can be used, its size in dp. For comparing two versions of the app. */
final class Dump {
    private Dump() {}

    static void tree(View root, String name) throws Exception {
        File dir = new File(System.getProperty("preview.out", "out") + "/../trees");
        dir.mkdirs();
        try (PrintWriter o = new PrintWriter(new File(dir, name + ".txt"), "UTF-8")) {
            line(o, root, 0, true);
        }
    }

    private static void line(PrintWriter o, View v, int depth, boolean shown) throws Exception {
        boolean s = shown && v.getVisibility() == View.VISIBLE;
        float d = v.getResources().getDisplayMetrics().density;
        StringBuilder b = new StringBuilder();
        b.append(depth).append('|').append(v.getClass().getSimpleName().isEmpty() ? v.getClass().getName() : v.getClass().getSimpleName()).append('|')
                .append(v.getVisibility() == View.VISIBLE ? "V" : v.getVisibility() == View.GONE ? "G" : "I").append(s ? "" : "-")
                .append(v.isEnabled() ? "" : " off").append(v.isClickable() ? " click" : "").append(v.isLongClickable() ? " long" : "")
                .append(v.isFocusable() ? " focus" : "").append(v.isSelected() ? " sel" : "").append(v.hasOnClickListeners() ? " listens" : "");
        if (v instanceof CompoundButton) {
            b.append(((CompoundButton) v).isChecked() ? " checked" : " unchecked");
        }
        b.append('|');
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            b.append(t.getText()).append(t.getHint() == null ? "" : " hint=" + t.getHint());
            if (t.getMaxLines() < 1000) {
                b.append(" lines<=").append(t.getMaxLines());
            }
            if (s && t.getLayout() != null) {
                int cut = 0;
                for (int i = 0; i < t.getLayout().getLineCount(); i++) {
                    cut += t.getLayout().getEllipsisCount(i);
                }
                b.append(" @cut=").append(cut);
            }
        }
        b.append('|').append(v.getContentDescription() == null ? "" : v.getContentDescription()).append('|');
        if (v.getClass().getName().startsWith("com.tj.linkmeter")) {
            for (Field f : v.getClass().getDeclaredFields()) {
                Class<?> c = f.getType();
                if (!Modifier.isStatic(f.getModifiers()) && (c == String.class || c == int.class || c == boolean.class || c.isEnum())
                        && !f.getName().toLowerCase().matches(".*(color|colour|ink|background|accent).*")) {
                    f.setAccessible(true);
                    b.append(f.getName()).append('=').append(f.get(v)).append(' ');
                }
            }
        }
        b.append('|').append(s ? Math.round(v.getWidth() / d) + "x" + Math.round(v.getHeight() / d) : "");
        o.println(b.toString().replace("\n", "\\n"));
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                line(o, g.getChildAt(i), depth + 1, s);
            }
        }
    }
}

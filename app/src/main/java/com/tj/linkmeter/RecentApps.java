package com.tj.linkmeter;

import java.util.ArrayList;
import java.util.List;

/**
 * Round 39 (M5 of docs/RUN_APP_HUB_PLAN.md): the apps shown in the Run app lately, newest first, for the panel's Recents and the top of
 * the in-stream picker. Kept on the tablet while LinkMeter runs (nothing is written to the phone). Pure Java so tools/test.sh checks it.
 */
public final class RecentApps {
    public static final int MAX = 8;

    private final ArrayList<String[]> items = new ArrayList<>(); // {package, label}

    /** This app is shown now: it moves to the front. */
    public synchronized void shown(String pkg, String label) {
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i)[0].equals(pkg)) {
                items.remove(i);
                break;
            }
        }
        items.add(0, new String[] {pkg, label == null || label.isEmpty() ? pkg : label});
        while (items.size() > MAX) {
            items.remove(items.size() - 1);
        }
    }

    /** The others, newest first (not the one shown now). */
    public synchronized List<String[]> others(String current) {
        ArrayList<String[]> out = new ArrayList<>();
        for (String[] it : items) {
            if (!it[0].equals(current)) {
                out.add(new String[] {it[0], it[1]});
            }
        }
        return out;
    }

    /** The one shown just before this one (the panel's Flip), or null. */
    public synchronized String[] previous(String current) {
        List<String[]> o = others(current);
        return o.isEmpty() ? null : o.get(0);
    }

    /** An app was closed: it leaves the list. */
    public synchronized void closed(String pkg) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i)[0].equals(pkg)) {
                items.remove(i);
                return;
            }
        }
    }
}

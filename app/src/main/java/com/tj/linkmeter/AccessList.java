package com.tj.linkmeter;

/**
 * Pure (docs/FLOATING_PHONE.md, "Accessibility on demand"): the colon separated list Android keeps in the secure setting
 * ENABLED_ACCESSIBILITY_SERVICES, and the two edits the app makes to it: put its own entry in, take its own entry out. Nothing else in the
 * list is ever changed, reordered or dropped (the launcher's helper and every other service stay exactly as they were). Android writes an entry in
 * the short form "package/.Class" and reads both that and the long form "package/package.Class", so an entry is compared by what it names.
 */
final class AccessList {
    private AccessList() {}

    /** The long form of an entry ("a.b/.C" becomes "a.b/a.b.C"); an entry without a slash is returned as it is. */
    static String longForm(String entry) {
        if (entry == null) {
            return "";
        }
        String e = entry.trim();
        int slash = e.indexOf('/');
        if (slash <= 0 || slash == e.length() - 1) {
            return e;
        }
        String pkg = e.substring(0, slash);
        String cls = e.substring(slash + 1);
        if (cls.startsWith(".")) {
            cls = pkg + cls;
        }
        return pkg + "/" + cls;
    }

    /** True when the list holds an entry that names the same service as {@code comp} (either form). */
    static boolean contains(String list, String comp) {
        if (list == null || list.isEmpty() || comp == null || comp.isEmpty()) {
            return false;
        }
        String want = longForm(comp);
        for (String e : list.split(":")) {
            if (!e.trim().isEmpty() && longForm(e).equals(want)) {
                return true;
            }
        }
        return false;
    }

    /** The list with {@code comp} added at the end, once. A list that already names it is returned as it is, byte for byte. */
    static String add(String list, String comp) {
        if (comp == null || comp.trim().isEmpty()) {
            return list == null ? "" : list;
        }
        if (list == null || list.trim().isEmpty()) {
            return comp.trim();
        }
        if (contains(list, comp)) {
            return list;
        }
        return list.endsWith(":") ? list + comp.trim() : list + ":" + comp.trim();
    }

    /**
     * The list without any entry that names {@code comp}; every other entry stays in its place and in its own form. A list that does not name it
     * is returned as it is, byte for byte.
     */
    static String remove(String list, String comp) {
        if (list == null || list.isEmpty() || !contains(list, comp)) {
            return list == null ? "" : list;
        }
        String want = longForm(comp);
        StringBuilder out = new StringBuilder();
        for (String e : list.split(":")) {
            if (e.trim().isEmpty() || longForm(e).equals(want)) {
                continue;
            }
            if (out.length() > 0) {
                out.append(':');
            }
            out.append(e.trim());
        }
        return out.toString();
    }
}

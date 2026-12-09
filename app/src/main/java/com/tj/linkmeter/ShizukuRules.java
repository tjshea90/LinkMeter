package com.tj.linkmeter;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * No Android in here (tested in tools/test/ShizukuRulesTest.java). Phone only: what to say about the Shizuku app that is installed on a phone that
 * runs Android 17 (API 37), and the one line of facts the Probe prints about it. Read docs/SHIZUKU_ANDROID17.md first.
 *
 * Why this exists (round 25, read from source, NOT seen on a device): Android 17 changed the return type of the hidden call
 * IPackageManager.getInstalledPackages(long, int) (ParceledListSlice became PackageInfoList). The official Shizuku 13.6.0 calls it in its server
 * (while it hands its connection to apps and while it loads its list of allowed apps) and in the manager (its list of apps), so on Android 17 it can
 * fail with NoSuchMethodError / ClassCastException. The official project has no release with a fix (its last release is 13.6.0). Forks fix it; the
 * one this app recommends is thedjchi's v13.7.0-thedjchi (same package name, so everything here keeps working).
 *
 * A fork cannot be told from the official build by its name in every case (Cinnazuku numbers its builds exactly like the official one), so this
 * does not pretend to know: it says something only when Shizuku is not running at all, never when Shizuku works, and it words the advice as
 * "if starting it does not help". The number it keys on is the one the fixed builds are above: 13.7.0.
 */
final class ShizukuRules {
    private ShizukuRules() {}

    /** Android 17 is API level 37. */
    static final int ANDROID_17_SDK = 37;

    /** The first version number that is above the official 13.6.0 (the last official release, which has the Android 17 trouble). */
    static final int[] FIRST_NEWER = {13, 7, 0};

    /** Where the steps are written. */
    static final String DOC = "docs/SHIZUKU_ANDROID17.md in the LinkMeter repository on GitHub";

    /** The package of the Shizuku manager app (the official one and the drop-in forks). */
    static final String PACKAGE = "moe.shizuku.privileged.api";

    private static final Pattern NUM = Pattern.compile("^\\s*(\\d+)\\.(\\d+)(?:\\.(\\d+))?");

    /** The leading major, minor and patch of a version name ("13.7.0-thedjchi" is 13, 7, 0), or null when it does not start with numbers. */
    static int[] numbers(String versionName) {
        if (versionName == null) {
            return null;
        }
        Matcher m = NUM.matcher(versionName);
        if (!m.find()) {
            return null;
        }
        try {
            return new int[] {Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), m.group(3) == null ? 0 : Integer.parseInt(m.group(3))};
        } catch (NumberFormatException tooBig) {
            return null;
        }
    }

    /** The version name says "above the official 13.6.0" (so it is not the build with the Android 17 trouble, as far as a number can tell). */
    static boolean newerThanTheTrouble(String versionName) {
        int[] n = numbers(versionName);
        if (n == null) {
            return false;
        }
        for (int i = 0; i < 3; i++) {
            if (n[i] != FIRST_NEWER[i]) {
                return n[i] > FIRST_NEWER[i];
            }
        }
        return true;
    }

    /**
     * The extra sentence for the "Shizuku is not running" card, or "" for nothing to add. Only on Android 17 or later, and only when the installed
     * Shizuku is not known to be above the official one. versionName == null means Shizuku is not installed at all.
     */
    static String hint(int sdk, String versionName) {
        if (sdk < ANDROID_17_SDK) {
            return "";
        }
        if (versionName == null) {
            return "Shizuku is not installed on this phone. For Android 17 install the build described in " + DOC + " (the official Shizuku has a known Android 17 problem).";
        }
        if (newerThanTheTrouble(versionName)) {
            return "";
        }
        String v = versionName.trim().isEmpty() ? "an unknown version" : versionName.trim();
        return "This is Shizuku " + v + ". The official Shizuku 13.6.0 has a known Android 17 problem (it can stop before it reaches any app). "
                + "If starting it does not help, install the build with the fix described in " + DOC + ".";
    }

    /** The Probe's facts about Shizuku in one block. Server numbers are -1 when the server is not reached. Contains no IDs. */
    static String describe(int sdk, String sdkFull, String versionName, long versionCode, boolean binder, int serverVersion, int serverPatch, int serverUid, String selinux) {
        StringBuilder sb = new StringBuilder();
        sb.append("android sdk ").append(sdk);
        if (sdkFull != null && !sdkFull.trim().isEmpty()) {
            sb.append(" (").append(sdkFull.trim()).append(')');
        }
        sb.append("\nshizuku manager ").append(PACKAGE).append(": ");
        if (versionName == null) {
            sb.append("not installed");
        } else {
            sb.append("version ").append(versionName.trim().isEmpty() ? "?" : versionName.trim()).append(", code ").append(versionCode);
            sb.append(newerThanTheTrouble(versionName) ? ", above the official 13.6.0" : ", the official 13.6.0 or a build numbered like it");
        }
        sb.append("\nshizuku server: ");
        if (!binder) {
            sb.append("no connection (not running, or it did not hand its connection to this app)");
        } else {
            sb.append("connected, api ").append(serverVersion).append(" patch ").append(serverPatch).append(", runs as ").append(serverUidWords(serverUid));
            if (selinux != null && !selinux.trim().isEmpty()) {
                sb.append(", context ").append(selinux.trim());
            }
        }
        String h = binder ? "" : hint(sdk, versionName); // a Shizuku that is connected needs no advice
        if (!h.isEmpty()) {
            sb.append("\nnote: ").append(h);
        }
        return sb.toString();
    }

    private static String serverUidWords(int uid) {
        if (uid == 0) {
            return "root (uid 0)";
        }
        if (uid == 2000) {
            return "shell (uid 2000)";
        }
        return "uid " + uid;
    }
}

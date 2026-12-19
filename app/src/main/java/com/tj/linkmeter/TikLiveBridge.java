package com.tj.linkmeter;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * Tablet (round 54, docs/TIKLIVE_WAKE.md): the door the user's TikLive app on the SAME tablet uses when it opens and cannot reach its
 * helper on the phone. Only {@link #call} is served. Exported, but every call first proves the caller (the same check as the
 * Launcher's door, {@link LauncherIdentity}): the caller's uid owns com.tj.tiklive AND that package carries TikLive's pinned certificate.
 * TikLive's key is kept in its own repo, so the check keeps other apps out rather than proving much; what it guards is small anyway
 * (the phone's hotspot on, TikLive's helper started: both things the user's own buttons do).
 *
 * <pre>
 *   call("wake_start") -> ok, state, text, already   (starts ONE job on its own thread; answers at once)
 *   call("wake_state") -> ok, state, text, tabletWifi (state: IDLE | RUNNING | DONE | FAILED; tabletWifi "off" = TikLive opens the Wi-Fi panel)
 * </pre>
 */
public final class TikLiveBridge extends ContentProvider {
    public static final String AUTHORITY = "com.tj.linkmeter.tiklive";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle out = new Bundle();
        if (!callerIsTikLive()) {
            out.putBoolean("ok", false);
            out.putString("text", "refused: only the TikLive app may ask");
            return out;
        }
        try {
            String[] s;
            switch (method == null ? "" : method) {
                case "wake_start":
                    s = TikLiveWakeJob.start(getContext());
                    out.putBoolean("already", s.length > 2 && !s[2].isEmpty());
                    break;
                case "wake_state":
                    s = TikLiveWakeJob.snapshot();
                    break;
                default:
                    out.putBoolean("ok", false);
                    out.putString("text", "unknown method");
                    return out;
            }
            out.putBoolean("ok", !TikLiveWakeJob.FAILED.equals(s[0]) || "wake_state".equals(method));
            out.putString("state", s[0]);
            out.putString("text", s[1]);
            out.putString("tabletWifi", s.length > 3 ? s[3] : ""); // "off": the tablet's Wi-Fi could not be switched on without a screen
            return out;
        } catch (RuntimeException e) {
            // an exception that leaves a provider call ends the caller's call with a crash of this process: said as what it is instead
            out.putBoolean("ok", false);
            out.putString("text", "error: " + e);
            return out;
        }
    }

    private boolean callerIsTikLive() {
        final android.content.Context c = getContext();
        if (c == null) {
            return false;
        }
        int uid = Binder.getCallingUid();
        if (uid == Process.myUid()) {
            return false; // this app never asks itself
        }
        final PackageManager pm = c.getPackageManager();
        String[] pkgs = pm.getPackagesForUid(uid);
        boolean debug = (c.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        return LauncherIdentity.accepts(TikLiveWakeRules.PACKAGE, TikLiveWakeRules.PINNED, pkgs, pkg -> certsOf(pm, pkg), debug);
    }

    /** The SHA-256 (hex) of every certificate the installed package is signed with; null when it cannot be read. */
    private static String[] certsOf(PackageManager pm, String pkg) {
        try {
            PackageInfo info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
            if (info == null || info.signingInfo == null) {
                return null;
            }
            Signature[] sigs = info.signingInfo.getApkContentsSigners();
            if (sigs == null) {
                return null;
            }
            String[] out = new String[sigs.length];
            for (int i = 0; i < sigs.length; i++) {
                StringBuilder b = new StringBuilder(64);
                for (byte x : MessageDigest.getInstance("SHA-256").digest(sigs[i].toByteArray())) {
                    b.append(String.format(Locale.US, "%02X", x));
                }
                out[i] = b.toString();
            }
            return out;
        } catch (PackageManager.NameNotFoundException | NoSuchAlgorithmException | RuntimeException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------------------------------------ nothing else is served

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}

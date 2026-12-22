package com.tj.linkmeter;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.provider.MediaStore;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ScheduledFuture;

/**
 * Phone side of the tablet's Screenshot button (round 62, docs/SCREENSHOT.md; the request is Screen.shot): asks the shell helper for a
 * picture (ShellShot) and saves it where the phone keeps its own screenshots, through Android's media database, so the gallery and every
 * app's list of pictures to attach have it at once. Nothing here runs, and nothing is kept, unless the button is pressed.
 */
final class PhoneShot {
    private PhoneShot() {}

    // ------------------------------------------------------------ the shell helper's answers

    private static final Object LOCK = new Object();
    private static int number;
    /** The answer to request {@link #number}, or null while it is awaited. */
    private static ShotRules.Answer answer;

    /** One line of the touch helper's output that is a screenshot's: true when it was (the caller then does nothing more with it). */
    static boolean fromHelper(String line) {
        if (!line.startsWith("SHOT ")) {
            return false;
        }
        ShotRules.Answer a = ShotRules.parse(line);
        synchronized (LOCK) {
            if (a != null && a.id == number) { // one that comes after its request gave up belongs to nobody
                answer = a;
                LOCK.notifyAll();
            }
        }
        return true;
    }

    /** Asks the helper for a picture of that display and waits for its answer. One caller at a time (Screen.shot). */
    static ShotRules.Answer ask(PhoneClip.Helper h, int display, String ext, long waitMs) throws IOException {
        int mine;
        synchronized (LOCK) {
            mine = ++number;
            answer = null;
        }
        h.write(ShotRules.askLine(mine, display, ext));
        long end = SystemClock.elapsedRealtime() + waitMs;
        synchronized (LOCK) {
            while (answer == null) {
                long left = end - SystemClock.elapsedRealtime();
                if (left <= 0) {
                    number++; // a late answer is not taken for the next request's
                    throw new IOException("the phone's helper did not answer");
                }
                try {
                    LOCK.wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted");
                }
            }
            return answer;
        }
    }

    // ------------------------------------------------------------ saving

    /** The folder and kind of the phone's own screenshots (ShotRules.place). */
    static ShotRules.Place place(Context c) {
        String folder = null;
        String mime = null;
        Bundle q = new Bundle();
        q.putString(ContentResolver.QUERY_ARG_SQL_SELECTION, MediaStore.MediaColumns.RELATIVE_PATH + " IN (?,?)");
        q.putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, new String[] {ShotRules.DCIM, ShotRules.PICTURES});
        q.putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, new String[] {MediaStore.MediaColumns.DATE_ADDED});
        q.putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING);
        q.putInt(ContentResolver.QUERY_ARG_LIMIT, 1);
        try (Cursor k = c.getContentResolver().query(images(), new String[] {MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.MIME_TYPE},
                q, null)) {
            if (k != null && k.moveToFirst()) {
                folder = k.getString(0);
                mime = k.getString(1);
            }
        } catch (RuntimeException e) {
            folder = null; // no answer from the media database: the maker's usual folder
        }
        return ShotRules.place(folder, mime, Build.MANUFACTURER, there(ShotRules.DCIM), there(ShotRules.PICTURES));
    }

    private static boolean there(String folder) {
        try {
            return new File(Environment.getExternalStorageDirectory(), folder).isDirectory();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static Uri images() {
        return MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
    }

    /** Writes the picture's bytes. */
    interface Source {
        void write(OutputStream o) throws IOException;
    }

    /**
     * Saves one picture under that name. It stays hidden from every other app until it is whole (IS_PENDING), and a picture that could not be
     * finished is taken away again: an app never sees half a screenshot. Throws with the reason when it was not saved.
     */
    static void save(Context c, ShotRules.Place place, String name, Source src) throws IOException {
        ContentResolver cr = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        v.put(MediaStore.MediaColumns.MIME_TYPE, place.mime());
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, place.folder);
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri u;
        try {
            u = cr.insert(images(), v);
        } catch (RuntimeException e) {
            throw new IOException("the phone's gallery did not take it (" + e.getMessage() + ")");
        }
        if (u == null) {
            throw new IOException("the phone's gallery did not take it");
        }
        boolean done = false;
        try {
            try (OutputStream o = cr.openOutputStream(u)) {
                if (o == null) {
                    throw new IOException("the phone could not open the new picture");
                }
                src.write(o);
            }
            ContentValues shown = new ContentValues();
            shown.put(MediaStore.MediaColumns.IS_PENDING, 0);
            cr.update(u, shown, null, null);
            if (!visible(cr, u)) {
                throw new IOException("the phone's gallery does not show it");
            }
            done = true;
        } catch (RuntimeException e) {
            throw new IOException("the phone could not save it (" + e.getMessage() + ")");
        } finally {
            if (!done) {
                try {
                    cr.delete(u, null, null);
                } catch (RuntimeException ignored) {
                    // still pending: Android removes it by itself after a week, and no app sees it meanwhile
                }
            }
        }
    }

    /** Read back: the picture is in the media database for every app to see. */
    private static boolean visible(ContentResolver cr, Uri u) {
        try (Cursor k = cr.query(u, new String[] {MediaStore.MediaColumns.IS_PENDING}, null, null, null)) {
            return k != null && k.moveToFirst() && k.getInt(0) == 0;
        }
    }

    /**
     * The helper's picture, straight from its file into the new one: that file is in the shell user's own folder, which this app cannot read,
     * so a shell command reads it out and removes it.
     */
    static void copy(ShotRules.Answer a, String ext, OutputStream o) throws IOException {
        String path = ShotRules.path(a.id, ext);
        Process p = Priv.spawn("cat " + path + "; rm -f " + path);
        ScheduledFuture<?> dog = Screen.endLate(p);
        long n = 0;
        try {
            InputStream in = p.getInputStream();
            byte[] buf = new byte[64 * 1024];
            int k;
            while ((k = in.read(buf)) >= 0) {
                o.write(buf, 0, k);
                n += k;
            }
        } catch (RuntimeException e) { // Shizuku's process turns a dead binder into one
            throw new IOException("Shizuku stopped");
        } finally {
            if (dog != null) {
                dog.cancel(false);
            }
            Priv.destroy(p);
        }
        if (n != a.bytes) {
            throw new IOException("only " + n + " of " + a.bytes + " bytes of the picture came through");
        }
    }

    // ------------------------------------------------------------ for the Probe

    private static volatile String last = "";

    static void note(String what) {
        String s = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date()) + " " + what.replaceAll("[\\r\\n]+", " ");
        last = s.length() > 400 ? s.substring(0, 400) : s;
    }

    /** The last screenshot asked for from the tablet, in a line ("" when none since LinkMeter started). */
    static String last() {
        return last;
    }
}

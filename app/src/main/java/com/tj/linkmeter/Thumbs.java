package com.tj.linkmeter;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;

/**
 * Thumbnails for the file lists, built for a low-memory tablet: a small in-memory cache (4 to 10 MB), two worker threads that take
 * the NEWEST request first (what is on screen now, not what was scrolled past), and a disk cache for thumbnails fetched from the
 * other device so they are not fetched twice. A file without a thumbnail is remembered, so scrolling does not retry it.
 */
final class Thumbs {
    /** Makes a thumbnail. key identifies the file and its version; the result may be null. */
    interface Loader {
        Bitmap load(String key, String path, FileKind kind, int px) throws Exception;
    }

    /** Fetches a picture's bytes from the other device (round 42: the phone's app icons); null when it has none. */
    interface Fetch {
        byte[] get(String path, int px) throws IOException;
    }

    /**
     * Round 42: thrown by a loader when the picture could not be fetched this time (the link was down, the phone was busy). Unlike a
     * file that has no thumbnail, it is not remembered as missing: the next time the picture is shown it is asked for again.
     */
    static final class TryLater extends Exception {
        TryLater(Throwable cause) {
            super(cause);
        }
    }

    private static Thumbs instance;

    static synchronized Thumbs get(Context c) {
        if (instance == null) {
            instance = new Thumbs(c.getApplicationContext());
        }
        return instance;
    }

    /**
     * Android says memory is short, or this app's screens are out of sight: the picture cache lets go (the pictures come back from the disk cache
     * when they are asked for again). Does not make the cache if the Files tab was never opened. 40 and up: the app is in the background list;
     * 15: the system is critically short while the app runs; 20: the screen went away (half of it goes).
     */
    static void trim(int level) {
        Thumbs t;
        synchronized (Thumbs.class) {
            t = instance;
        }
        if (t == null) {
            return;
        }
        if (level >= 40 || level == 15) {
            t.cache.evictAll();
        } else if (level >= 20) {
            t.cache.trimToSize(t.cache.maxSize() / 2);
        }
    }

    /**
     * Forgets the pictures whose key starts like this (round 76, F18: the small pictures of the phone's texts, once nothing of them may stay),
     * also one that is being made now. Does not make the cache if no picture was ever shown.
     */
    static void dropPrefix(String prefix) {
        Thumbs t;
        synchronized (Thumbs.class) {
            t = instance;
        }
        if (t == null) {
            return;
        }
        t.drops.incrementAndGet();
        for (String k : t.cache.snapshot().keySet()) {
            if (k.startsWith(prefix)) {
                t.cache.remove(k);
            }
        }
    }

    /** Counts {@link #dropPrefix}: a picture asked for before it is shown, but not kept. */
    private final java.util.concurrent.atomic.AtomicInteger drops = new java.util.concurrent.atomic.AtomicInteger();
    private final LruCache<String, Bitmap> cache;
    private final Set<String> missing = new HashSet<>();
    /** Pre-release R3 (round 42): keys waiting in the stack or being made (not queued twice), and keys whose fetch failed lately. */
    private final java.util.HashMap<String, java.util.ArrayList<ImageView>> waiting = new java.util.HashMap<>();
    private final java.util.HashMap<String, Long> later = new java.util.HashMap<>();
    private final ArrayDeque<Runnable> stack = new ArrayDeque<>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final File diskDir;
    private boolean pruned;
    /** Bytes saved since the last look at the disk cache's size (round 36, audit Mica R8: it was looked at once per process). */
    private long savedSincePrune;

    private Thumbs(Context c) {
        int mem = (int) Math.min(10L << 20, Math.max(4L << 20, Runtime.getRuntime().maxMemory() / 12));
        cache = new LruCache<String, Bitmap>(mem) {
            @Override
            protected int sizeOf(String key, Bitmap b) {
                return b.getByteCount();
            }
        };
        diskDir = new File(c.getCacheDir(), "thumbs");
        for (int i = 0; i < 2; i++) {
            Thread t = new Thread(this::work, "linkmeter-thumbs");
            t.setDaemon(true);
            t.start();
        }
    }

    private void work() {
        while (true) {
            Runnable r;
            synchronized (stack) {
                while (stack.isEmpty()) {
                    try {
                        stack.wait();
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                r = stack.pollLast();
            }
            try {
                r.run();
            } catch (RuntimeException | OutOfMemoryError ignored) {
                // one bad file must not stop the worker
            }
        }
    }

    /** Round 44 (Gemini E3): the picture when it is in memory now, else null (nothing is fetched). */
    Bitmap peek(String key) {
        return cache.get(key);
    }

    /**
     * Shows the thumbnail in target when it is ready. The caller has already put the file-type icon in target; target is only
     * changed if it still wants this key by then (a recycled list row may want another file).
     */
    void load(final ImageView target, final String key, final String path, final FileKind kind, final int px, final Loader loader) {
        target.setTag(key);
        Bitmap b = cache.get(key);
        if (b != null) {
            target.setImageBitmap(b);
            return;
        }
        synchronized (this) {
            if (missing.contains(key)) {
                return;
            }
            Long failed = later.get(key);
            if (failed != null && android.os.SystemClock.elapsedRealtime() - failed < 30_000L) {
                return; // failed a moment ago (the link, a busy phone): not asked again on every redraw
            }
            java.util.ArrayList<ImageView> w = waiting.get(key);
            if (w != null) {
                if (!w.contains(target)) {
                    w.add(target); // already on its way: this view gets it too
                }
                return;
            }
            w = new java.util.ArrayList<>();
            w.add(target);
            waiting.put(key, w);
        }
        Job task = new Job(key) {
            @Override
            public void run() {
                Bitmap made = null;
                try {
                    made = make(key, path, kind, px, loader);
                } finally {
                    final java.util.ArrayList<ImageView> ts;
                    synchronized (Thumbs.this) {
                        ts = waiting.remove(key);
                    }
                    final Bitmap shown = made;
                    if (shown != null && ts != null) {
                        ui.post(() -> {
                            for (ImageView t : ts) {
                                if (key.equals(t.getTag())) {
                                    t.setImageBitmap(shown);
                                }
                            }
                        });
                    }
                }
            }
        };
        synchronized (stack) {
            stack.addLast(task);
            while (stack.size() > 400) {
                Runnable dropped = stack.pollFirst();
                if (dropped instanceof Job) {
                    synchronized (this) {
                        waiting.remove(((Job) dropped).key); // never made: free to be asked for again
                    }
                }
            }
            stack.notify();
        }
    }

    /** A queued request, with its key so a request dropped from a full stack can be asked for again. */
    private abstract static class Job implements Runnable {
        final String key;

        Job(String key) {
            this.key = key;
        }
    }

    /** Makes one picture (on a worker), or null; nothing is made when no view wants it any more (scrolled away before its turn). */
    private Bitmap make(final String key, final String path, final FileKind kind, final int px, final Loader loader) {
        boolean wanted = false;
        synchronized (this) {
            java.util.ArrayList<ImageView> ts = waiting.get(key);
            for (int i = 0; ts != null && i < ts.size(); i++) {
                if (key.equals(ts.get(i).getTag())) {
                    wanted = true;
                    break;
                }
            }
        }
        if (!wanted) {
            return null;
        }
        Bitmap made = null;
        final int dropped = drops.get();
        try {
            made = loader.load(key, path, kind, px);
        } catch (TryLater tl) {
            synchronized (this) {
                if (later.size() > 500) {
                    later.clear();
                }
                later.put(key, android.os.SystemClock.elapsedRealtime());
            }
            return null; // not this time: asked for again after a short rest
        } catch (Exception ignored) {
            // no thumbnail for this one
        }
        if (made == null) {
            synchronized (this) {
                if (missing.size() > 3000) {
                    missing.clear();
                }
                missing.add(key);
            }
            return null;
        }
        if (dropped == drops.get()) {
            cache.put(key, made);
        }
        return made;
    }

    /** A loader for the other device: asks it for a small JPEG, keeping a copy on disk. */
    Loader remote(final RemoteStore rs) {
        return bytes(rs::thumbnail, ".jpg", true); // audit 2026-12-13 (22): a network error is tried again later, not remembered as "no thumbnail" until a restart
    }

    /**
     * A loader for pictures fetched from the other device as bytes (a JPEG or PNG), keeping a copy on disk named after the key.
     * retryFailed: a failed fetch (IOException) is tried again the next time the picture is shown instead of being remembered as
     * missing (round 42, app icons: a dropped link must not leave the drawer with letters for the rest of the day).
     */
    Loader bytes(final Fetch fetch, final String ext, final boolean retryFailed) {
        return (key, path, kind, px) -> {
            File f = new File(diskDir, sha1(key) + ext);
            if (f.isFile() && f.length() > 0) {
                Bitmap b = BitmapFactory.decodeFile(f.getPath());
                if (b != null) {
                    f.setLastModified(System.currentTimeMillis());
                    return b;
                }
            }
            byte[] jpg;
            try {
                jpg = fetch.get(path, px);
            } catch (IOException e) {
                if (retryFailed) {
                    throw new TryLater(e);
                }
                throw e;
            }
            if (jpg == null || jpg.length == 0) {
                return null;
            }
            Bitmap b = BitmapFactory.decodeByteArray(jpg, 0, jpg.length);
            if (b != null) {
                save(f, jpg);
            }
            return b;
        };
    }

    private void save(File f, byte[] jpg) {
        try {
            boolean first;
            synchronized (this) {
                first = !pruned || savedSincePrune >= (10L << 20); // the first save, then every 10 MB saved
                pruned = true;
                savedSincePrune = first ? jpg.length : savedSincePrune + jpg.length;
            }
            if (first) {
                prune(); // outside the lock (round 35, LM-07): load() takes it on the UI thread, and a full folder takes a while to sort
            }
            if (!diskDir.isDirectory() && !diskDir.mkdirs()) {
                return;
            }
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(jpg);
            }
        } catch (IOException ignored) {
            // the next request fetches it again
        }
    }

    /** Keeps the disk cache under about 40 MB: the least recently used files go first. */
    private void prune() {
        File[] fs = diskDir.listFiles();
        if (fs == null) {
            return;
        }
        long total = 0;
        for (File f : fs) {
            total += f.length();
        }
        if (total < 40L << 20) {
            return;
        }
        // each file's time read once (a sort asks for it about 2 n log n times, each a disk look-up)
        final long[][] byAge = new long[fs.length][2];
        for (int i = 0; i < fs.length; i++) {
            byAge[i][0] = fs[i].lastModified();
            byAge[i][1] = i;
        }
        Arrays.sort(byAge, Comparator.comparingLong(a -> a[0]));
        for (long[] a : byAge) {
            if (total < 25L << 20) {
                break;
            }
            File f = fs[(int) a[1]];
            total -= f.length();
            f.delete();
        }
    }

    static String sha1(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte x : d) {
                sb.append(String.format("%02x", x));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    /** For the Information box: how many thumbnails are held in memory. */
    String report() {
        return cache.size() / 1024 + " KB of " + cache.maxSize() / 1024 + " KB";
    }
}

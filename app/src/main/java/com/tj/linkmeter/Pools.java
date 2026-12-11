package com.tj.linkmeter;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Small helpers for the tablet's worker pools. */
final class Pools {
    private Pools() {}

    /**
     * Lets the idle threads of a pool end after 30 seconds (the next job starts one again). A fixed pool otherwise keeps every thread it ever
     * made, with its stack, for as long as the app lives, for screens the user opened once an hour ago. The jobs, and the order they run in,
     * are the same. Anything that is not a plain thread pool is returned as it is.
     */
    static ExecutorService napping(ExecutorService pool) {
        if (pool instanceof ThreadPoolExecutor) {
            ThreadPoolExecutor t = (ThreadPoolExecutor) pool;
            t.setKeepAliveTime(30, TimeUnit.SECONDS);
            t.allowCoreThreadTimeOut(true);
        }
        return pool;
    }

    /**
     * One worker thread that runs the jobs one at a time in the order they came, and ends after 30 idle seconds (the next job starts it again).
     * What {@code Executors.newSingleThreadExecutor} does, except that that one returns a wrapper that {@link #napping} cannot reach into.
     */
    static ExecutorService single(ThreadFactory factory) {
        return napping(new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<Runnable>(), factory));
    }
}

package com.tj.linkmeter;

import java.util.concurrent.ExecutorService;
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
}

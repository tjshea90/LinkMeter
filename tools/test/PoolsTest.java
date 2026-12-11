package com.tj.linkmeter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Checks of Pools: the worker pools of the tablet's tabs (one thread that runs jobs in order, idle threads that end). */
public final class PoolsTest {
    private static int checks;
    private static int failed;

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] args) throws Exception {
        ExecutorService one = Pools.single(r -> {
            Thread t = new Thread(r, "pools-test");
            t.setDaemon(true);
            t.setUncaughtExceptionHandler((th, e) -> { }); // the check below throws on purpose
            return t;
        });
        yes(one instanceof ThreadPoolExecutor, "single: a real thread pool (the idle-end setting can reach it)");
        ThreadPoolExecutor t = (ThreadPoolExecutor) one;
        yes(t.getCorePoolSize() == 1 && t.getMaximumPoolSize() == 1, "single: exactly one worker");
        yes(t.allowsCoreThreadTimeOut(), "single: its idle thread may end");
        yes(t.getKeepAliveTime(TimeUnit.SECONDS) == 30, "single: after 30 seconds");

        // jobs run one at a time, in the order they were given, whatever they take
        final List<Integer> order = Collections.synchronizedList(new ArrayList<Integer>());
        final AtomicInteger running = new AtomicInteger();
        final AtomicInteger most = new AtomicInteger();
        final CountDownLatch done = new CountDownLatch(200);
        for (int i = 0; i < 200; i++) {
            final int n = i;
            one.execute(() -> {
                int now = running.incrementAndGet();
                most.accumulateAndGet(now, Math::max);
                if (n % 17 == 0) {
                    try {
                        Thread.sleep(2);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                order.add(n);
                running.decrementAndGet();
                done.countDown();
            });
        }
        yes(done.await(20, TimeUnit.SECONDS), "single: all 200 jobs ran");
        boolean inOrder = order.size() == 200;
        for (int i = 0; i < order.size(); i++) {
            inOrder &= order.get(i) == i;
        }
        yes(inOrder, "single: in the order they were given");
        yes(most.get() == 1, "single: never two at once (" + most.get() + ")");

        // a job that fails does not end the pool: the next one still runs
        final CountDownLatch after = new CountDownLatch(1);
        one.execute(() -> {
            throw new IllegalStateException("a failing job");
        });
        one.execute(after::countDown);
        yes(after.await(5, TimeUnit.SECONDS), "single: a job that throws does not stop the next one");

        // the idle end itself (shortened for the check): the thread goes, the next job starts a new one
        t.setKeepAliveTime(100, TimeUnit.MILLISECONDS);
        Thread.sleep(600);
        yes(t.getPoolSize() == 0, "single: the idle thread ended (" + t.getPoolSize() + ")");
        final CountDownLatch again = new CountDownLatch(1);
        one.execute(again::countDown);
        yes(again.await(5, TimeUnit.SECONDS), "single: the next job after the idle end still runs");
        one.shutdownNow();

        // napping leaves what is not a plain pool alone (newSingleThreadExecutor's wrapper is not one)
        ExecutorService wrapped = Executors.newSingleThreadExecutor();
        yes(Pools.napping(wrapped) == wrapped, "napping: a wrapped executor is returned as it was");
        wrapped.shutdownNow();

        System.out.println(checks + " checks, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}

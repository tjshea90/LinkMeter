package androidx.test.runner.lifecycle;

public final class ActivityLifecycleMonitorRegistry { private static ActivityLifecycleMonitor I; public static ActivityLifecycleMonitor getInstance(){return I;} public static void registerInstance(ActivityLifecycleMonitor m){I=m;} }

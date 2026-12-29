package androidx.test.platform.app;

public final class InstrumentationRegistry { private static android.app.Instrumentation I; public static android.app.Instrumentation getInstrumentation(){return I;} public static void registerInstance(android.app.Instrumentation i, android.os.Bundle b){I=i;} }

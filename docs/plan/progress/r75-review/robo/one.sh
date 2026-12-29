#!/usr/bin/env bash
# one.sh NAME Class method...  runs single test methods
N=$1; C=$2; shift 2; L=/home/claude/work/libs; H=/home/claude/work/rev/robo; O=$H/c/$N
SH="$L/x-api/classes.jar:$L/x-provider/classes.jar:$L/x-aidl/classes.jar:$L/x-shared/classes.jar"; LIB=$(ls $H/lib/*.jar | tr '\n' ':')
mkdir -p $H/one && [ -f $H/one/One.class ] || { cat > $H/one/One.java <<'J'
import org.junit.runner.*; public class One { public static void main(String[] a) throws Exception { for (int i = 1; i < a.length; i++) { Result r = new JUnitCore().run(Request.method(Class.forName(a[0]), a[i])); for (org.junit.runner.notification.Failure f : r.getFailures()) System.out.println("FAIL " + f.getTestHeader() + " " + f.getTrace()); System.out.println(a[i] + (r.wasSuccessful() ? " OK" : " FAILED")); } System.exit(0); } }
J
javac -d $H/one -cp "$LIB" $H/one/One.java 2>&1 | grep -v Picked; }
cd "$O/run" && java -Xmx3g --add-opens=java.base/java.lang=ALL-UNNAMED --add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.net=ALL-UNNAMED --add-opens=java.base/java.io=ALL-UNNAMED --add-opens=java.base/java.nio=ALL-UNNAMED --add-opens=java.base/java.security=ALL-UNNAMED --add-opens=java.base/java.text=ALL-UNNAMED --add-opens=java.base/sun.nio.ch=ALL-UNNAMED --add-opens=java.base/jdk.internal.access=ALL-UNNAMED -Drobolectric.offline=true -Drobolectric.dependency.dir=$H/sdk -Drobolectric.graphicsMode=NATIVE -Dpreview.out=$H/out-$N -cp "$H/one:$O/test:$H/c/stubs:$O/app:$SH:$LIB$L/android14.jar" One "$C" "$@" 2>&1 | grep -v "^Picked up"

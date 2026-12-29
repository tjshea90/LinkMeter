#!/usr/bin/env bash
# run.sh NAME TestClass...
N=$1; shift; L=/home/claude/work/libs; H=/home/claude/work/rev/robo; O=$H/c/$N
SH="$L/x-api/classes.jar:$L/x-provider/classes.jar:$L/x-aidl/classes.jar:$L/x-shared/classes.jar"
LIB=$(ls $H/lib/*.jar | tr '\n' ':')
cd "$O/run" && mkdir -p $H/out && java -Xmx3g -XX:+IgnoreUnrecognizedVMOptions --add-opens=java.base/java.lang=ALL-UNNAMED --add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.net=ALL-UNNAMED --add-opens=java.base/java.io=ALL-UNNAMED --add-opens=java.base/java.nio=ALL-UNNAMED --add-opens=java.base/java.security=ALL-UNNAMED --add-opens=java.base/java.text=ALL-UNNAMED --add-opens=java.base/sun.nio.ch=ALL-UNNAMED --add-opens=java.base/jdk.internal.access=ALL-UNNAMED -Drobolectric.offline=true -Drobolectric.dependency.dir=$H/sdk -Drobolectric.graphicsMode=NATIVE -Dpreview.out=$H/out-$N -cp "$O/test:$H/c/stubs:$O/app:$SH:$LIB$L/android14.jar" org.junit.runner.JUnitCore "$@" 2>&1 | grep -v "^Picked up"

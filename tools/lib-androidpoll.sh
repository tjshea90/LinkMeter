# Sourced by the tests. android_poll DIR: compiles tools/test/androidpoll into DIR and sets ANDROID_POLL to the Java options that make
# java.nio wait on sockets the way Android does (see AndroidPollProvider). Needs Java 17 or newer.
android_poll() {
  local log
  mkdir -p "$1"
  log=$(javac -proc:none -nowarn -encoding UTF-8 --patch-module java.base=tools/test/androidpoll -d "$1" \
    tools/test/androidpoll/sun/nio/ch/AndroidPollProvider.java 2>&1) || { echo "$log"; return 1; }
  ANDROID_POLL="--patch-module java.base=$1 -Djava.nio.channels.spi.SelectorProvider=sun.nio.ch.AndroidPollProvider"
}

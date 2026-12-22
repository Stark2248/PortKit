#!/bin/sh
set -eu
cd "$(dirname "$0")"
if [ -n "${JAVA_HOME:-}" ]; then
    PATH="$JAVA_HOME/bin:$PATH"
elif ! command -v jar >/dev/null 2>&1; then
    jdk=$(java -XshowSettings:properties -version 2>&1 | sed -n 's/^ *java.home = //p' | tr -d '\r')
    if command -v cygpath >/dev/null 2>&1; then jdk=$(cygpath -u "$jdk"); fi
    PATH="${jdk:?Install JDK 21 or set JAVA_HOME}/bin:$PATH"
fi
mkdir -p build/classes
javac --release 21 -encoding UTF-8 -d build/classes src/PortKit.java
jar --create --file build/portkit.jar --main-class PortKit -C build/classes .

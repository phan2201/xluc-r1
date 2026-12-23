#!/bin/bash
# Chạy kiểm thử logic trên máy tính (sau ./build.sh)
set -e
cd "$(dirname "$0")"
ANDROID_JAR=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
mkdir -p build/test
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -cp "build/classes:$ANDROID_JAR:$(ls libs/*.jar | tr "\n" ":")" -d build/test test/vn/r1/troly/*.java
java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "build/test:build/classes:res-java:test/lib/org-json-android51.jar:$ANDROID_JAR:$(ls libs/*.jar | tr "\n" ":")" vn.r1.troly.Tests

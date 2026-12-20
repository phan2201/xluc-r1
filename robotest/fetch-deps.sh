#!/bin/bash
# Thư viện Android 14 cho Robolectric (chạy kiểm thử cả app trên máy tính, chế độ offline)
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p robo-deps
f=robo-deps/android-all-instrumented-14-robolectric-10818077-i4.jar
[ -f "$f" ] || curl -fL -o "$f" https://repo1.maven.org/maven2/org/robolectric/android-all-instrumented/14-robolectric-10818077-i4/android-all-instrumented-14-robolectric-10818077-i4.jar
echo "Đủ thư viện kiểm thử: $f"

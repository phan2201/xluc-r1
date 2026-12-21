#!/bin/bash
# Thư viện Android 14 cho Robolectric (chạy kiểm thử cả app trên máy tính, chế độ offline). Tải bằng Maven.
set -euo pipefail
cd "$(dirname "$0")"
f=robo-deps/android-all-instrumented-14-robolectric-10818077-i4.jar
if [ ! -f "$f" ]; then
  mkdir -p robo-deps
  mvn -q -B dependency:copy -Dartifact=org.robolectric:android-all-instrumented:14-robolectric-10818077-i4 \
      -DoutputDirectory=robo-deps ${MVN_EXTRA:-}
fi
echo "Đủ thư viện kiểm thử: $f"

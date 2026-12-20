#!/bin/bash
# Tải 2 file android.jar (thuộc Android SDK của Google, không đưa vào kho vì giấy phép SDK) từ nguồn chính thức.
#   tools/android/android-34.jar  mốc cho D8 khi chuyển thư viện Java mới (NewPipe) sang Android 5.1
#   tools/android/android-22.jar  danh sách hàm của Android 5.1 để tools/apicheck.py kiểm tra
set -euo pipefail
cd "$(dirname "$0")/android"
get() {  # get <file đích> <link zip> <đường dẫn trong zip> <sha256>
  if [ -f "$1" ] && echo "$4  $1" | sha256sum -c --quiet 2>/dev/null; then return; fi
  echo "Đang tải $1 từ $2"
  tmp=$(mktemp -d)
  curl -fsSL -o "$tmp/p.zip" "$2"
  unzip -q -o "$tmp/p.zip" "$3" -d "$tmp"
  cp "$tmp/$3" "$1"
  rm -rf "$tmp"
  echo "$4  $1" | sha256sum -c --quiet || { echo "Sai mã kiểm tra: $1"; rm -f "$1"; exit 1; }
}
get android-34.jar https://dl.google.com/android/repository/platform-34-ext12_r01.zip android-34-ext12/android.jar cacbe3424c397500d0061159c61302dbfd83c7e2585474b99d3a3e4c71a7133f
get android-22.jar https://dl.google.com/android/repository/android-22_r02.zip android-5.1.1/android.jar 4bfc0ed20707f6dea2f9591484c7b8a7edc1c2daf5ea0c35dbb58c1e3d9a1cca
echo "Đủ thư viện SDK"

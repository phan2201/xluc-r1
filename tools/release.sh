#!/bin/bash
# Phát hành bản mới lên GitHub Releases. Loa bật "Tự cập nhật" sẽ tự tải và cài (lúc rảnh).
#   1. Tăng android:versionCode (bắt buộc) và android:versionName trong AndroidManifest.xml
#   2. tools/release.sh "Ghi chú thay đổi"
# Cần: keystore.jks — khóa ký app (KHÔNG đưa lên GitHub). Loa chỉ nhận bản ký cùng khóa với bản đang chạy;
#      mất khóa thì phải gỡ app và cài lại bằng máy tính.
#      gh (GitHub CLI) đã đăng nhập, có quyền ghi vào kho.
set -euo pipefail
cd "$(dirname "$0")/.."
[ -f keystore.jks ] || { echo "Thiếu keystore.jks (khóa ký app). Lấy bản sao lưu khóa và đặt vào thư mục gốc dự án."; exit 1; }
VN=$(grep -o 'android:versionName="[^"]*"' AndroidManifest.xml | cut -d'"' -f2)
VC=$(grep -o 'android:versionCode="[^"]*"' AndroidManifest.xml | cut -d'"' -f2)
REPO=${REPO:-$(git remote get-url origin | sed -E 's#^.*github\.com[:/]##; s#\.git$##')}
TAG="v$VN"
NOTES=${1:-"XLUC R1 $VN"}
if gh release view "$TAG" --repo "$REPO" >/dev/null 2>&1; then echo "Đã có bản $TAG: hãy tăng versionCode/versionName"; exit 1; fi
grep -q "REPO = \"$REPO\"" src/vn/r1/troly/Updater.java || { echo "Updater.REPO chưa trỏ tới $REPO"; exit 1; }
./build.sh
./test.sh
mkdir -p build/release
cp R1TroLy.apk build/release/XLUC-R1.apk
python3 - "$VC" "$VN" "$NOTES" "https://github.com/$REPO/releases/download/$TAG/XLUC-R1.apk" <<'PY'
import hashlib, json, os, sys
vc, vn, notes, url = sys.argv[1:5]
d = open('build/release/XLUC-R1.apk', 'rb').read()
json.dump({"versionCode": int(vc), "versionName": vn, "apk": url, "sha256": hashlib.sha256(d).hexdigest(),
           "size": len(d), "notes": notes}, open('build/release/update.json', 'w'), ensure_ascii=False, indent=1)
print(open('build/release/update.json').read())
PY
gh release create "$TAG" build/release/XLUC-R1.apk build/release/update.json --repo "$REPO" --title "XLUC R1 $VN" --notes "$NOTES"
echo "Đã phát hành $TAG. Loa tự cập nhật trong vòng 6 tiếng (hoặc bấm Cài đặt → Cập nhật phần mềm → Kiểm tra bản mới)."

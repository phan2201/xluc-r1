#!/bin/bash
# Phát hành bản mới: đẩy APK và update.json lên nhánh "ota" của kho GitHub. Loa bật "Tự cập nhật" sẽ tự tải
# (https://raw.githubusercontent.com/<kho>/ota/update.json) và cài lúc rảnh.
#   1. Tăng android:versionCode (bắt buộc) và android:versionName trong AndroidManifest.xml, commit và git push
#   2. tools/release.sh "Ghi chú thay đổi"                 (bản ổn định: update.json, kênh thử cũng nhận)
#      CHANNEL=beta tools/release.sh "Ghi chú"            (bản thử: chỉ update-beta.json — loa chọn kênh "Thử nghiệm")
#      Chạy ổn vài ngày thì đưa sang kênh ổn định: tools/promote.sh
# Cần: keystore.jks — khóa ký app (KHÔNG đưa lên GitHub). Loa chỉ nhận bản ký cùng khóa với bản đang chạy;
#      mất khóa thì phải gỡ app và cài lại bằng máy tính.
#      Quyền git push vào kho. Không cần GitHub CLI.
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT=$(pwd)
[ -f keystore.jks ] || { echo "Thiếu keystore.jks (khóa ký app). Lấy bản sao lưu khóa và đặt vào thư mục gốc dự án."; exit 1; }
VN=$(grep -o 'android:versionName="[^"]*"' AndroidManifest.xml | cut -d'"' -f2)
VC=$(grep -o 'android:versionCode="[^"]*"' AndroidManifest.xml | cut -d'"' -f2)
REPO=${REPO:-$(git remote get-url origin | sed -E 's#^.*github\.com[:/]##; s#\.git$##')}
NOTES=${1:-"XLUC R1 $VN"}
CHANNEL=${CHANNEL:-stable}
case "$CHANNEL" in stable) JSON=update.json ;; beta) JSON=update-beta.json ;; *) echo "CHANNEL phải là stable hoặc beta"; exit 1 ;; esac
grep -q "REPO = \"$REPO\"" src/vn/r1/troly/Updater.java || { echo "Updater.REPO chưa trỏ tới $REPO"; exit 1; }
[ -z "$(git status --porcelain)" ] || { echo "Còn thay đổi chưa commit"; exit 1; }
BR=$(git rev-parse --abbrev-ref HEAD)
git fetch -q origin "$BR"
git merge-base --is-ancestor HEAD "origin/$BR" || { echo "Commit hiện tại chưa đẩy lên GitHub: git push trước"; exit 1; }
SRC=$(git rev-parse HEAD)

./build.sh
./test.sh

# Nhánh ota (tạo mới nếu chưa có) trong một thư mục làm việc tạm
W=$(mktemp -d)
trap 'git -C "$ROOT" worktree remove --force "$W" >/dev/null 2>&1 || true' EXIT
if git ls-remote --exit-code origin ota >/dev/null 2>&1 && git fetch -q origin ota; then
  git worktree add -q -B ota "$W" FETCH_HEAD
  OLD=$(python3 -c "import json;print(json.load(open('$W/$JSON'))['versionCode'])" 2>/dev/null || echo 0)
  [ "$VC" -gt "$OLD" ] || { echo "versionCode $VC không lớn hơn bản đang phát hành ($OLD): hãy tăng versionCode"; exit 1; }
else
  git worktree add -q --detach "$W"
  git -C "$W" checkout -q --orphan ota
  git -C "$W" rm -rq --cached . && find "$W" -mindepth 1 -maxdepth 1 ! -name .git -exec rm -rf {} +
fi
APK="XLUC-R1-$VN.apk"
# Bỏ APK cũ, giữ APK mà update.json / update-beta.json đang trỏ tới (kênh kia vẫn tải được)
python3 - "$W" <<'PY'
import glob, json, os, sys
w = sys.argv[1]
keep = set()
for j in ("update.json", "update-beta.json"):
    try: keep.add(json.load(open(os.path.join(w, j)))["apk"].rsplit("/", 1)[1])
    except Exception: pass
for f in glob.glob(os.path.join(w, "XLUC-R1-*.apk")):
    if os.path.basename(f) not in keep: os.remove(f)
PY
cp R1TroLy.apk "$W/$APK"
cat > "$W/README.md" <<MD
# Kênh tự cập nhật của XLUC R1

Nhánh này chỉ chứa bản phát hành cho loa tự tải: \`update.json\` (ổn định), \`update-beta.json\` (thử nghiệm) và APK.
Mã nguồn ở nhánh \`$BR\`. Bản này build từ commit $SRC.

Cài bằng máy tính: tải \`$APK\` rồi \`adb install -r $APK\`.
MD
git -C "$W" add -A
git -C "$W" commit -q -m "Bản $VN (versionCode $VC, $CHANNEL): APK"
APKSHA=$(git -C "$W" rev-parse HEAD)
# update.json trỏ vào đúng commit chứa APK: không bị bộ nhớ đệm của GitHub đưa nhầm file cũ
python3 - "$VC" "$VN" "$NOTES" "https://raw.githubusercontent.com/$REPO/$APKSHA/$APK" "$W" "$SRC" "$JSON" <<'PY'
import hashlib, json, os, sys
vc, vn, notes, url, w, src, name = sys.argv[1:8]
d = open(w + '/' + url.rsplit('/', 1)[1], 'rb').read()
info = {"versionCode": int(vc), "versionName": vn, "apk": url, "sha256": hashlib.sha256(d).hexdigest(),
        "size": len(d), "notes": notes, "source": src}
json.dump(info, open(os.path.join(w, name), 'w'), ensure_ascii=False, indent=1)
if name == "update.json":                    # bản ổn định: kênh thử nghiệm cũng nhận (nếu không có bản thử mới hơn)
    try: beta = json.load(open(os.path.join(w, "update-beta.json")))["versionCode"]
    except Exception: beta = 0
    if beta <= int(vc): json.dump(info, open(os.path.join(w, "update-beta.json"), 'w'), ensure_ascii=False, indent=1)
print(open(os.path.join(w, name)).read())
PY
git -C "$W" add -A
git -C "$W" commit -q -m "Bản $VN: $JSON"
ok=
for i in 1 2 3 4; do if git -C "$W" push -q origin ota; then ok=1; break; fi; sleep $((i * 4)); done
[ -n "$ok" ] || { echo "LỖI: không đẩy được nhánh ota lên GitHub"; exit 1; }
echo "Đã phát hành bản $VN ($CHANNEL, $JSON) lên nhánh ota. Loa tự cập nhật trong vòng 6 tiếng (hoặc Cài đặt → Cập nhật phần mềm → Kiểm tra bản mới)."
echo "Tải APK: https://github.com/$REPO/raw/ota/$APK"

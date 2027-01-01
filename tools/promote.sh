#!/bin/bash
# Đưa bản thử nghiệm (update-beta.json) sang kênh ổn định (update.json) sau khi đã chạy ổn trên loa thử vài ngày.
# Không build lại: dùng đúng APK đã phát cho kênh thử. promote.sh ["ghi chú"]: ghi chú riêng cho kênh ổn định (gộp các bản thử ở giữa).
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT=$(pwd)
git fetch -q origin ota
W=$(mktemp -d)
trap 'git -C "$ROOT" worktree remove --force "$W" >/dev/null 2>&1 || true' EXIT
git worktree add -q -B ota "$W" FETCH_HEAD
python3 - "$W" "${1:-}" <<'PY'
import json, os, sys
w = sys.argv[1]
beta = json.load(open(os.path.join(w, "update-beta.json")))
try: stable = json.load(open(os.path.join(w, "update.json")))["versionCode"]
except Exception: stable = 0
if beta["versionCode"] <= stable: sys.exit("Bản thử (%d) không mới hơn bản ổn định (%d): không có gì để đưa sang" % (beta["versionCode"], stable))
if not os.path.exists(os.path.join(w, beta["apk"].rsplit("/", 1)[1])): sys.exit("Thiếu file APK của bản thử trên nhánh ota")
if sys.argv[2]: beta["notes"] = sys.argv[2]
json.dump(beta, open(os.path.join(w, "update.json"), "w"), ensure_ascii=False, indent=1)
print("Đưa bản %s (versionCode %d) sang kênh ổn định" % (beta["versionName"], beta["versionCode"]))
PY
git -C "$W" add update.json
git -C "$W" commit -q -m "Kênh ổn định: $(python3 -c "import json;print(json.load(open('$W/update.json'))['versionName'])")"
ok=
for i in 1 2 3 4; do if git -C "$W" push -q origin ota; then ok=1; break; fi; sleep $((i * 4)); done
[ -n "$ok" ] || { echo "LỖI: không đẩy được nhánh ota"; exit 1; }
echo "Xong. Loa ở kênh ổn định sẽ tự cập nhật trong vòng 6 tiếng."

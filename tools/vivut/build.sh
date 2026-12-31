#!/bin/bash
# Dựng "doc" (giọng đọc ViVút chạy trên loa: ARMv7 + NEON, liên kết tĩnh) và "doc-may" (cùng mã, chạy trên máy tính để thử).
# Cần: node, npm, gcc, gcc-arm-linux-gnueabihf. Dùng: tools/vivut/build.sh <thư mục tạm> [thư mục chứa sẵn vivut-tts và quickjs]
# Kết quả đưa lên nhánh "giong" (v1/), SHA-256 ghi vào AsrTest.java / VivutTest.java.
set -euo pipefail
VV=5e2904474782c20c0bf4a346ef89606f815a9a9b; QJ=56499f410f593162fe2b64c782ca684fe0a3617d       # bản đã thử
H=$(cd "$(dirname "$0")" && pwd); mkdir -p "$1"; W=$(cd "$1" && pwd); cd "$W"
lay() { [ -d "$1" ] || { git init -q "$1"; git -C "$1" fetch -q --depth 1 "$2" "$3"; git -C "$1" checkout -q FETCH_HEAD; }; }
lay vivut-tts https://github.com/toantranct/vivut-tts $VV
lay quickjs https://github.com/quickjs-ng/quickjs $QJ
[ -x node_modules/.bin/esbuild ] || npm i --no-audit --no-fund --prefix . esbuild@0.25.0 >/dev/null
node_modules/.bin/esbuild "$H/ma.js" --bundle --format=iife --target=es2022 --alias:vivut="$W/vivut-tts/js/src" --define:import.meta.url='""' \
  --external:node:* --minify-whitespace --minify-syntax --outfile=ma.gop.js --log-level=error
{ cat "$H/truoc.js" ma.gop.js; } > ma.js
for f in model voices text; do                                    # có file nén gzip: bung sẵn, loa khỏi phải làm
  gzip -t < vivut-tts/js/src/$f.bin 2>/dev/null && gzip -dc < vivut-tts/js/src/$f.bin > $f.bin || cp vivut-tts/js/src/$f.bin $f.bin
done
cat > du-lieu.S <<X
  .section .rodata
  .macro file ten, duong
  .global \ten
  .global \ten\()_het
  .balign 64
\ten: .incbin "\duong"
  .byte 0
\ten\()_het:
  .endm
  file js_ma, "$W/ma.js"
  file bin_model, "$W/model.bin"
  file bin_voices, "$W/voices.bin"
  file bin_text, "$W/text.bin"
  .section .note.GNU-stack,"",%progbits
X
# QuickJS từ chối biểu thức chính quy vừa có nhóm đặt tên vừa quá 255 dấu "|" (bảng quy tắc của ViVút có): số thứ tự nhánh chỉ dùng để
# soát tên trùng nên giữ ở mức tối đa là đủ.
python3 - quickjs/libregexp.c libregexp.va.c <<'X'
import sys
s = open(sys.argv[1]).read()
a = """        if (re_has_named_captures(s) && s->group_name_scope == GROUP_NAME_SCOPE_MAX)
            return re_parse_error(s, "too many named groups");
"""
i = s.index(a); j = s.index("        s->group_name_scope++;", i)
s = s[:i] + s[i + len(a):j] + "        if (s->group_name_scope < GROUP_NAME_SCOPE_MAX) s->group_name_scope++;" + s[j + len("        s->group_name_scope++;"):]
open(sys.argv[2], "w").write(s)
X
dung() {                                                          # tên, trình dịch, cờ riêng
  local ra=$1 cc=$2; shift 2
  mkdir -p "o-$ra"
  local f c; for f in quickjs libregexp libunicode dtoa; do
    c=quickjs/$f.c; [ $f = libregexp ] && c=libregexp.va.c
    [ -s "o-$ra/$f.o" ] || $cc "$@" -O2 -w -D_GNU_SOURCE -DQUICKJS_NG_BUILD -Iquickjs -c $c -o "o-$ra/$f.o" &
  done; wait
  $cc "$@" -O3 -ffast-math -ffp-contract=fast -fno-finite-math-only -Wall -D_GNU_SOURCE -Iquickjs -c "$H/doc.c" -o "o-$ra/doc.o"
  $cc "$@" -c du-lieu.S -o "o-$ra/du-lieu.o"
  $cc "$@" -static "o-$ra"/*.o -lm -lpthread -o "$ra"
}
dung doc-may gcc -march=x86-64-v3
dung doc arm-linux-gnueabihf-gcc -mcpu=cortex-a7 -mfpu=neon-vfpv4 -mfloat-abi=hard
arm-linux-gnueabihf-strip doc
ls -l doc doc-may; sha256sum doc

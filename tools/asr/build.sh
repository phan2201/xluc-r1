#!/bin/bash
# Dựng "do" (chương trình đo TinyASR cho loa: ARMv7 + NEON, liên kết tĩnh). Cần: rustup, gcc-arm-linux-gnueabihf.
# Dùng: tools/asr/build.sh <thư mục tạm>. Kết quả đưa lên nhánh "asr" (v1/), SHA-256 ghi vào AsrTest.java.
set -euo pipefail
C=c2e03f26442ab2e4b9e14c3919a85eede2f86d84          # bản tinyasr đã thử
H=$(cd "$(dirname "$0")" && pwd); W=$1; mkdir -p "$W"; cd "$W"
[ -d repo ] || { git init -q repo; git -C repo fetch -q --depth 1 https://github.com/dkaraush/tinyasr $C; git -C repo checkout -q FETCH_HEAD; }
rustup target add armv7-unknown-linux-gnueabihf
(cd repo && CARGO_TARGET_ARMV7_UNKNOWN_LINUX_GNUEABIHF_LINKER=arm-linux-gnueabihf-gcc RUSTFLAGS="-C target-cpu=cortex-a7 -C target-feature=+neon" \
  cargo build --release --features c-api --target armv7-unknown-linux-gnueabihf)
arm-linux-gnueabihf-gcc -O2 -static -Irepo/include "$H/do.c" repo/target/armv7-unknown-linux-gnueabihf/release/libtinyasr.a -lpthread -lm -ldl -o do
arm-linux-gnueabihf-strip do; sha256sum do

#!/bin/bash
# Build APK không cần Gradle/Android Studio.
# Cần: JDK, python3 và các gói Ubuntu: android-sdk-platform-23 aapt zipalign apksigner
set -euo pipefail
cd "$(dirname "$0")"
ANDROID_JAR=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
OUT=build
[ -f tools/android/android-34.jar ] && [ -f tools/android/android-22.jar ] || tools/fetch-sdk.sh
rm -rf $OUT && mkdir -p $OUT/classes

# 1) Nhúng trang web vào Ui.java
python3 tools/gen_ui.py
python3 tools/gen_ca.py
LIBS=$(ls libs/*.jar | tr '\n' ':')

# 2) Biên dịch Java
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$ANDROID_JAR" -classpath "$ANDROID_JAR:$LIBS" \
      -Xlint:-options -d $OUT/classes $(find src -name '*.java')
#    Hàm thay thế cho các hàm Java đời mới mà Android 5.1 không có (biên dịch với android-34 để có IntStream)
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath tools/android/android-34.jar \
      -Xlint:-options -d $OUT/classes $(find src-compat -name '*.java')

# 2b) Sửa thư viện: trỏ lời gọi URLEncoder.encode(String, Charset), String.codePoints()... về hàm thay thế.
#     Bản 1.8 thiếu bước này nên app chết khi tìm bài YouTube trên loa (NoSuchMethodError).
ASM=$(ls tools/asm/*.jar | tr '\n' ':')
mkdir -p $OUT/compat-tool $OUT/libs
javac -encoding UTF-8 -d $OUT/compat-tool -cp "$ASM" tools/compat/Compat.java
java -Dstdout.encoding=UTF-8 -Dfile.encoding=UTF-8 -cp "$ASM$OUT/compat-tool" Compat patch $OUT/libs libs/*.jar 2>&1 | grep -v "^Picked up"

# 3) Chuyển sang Dalvik bằng D8, kèm bộ bổ sung Java (java.time, stream...) để thư viện đời mới
#    (NewPipe, Kotlin, protobuf) chạy được trên Android 5.1. Nhiều dex (native multidex từ Android 5.0).
D8="java -cp tools/android/r8.jar"
D8LIB=tools/android/android-34.jar   # mốc cho D8: cần có java.util.function... để chuyển sang bộ bổ sung Java
mkdir -p $OUT/dex $OUT/l8
(cd $OUT/classes && jar cf ../app-classes.jar .)
$D8 com.android.tools.r8.D8 --release --min-api 21 --lib "$D8LIB" \
    --desugared-lib tools/android/desugar.json --output $OUT/dex $OUT/app-classes.jar $OUT/libs/*.jar 2>&1 \
    | grep -vE "^Picked up|^Warning in .*(kotlin|jsr305|annotations|module-info|META-INF|optimizer)|^Type .jdk.dynalink|Missing class|is not a library class|referenced from" | grep -v "^$" | head -20 || true
$D8 com.android.tools.r8.L8 --release --min-api 21 --lib "$D8LIB" \
    --desugared-lib tools/android/desugar.json --output $OUT/l8 tools/android/desugar_jdk_libs.jar 2>&1 | grep -v "^Picked up" | head -5 || true
n=$(ls $OUT/dex/classes*.dex | wc -l)
cp $OUT/l8/classes.dex $OUT/dex/classes$((n + 1)).dex

# 3b) Dừng build nếu còn chỗ nào gọi hàm mà Android 5.1 không có
python3 tools/apicheck.py $OUT/dex

# 4) Đóng gói manifest + dex
aapt package -f -M AndroidManifest.xml -S res -I "$ANDROID_JAR" -F $OUT/unsigned.apk
(cd $OUT/dex && aapt add ../unsigned.apk classes*.dex >/dev/null)
# Tài nguyên thư viện cần lúc chạy (bản 1.8 thiếu): thông báo lỗi của Rhino, danh sách tên miền của OkHttp
mkdir -p $OUT/jres
(cd $OUT/jres && unzip -qo ../../libs/rhino-*.jar 'org/mozilla/javascript/resources/*' \
   && unzip -qo ../../libs/okhttp-*.jar 'okhttp3/internal/publicsuffix/*.gz' \
   && zip -q ../unsigned.apk $(find org okhttp3 -type f | sort))     # zip, không dùng aapt (aapt tự giải nén .gz)
# Âm thanh có sẵn trong app (âm báo "Bakayaro"): đọc bằng getResourceAsStream
(cd res-java && zip -q ../$OUT/unsigned.apk $(find . -type f | sed 's#^\./##' | sort))
# Thư viện chạy trên chip ARM của loa (Vosk nhận giọng nói, JNA, Conscrypt TLS 1.3).
# TEST_X86=1: thay bằng bản x86 của Conscrypt để cài thử lên máy ảo Android 5.1 x86 (không có "loa ơi" trên loa).
if [ -n "${TEST_X86:-}" ]; then
  mkdir -p $OUT/lib/x86 && cp native-x86test/x86/*.so $OUT/lib/x86/
  (cd $OUT && aapt add unsigned.apk lib/x86/*.so >/dev/null)
else
  mkdir -p $OUT/lib/armeabi-v7a && cp native/armeabi-v7a/*.so $OUT/lib/armeabi-v7a/
  (cd $OUT && aapt add unsigned.apk lib/armeabi-v7a/*.so >/dev/null)
fi
APK=${APK_OUT:-R1TroLy.apk}

# 5) Căn chỉnh và ký
zipalign -f 4 $OUT/unsigned.apk $OUT/aligned.apk
if [ ! -f keystore.jks ]; then
  keytool -genkeypair -keystore keystore.jks -storepass r1troly -keypass r1troly -alias r1 \
          -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=R1 Tro Ly" >/dev/null 2>&1
fi
apksigner sign --ks keystore.jks --ks-pass pass:r1troly --key-pass pass:r1troly \
          --min-sdk-version 21 --out "$APK" $OUT/aligned.apk
apksigner verify --min-sdk-version 21 "$APK" && echo "OK: $(readlink -f "$APK") ($(du -h "$APK" | cut -f1))"

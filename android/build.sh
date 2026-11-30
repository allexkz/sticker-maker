#!/usr/bin/env bash
# Gera android/build/simple-sticker-maker.apk sem Gradle: aapt2 + javac + d8 + zipalign + apksigner.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
WEB="$(dirname "$HERE")"
TOOLS="${ANDROID_MIN:-$HOME/android-min}"
BT="$TOOLS/build-tools"
JAR="$TOOLS/platform/android.jar"
export JAVA_HOME="${JAVA_HOME:-/c/Program Files/Java/jdk-17}"
export PATH="$JAVA_HOME/bin:$PATH"
OUT="$HERE/build"
KEYSTORE="$TOOLS/sticker-zap.jks"
MIN_SDK=24
TARGET_SDK=34

[ -f "$JAR" ] || { echo "Rode android/setup.sh primeiro" >&2; exit 1; }
w() { cygpath -m "$1"; } # caminhos no formato que as ferramentas do Windows entendem

rm -rf "$OUT"
mkdir -p "$OUT"/{assets/www,res,gen,classes,dex}

echo "1/6 copiando o site para assets/www"
cp "$WEB"/index.html "$WEB"/style.css "$WEB"/*.js "$OUT/assets/www/"
cp -r "$WEB/vendor" "$OUT/assets/www/"

echo "2/6 compilando recursos"
"$BT/aapt2.exe" compile --dir "$(w "$HERE/res")" -o "$(w "$OUT/res/res.zip")"
"$BT/aapt2.exe" link -o "$(w "$OUT/unsigned.apk")" \
  -I "$(w "$JAR")" \
  --manifest "$(w "$HERE/AndroidManifest.xml")" \
  --min-sdk-version $MIN_SDK --target-sdk-version $TARGET_SDK \
  --java "$(w "$OUT/gen")" \
  "$(w "$OUT/res/res.zip")"

echo "3/6 compilando Java"
find "$HERE/src" "$OUT/gen" -name "*.java" | while read -r f; do cygpath -m "$f"; done > "$OUT/sources.txt"
javac -encoding UTF-8 --release 11 -nowarn -Xlint:-options \
  -classpath "$(w "$JAR")" -d "$(w "$OUT/classes")" @"$(w "$OUT/sources.txt")"

echo "4/6 gerando dex e juntando assets"
(cd "$OUT/classes" && find . -name '*.class' > ../classes.txt)
(cd "$OUT/classes" && "$BT/d8.bat" --release --min-api $MIN_SDK --lib "$(w "$JAR")" \
  --output "$(w "$OUT/dex")" $(cat ../classes.txt))
cp "$OUT/unsigned.apk" "$OUT/with-dex.apk"
(cd "$OUT/dex" && jar uMf "$(w "$OUT/with-dex.apk")" classes.dex)
# os assets entram pelo jar porque o aapt2 do Windows grava "assets/www\app.js" (barra invertida)
(cd "$OUT" && jar uMf "$(w "$OUT/with-dex.apk")" assets)

echo "5/6 alinhando"
"$BT/zipalign.exe" -f -p 4 "$(w "$OUT/with-dex.apk")" "$(w "$OUT/aligned.apk")"

echo "6/6 assinando"
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -keystore "$(w "$KEYSTORE")" -storepass stickerzap -keypass stickerzap \
    -alias stickerzap -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Sticker Maker" >/dev/null
fi
"$BT/apksigner.bat" sign --ks "$(w "$KEYSTORE")" --ks-pass pass:stickerzap --key-pass pass:stickerzap \
  --out "$(w "$OUT/simple-sticker-maker.apk")" "$(w "$OUT/aligned.apk")"

rm -f "$OUT"/unsigned.apk "$OUT"/with-dex.apk "$OUT"/aligned.apk
echo "APK pronto: $OUT/simple-sticker-maker.apk ($(du -h "$OUT/simple-sticker-maker.apk" | cut -f1))"

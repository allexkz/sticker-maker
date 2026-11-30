#!/usr/bin/env bash
# Baixa só o mínimo do Android SDK para compilar sem Gradle (~150 MB).
set -euo pipefail

TOOLS="${ANDROID_MIN:-$HOME/android-min}"
REPO=https://dl.google.com/android/repository
PLATFORM_ZIP=platform-35_r02.zip
BUILD_TOOLS_ZIP=build-tools_r35.0.1_windows.zip

mkdir -p "$TOOLS"
cd "$TOOLS"

fetch() {
  if [ ! -f "$1" ]; then
    curl -fL --retry 3 -o "$1.part" "$REPO/$1"
    mv -f "$1.part" "$1"
  fi
}

if [ ! -f platform/android.jar ]; then
  fetch "$PLATFORM_ZIP"
  rm -rf platform _p && mkdir _p && unzip -q "$PLATFORM_ZIP" -d _p
  mv _p/* platform && rmdir _p
fi

if [ ! -f build-tools/aapt2.exe ]; then
  fetch "$BUILD_TOOLS_ZIP"
  rm -rf build-tools _b && mkdir _b && unzip -q "$BUILD_TOOLS_ZIP" -d _b
  mv _b/* build-tools && rmdir _b
fi

echo "Ferramentas prontas em $TOOLS"
ls "$TOOLS/platform/android.jar" "$TOOLS/build-tools/aapt2.exe" "$TOOLS/build-tools/d8.bat" "$TOOLS/build-tools/apksigner.bat" "$TOOLS/build-tools/zipalign.exe"

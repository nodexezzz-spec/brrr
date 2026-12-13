#!/usr/bin/env bash
set -euo pipefail

usage() {
  cat <<'EOF'
Build a native Android APK from an existing, title-specific GBARecomp game project.

Usage:
  tools/build-native-port.sh --game-dir PATH --rom FILE.gba --bios FILE.bin [--abi arm64-v8a]

The ROM and BIOS are read locally and are NOT copied into this repository or
embedded in the resulting APK. The selected game project must already contain
its own verified GBARecomp integration and Android Gradle project.
EOF
}

GAME_DIR=""
ROM=""
BIOS=""
ABI="arm64-v8a"
JOBS="2"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --game-dir) GAME_DIR="${2:?Missing path}"; shift 2 ;;
    --rom) ROM="${2:?Missing ROM path}"; shift 2 ;;
    --bios) BIOS="${2:?Missing BIOS path}"; shift 2 ;;
    --abi) ABI="${2:?Missing ABI}"; shift 2 ;;
    --jobs) JOBS="${2:?Missing job count}"; shift 2 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown argument: $1" >&2; usage >&2; exit 2 ;;
  esac
done

if [[ -z "$GAME_DIR" || -z "$ROM" || -z "$BIOS" ]]; then
  usage >&2
  exit 2
fi

GAME_DIR="$(cd "$GAME_DIR" && pwd)"
ROM="$(cd "$(dirname "$ROM")" && pwd)/$(basename "$ROM")"
BIOS="$(cd "$(dirname "$BIOS")" && pwd)/$(basename "$BIOS")"

for file in "$ROM" "$BIOS"; do
  [[ -f "$file" ]] || { echo "File not found: $file" >&2; exit 1; }
done
[[ "$ROM" == *.gba ]] || { echo "Only GBA ROMs (.gba) are supported by this pipeline." >&2; exit 1; }
[[ "$ABI" == "arm64-v8a" || "$ABI" == "x86_64" ]] || {
  echo "Unsupported ABI: $ABI (use arm64-v8a or x86_64)." >&2; exit 1;
}
[[ -x "$GAME_DIR/android/gradlew" ]] || {
  echo "Missing executable Android Gradle wrapper: $GAME_DIR/android/gradlew" >&2; exit 1;
}
[[ -f "$GAME_DIR/android/app/build.gradle" && -f "$GAME_DIR/android/game_android.toml" ]] || {
  echo "This is not a configured GBARecomp Android game project." >&2; exit 1;
}
[[ -f "$GAME_DIR/CMakeLists.txt" && -f "$GAME_DIR/gbarecomp/cmake/GbaGame.cmake" ]] || {
  echo "The game's pinned gbarecomp submodule or CMake integration is missing." >&2; exit 1;
}

ROM_SHA1="$(sha1sum "$ROM" | awk '{print tolower($1)}')"
if ! grep -Fqi "$ROM_SHA1" "$GAME_DIR/android/app/build.gradle" ||
   ! grep -Fqi "$ROM_SHA1" "$GAME_DIR/android/game_android.toml"; then
  echo "ROM SHA-1 $ROM_SHA1 is not listed by this game's Android manifest." >&2
  echo "Refusing to build a mismatched title/revision." >&2
  exit 1
fi

echo "Verified title-specific ROM identity: $ROM_SHA1"
echo "Building native Android target for $ABI."
echo "ROM and BIOS stay on this machine; neither is embedded in the APK."

cd "$GAME_DIR/android"
./gradlew --no-daemon :app:assembleDebug \
  "-PgbaRom=$ROM" \
  "-PgbaBios=$BIOS" \
  "-PgbaAbis=$ABI" \
  "-PgbaNativeJobs=$JOBS"

APK="$GAME_DIR/android/app/build/outputs/apk/debug/app-debug.apk"
[[ -f "$APK" ]] || { echo "Gradle completed but APK was not found at $APK" >&2; exit 1; }
echo "Native APK created: $APK"

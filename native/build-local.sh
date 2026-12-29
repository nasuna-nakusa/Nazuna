#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# Native AAR dependencies require Android Gradle Plugin; old aapt/d8 script could not package them.
command -v gradle >/dev/null || { echo "Gradle 8.10.2 e Android SDK 35 necessários. Alternativa: baixe o APK no GitHub Actions." >&2; exit 2; }
gradle -p "$ROOT/native" testDebugUnitTest lintDebug assembleDebug --no-daemon
cp "$ROOT/native/build/outputs/apk/debug/"*.apk "${APK_OUT:-$ROOT/NASUNA-4.4.apk}"

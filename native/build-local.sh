#!/usr/bin/env bash
# Compilação local do NASUNA 4.2 sem Gradle (Termux/JDK + ferramentas Android Build-Tools).
# Uso: ./native/build-local.sh
# Opcional: ANDROID_JAR, D8_JAR, APKSIGNER_JAR, JUNIT_JARS, JAVA_HOME, TOOLBIN.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NATIVE="$ROOT/native"
BUILD="$NATIVE/build"
APK_OUT="${APK_OUT:-$ROOT/NASUNA-4.2.apk}"

# Ambiente local Termux (opcional; se existir e JAVA_HOME não estiver definido, usa as ferramentas locais).
if [[ -z "${JAVA_HOME:-}" && -d "$HOME/android-local/build/data/data/com.termux/files/usr/lib/jvm/java-17-openjdk" ]]; then
  LOCAL_TOOLS="$HOME/android-local/build/data/data/com.termux/files/usr"
  export JAVA_HOME="$LOCAL_TOOLS/lib/jvm/java-17-openjdk"
  export PATH="$JAVA_HOME/bin:$LOCAL_TOOLS/bin:$PATH"
  export LD_LIBRARY_PATH="$LOCAL_TOOLS/lib:$JAVA_HOME/lib:$JAVA_HOME/lib/server${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
fi

ANDROID_JAR="${ANDROID_JAR:-$HOME/android-local/build/android.jar}"
if [[ ! -f "$ANDROID_JAR" && -n "${ANDROID_HOME:-}" ]]; then
  ANDROID_JAR="$ANDROID_HOME/platforms/android-35/android.jar"
fi
D8_JAR="${D8_JAR:-$HOME/android-local/build/data/data/com.termux/files/usr/share/java/d8.jar}"
APKSIGNER_JAR="${APKSIGNER_JAR:-$HOME/android-local/build/data/data/com.termux/files/usr/share/java/apksigner.jar}"
JUNIT_JARS="${JUNIT_JARS:-$HOME/.cache/nasuna-testlibs/junit-4.13.2.jar:$HOME/.cache/nasuna-testlibs/hamcrest-core-1.3.jar}"
AAPT="${AAPT:-aapt}"
ZIPALIGN="${ZIPALIGN:-zipalign}"
KEYTOOL="${KEYTOOL:-keytool}"
OFFLINE="${NASUNA_SKIP_TESTS:-0}"

for f in "$ANDROID_JAR" "$D8_JAR" "$APKSIGNER_JAR" "$JUNIT_JARS"; do
  IFS=: read -ra parts <<< "$f"
  for p in "${parts[@]}"; do
    [[ -f "$p" ]] || { echo "Dependência ausente: $p" >&2; exit 2; }
  done
done
command -v "$AAPT" >/dev/null || { echo "aapt não encontrado no PATH" >&2; exit 2; }
command -v "$ZIPALIGN" >/dev/null || { echo "zipalign não encontrado no PATH" >&2; exit 2; }
command -v java >/dev/null || { echo "java não encontrado no PATH" >&2; exit 2; }

mkdir -p "$BUILD/classes" "$BUILD/test-classes" "$BUILD/dex" "$BUILD/apk" "$(dirname "$APK_OUT")"
rm -rf "$BUILD/classes" "$BUILD/test-classes" "$BUILD/dex" "$BUILD/apk"
mkdir -p "$BUILD/classes" "$BUILD/test-classes" "$BUILD/dex" "$BUILD/apk"

echo "==> Compilando fontes Android (javac, Java 8)"
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
  -cp "$ANDROID_JAR" -d "$BUILD/classes" "$NATIVE"/src/main/java/br/vitor/nasuna/fila/*.java

if [[ "$OFFLINE" != "1" ]]; then
  echo "==> Compilando e executando testes JVM (JUnit 4)"
  javac -encoding UTF-8 -cp "$BUILD/classes:$JUNIT_JARS" -d "$BUILD/test-classes" \
    "$NATIVE"/src/test/java/br/vitor/nasuna/fila/*.java
  java -cp "$BUILD/classes:$BUILD/test-classes:$JUNIT_JARS:$ANDROID_JAR" org.junit.runner.JUnitCore \
    br.vitor.nasuna.fila.CoreLogicTest \
    br.vitor.nasuna.fila.MatchingAndMetadataTest \
    br.vitor.nasuna.fila.SpotifyPlaylistTest \
    br.vitor.nasuna.fila.DownloadCoreTest
fi

echo "==> Empacotando classes com d8 (minSdk 29)"
(cd "$BUILD/classes" && jar cf "$BUILD/nasuna.jar" .)
java -cp "$D8_JAR" com.android.tools.r8.D8 --min-api 29 --lib "$ANDROID_JAR" \
  --output "$BUILD/dex" "$BUILD/nasuna.jar"
[[ -f "$BUILD/dex/classes.dex" ]] || { echo "d8 não gerou classes.dex" >&2; exit 3; }

echo "==> Compilando recursos com aapt"
# AGP 8 usa namespace no build.gradle; o aapt v1 ainda exige package no manifesto.
# Injetamos o atributo apenas na cópia temporária de build, sem alterar o manifesto do repositório.
sed '0,/<manifest /s//<manifest package="br.vitor.nasuna.fila" /' \
  "$NATIVE/src/main/AndroidManifest.xml" > "$BUILD/apk/AndroidManifest.xml"
"$AAPT" package -f -S "$NATIVE/src/main/res" -A "$NATIVE/src/main/assets" \
  -M "$BUILD/apk/AndroidManifest.xml" -I "$ANDROID_JAR" \
  --min-sdk-version 29 --target-sdk-version 35 --version-code 42 --version-name 4.2 \
  -F "$BUILD/apk/unsigned.apk"
(cd "$BUILD/dex" && "$AAPT" add "$BUILD/apk/unsigned.apk" classes.dex)
"$ZIPALIGN" -f 4 "$BUILD/apk/unsigned.apk" "$BUILD/apk/aligned.apk"

echo "==> Assinando APK (chave local de desenvolvimento, ignorada pelo git)"
KEYDIR="$BUILD/keystore"
KEYSTORE="$KEYDIR/nasuna.p12"
KEYPASS_FILE="$KEYDIR/senha"
mkdir -p "$KEYDIR"
chmod 700 "$KEYDIR"
if [[ ! -f "$KEYSTORE" ]]; then
  umask 077
  head -c 24 /dev/urandom | base64 | tr -d '\n' > "$KEYPASS_FILE"
  "$KEYTOOL" -genkeypair -alias nasuna -dname "CN=NASUNA 4.0 Debug,O=NASUNA,C=BR" \
    -keyalg RSA -keysize 2048 -validity 10000 -keystore "$KEYSTORE" \
    -storetype PKCS12 -storepass:file "$KEYPASS_FILE" -keypass:file "$KEYPASS_FILE" >/dev/null
  chmod 600 "$KEYSTORE" "$KEYPASS_FILE"
fi
KS_PASS="$(cat "$KEYPASS_FILE")"
java -jar "$APKSIGNER_JAR" sign --ks "$KEYSTORE" --ks-pass "pass:$KS_PASS" \
  --key-pass "pass:$KS_PASS" --ks-key-alias nasuna \
  --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true \
  --out "$APK_OUT" "$BUILD/apk/aligned.apk"
echo "==> Verificando assinatura"
java -jar "$APKSIGNER_JAR" verify --verbose --print-certs "$APK_OUT" | sed -n '1,12p'
echo "==> Badging"
"$AAPT" dump badging "$APK_OUT" | grep -E "^(package|sdkVersion|targetSdkVersion|uses-permission|application-label|launchable-activity):" | head -20
echo "APK: $APK_OUT"
sha256sum "$APK_OUT" || true

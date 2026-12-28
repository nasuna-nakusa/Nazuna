#!/usr/bin/env bash
# Compila uma versão de teste do NASUNA. Não cria nem baixa automaticamente
# ferramentas executáveis: os binários licenciados precisam ser fornecidos.
set -euo pipefail
cd "$(dirname "$0")"
J="${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}"
for ferramenta in javac dalvik-exchange aapt zipalign apksigner keytool python3 zip; do
  command -v "$ferramenta" >/dev/null 2>&1 || {
    echo "ERRO: ferramenta ausente: $ferramenta" >&2; exit 2;
  }
done
if [[ ! -f "$J" ]]; then
  echo "ERRO: android.jar não encontrado: $J" >&2; exit 2
fi
for asset in python.zip ffmpeg.zip yt-dlp.pyz; do
  if [[ ! -s "build/assets/$asset" ]]; then
    echo "ERRO: falta build/assets/$asset (não incluído no ZIP de código-fonte)." >&2
    exit 2
  fi
done
for lib in python ffmpeg ffprobe qjs; do
  if [[ ! -s "build/lib/arm64-v8a/lib${lib}.so" ]]; then
    echo "ERRO: falta build/lib/arm64-v8a/lib${lib}.so" >&2
    exit 2
  fi
done
mkdir -p build/classes
rm -rf build/classes build/classes.dex build/unsigned.apk build/aligned.apk
mkdir -p build/classes
javac -nowarn -encoding UTF-8 -source 8 -target 8 -bootclasspath "$J" \
  -d build/classes app/src/br/vitor/baixador/*.java
dalvik-exchange --dex --min-sdk-version=24 --output=build/classes.dex build/classes
python3 montar_ui.py
aapt package -f -M app/AndroidManifest.xml -S app/res -A build/assets \
  -0 zip -0 pyz -I "$J" -F build/unsigned.apk
(cd build && aapt add unsigned.apk classes.dex >/dev/null && zip -q -r unsigned.apk lib)
zipalign -f -p 4 build/unsigned.apk build/aligned.apk
# Apenas assinatura local de testes. Para distribuição use chave privada do projeto.
CHAVE="${NASUNA_DEBUG_KEYSTORE:-build/nasuna-debug.jks}"
if [[ ! -f "$CHAVE" ]]; then
  keytool -genkeypair -keystore "$CHAVE" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 3650 \
    -dname 'CN=Android Debug,O=NASUNA,C=BR' -noprompt
fi
apksigner sign --ks "$CHAVE" --ks-pass pass:android \
  --out build/NASUNA-debug.apk build/aligned.apk
echo 'APK de teste: build/NASUNA-debug.apk'

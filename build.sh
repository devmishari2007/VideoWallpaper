#!/usr/bin/env bash
# Build LiveVideoWallpaper.apk without Gradle, using Android build-tools directly.
# Requirements: JDK 17, Android SDK with platforms;android-34 and build-tools;34.0.0
# No binary libraries: fetch-deps.sh is a documented no-op (text-only repo).
# Set ANDROID_HOME to your SDK location.
# Signing key: videowallpaper-release.p12 + signing.properties are generated
# on first build in this folder; keep both out of Git and never share them.
set -euo pipefail
cd "$(dirname "$0")"
./fetch-deps.sh

if [ -z "${ANDROID_HOME:-}" ]; then
  for cand in "$HOME/Android/Sdk" "$HOME/workspace/android-toolchain/sdk" /opt/android-sdk; do
    if [ -d "$cand" ]; then ANDROID_HOME="$cand"; break; fi
  done
fi
for cand in "$HOME/.local/jdk" "$HOME/workspace/android-toolchain/jdk"; do
  if [ -x "$cand/bin/java" ]; then
    export JAVA_HOME="$cand"
    export PATH="$JAVA_HOME/bin:$PATH"
    break
  fi
done
BT="$ANDROID_HOME/build-tools/34.0.0"
ANDROID_JAR="$ANDROID_HOME/platforms/android-34/android.jar"
OUT="${1:-./VideoWallpaper.apk}"

mkdir -p build/classes build/gen build/dex "$(dirname "$OUT")"

echo "==> Compiling resources"
"$BT/aapt2" compile --dir res -o build/res.zip

echo "==> Linking APK"
"$BT/aapt2" link -o build/unsigned.apk \
  -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml \
  --java build/gen \
  --min-sdk-version 26 \
  --target-sdk-version 34 \
  --version-code "${VERSION_CODE:-13}" \
  --version-name "${VERSION_NAME:-3.6}" \
  build/res.zip

echo "==> Compiling Java"
find src build/gen -name '*.java' > build/sources.txt
javac -encoding UTF-8 -source 8 -target 8 \
  -classpath "$ANDROID_JAR" \
  -d build/classes @build/sources.txt

echo "==> Dexing"
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output build/dex \
  $(find build/classes -name '*.class')

echo "==> Adding classes.dex"
python3 - <<'PY'
import zipfile, shutil
shutil.copy('build/unsigned.apk', 'build/with-dex.apk')
with zipfile.ZipFile('build/with-dex.apk', 'a', zipfile.ZIP_DEFLATED) as z:
    z.write('build/dex/classes.dex', 'classes.dex')
PY

echo "==> Aligning"
"$BT/zipalign" -f 4 build/with-dex.apk build/aligned.apk

if [ ! -f signing.properties ]; then
  echo "==> Generating signing password (signing.properties, keep private)"
  python3 - <<'PY'
import secrets
with open('signing.properties', 'w') as f:
    f.write('storepass=' + secrets.token_urlsafe(24) + '\n')
    f.write('alias=videowallpaper\n')
PY
  chmod 600 signing.properties
fi
STOREPASS=$(grep '^storepass=' signing.properties | cut -d= -f2-)
ALIAS=$(grep '^alias=' signing.properties | cut -d= -f2-)

if [ ! -f videowallpaper-release.p12 ]; then
  echo "==> Generating release keystore"
  keytool -genkeypair -keystore videowallpaper-release.p12 -storetype PKCS12 \
    -storepass "$STOREPASS" -keypass "$STOREPASS" -alias "$ALIAS" \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Live Video Wallpaper,O=defha,C=YE"
  chmod 600 videowallpaper-release.p12
fi

echo "==> Signing"
# v1+v2+v3 for the widest installer compatibility (some older/OEM
# installers mishandle v2/v3-only packages); v4 off so no .idsig sidecar.
"$BT/apksigner" sign --ks videowallpaper-release.p12 \
  --ks-pass "pass:$STOREPASS" --key-pass "pass:$STOREPASS" \
  --ks-key-alias "$ALIAS" \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --v3-signing-enabled true \
  --v4-signing-enabled false \
  --out "$OUT" build/aligned.apk

"$BT/apksigner" verify --verbose "$OUT"
echo "APK ready: $OUT"
ls -lh "$OUT"

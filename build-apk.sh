#!/usr/bin/env bash
# Builds RVTuner.apk with just the JDK + Android SDK build-tools (no Gradle,
# no third-party dependencies: pure Java against the Android framework).
# Expects: a JDK 17 (JAVA_HOME or java on PATH) and an Android SDK with
# platforms/android-34 and build-tools/34.0.0 (ANDROID_SDK_ROOT, or the
# local default under ~/workspace/tools).
#
# Signing: by default the APK is signed with the personal keystore so it
# installs over Roger's existing app. The password comes from the
# RVTUNER_KS_PASS environment variable or a local-only .keystore-pass
# file — never commit either the password or the keystore (.gitignore).
#
# F-Droid: set RVTUNER_UNSIGNED=1 to build the unsigned APK only; F-Droid
# builds from public source and signs with its own key, so no keystore or
# password is needed (or wanted) there.
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_SDK_ROOT:-$HOME/workspace/tools/android-sdk}"
BT="$SDK/build-tools/34.0.0"
JAR="$SDK/platforms/android-34/android.jar"
if [ -n "${JAVA_HOME:-}" ] && [ -d "$JAVA_HOME/bin" ]; then
  export PATH="$JAVA_HOME/bin:$PATH"
elif [ -d "$HOME/workspace/tools/jdk-17.0.21.1+2/bin" ]; then
  export PATH="$HOME/workspace/tools/jdk-17.0.21.1+2/bin:$PATH"
fi
OUT="${1:-$HOME/workspace/your_files/guitar-tuner/RVTuner.apk}"

rm -rf build/apk && mkdir -p build/apk/classes "$(dirname "$OUT")"

# Resources + manifest
"$BT/aapt2" compile --dir app/src/main/res -o build/apk/res.zip
"$BT/aapt2" link -o build/apk/base.apk -I "$JAR" \
  --manifest app/src/main/AndroidManifest.xml build/apk/res.zip

# Java -> dex (sorted file list so the build does not depend on find order)
javac -encoding UTF-8 -nowarn -source 8 -target 8 -classpath "$JAR" -d build/apk/classes \
  app/src/main/java/com/roger/rvtuner/*.java
"$BT/d8" --lib "$JAR" --min-api 26 --output build/apk \
  $(find build/apk/classes -name '*.class' | sort)

cd build/apk && zip -q -X base.apk classes.dex && cd ../..
"$BT/zipalign" -f 4 build/apk/base.apk build/apk/aligned.apk

if [ "${RVTUNER_UNSIGNED:-}" = "1" ]; then
  cp build/apk/aligned.apk "$OUT"
  echo "Built unsigned $OUT (F-Droid signs its own build)"
  exit 0
fi

KS_PASS="${RVTUNER_KS_PASS:-}"
if [ -z "$KS_PASS" ] && [ -f .keystore-pass ]; then
  KS_PASS="$(head -n 1 .keystore-pass)"
fi
if [ -z "$KS_PASS" ]; then
  echo "Set RVTUNER_KS_PASS or create .keystore-pass (local only, never commit it)," >&2
  echo "or build unsigned with RVTUNER_UNSIGNED=1." >&2
  exit 1
fi

# Personal signing key (created once; keep rvtuner.keystore so updates install over the old app)
if [ ! -f rvtuner.keystore ]; then
  keytool -genkeypair -keystore rvtuner.keystore -alias rvtuner -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -dname "CN=RVTuner, O=Personal, C=US"
fi
"$BT/apksigner" sign --ks rvtuner.keystore --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --out "$OUT" build/apk/aligned.apk
echo "Built $OUT"

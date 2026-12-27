#!/usr/bin/env bash
set -euo pipefail
variant=${1:?choose lite or yuki}
[[ "$variant" == lite || "$variant" == yuki ]]
build=${GITHUB_RUN_NUMBER:-1}
java --version
javac --version | grep -E '^javac 27([.+-]|$)'
javac_opts=(--release 27 -encoding UTF-8)
sdk="$ANDROID_HOME/platforms/android-37.0/android.jar"
tools="$ANDROID_HOME/build-tools/36.0.0"
if [[ ! -f "$sdk" || ! -x "$tools/aapt2" ]]; then
  "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" 'platforms;android-37.0' 'build-tools;36.0.0'
fi
export PATH="$tools:$PATH"
mkdir -p out/{classes,tests,dex,artifacts}
curl -fsSL --retry 3 --proto '=https' https://repo.maven.apache.org/maven2/io/github/libxposed/api/102.0.0/api-102.0.0.aar -o out/api.aar
echo '423484a6e1807e7a423c4b88fcd8176d104318259d91791877fed88fe91479d0  out/api.aar' | sha256sum -c -
unzip -p out/api.aar classes.jar > out/api.jar
find src -name '*.java' -print > out/sources
if [[ "$variant" == lite ]]; then
  echo lite/dev/local/wakeuplite/Entry.java >> out/sources
fi
javac "${javac_opts[@]}" -g:none -classpath "$sdk:out/api.jar" -d out/classes @out/sources
javac "${javac_opts[@]}" -classpath "out/classes:$sdk:out/api.jar" -d out/tests tests/RulesTest.java
java -cp "out/classes:out/tests:$sdk:out/api.jar" dev.local.wakeuplite.RulesTest

if [[ "$variant" == lite ]]; then
  python3 tests/verify_java.py lite out/classes
  # Use a D8 release that reads Java 27 class files independently of the SDK packaging tools.
  curl -fsSL --proto '=https' --retry 3 https://dl.google.com/dl/android/maven2/com/android/tools/r8/9.6.3/r8-9.6.3.jar -o out/r8.jar
  echo '1b6a1ae2e088c7821256c71e1e5df7b0d0b1e4ed397bede779bfe116754895ac  out/r8.jar' | sha256sum -c -
  jar --create --file out/module.jar -C out/classes .
  java -cp out/r8.jar com.android.tools.r8.D8 --release --min-api 26 --lib "$sdk" \
    --classpath out/api.jar --output out/dex out/module.jar
  aapt2 compile --dir res -o out/resources.zip
  aapt2 link -I "$sdk" --manifest AndroidManifest.xml --replace-version \
    --version-code "$build" --version-name "1.1.$build" -o out/base.apk out/resources.zip
  zip -qj0 out/base.apk out/dex/classes.dex
  (cd lite/resources && zip -q ../../out/base.apk META-INF/xposed/*)
else
  curl -fsSL --proto '=https' --retry 3 https://services.gradle.org/distributions/gradle-9.9.2-bin.zip -o out/gradle.zip
  echo '971fcd7150ca4ba04852c0b2ca0d2d0ab9468e14b03473eab19528809914c76b  out/gradle.zip' | sha256sum -c -
  unzip -q out/gradle.zip -d out
  out/gradle-9.9.2/bin/gradle --no-daemon --console=plain -p yuki assembleRelease
  python3 tests/verify_java.py yuki yuki/build
  cp yuki/build/outputs/apk/release/*-unsigned.apk out/base.apk
fi

name="WakeUpLite-$variant"
unsigned="out/artifacts/$name-unsigned.apk"
testapk="out/artifacts/$name-test.apk"
zipalign -f -P 16 4 out/base.apk "$unsigned"
python3 tests/verify_module.py "$variant" "$unsigned"
aapt2 dump badging "$unsigned" > out/manifest.txt
grep -F "package: name='dev.local.wakeuplite' versionCode='$build'" out/manifest.txt
grep -Fx "minSdkVersion:'26'" out/manifest.txt
grep -Fx "targetSdkVersion:'35'" out/manifest.txt
aapt2 dump permissions "$unsigned"

# An isolated key only for this job. The persistent installation key stays offline.
keytool -genkeypair -keystore "$RUNNER_TEMP/ci.p12" -storepass android -keypass android \
  -alias test -keyalg RSA -keysize 2048 -validity 365 -dname 'CN=WakeUpLite CI Test'
apksigner sign --ks "$RUNNER_TEMP/ci.p12" --ks-key-alias test --ks-pass pass:android \
  --key-pass pass:android --v4-signing-enabled false --out "$testapk" "$unsigned"
apksigner verify --verbose "$testapk"
python3 tests/verify_module.py "$variant" "$testapk"
zipalign -c -P 16 4 "$testapk"
(cd out/artifacts && sha256sum *.apk > SHA256SUMS)

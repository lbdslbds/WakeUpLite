#!/usr/bin/env bash
set -euo pipefail
variant=${1:?choose lite or yuki}
[[ "$variant" == lite || "$variant" == yuki ]]
build=${GITHUB_RUN_NUMBER:-1}
sdk="$ANDROID_HOME/platforms/android-35/android.jar"
tools="$ANDROID_HOME/build-tools/36.0.0"
if [[ ! -f "$sdk" || ! -x "$tools/aapt2" ]]; then
  "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" 'platforms;android-35' 'build-tools;36.0.0'
fi
export PATH="$tools:$PATH"
mkdir -p out/{classes,tests,dex,artifacts}
curl -fsSL --retry 3 --proto '=https' https://api.xposed.info/de/robv/android/xposed/api/82/api-82.jar -o out/api-82.jar
echo 'f48c635f1c7469fdec0e00ad2ea0b7a6b2f5b55065784a35b7ca3a84615e8e25  out/api-82.jar' | sha256sum -c -
find src -name '*.java' -print > out/sources
javac --release 8 -encoding UTF-8 -g:none -classpath "$sdk" -d out/classes @out/sources
javac --release 8 -encoding UTF-8 -classpath "out/classes:$sdk" -d out/tests tests/RulesTest.java
java -cp "out/classes:out/tests:$sdk" dev.local.wakeuplite.RulesTest

if [[ "$variant" == lite ]]; then
  javac --release 8 -encoding UTF-8 -g:none -cp "$sdk:out/api-82.jar:out/classes" -d out/classes legacy/dev/local/wakeuplite/Entry.java
  jar --create --file out/module.jar -C out/classes .
  d8 --release --min-api 26 --lib "$sdk" --classpath out/api-82.jar --output out/dex out/module.jar
  aapt2 compile --dir res -o out/resources.zip
  aapt2 link -I "$sdk" --manifest AndroidManifest.xml -A legacy-assets --replace-version \
    --version-code "$build" --version-name "1.0.$build" -o out/base.apk out/resources.zip
  zip -qj0 out/base.apk out/dex/classes.dex
else
  if [[ ! -f "$ANDROID_HOME/platforms/android-37.0/android.jar" ]]; then
    "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" 'platforms;android-37.0'
  fi
  curl -fsSL --proto '=https' --retry 3 https://services.gradle.org/distributions/gradle-9.9.2-bin.zip -o out/gradle.zip
  echo '971fcd7150ca4ba04852c0b2ca0d2d0ab9468e14b03473eab19528809914c76b  out/gradle.zip' | sha256sum -c -
  unzip -q out/gradle.zip -d out
  out/gradle-9.9.2/bin/gradle --no-daemon --console=plain -p yuki assembleRelease
  cp yuki/build/outputs/apk/release/*-unsigned.apk out/base.apk
fi

name="WakeUpLite-$variant"
unsigned="out/artifacts/$name-unsigned.apk"
testapk="out/artifacts/$name-test.apk"
zipalign -f -P 16 4 out/base.apk "$unsigned"
entry=$(unzip -p "$unsigned" assets/xposed_init | tr -d '\r\n')
[[ "$entry" == dev.local.wakeuplite.* ]]
printf 'Module entry: %s\n' "$entry"
unzip -p "$unsigned" classes.dex > out/verify.dex
grep -aFq "L${entry//./\/};" out/verify.dex
aapt2 dump badging "$unsigned" > out/manifest.txt
grep -F "package: name='dev.local.wakeuplite' versionCode='$build'" out/manifest.txt
aapt2 dump permissions "$unsigned"

# An isolated key only for this job. The persistent installation key stays offline.
keytool -genkeypair -keystore "$RUNNER_TEMP/ci.p12" -storepass android -keypass android \
  -alias test -keyalg RSA -keysize 2048 -validity 365 -dname 'CN=WakeUpLite CI Test'
apksigner sign --ks "$RUNNER_TEMP/ci.p12" --ks-key-alias test --ks-pass pass:android \
  --key-pass pass:android --v4-signing-enabled false --out "$testapk" "$unsigned"
apksigner verify --verbose "$testapk"
zipalign -c -P 16 4 "$testapk"
(cd out/artifacts && sha256sum *.apk > SHA256SUMS)

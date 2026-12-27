#!/usr/bin/env bash
set -euo pipefail
variant=${1:?choose lite or yuki}
[[ "$variant" == lite || "$variant" == yuki ]]
build=${GITHUB_RUN_NUMBER:-1}
java --version
javac --version | grep -E '^javac 27([.+-]|$)'
javac_opts=(--release 27 -encoding UTF-8)
platform=android-37.2
build_tools=37.0.0
cmdline_tools=24.0
aapt_version=9.5.3-16666295
gradle_version=9.9.4
sdk="$ANDROID_HOME/platforms/$platform/android.jar"
tools="$ANDROID_HOME/build-tools/$build_tools"
cmdline="$ANDROID_HOME/cmdline-tools/$cmdline_tools"

# The runner's 'latest' directory may contain an older sdkmanager. Only use it to bootstrap.
if [[ ! -x "$cmdline/bin/sdkmanager" ]]; then
  "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$ANDROID_HOME" \
    --channel=0 --install "cmdline-tools;$cmdline_tools"
fi
"$cmdline/bin/sdkmanager" --sdk_root="$ANDROID_HOME" --channel=0 --install \
  "platforms;$platform" "build-tools;$build_tools"
[[ -f "$sdk" && -x "$tools/zipalign" && -x "$tools/apksigner" ]]
mkdir -p out/{bin,classes,tests,dex,artifacts}

# Match the stable Google Maven AAPT2 shipped with AGP for Lite and both APK checks.
curl -fsSL --proto '=https' --retry 3 \
  "https://dl.google.com/dl/android/maven2/com/android/tools/build/aapt2/$aapt_version/aapt2-$aapt_version-linux.jar" \
  -o out/aapt2.jar
echo 'fa1014cb1431622d292ef55ba870e75882ea19987bec541698b912f446a2d08f  out/aapt2.jar' | sha256sum -c -
unzip -p out/aapt2.jar aapt2 > out/bin/aapt2
chmod +x out/bin/aapt2
export PATH="$PWD/out/bin:$tools:$cmdline/bin:$PATH"
echo "Android SDK $platform, Build Tools $build_tools, Command-line Tools $cmdline_tools"
aapt2 version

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
  java -cp out/r8.jar com.android.tools.r8.D8 --version
  jar --create --file out/module.jar -C out/classes .
  java -cp out/r8.jar com.android.tools.r8.D8 --release --min-api 36 --lib "$sdk" \
    --classpath out/api.jar --output out/dex out/module.jar
  aapt2 compile --dir res -o out/resources.zip
  aapt2 link -I "$sdk" --manifest AndroidManifest.xml --replace-version \
    --version-code "$build" --version-name "1.1.$build" -o out/base.apk out/resources.zip
  zip -qj0 out/base.apk out/dex/classes.dex
  (cd lite/resources && zip -q ../../out/base.apk META-INF/xposed/*)
else
  curl -fsSL --proto '=https' --retry 3 "https://services.gradle.org/distributions/gradle-$gradle_version-bin.zip" -o out/gradle.zip
  echo 'b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b  out/gradle.zip' | sha256sum -c -
  unzip -q out/gradle.zip -d out
  "out/gradle-$gradle_version/bin/gradle" --no-daemon --console=plain -p yuki assembleRelease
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
grep -Fx "minSdkVersion:'36'" out/manifest.txt
grep -Fx "targetSdkVersion:'37'" out/manifest.txt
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

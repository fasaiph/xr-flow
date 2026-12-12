#!/bin/zsh
# Builds aura-probe.apk with the Android SDK's command-line tools (no Gradle).
set -e
cd ${0:A:h}
source ../scripts/android-env.sh

rm -rf build && mkdir -p build/classes build/res
$BT/aapt2 compile --dir res -o build/res
$BT/aapt2 link -o build/unsigned.apk -I $JAR --manifest AndroidManifest.xml \
  --min-sdk-version 34 --target-sdk-version 34 build/res/*.flat
$JDK/javac --release 17 -classpath $JAR -d build/classes $(find src -name '*.java')
$BT/d8 --lib $JAR --min-api 34 --output build $(find build/classes -name '*.class')
(cd build && zip -q unsigned.apk classes.dex)
$BT/zipalign -f 4 build/unsigned.apk build/aligned.apk

KS=build/../debug.keystore
[ -f $KS ] || $JDK/keytool -genkeypair -keystore $KS -storepass android -keypass android \
  -alias debug -keyalg RSA -validity 10000 -dname "CN=Debug" >/dev/null
$BT/apksigner sign --ks $KS --ks-pass pass:android --out aura-probe.apk build/aligned.apk
echo "built ${0:h}/aura-probe.apk"

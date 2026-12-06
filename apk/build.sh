#!/usr/bin/env bash
# ponytail: no Gradle — aapt2 + javac + d8 + apksigner straight from the SDK; add Gradle if the app grows libraries
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME="${JAVA_HOME:-D:/Android/jdk}"   # JDK 17+
SDK="${ANDROID_SDK_ROOT:-D:/Android/sdk}"   # needs build-tools 34.0.0 + platforms/android-34
BT="$SDK/build-tools/34.0.0"
AJ="$SDK/platforms/android-34/android.jar"
J="$JAVA_HOME/bin"

rm -rf build && mkdir -p build/classes
"$BT/aapt2.exe" compile --dir res -o build/res.zip
"$BT/aapt2.exe" link -o build/unsigned.apk --manifest AndroidManifest.xml -I "$AJ" build/res.zip
"$J/javac.exe" --release 11 -encoding UTF-8 -classpath "$AJ" -d build/classes $(find src -name '*.java')
cmd //c "$(cygpath -w "$BT/d8.bat")" --release --min-api 30 --lib "$AJ" --output build $(find build/classes -name '*.class')
(cd build && "$J/jar.exe" ufM unsigned.apk classes.dex)
"$BT/zipalign.exe" -f 4 build/unsigned.apk build/aligned.apk

KS=autoadb.keystore # made on first build, never commit it; keep it so updates install over the old app
[ -f "$KS" ] || "$J/keytool.exe" -genkeypair -keystore "$KS" -storepass "${KS_PASS:-autoadb}" -keypass "${KS_PASS:-autoadb}" \
  -alias autoadb -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=AutoAdb"
cmd //c "$(cygpath -w "$BT/apksigner.bat")" sign --ks "$KS" --ks-pass pass:"${KS_PASS:-autoadb}" --out ../autoadb.apk build/aligned.apk
echo "BUILT ../autoadb.apk"

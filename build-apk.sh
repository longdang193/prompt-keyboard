#!/usr/bin/env bash
# Optional dependency-light builder for environments without a Gradle install.
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_HOME:?Set ANDROID_HOME to Android SDK}"
: "${ECJ_JAR:?Set ECJ_JAR to Eclipse ECJ 3.40.0 jar}"
P="$ANDROID_HOME/platforms/android-35/android.jar"
B="$ANDROID_HOME/build-tools/35.0.0"
mkdir -p build
rm -rf build/classes build/dex; mkdir -p build/classes build/dex
# ECJ uses JRE's Java modules; strip conflicting Java stubs from its compile-only Android classpath.
python3 - "$P" build/android-framework-only.jar <<'PY'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1]) as src,zipfile.ZipFile(sys.argv[2],'w',zipfile.ZIP_DEFLATED) as out:
    for i in src.infolist():
        if not i.filename.startswith(('java/','javax/','org/w3c/','org/xml/sax/','org/ietf/','sun/','dalvik/system/')):
            out.writestr(i,src.read(i))
PY
"$B/aapt2" compile --dir app/src/main/res -o build/res.zip
"$B/aapt2" link -I "$P" --manifest app/src/main/AndroidManifest.xml --min-sdk-version 30 --target-sdk-version 35 --version-code 6 --version-name 0.2.4 -o build/resources.apk build/res.zip
java -jar "$ECJ_JAR" -11 -proc:none -classpath build/android-framework-only.jar -d build/classes $(find app/src/main/java -name '*.java')
"$B/d8" --lib "$P" --min-api 30 --output build/dex $(find build/classes -name '*.class')
cp build/resources.apk build/unsigned.apk
(cd build/dex && zip -q ../unsigned.apk classes.dex)
"$B/zipalign" -f 4 build/unsigned.apk build/aligned.apk
if [[ ! -f build/prototype-debug.jks ]]; then
 keytool -genkeypair -keystore build/prototype-debug.jks -storepass android -keypass android -alias prototype -keyalg RSA -keysize 2048 -validity 3650 -dname 'CN=Prompt Keyboard Prototype'
fi
"$B/apksigner" sign --ks build/prototype-debug.jks --ks-pass pass:android --key-pass pass:android --out build/PromptKeyboard-0.2.4.apk build/aligned.apk
"$B/apksigner" verify --verbose build/PromptKeyboard-0.2.4.apk

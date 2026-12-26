#!/bin/bash
set -eu
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
if [ -d "$SDK/platforms/android-37.0" ]; then api=37.0; else api=37; fi
JAR="$SDK/platforms/android-$api/android.jar"
export PATH="$JAVA_HOME/bin:$SDK/build-tools/37.0.0:$PATH"
src=app/src/main
mkdir -p build
dir=$(mktemp -d build/compile.XXXXXXXX)
trap 'rm -rf "$dir"' EXIT
mkdir -p "$dir"/{classes,dex,gen,tests}
javac --release 11 -d "$dir/tests" "$src/java/in/sawaransh/lilacfiles/Disk.java" "$src/java/in/sawaransh/lilacfiles/PhotoMatcher.java" tests/DiskTest.java tests/PhotoMatcherTest.java
java -ea -cp "$dir/tests" in.sawaransh.lilacfiles.DiskTest
java -ea -cp "$dir/tests" in.sawaransh.lilacfiles.PhotoMatcherTest
version_code=$(awk -F= '$1=="VERSION_CODE"{print $2}' version.properties)
version_name=$(awk -F= '$1=="VERSION_NAME"{print $2}' version.properties)
if ! [[ "$version_code" =~ ^[1-9][0-9]*$ && "$version_name" =~ ^[0-9]+[.][0-9]+[.][0-9]+$ ]]; then
  echo "Invalid version.properties" >&2
  exit 1
fi
sed 's|<manifest |<manifest package="in.sawaransh.lilacfiles" android:versionCode="'$version_code'" android:versionName="'$version_name'" |' "$src/AndroidManifest.xml" > "$dir/AndroidManifest.xml"
aapt2 compile --dir "$src/res" -o "$dir/res.zip"
aapt2 link --min-sdk-version 31 --target-sdk-version 37 --manifest "$dir/AndroidManifest.xml" -I "$JAR" --java "$dir/gen" -o "$dir/base.apk" "$dir/res.zip"
javac --release 11 -encoding UTF-8 -classpath "$JAR" -d "$dir/classes" "$src"/java/in/sawaransh/lilacfiles/*.java "$src"/java/moe/shizuku/api/*.java "$dir"/gen/in/sawaransh/lilacfiles/R.java
d8 --lib "$JAR" --min-api 31 --output "$dir/dex" "$dir"/classes/in/sawaransh/lilacfiles/*.class "$dir"/classes/moe/shizuku/api/*.class
zip -jq "$dir/base.apk" "$dir/dex/classes.dex"
zipalign -f 4 "$dir/base.apk" "$dir/aligned.apk"
umask 077
mkdir -p .signing
if [ ! -e .signing/local.p12 ]; then
  openssl rand -hex 24 > .signing/pass
  keytool -genkeypair -keystore .signing/local.p12 -alias lilacfiles -keyalg RSA -keysize 3072 -storepass:file .signing/pass -validity 10000 -dname "CN=Lilac Files"
fi
apksigner sign --ks .signing/local.p12 --ks-pass file:.signing/pass --v4-signing-enabled false --out build/Lilac-Files.apk "$dir/aligned.apk"
apksigner verify --verbose build/Lilac-Files.apk
zipalign -c 4 build/Lilac-Files.apk
if [ "${KEEP_TEST_BUILD:-0}" = 1 ]; then echo "Test build in $dir"; trap - EXIT; fi
aapt dump badging build/Lilac-Files.apk |grep -E '^(package:|sdkVersion|targetSdkVersion|uses-permission|launchable)'

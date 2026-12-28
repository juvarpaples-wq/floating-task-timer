#!/bin/sh
# Ubuntu 24.04: apt install openjdk-21-jdk-headless aapt apksigner zipalign dalvik-exchange android-sdk-platform-23
set -e
cd "$(dirname "$0")"
JAR=/usr/lib/android-sdk/platforms/android-23/android.jar
rm -rf build && mkdir -p build/gen build/classes
aapt2 compile --dir res -o build/res.zip
aapt2 link -o build/base.apk -I $JAR --manifest AndroidManifest.xml --java build/gen build/res.zip
javac -nowarn --release 8 -cp $JAR -d build/classes build/gen/com/floatingtasktimer/app/R.java src/com/floatingtasktimer/app/*.java
dalvik-exchange --dex --min-sdk-version=24 --output=build/classes.dex build/classes
(cd build && zip -qj base.apk classes.dex)
zipalign -f 4 build/base.apk build/aligned.apk
[ -f signing.keystore ] || keytool -genkeypair -keystore signing.keystore -storepass tasktimer -keypass tasktimer -alias timer -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Task Timer"
apksigner sign --ks signing.keystore --ks-pass pass:tasktimer --out FloatingTaskTimer.apk build/aligned.apk

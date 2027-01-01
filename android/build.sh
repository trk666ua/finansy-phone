#!/bin/bash
# Собирает неподписанный APK из этой папки: ./build.sh ВЕРСИЯ НОМЕР   (номер каждый раз больше прежнего)
# Нужны: aapt, zipalign, dalvik-exchange (dx), javac и android.jar API 23. В Debian/Ubuntu:
#   sudo apt install aapt zipalign dalvik-exchange libandroid-23-java openjdk-17-jdk-headless
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"; V=$1; C=$2; J=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
W=$(mktemp -d); mkdir "$W/cls"
javac -nowarn -source 8 -target 8 -bootclasspath "$J" -encoding UTF-8 -d "$W/cls" src/app/finansy/phone/*.java
dalvik-exchange --dex --min-sdk-version=26 --output="$W/classes.dex" "$W/cls"
aapt package -f -M AndroidManifest.xml -S res -A assets -I "$J" -0 arsc --min-sdk-version 26 --target-sdk-version 34 --version-code "$C" --version-name "$V" -F "$W/a.apk"
(cd "$W" && aapt add a.apk classes.dex >/dev/null)
zipalign -f 4 "$W/a.apk" finansy-unsigned.apk && zipalign -c 4 finansy-unsigned.apk
echo "$V" > VERSION

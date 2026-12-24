#!/bin/sh
# SPDX-License-Identifier: AGPL-3.0-or-later
# Fails if a finished app file could go online, contains a known tracker or a Google library, or may be backed up.
# Usage: tools/privacy.sh app-release.apk
apk=$1; aapt=$(ls -d "${ANDROID_HOME:-$HOME/Android/Sdk}"/build-tools/*/aapt2 | tail -1); bad=0
[ -f "$apk" ] && [ -x "$aapt" ] || { echo "Need an app file and the Android build tools"; exit 2; }
say() { echo "PROBLEM: $1"; bad=1; }
permissions=$("$aapt" dump permissions "$apk") && [ -n "$permissions" ] || { echo "Can't read $apk"; exit 2; }
echo "$permissions" | grep -E 'INTERNET|NETWORK_STATE|WIFI|LOCATION|CONTACTS|PHONE|ACCOUNTS|AD_ID|BLUETOOTH|STORAGE|MEDIA_|QUERY_ALL' && say "permission that the app must not have"
code=$(unzip -p "$apk" 'classes*.dex' | strings -n 5); [ -n "$code" ] || { echo "Can't read the code"; exit 2; }
echo "$code" | grep -iE 'Ljava/net/(Http|Socket|URLConn)|Ljavax/net|okhttp|android/webkit|firebase|android/gms|crashlytics|analytics|appsflyer|adjust/sdk|facebook|unity3d|DownloadManager|DexClassLoader' && say "code for the network or tracking"
echo "$code" | grep -E 'L(androidx|com/google|com/amazon|com/microsoft|com/huawei|com/samsung)/|c2dm|com\.google\.' && say "library or push service of a big company"
manifest=$("$aapt" dump xmltree "$apk" --file AndroidManifest.xml)
echo "$manifest" | grep -q 'allowBackup.*=false' || say "backup is not off"
echo "$manifest" | grep -q 'dataExtractionRules' || say "copy to a new phone is not off"
echo "$manifest" | grep -q 'debuggable.*=true' && say "debug build"
[ $bad = 0 ] && echo "Private: no internet access, no trackers, no Google libraries, no backup."
exit $bad

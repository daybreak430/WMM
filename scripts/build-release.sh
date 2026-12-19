#!/usr/bin/env bash
set -euo pipefail
umask 077

cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
wmm_tools="$ANDROID_HOME/build-tools/${WMM_BUILD_TOOLS:-36.0.0}"
wmm_keystore_dir="$HOME/Library/Application Support/WMM/signing"
wmm_keystore="$wmm_keystore_dir/wmm-release.p12"
wmm_service="WMM Android Release Signing"
wmm_account="com.wmm.ledger"
version="$(sed -n 's/.*versionName = "\([^"]*\)".*/\1/p' app/build.gradle.kts)"
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]
[[ ! -e "release/WMM-$version-release.apk" ]] || { echo '已有同名 APK' >&2; exit 1; }
mkdir -p release
wmm_temp="$(mktemp -d release/.sign.XXXXXX)"
trap 'rm -rf -- "$wmm_temp"' EXIT

[[ -f "$wmm_keystore" ]] || { echo '请恢复原 WMM 密钥库，不能生成替代证书' >&2; exit 1; }
WMM_SIGNING_PASS="$(security find-generic-password -s "$wmm_service" -a "$wmm_account" -w)"
[[ -n "$WMM_SIGNING_PASS" ]]
./gradlew :app:assembleRelease --console=plain
export WMM_SIGNING_PASS

wmm_unsigned="app/build/outputs/apk/release/app-release-unsigned.apk"
wmm_version="$("$wmm_tools/aapt2" dump badging "$wmm_unsigned" | sed -n "s/^package:.*versionName='\([^']*\)'.*/\1/p")"
[[ "$wmm_version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]
"$wmm_tools/zipalign" -P 16 -f 4 "$wmm_unsigned" "$wmm_temp/aligned.apk"
"$wmm_tools/apksigner" sign --ks "$wmm_keystore" --ks-key-alias wmm-release \
    --ks-pass env:WMM_SIGNING_PASS --ks-type PKCS12 --v4-signing-enabled false \
    --out "$wmm_temp/signed.apk" "$wmm_temp/aligned.apk"
unset WMM_SIGNING_PASS
"$wmm_tools/zipalign" -c -P 16 4 "$wmm_temp/signed.apk"
python3 scripts/workflow.py archive "$wmm_temp/signed.apk"

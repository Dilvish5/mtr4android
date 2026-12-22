#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Run from Linux/macOS with Java 17 and Android SDK configured.
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_HOME:=${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
export ANDROID_HOME
if [[ ! -f "$ANDROID_HOME/platforms/android-36/android.jar" || ! -d "$ANDROID_HOME/ndk/28.2.13676358" ]]; then
    echo "Install Android SDK 36, Build Tools 36.0.0, NDK 28.2.13676358, and CMake 3.22.1 in Android Studio SDK Manager." >&2
    exit 1
fi
# Deliberately produce an unsigned upload bundle; never create or change an upload key.
unset MTR_KEYSTORE_PATH MTR_KEYSTORE_PASSWORD MTR_KEY_ALIAS MTR_KEY_PASSWORD
./gradlew --no-daemon clean testReleaseUnitTest lintRelease bundleRelease
bundle=app/build/outputs/bundle/release/app-release.aab
test -s "$bundle"
# Check the actual release manifests produced by AGP, not merely the source.
count=0
while IFS= read -r -d '' manifest; do
    count=$((count+1))
    if grep -Eq 'android.permission.FOREGROUND_SERVICE|android:foregroundServiceType' "$manifest"; then
        echo "Unexpected foreground service declaration in $manifest" >&2
        exit 1
    fi
done < <(find app/build/intermediates/merged_manifest app/build/intermediates/merged_manifests app/build/intermediates/packaged_manifests -path '*/release/*' -name AndroidManifest.xml -print0 2>/dev/null || true)
if [[ "$count" -eq 0 ]]; then
    echo "No merged release manifests found; verify build output before uploading." >&2
    exit 1
fi
out=MTR-0.2.2-cy.ionescu.mtr-unsigned.aab
cp "$bundle" "$out"
printf 'Unsigned bundle: %s/%s\n' "$PWD" "$out"

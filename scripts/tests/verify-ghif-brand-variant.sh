#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$repo_root"

sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$sdk_root" ]]; then
    echo "ANDROID_HOME or ANDROID_SDK_ROOT must point to the Android SDK." >&2
    exit 1
fi
aapt="$sdk_root/build-tools/37.0.0/aapt"
if [[ ! -x "$aapt" ]]; then
    echo "Android build-tools aapt was not found at $aapt." >&2
    exit 1
fi

temporary_directory="$(mktemp -d)"
trap 'rm -rf "$temporary_directory"' EXIT

./gradlew --no-daemon --console=plain :app:assembleStandaloneDebug
standalone_apk="app/build/outputs/apk/standalone/debug/app-standalone-debug.apk"
standalone_badging="$("$aapt" dump badging "$standalone_apk")"
grep -F "package: name='com.mojtaba.simcallrecorder'" <<< "$standalone_badging"
grep -F "application-label:'SIM Call Recorder'" <<< "$standalone_badging"

brand_resources="$temporary_directory/res"
mkdir -p "$brand_resources/mipmap-anydpi-v26" "$brand_resources/mipmap-mdpi" "$brand_resources/drawable" "$brand_resources/values"
cat > "$brand_resources/mipmap-anydpi-v26/ic_launcher.xml" <<'XML'
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
XML
cat > "$brand_resources/mipmap-mdpi/ic_launcher.xml" <<'XML'
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="48dp"
    android:height="48dp"
    android:viewportWidth="48"
    android:viewportHeight="48">
    <path
        android:fillColor="#123456"
        android:pathData="M0,0h48v48h-48z" />
</vector>
XML
cat > "$brand_resources/drawable/ic_launcher_foreground.xml" <<'XML'
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="48dp"
    android:height="48dp"
    android:viewportWidth="48"
    android:viewportHeight="48">
    <path
        android:fillColor="#FFFFFF"
        android:pathData="M8,8h32v32h-32z" />
</vector>
XML
cat > "$brand_resources/values/brand.xml" <<'XML'
<resources>
    <color name="ic_launcher_background">#123456</color>
</resources>
XML

missing_inputs_log="$temporary_directory/missing-inputs.log"
if ./gradlew --no-daemon --console=plain :app:assembleGhifDebug >"$missing_inputs_log" 2>&1; then
    cat "$missing_inputs_log"
    echo "Ghif variant unexpectedly built without owner-supplied identity and brand assets." >&2
    exit 1
fi
grep -F "GHIF_BRAND_INPUTS_INVALID" "$missing_inputs_log"

invalid_inputs_log="$temporary_directory/invalid-inputs.log"
if ./gradlew --no-daemon --console=plain \
    -PghifApplicationId=com.example..invalid \
    -PghifAppName="Ghif display name exceeds thirty chars" \
    -PghifBrandPrimary="not-a-color" \
    -PghifBrandOnPrimary="#FFFFFF" \
    -PghifBrandSecondary="#654321" \
    -PghifBrandResDir="$brand_resources" \
    -PghifApiBaseUrl=http://api.example.invalid \
    -PghifClientId=public-ci-client \
    :app:assembleGhifDebug >"$invalid_inputs_log" 2>&1; then
    cat "$invalid_inputs_log"
    echo "Ghif variant unexpectedly accepted invalid identity, palette, and HTTP API inputs." >&2
    exit 1
fi
grep -F "GHIF_BRAND_INPUTS_INVALID" "$invalid_inputs_log"
grep -F "ghifApplicationId must be a valid Android application ID." "$invalid_inputs_log"
grep -F "ghifAppName must be a non-empty display name of at most 30 printable characters without surrounding whitespace." "$invalid_inputs_log"
grep -F "ghifBrandPrimary must be an #RRGGBB color." "$invalid_inputs_log"
grep -F "ghifApiBaseUrl must be an HTTPS URL without embedded credentials, query or fragment." "$invalid_inputs_log"

./gradlew --no-daemon --console=plain \
    -PghifApplicationId=com.example.ghif.ci \
    -PghifAppName="Ghif CI" \
    -PghifBrandPrimary="#123456" \
    -PghifBrandOnPrimary="#FFFFFF" \
    -PghifBrandSecondary="#654321" \
    -PghifBrandResDir="$brand_resources" \
    -PghifApiBaseUrl=https://api.example.invalid \
    -PghifClientId=public-ci-client \
    :app:assembleGhifDebug

ghif_apk="app/build/outputs/apk/ghif/debug/app-ghif-debug.apk"
ghif_badging="$("$aapt" dump badging "$ghif_apk")"
grep -F "package: name='com.example.ghif.ci'" <<< "$ghif_badging"
grep -F "application-label:'Ghif CI'" <<< "$ghif_badging"
grep -F "application-icon-160:" <<< "$ghif_badging"
manifest_dump="$("$aapt" dump xmltree "$ghif_apk" AndroidManifest.xml)"
grep -F "com.mojtaba.simcallrecorder.GHIF_API_BASE_URL" <<< "$manifest_dump"
grep -F "https://api.example.invalid" <<< "$manifest_dump"
grep -F "com.mojtaba.simcallrecorder.GHIF_CLIENT_ID" <<< "$manifest_dump"
grep -F "public-ci-client" <<< "$manifest_dump"

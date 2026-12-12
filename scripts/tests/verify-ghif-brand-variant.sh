#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$repo_root"

temporary_directory="$(mktemp -d)"
trap 'rm -rf "$temporary_directory"' EXIT

brand_resources="$temporary_directory/res"
mkdir -p "$brand_resources/drawable"
cat > "$brand_resources/drawable/ic_launcher.xml" <<'XML'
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

missing_inputs_log="$temporary_directory/missing-inputs.log"
if ./gradlew --no-daemon --console=plain :app:assembleGhifDebug >"$missing_inputs_log" 2>&1; then
    cat "$missing_inputs_log"
    echo "Ghif variant unexpectedly built without owner-supplied identity and brand assets." >&2
    exit 1
fi
grep -F "GHIF_BRAND_INPUTS_INVALID" "$missing_inputs_log"

./gradlew --no-daemon --console=plain \
    -PghifApplicationId=com.example.ghif.ci \
    -PghifAppName="Ghif CI" \
    -PghifBrandPrimary="#123456" \
    -PghifBrandOnPrimary="#FFFFFF" \
    -PghifBrandSecondary="#654321" \
    -PghifBrandResDir="$brand_resources" \
    :app:assembleGhifDebug

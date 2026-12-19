# Independent SDK AAR consumer

This is a separate Gradle build with its own settings, plugin configuration, Gradle Wrapper, Android application modules and dependency graph. It does not include this repository as a Gradle build or depend on the SDK project modules.

- core-consumer consumes only callrecorder-sdk-release.aar. Its resolved runtime graph and merged manifest must not contain Shizuku runtime artifacts or rikka.shizuku.ShizukuProvider.
- shizuku-consumer consumes both core and optional Shizuku AARs. It compiles ShizukuProviderControl and the provider registry without requesting permission, starting a UserService or recording.
- Both apps declare minSdk 24. CI verifies the built APK package metadata and the Android manifest merger rejects any AAR that requires a higher minimum SDK.
- The verifier checks duplicate class names across the two AAR classes.jar files and uses Gradle dependencyInsight to confirm the documented core-ktx version wins in both consumer graphs.

Both apps use JDK 21, Android SDK Platform 37.2, AGP 9.5.3, KSP 2.3.15 and Hilt 2.61. Runtime dependencies are declared explicitly because downloaded AAR files do not carry Gradle module metadata for transitive dependencies.

## Reproduce from a clean checkout

    ./gradlew --no-daemon :callrecorder-sdk:assembleRelease :callrecorder-sdk-shizuku:assembleRelease
    fixture=sdk-consumer-external
    mkdir -p "$fixture/libs"
    cp callrecorder-sdk/build/outputs/aar/callrecorder-sdk-release.aar "$fixture/libs/"
    cp callrecorder-sdk-shizuku/build/outputs/aar/callrecorder-sdk-shizuku-release.aar "$fixture/libs/"
    source_sha="$(git rev-parse HEAD)"
    artifact_version="local-$source_sha"
    cat > "$fixture/libs/artifact-metadata.properties" <<EOF
    artifact_version=$artifact_version
    source_sha=$source_sha
    core_version=$artifact_version
    shizuku_version=$artifact_version
    EOF
    (cd "$fixture/libs" && sha256sum *.aar > SHA256SUMS.txt)
    bash scripts/verify-external-sdk-consumer.sh

CI uses ci-<full commit SHA> as the local artifact-set identity. The verifier checks the metadata/checksum contract, builds both apps, inspects resolved runtime dependencies and merged manifests, checks APK minSdk, and rejects duplicate classes. This validates local AARs until #329 publishes the first release assets; final acceptance must use the exact downloaded versioned release assets.

A successful run proves binary integration and packaging only. It does not prove a published GitHub Release asset, Maven publication, runtime Shizuku authorization, physical-device behavior or cellular/two-way audio capture.

# Independent SDK AAR consumer

This is a separate Gradle build with its own settings, plugin configuration, Gradle Wrapper, Android application modules and dependency graph. It does not include this repository as a Gradle build or depend on the SDK project modules.

- core-consumer consumes only callrecorder-sdk-release.aar. Its resolved runtime graph and merged manifest must not contain Shizuku runtime artifacts or rikka.shizuku.ShizukuProvider.
- shizuku-consumer consumes both core and optional Shizuku AARs. It compiles ShizukuProviderControl and the provider registry without requesting permission, starting a UserService or recording.
- Both apps declare minSdk 24. CI verifies the built APK package metadata and the Android manifest merger rejects any AAR that requires a higher minimum SDK.
- The verifier checks duplicate class names across the two AAR classes.jar files and uses Gradle dependencyInsight to confirm the documented core-ktx version wins in both consumer graphs.

Both apps use JDK 21, Android SDK Platform 37.2, AGP 9.5.3, built-in Kotlin with Kotlin Gradle Plugin 2.5.0 pinned in the root buildscript, KSP 2.3.15 and Hilt 2.61. Runtime dependencies are declared explicitly because downloaded AAR files do not carry Gradle module metadata for transitive dependencies.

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

CI uses ci-<full commit SHA> as the local artifact-set identity. The verifier checks the metadata/checksum contract, builds both apps, inspects resolved runtime dependencies and merged manifests, checks APK minSdk, and rejects duplicate classes. The manual SDK release workflow also copies the exact versioned candidate AAR bytes into the independent fixture and runs both consumer builds before the publish job is allowed to proceed. Thus release publication is gated by binary-consumer validation of the exact artifacts that will be uploaded; no release or tag is created by ordinary CI.

A successful run proves binary integration and packaging only. It does not prove a published GitHub Release asset, Maven publication, runtime Shizuku authorization, physical-device behavior or cellular/two-way audio capture.

## Versioned public releases

Public SDK releases use the dedicated immutable `sdk-v<semver>` tag namespace. The tag version must match both versioned AAR filenames and `SDK-ARTIFACTS.json`. The Core AAR is required; the Shizuku AAR is an optional companion whose exact Core compatibility is declared in the same release manifest. The release workflow validates the exact candidate bytes with both external consumer variants before publication. No Maven coordinates are provided; distribution is through the repository's GitHub Releases only. A successful CI consumer build is not itself a published SDK release.

Release tags must pin the exact current protected `main` commit. The workflow rejects a stale ancestor tag, so the public SDK binary, external-consumer validation and release provenance all describe the same source revision.

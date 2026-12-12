# Building from a clean checkout

This project uses the checked-in Gradle Wrapper. Contributors and CI must not depend on a globally installed Gradle version.

## Prerequisites

- JDK 21 (set `JAVA_HOME` to the JDK installation).
- Android SDK Platform 37.2.
- Android SDK Build Tools 37.0.0.
- Network access for the initial Gradle distribution and dependency downloads. The application itself remains local-first and does not require network access at runtime.

Install the Android SDK packages with:

```bash
sdkmanager "platforms;android-37.2" "build-tools;37.0.0"
```

## Verify the Wrapper

On macOS/Linux:

```bash
./gradlew --version
```

On Windows:

```bat
gradlew.bat --version
```

The Wrapper pins Gradle 9.6.0. Its binary distribution is checked against the official SHA-256 checksum:

`bbaeb2fef8710818cf0e261201dab964c572f92b942812df0c3620d62a529a01`

The checked-in Wrapper JAR is sourced from the official Gradle `v9.6.0` distribution and is validated by `gradle/actions/setup-gradle` in CI. Its published SHA-256 is:

`497c8c2a7e5031f6aa847f88104aa80a93532ec32ee17bdb8d1d2f67a194a9c7`

Do not replace the Wrapper JAR with a locally generated or downloaded binary unless its provenance and published checksum are independently verified. Do not use an untrusted Wrapper to regenerate itself.

## Build and test

The following clean-checkout command runs the same core local verification tasks used by CI, including the independent AAR consumer smoke app:

```bash
./gradlew --no-daemon \
  :callrecorder-sdk:testDebugUnitTest \
  :app:testStandaloneDebugUnitTest \
  :callrecorder-sdk:lintDebug \
  :app:lintStandaloneDebug \
  :callrecorder-sdk:assembleRelease \
  :app:assembleStandaloneDebug \
  :sdk-consumer-smoke:assembleDebug
```

For the additional metadata checks used in CI:

```bash
./gradlew --no-daemon \
  :callrecorder-sdk:checkDebugAarMetadata \
  :app:checkStandaloneDebugAarMetadata
```

The production app release variant is intentionally fail-closed and requires the protected production signing inputs. Do not use a debug APK as a public release artifact. See [production APK signing](PRODUCTION_APK_SIGNING.md) and Issue [#38](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/38).

## CI behavior

GitHub Actions uses `gradle/actions/setup-gradle` in `wrapper` mode. That action validates the Wrapper JAR and configures Gradle caching. CI still installs JDK 21 and the exact Android SDK packages above. A successful unit, lint, or emulator run is software/build evidence only; it is not physical cellular-call acceptance.


## Optional AI-assisted UI development

Google AI Studio is an optional developer tool, not a production dependency. Do not rely on GitHub Sync for native Android Build projects: Google's Android-specific support guidance currently says it is unsupported. The candidate workflow is a reviewed ZIP handoff, but compatibility with this repository's five-module Gradle graph has not been verified. Follow the [AI Studio integration architecture decision](architecture/AI_STUDIO_INTEGRATION.md) before uploading or exporting project files. Never use the generic/web import route that converted an earlier workspace to React/Vite, sync a generated replacement app, or overlay an AI Studio ZIP onto this repository wholesale.

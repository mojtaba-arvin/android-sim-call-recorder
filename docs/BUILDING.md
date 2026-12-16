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

## Distribution variants and Ghif branding

The canonical cross-platform values are owned by Ghif in the [brand profile contract](https://github.com/mojtaba-arvin/ghif/blob/main/docs/white-label/README.md) and [profile schema](https://github.com/mojtaba-arvin/ghif/blob/main/docs/white-label/brand-profile.schema.json). This Android guide maps that profile to Gradle inputs; illustrative CI/build values below are not production identity.

The host app has two product flavors:

- `:app:assembleStandaloneDebug` builds the existing standalone app. Its application ID, display name and launcher resource remain unchanged.
- `:app:assembleGhifDebug` builds the Ghif distribution only when the owner supplies a distinct application ID, display name, three palette colors and launcher resource directory. No placeholder Ghif identity is built into the repository.

### Preferred immutable profile-driven build

Ghif #208 published profile revision `2026.12.1` and both platform archives in immutable Ghif commit `4eb74d58a70a7996153b8bffe8316c5f9430c0a7`. Build against that exact commit:

```bash
python3 scripts/build_ghif_from_profile.py \
  --repository mojtaba-arvin/ghif \
  --commit <40-character-immutable-git-commit-sha> \
  --profile-path <repository-relative-profile-json-path>
```

The helper fetches the profile and Android ZIP from that same immutable commit; it does not accept a branch or tag. It validates the complete v1 profile shape (including both platform identity sections), rejects unknown/duplicate fields, and enforces feature gates: `identityDevice=true` requires both public runtime fields and disabled identity must omit them; telemetry remains rejected until deployment-managed production operator key/configuration is supplied (Ghif #175 local deployment qualification is complete); push remains rejected because the host app has no FCM token acquisition/refresh integration or notification handling; the stable API/client expose token lifecycle methods only and the server contract remains disabled by default pending owner-managed deployment/configuration; Remote Vault remains deferred. It verifies the exact ZIP-byte SHA-256, rejects unsafe/non-canonical ZIP entries, extracts into a temporary build directory, and then runs Ghif unit tests plus debug APK assembly through the checked-in Gradle Wrapper. It uses only Python's standard library, requires no GitHub credentials, and never invokes production signing. The repository's Android CI runs this exact pinned profile build, including Ghif unit tests and debug APK assembly. The pin is advanced only when Ghif publishes a new immutable profile/archive revision.

The lower-level Gradle properties below remain useful for deterministic CI fixtures and advanced local debugging; use the profile-driven helper for a reproducible build from Ghif's canonical contract.

Pass the required, non-secret inputs as Gradle properties:

- `ghifApplicationId`: valid Android application ID, distinct from `com.mojtaba.simcallrecorder`.
- `ghifAppName`: non-empty printable display name, at most 30 characters.
- `ghifBrandPrimary`, `ghifBrandOnPrimary`, `ghifBrandSecondary`: six-digit `#RRGGBB` colors.
- `ghifBrandArchive`: path to the immutable Android ZIP archive referenced by `assets.android.archivePath` in the canonical Ghif profile.
- `ghifBrandSha256`: the profile's lowercase SHA-256 digest over the exact ZIP file bytes before extraction.
- `ghifBrandResourceDirectory`: the profile's `assets.android.resourceDirectory` path inside the ZIP.
- `ghifBrandResDir`: the extracted resource directory. The build verifies its complete file set and contents against the verified archive before packaging; it must contain `mipmap-anydpi-v26/ic_launcher.xml` plus a density-specific `mipmap-*/ic_launcher` fallback and all referenced resources.
- Optional public runtime configuration for the production `ghif` flavor: supply `ghifApiBaseUrl` and `ghifClientId` together or omit both. Non-local endpoints must use HTTPS without embedded credentials, query or fragment. The separate `ghifLocal` flavor is the supported emulator path; it uses the host gateway `http://10.0.2.2:8080`, a clearly local app ID suffix and label, and no production branding assets. It is debug-only and its release variant is disabled. Public client IDs are limited to 128 safe characters; none of these values is a secret.

Example with illustrative values (replace these with owner-approved identity and assets):

```bash
./gradlew --no-daemon \
  -PghifApplicationId=com.example.ghif \
  -PghifAppName="Ghif" \
  -PghifBrandPrimary="#123456" \
  -PghifBrandOnPrimary="#FFFFFF" \
  -PghifBrandSecondary="#654321" \
  -PghifBrandArchive=/absolute/path/to/ghif/android-brand-assets.zip \
  -PghifBrandSha256=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef \
  -PghifBrandResourceDirectory=android/res \
  -PghifBrandResDir=/absolute/path/to/extracted/android/res \
  -PghifApiBaseUrl=https://api.example.invalid \
  -PghifClientId=public-mobile-client \
  :app:assembleGhifDebug
```

The Ghif variant fails closed when any required identity, palette or adaptive/legacy launcher asset is missing or invalid. Its palette is applied by the app theme; its adaptive icon and density fallback override the standalone launcher asset. Public API configuration is optional and is emitted only as manifest metadata; no credential or signing input is accepted by the variant contract. CI uses temporary synthetic identity and icon inputs only to test this validation/build path; those values are not product branding and are never committed. Production signing remains a separate owner-controlled operation and is not supplied through these properties.


## Ghif authentication and device adapter (stable v1 contract)

The optional `ghif` host flavor contains an HTTP adapter for stable Ghif Mobile Client API `1.0.0`. The auth/device shared fixture remains mirrored from Ghif commit `615e84122ec9cdcd788097c3677f2c48e50204a5` (`tests/fixtures/mobile-client-api-v1.json`, source blob `b01dc58902f86d703d39277defa3ec79b204323b`). Push-token routes are additionally pinned by `app/src/testGhif/resources/mobile-client-api-v1-contract-pin.json` to Ghif commit `921f02006ec1e5730683227733542734528f793c` (OpenAPI blob `8e79673a41c0aeb4f1907cca4ea6064500c99634`; fixture blob `4befbb07db55862aafdb5c90c9d0b7dbc1b8b2a2`). The contract-pin test verifies API version, immutable source commit, register/rotate/list/revoke routes, metadata-only responses, and disabled-by-default behavior:
- OTP challenge/verification, refresh-token rotation, session inspection/logout, owner-scoped device register/list/revoke, resumable checksummed recording uploads, processing status, transcript result retrieval, and FCM token registration/rotation, metadata-only listing, and best-effort revocation on sign-out.
- The API client requires HTTPS except for the Android Emulator host gateway in debug builds, disables redirects, bounds response sizes, does not automatically retry OTP/refresh requests, and never logs phone numbers or tokens.
- Refresh/access tokens are encrypted with an Android Keystore AES-GCM key before SharedPreferences persistence. A random app-installation UUID is used as `client_device_id`; hardware identifiers are never read.
- Only the Ghif flavor declares `INTERNET`; standalone remains offline and the recording SDK remains network/provider neutral.
- The `ghif` and `ghifLocal` flavors share the same Ghif sign-in, device/session, recording upload, processing status and transcript result UI. `ghifLocal` is a non-distributable debug flavor that uses a local-only application ID suffix, the `Ghif Local` label, neutral local colors, and `http://10.0.2.2:8080`; it requires no production brand archive or production identifier. Install it with `./gradlew --no-daemon :app:installGhifLocalDebug`. The standalone flavor remains offline.
- The same Ghif host flavor contains the stable telemetry v1 adapter pinned to Ghif PR #337 commit `80f78050beb83106b81dbf93b3643e326742db3c`, with OpenAPI/schema/canonical-fixture blob hashes and 14 schema-backed `GhifTelemetryTest` cases. The account settings UI exposes an explicit opt-in preference. Ghif #175 is closed as completed: Android PR #312 and iOS PR #291 pass exact-version consumer conformance, and disposable local Compose deployment qualification passed in run [#49718962424](https://github.com/mojtaba-arvin/ghif/actions/runs/49718962424). The production control remains disabled while `GHIF_TELEMETRY_DEPLOYMENT_QUALIFIED=false` because no operator-managed production deployment key/configuration has been supplied. The foreground lifecycle returns before session inspection, queueing or network activity while that gate is closed; no WorkManager/background scheduler or production telemetry activation is enabled.
- Telemetry queue overflow may discard only the oldest telemetry events and increments a local drop count. Logout attempts a final flush and then discards anything remaining; account changes never reattribute queued events. Telemetry never blocks recording or local media workflows.
- The Ghif API adapter exposes FCM token registration/rotation, metadata-only listing, and best-effort revoke on sign-out, but the host app has no Firebase Messaging dependency, token acquisition/refresh listener, or notification handler. There is no APNs client, notification submission, provider delivery, or authoritative delivery receipt. The server contract is disabled by default and owner-managed deployment/configuration is required before activation. `features.push=true` remains rejected by the profile build helper until the host-level FCM integration and notification behavior are implemented. `push_permission_changed` reports OS permission state only and is separate from token registration.
- CI uses fake HTTP responses, a Robolectric-backed local queue, and immutable stable auth/device and telemetry-v1 fixtures. The local product workflow separately builds the non-distributable `ghifLocal` debug flavor against the disposable Compose stack; it does not require production branding, provider credentials or SMS delivery. The standalone APK remains offline and excludes Ghif integration code. Production `ghif` packaging still requires the owner-approved profile and immutable brand archive from Ghif #208.
- Native local product evidence: Android [GHif/VoxPipe E2E run #49611417152](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/49611417152) passed on PR #307 head `4d1584eb4e32fe4fbad05088b638ded96b349e13` and uploaded artifact `ghif-local-product-android-e2e` (ID `16913133888`, SHA-256 `4b9383af33e1549dbc400e4d31f263fb2cb56172c6b22a9f36e621d12c7880b9`). This proves the app-layer upload/transcript/recreation path against the local stack; it does not prove physical SIM-call capture, two-way cellular audio or production deployment.


## Local GHif simulator endpoint

The local product Compose stack publishes GHif on `127.0.0.1:8080`. Android Emulator reaches the host through `10.0.2.2`; build the native Ghif flavor with `./gradlew assembleGhifDebug -PghifApiBaseUrl=http://10.0.2.2:8080`.

Debug cleartext networking is restricted to emulator/loopback hosts by the debug-only network security configuration. Release builds still require HTTPS. The app uploads WAV recordings only through GHif's versioned API and reads processing results from GHif; it does not connect to VoxPipe.

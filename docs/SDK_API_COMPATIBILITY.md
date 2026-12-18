# SDK API and ABI compatibility policy

The core Android library publishes two related but distinct surfaces:

- `com.mojtaba.simcallrecorder.sdk` is the provider-neutral host integration API. New provider implementations and host integrations must use this package.
- `com.mojtaba.simcallrecorder.domain.model` contains legacy DTOs still exposed by the current `SimCallRecorderSdk` facade. These types are included in the ABI baseline so changes cannot slip through unnoticed, but they are not the target provider SPI and must not be added to new provider contracts.

## Generated ABI boundary

`callrecorder-sdk/api/callrecorder-sdk.api` is generated from the Release variant's compiled classes. The Gradle bridge generates the full module dump, then the project filters the generated BCV output before either checking or committing it. The allowed packages are:

- `com/mojtaba/simcallrecorder/sdk/**`
- `com/mojtaba/simcallrecorder/domain/model/**`

Generated Hilt factories, members injectors, wrapper modules, `BuildConfig`, and the internal `CaptureProviderBindings` module are excluded. Implementation packages such as `core`, `data`, `di`, `recording`, and `domain/usecase` are not part of the compatibility baseline. Do not expose types from those packages in public SDK signatures.

The optional `:callrecorder-sdk-shizuku` artifact is independently packaged. Its Shizuku implementation types are not part of the core SDK ABI. A separate ABI baseline is required before that optional artifact is published as a stable library.

## Privacy and migration boundary

The current legacy facade still exposes domain types such as `CallRecord`, `CallStateEvent`, `AudioRoute`, `CallRecordFilter`, `RecorderSettings`, and `SimSlot`. Shizuku control properties and methods have been removed from the core facade; consumers use `ShizukuProviderControl` from the optional artifact. `SdkRecordingMode` is now an SDK-owned enum; its `PRIVILEGED_CALL_AUDIO` value deliberately avoids exposing the Shizuku implementation name. They remain tracked only to make compatibility changes explicit during the pre-1.0 migration. They are not a precedent for new APIs.

New stable provider APIs must not expose phone numbers, subscriber identifiers, SIM-slot identifiers, absolute filesystem paths, provider credentials, Shizuku implementation types, or raw provider payloads. Prefer opaque recording handles, typed status/error values, provider-neutral capability descriptors, and app-private output abstractions. The remaining legacy DTO/facade migration is tracked by issue #338. The provider-neutral recording-mode enum is an initial ABI boundary improvement, not completion of that migration.

## Compatibility policy

- Before 1.0, binary compatibility is not promised, but every intentional breaking change must include a migration note and an explicit reviewed ABI baseline update.
- After 1.0, public SDK changes follow semantic versioning. Breaking ABI changes require a major version.
- Additive public API changes still require privacy, lifecycle, and provider-neutrality review.
- Internal implementation packages may change without an ABI baseline update, provided they remain absent from public signatures.

## Updating and verifying the baseline

Generate the Release ABI dump from a clean checkout:

```sh
./gradlew --no-build-cache --rerun-tasks :callrecorder-sdk:releaseApiDump
```

Review the complete diff, then run:

```sh
./gradlew --no-build-cache :callrecorder-sdk:releaseApiCheck
```

CI runs the strict check and a negative-drift test that injects an unapproved public signature and proves the check rejects it. Do not hand-author or copy signatures into the generated file. The generated dump and exact-head CI result are the source of truth.

# Iranian hosting and service provider compatibility

**Audit date:** 2026-12-05  
**Audited Android main base:** `eb6413f2e8e674874fce30ac283598e315b6243c`  
**Status:** no applicable runtime hosting or external service provider exists in the current product architecture.

## Conclusion

This repository is a native Android application and reusable SDK. The application captures audio through Android platform APIs and explicitly selected local capture providers, stores recordings in app-private storage, persists metadata with Room/SQLite, and imports/exports user-selected files through Android's Storage Access Framework.

The current app has no server, user-account service, OTP/SMS flow, remote object store, hosted database, payment service, CDN, analytics endpoint, or remote monitoring service. The checked-in production app, core SDK, and optional Shizuku source manifests do not request `android.permission.INTERNET`; the direct runtime module declarations and version catalog do not declare a remote-service client. The app therefore has no technically applicable Iranian hosting provider to assess today.

This is a not-applicable finding, not a claim that any provider is incompatible. No vendor is marked supported and no provider credentials or accounts are required for ordinary local installation or use.

## Runtime integration inventory

| Area | Current implementation | External provider applicability |
|---|---|---|
| Recording and capture | Android telephony/audio APIs; user-authorized local Shizuku UserService is an optional capture path | None; device-local platform integration |
| Recording files | App-private filesystem; WAV finalization and recovery | None; no S3/object-storage adapter |
| Metadata | Room / SQLite on the device | None; no hosted database |
| Import and export | User-selected documents through Storage Access Framework | None; user-selected local document provider, not a hosted backend |
| Identity and accounts | No app account, OTP, SMS, or subscription service | None |
| Billing | No billing or payment integration | None |
| Analytics and monitoring | No runtime telemetry or hosted monitoring integration | None |
| Remote synchronization | Not implemented; tracked separately by [Android #144](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/144) | Deferred; no provider may be selected yet |
| Shizuku | Optional, explicitly authorized local IPC/UserService integration | Not a hosting or cloud provider |

Build-time dependency repositories (Google Maven, Maven Central, and the configured Maven mirror) are used by Gradle to resolve build artifacts. They are not runtime service integrations and do not imply that the installed app contacts those services.

## Provider compatibility matrix

| Provider category | Status | Reason / evidence | Decision |
|---|---|---|---|
| Iranian VPS / hosting | Not applicable | No backend service or server process exists in this repository | Do not provision hosting for the Android app |
| Iranian S3-compatible object storage | Not applicable | Recordings remain in app-private local storage; no remote object-store client exists | Do not add a storage vendor before an approved sync contract |
| Iranian SMS / OTP | Not applicable | The app has no remote identity or phone-verification flow | Do not introduce accounts or OTP as an installation prerequisite |
| Iranian CDN / download service | Not applicable | No runtime CDN or hosted content dependency exists | Distribute only through an explicitly approved artifact channel |
| Iranian analytics / monitoring | Not applicable | No runtime telemetry endpoint exists | Do not add analytics or remote monitoring implicitly |
| Iranian payment / billing | Not applicable | No subscription or billing integration exists | No provider required |

There is intentionally no list of vendor-specific setup instructions: without a corresponding integration point, naming a provider or publishing compatibility instructions would imply unsupported functionality.

## Local installation and operation

- No VPS, hosting account, DNS record, TLS certificate, region, API endpoint, database, bucket, SMS sender, or provider credential is required.
- Build from the repository with the checked-in Gradle Wrapper, JDK 21, and the documented Android SDK toolchain. A system-wide Gradle installation is not required.
- Install an owner-approved APK artifact on a compatible Android device. The repository does not currently claim a public APK release or universal cellular two-way audio support.
- The app stores recordings in app-private storage and local metadata in Room/SQLite. Import/export uses explicit user-selected documents.
- Production signing and publication remain owner-triggered release actions; they are not prerequisites for ordinary development or local operation.
- Physical-device compatibility feedback is a post-completion optional activity, not a software-development completion gate.

See [Building from a clean checkout](BUILDING.md), [Architecture](ARCHITECTURE.md), and [Local audio library](LOCAL_AUDIO_LIBRARY.md).

## Remote Vault boundary

Remote synchronization is not part of the current local-only runtime. Android #144 remains deferred until the independent Remote Vault contract reaches stable v1 and an actual deployable server passes the shared conformance suite. At this audit, the canonical [remote-vault-contract repository](https://github.com/mojtaba-arvin/remote-vault-contract) is still draft `1.0.0-draft.3` (main `ae43df886f60b0e9a68cbe7fec2bface9cca54c8`); mock conformance and contract documents do not prove a production server.

When remote synchronization is explicitly approved in the future:

1. Keep the local app and SDK fully usable without an account or network.
2. Select providers only after the stable provider-neutral contract and deployable-server conformance evidence exist.
3. Put network permissions, credentials, and provider clients behind an explicit optional integration boundary.
4. Test disabled-by-default behavior, missing configuration, authorization failures, timeouts, retries, partial uploads, restart recovery, and local-file preservation.
5. Record provider-specific compatibility only at the evidence level actually tested; never infer production support from mocks or documentation alone.

## Automated guard and its limits

`scripts/tests/test_local_only_deployment.py` is run by the existing Android CI `changes` job. It checks that the production app/core/Shizuku manifests do not request Internet permission and that the current runtime modules/version catalog do not declare known remote-service client libraries.

This guard protects the current local-only boundary. It is not a substitute for runtime security review, transitive-dependency analysis, or future provider integration tests. If an optional network feature is approved later, update the guard and its tests in the same reviewed change that introduces the explicit integration boundary.

Provider-specific failure-path tests are not applicable while no provider integration exists; the repository must not invent mock providers or credentials merely to populate a matrix.

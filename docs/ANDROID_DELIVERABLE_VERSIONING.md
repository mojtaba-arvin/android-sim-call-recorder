# Android deliverable versioning and release policy

- Status: Normative implementation policy; product paths integrated; public publication remains owner-controlled
- Parent issue: [#372](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/372)
- Child tracks: [SDK #373](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/373), [standalone app #374](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/374), [Ghif APK #375](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/375)
- Product boundaries: [ANDROID_DELIVERABLES.md](architecture/ANDROID_DELIVERABLES.md)

This policy is normative for release engineering. The three deliverables are independently versioned products. A shared repository commit does not make their versions interchangeable.

## 1. Product and version namespaces

| Deliverable | Version authority | Canonical identity | Primary artifact |
|---|---|---|---|
| Reusable SDK | SDK API/ABI maintainers | SemVer, initially pre-1.0 | Core AAR + optional Shizuku AAR |
| Standalone host/debug app | Android app maintainers | Android `versionName` + monotonic `versionCode` | Standalone debug APK |
| Ghif profile-driven app | Android consumer + canonical Ghif profile owner | Composite build identity | Ghif debug APK |

Never infer one product version from another. An SDK patch must not increment the app version automatically. A standalone app release must not create a new SDK release. A Ghif profile revision is not an SDK or Android app version.

## 2. SDK versioning and tags

- Use Semantic Versioning: `MAJOR.MINOR.PATCH`, with optional SemVer prerelease identifiers.
- Before 1.0.0, use `0.MINOR.PATCH`: increment MINOR for public API/ABI additions or incompatible public contract changes; increment PATCH for compatible fixes. Do not promise 1.x stability before an explicit 1.0 API/ABI readiness decision.
- At and after 1.0.0, MAJOR denotes incompatible public API/ABI changes, MINOR compatible public additions, PATCH compatible fixes.
- SDK tags use the reserved `sdk-v<semver>` namespace (for example `sdk-v0.1.0`, `sdk-v0.2.0-beta.1`). Tags are immutable, must point to a commit reachable from protected `main`, and must never be moved or reused.
- The release version in AAR filenames and `SDK-ARTIFACTS.json` must exactly match the tag's SemVer.
- The Core AAR is required. The Shizuku AAR is separately versioned in the same release set and must declare its exact Core compatibility. Consumers must be able to use Core without resolving Shizuku.
- Release only the exact candidate bytes that passed ABI/API checks, lint/tests, dependency/manifest checksums and both independent consumer fixtures.
- Publish through GitHub Releases. Maven registry/coordinates remain out of scope (#272).

## 3. Standalone app versioning

- The standalone app owns its own `versionName` and positive, monotonically increasing Android `versionCode`.
- `versionName` is a human-facing app release version and is independent of SDK SemVer. Use SemVer-like values for readability, but Android package upgrade ordering is governed by `versionCode`, not the text.
- A release candidate receives a unique versionCode before publication. Never reuse or decrease a versionCode in a published channel. CI builds that are not release candidates must not consume or reserve public release versionCodes.
- The artifact identity includes `standalone` variant, exact application ID, versionName, versionCode and Android source SHA.
- Standalone debug builds are a separately versioned, publicly distributable **debug/test channel**. A debug-signed APK may be attached to a clearly labelled GitHub prerelease/public Release when its dedicated debug version, versionCode, changelog, source SHA, manifest and checksums are verified. It must be labelled `DEBUG / TEST — NOT FOR PRODUCTION`, disclose that it uses the debug signing certificate, and must not be represented as production-signed, Play Store-ready, or evidence of cellular/two-way audio compatibility. Production distribution remains a separate channel with production signing and its own owner-controlled gates.
- Installation/upgrade tests must verify package identity and signing-certificate continuity within the debug channel. A debug signing certificate is not a production certificate and must not be presented as one.
- Production signing, Play distribution and production certificate custody remain owner-controlled (#38); this issue does not authorize them.

## 4. Ghif profile-driven build identity

A Ghif APK is a separately branded build of the Android host, not a forked SDK and not the standalone artifact.

Its machine-readable build identity must bind all of:
- Android app release version and Android source full SHA;
- immutable Ghif repository commit full SHA;
- canonical `ghif.brand-profile/v1` revision, bytes digest and asset archive digest;
- `ghif.android-capabilities/v1` capability revision and bytes digest;
- Android variant, application ID and display identity;
- toolchain/build environment identity;
- final APK SHA-256.

A human-readable identifier may follow:

`ghif-android-<app-version>-brand.<brand-revision>-caps.<capability-revision>-<android-sha12>-<ghif-sha12>`

The machine manifest is authoritative; the shortened human identifier is not a substitute for full SHAs/digests. Profile-only changes and source-only changes must each produce distinct build identities. Rebuilding identical inputs should produce the same declared input identity even if byte-for-byte APK reproducibility is not yet guaranteed; if reproducibility is claimed, verify identical APK digests.

Both Ghif profiles and the Android asset archive must come from the same immutable Ghif commit. Mutable branches, floating tags, mixed commits, unknown schema versions, unknown capabilities, or mismatched digests fail closed. Existing unsupported telemetry, push and Remote Vault gates remain disabled/rejected.

Ghif APK distribution is a separate **Ghif debug/test** channel. It must not be labelled as standalone, SDK, production-signed, or store-ready. Publication requires an explicit owner-triggered action and profile-owner-approved inputs.

## 5. Release manifest and provenance

Every published artifact set must include the shared UTF-8 `release-manifest.json` envelope and a `SHA256SUMS.txt` file. Product-specific evidence remains in `provenance.json`; the shared envelope does not replace or weaken it.

The canonical shared schema is `android.release-manifest/v1`. Its top-level fields are exactly:

- `schemaVersion`, `productId`, `channel`, `productVersion`, `releaseTag`;
- `source`: immutable repository and full source SHA bindings;
- `artifacts`: exact filenames, MIME types, byte sizes and SHA-256 digests;
- `provenance`: workflow run ID/attempt, immutable source ref and toolchain versions;
- `compatibility`: product-specific package, SDK, variant and capability metadata.

The product identities and required artifact roles are fixed:

| Product ID | Channel | Required artifact roles |
|---|---|---|
| `android-sdk` | `public-sdk` | `core-aar`, `shizuku-aar` |
| `android-standalone-host` | `debug-test` | `standalone-debug-apk` |
| `ghif-android` | `debug-test` | `ghif-debug-apk` |

Every artifact entry contains exactly `role`, `fileName`, `mediaType`, `sizeBytes` and `sha256`. The shared validator rejects missing/extra roles, duplicate names, unsafe paths, empty artifacts, malformed digests and product/channel mismatches. The Ghif role is emitted only from the canonical `app-ghif-debug.apk` file; the standalone host remains a separate product and artifact role.

For Ghif, `source` additionally binds `ghifRepository`, full `ghifSha`, `brandProfileRevision` and `capabilityProfileRevision`; these must agree with the product-specific Ghif provenance and the composite release tag. The `compatibility` object records `minSdk`, `appVersionName`, `appVersionCode`, `applicationId`, `variant`, both profile revisions and the selected packaged/runtime capability IDs. The Ghif release builder must reject a non-Ghif variant, cross-product build identity, mismatched profile binding, or packaged Push/Remote Vault capability.

The checksum file covers the exact APK/AAR bytes, product-specific `provenance.json`, `release-manifest.json` and release notes. The workflow verifies the same candidate bytes before upload and again after download immediately before publication. Publish jobs must re-resolve the remote immutable tag and prove it still points to the exact source SHA used to build the candidate.

Do not include secrets, signing material, access tokens, personal data, phone/SIM identifiers, recording content, local absolute paths or environment dumps. A manifest is evidence, not a signature; use signed provenance/attestations when the release workflow can produce and verify them.
## 6. Channels and publication gates

Keep these concepts separate:

1. **Pull-request/CI artifacts** — short-lived test evidence, never public releases.
2. **SDK/AAR prereleases and standalone debug releases** — SDK/AAR prereleases may be durable GitHub prereleases in their own version namespace only after exact-candidate verification and explicit owner authorization. The standalone app's debug/test channel may publish a public, clearly labelled debug-signed APK Release after exact-candidate verification, immutable version/tag checks, manifest/checksum verification and explicit owner authorization. Ghif debug APKs remain short-lived internal Actions artifacts unless their own distribution policy is separately amended.
3. **Production Android app** — separately signed and owner-controlled; not produced by debug workflows.
4. **Physical-device compatibility evidence** — a separate evidence record, never inferred from release CI.

Every publication workflow must:
- run from a protected, reviewed source ref and bind exact full source SHA;
- support a non-publishing preview/validation mode;
- validate version uniqueness and immutable tag/source relationships;
- build once, verify the exact candidate artifacts, then publish those same bytes (no rebuild after validation);
- verify checksums after upload/read-back where supported;
- use least-privilege token permissions and avoid exposing secrets;
- be idempotent on retry and refuse to overwrite a different release/tag/artifact set;
- require an explicit owner-controlled publication input/approval. Ordinary push and PR events must never publish.

Do not create tags, publish releases, or trigger a publish workflow as part of issue implementation without a separate explicit owner authorization.

## 7. Compatibility, upgrades and lifecycle

- SDK compatibility is governed by the public API/ABI baseline and documented dependency/minSdk contract. Breaking changes require the appropriate SemVer increment and migration notes.
- App upgrade compatibility is governed by package identity, signing certificate, versionCode monotonicity, Room migration compatibility and persisted recording integrity. Downgrade is not assumed safe; document when a clean install is required.
- Ghif compatibility is the explicit matrix of Android app version, profile schema/revision, capability schema/revision and supported capability set. Unsupported combinations fail closed.
- Keep prior published artifacts immutable. A defective release is superseded by a new version; never replace bytes under an existing version/tag. Document revocation/withdrawal and known affected versions.
- State support/deprecation windows in each release note. Do not silently remove public SDK APIs or change app identity.

## 8. Required validation cases

Release tooling and tests must cover:
- valid versions and release identities;
- duplicate/reused versions, moved tags and tags not reachable from main;
- version/tag/manifest mismatch;
- missing, extra, malformed or wrong-variant artifacts;
- checksum and provenance tampering;
- stale or mismatched Android/Ghif SHAs;
- Ghif profile-only and Android-source-only identity changes;
- unknown profile/capability schema and unsupported capability activation;
- SDK ABI/API drift, Core/Shizuku dependency leakage and external-consumer failure;
- app versionCode regression/reuse, wrong package identity and signing-certificate discontinuity;
- retry/idempotency and attempted overwrite of an existing release.

## 9. Explicit constraints

- No Maven registry (#272).
- No AI Studio or web-runtime migration (#326).
- No production signing/publication without owner-controlled credentials and approval (#38).
- No claim that emulator/CI evidence proves cellular two-way audio or universal device/carrier support.
- Keep Ghif identity, remote APIs and profile data out of the provider-neutral SDK.
- Preserve consent, privacy, fail-closed provider selection and local-first standalone behavior.

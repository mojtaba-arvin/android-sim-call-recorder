# Ghif white-label Android integration decision

- Status: Accepted by product direction; implementation is tracked by [#242](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/242) and [#243](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/243).
- Scope: reusable Android app packaging and optional Ghif client integration.
- Owners: Android repository owns the host app, SDK and adapters; Ghif owns server APIs and product data.

## Context

## Canonical brand profile

Ghif publishes the authoritative cross-platform build profile as [ghif.brand-profile/v1](https://github.com/mojtaba-arvin/ghif/blob/main/docs/white-label/README.md), with its [JSON Schema](https://github.com/mojtaba-arvin/ghif/blob/main/docs/white-label/brand-profile.schema.json). Ghif owns approved display name, platform identifiers, palette, asset digests and public runtime configuration. This repository owns Gradle validation and Android packaging. Map the profile fields to the Gradle properties documented in [BUILDING.md](../BUILDING.md); do not duplicate or invent production values.

The repository provides a standalone Android host app and modular recording SDK. Ghif needs a branded Android application with its own package identity, assets and backend integration. A source fork or per-release edits to shared Android code would couple the projects and make upstream maintenance costly.

## Decision

### Product and module ownership

- The Android repository remains the source of truth for the app shell, capture SDK, provider modules, local recording lifecycle and Android-specific privacy controls.
- Ghif owns accounts, OTP delivery and verification, sessions, device registry, server-side recording metadata, event ingestion, KPI aggregation and notification orchestration.
- The host app is the integration boundary. Ghif-specific HTTP clients and UI must not enter `:callrecorder-sdk`, capture provider modules or SDK public API.
- Remote Vault remains a separate, optional, independently versioned contract for remote recording backup/restore. It is not the identity or analytics API.

### White-label build contract

- Provide explicit `standalone` and `ghif` app variants from the same source revision.
- Keep the existing standalone `applicationId`, label, icon, resources and behavior unchanged.
- Give Ghif its own `applicationId`, app label, launcher/adaptive icons, colors and product metadata through Gradle flavors, source sets, manifest placeholders and generated resource values as appropriate.
- Keep the Kotlin `namespace` and package names stable unless a concrete build-system constraint proves otherwise.
- Brand assets are deterministic build inputs in reviewed source/resource locations; do not encode binary assets in Gradle properties.
- Runtime build configuration may contain public API base URLs and public client identifiers only. No OTP verifier secret, backend credential, signing key or private token may be embedded in an APK.
- Signing and distribution credentials remain outside source control and are supplied by the release owner.

### Optional integration ports

The app integration layer may expose independent adapters for:
1. OTP/session authentication and logout/revocation.
2. Device registration, listing and revocation.
3. Privacy-minimized product telemetry.
4. Push-token registration and notification preferences.
5. Optional Remote Vault backup/restore.

Each integration is independently configurable and fail-safe. Standalone recording, consent, local storage, playback, export and deletion must work without a Ghif account, network or push permission. Network or telemetry failure must never block capture or media finalization.

### Identity and privacy constraints

- Use Keystore-backed credential storage and the Ghif documented session contract.
- Use an app-installation identifier with explicit lifecycle and server-side ownership; do not require IMEI, serial number, ICCID, phone number or advertising ID as a device key.
- Never send phone numbers, contacts, call content, audio bytes, transcripts, raw filenames, signed media URLs or credentials as analytics properties.
- Telemetry is consent-aware, allowlisted, bounded and retryable; it must not be a prerequisite for recording.
- Remote Vault credentials/configuration remain separate from Ghif account/session credentials.

## Alternatives considered

- **Fork the Android repository:** rejected because it duplicates shared capture code and makes upstream security/bug fixes harder to adopt.
- **Put Ghif networking in the recording SDK:** rejected because it contaminates the provider-neutral reusable SDK and makes standalone consumers depend on product backend concerns.
- **Only rename the app at build time:** insufficient because package identity, icons, runtime endpoints, account/device lifecycle and telemetry need explicit contracts.
- **Make all remote services mandatory:** rejected because it breaks the local-first standalone product and makes transient backend failures affect recording.

## Consequences

- One Android source tree can produce separately identified standalone and Ghif artifacts.
- Ghif can own brand assets and release configuration without maintaining a source fork.
- The integration surface must be versioned and contract-tested against Ghif; adapter implementation is not implied by branding configuration alone.
- Android CI must validate both build variants and preserve core-only/optional-provider consumer isolation.
- Store publication, private signing and physical-device capture acceptance remain separate owner-operated evidence gates.

## Validation

- Build standalone and Ghif variants from the same commit and assert their distinct application IDs and expected resources.
- Run unit tests, lint, emulator/API compatibility lanes and both SDK AAR consumer smoke paths.
- Test adapters against deterministic fakes for expiry, logout, duplicate device registration, offline operation, denied push permission and telemetry failure.
- Keep mock evidence distinct from live Ghif, physical-device, carrier and store evidence.

## Revisit conditions

Revisit only if Android Gradle variant matching or a platform constraint makes the selected build contract infeasible, the Ghif API contract changes materially, or a new privacy/security requirement changes the data boundary.
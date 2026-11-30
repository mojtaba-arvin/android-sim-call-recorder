# Production APK signing and distribution gate

**Owner configuration required.**

**Status:** the manual internal signed-APK workflow is implemented. It is not activated or release-ready until the protected GitHub Environment, signing secrets, certificate fingerprint, and physical-device acceptance gate are configured and evidenced.

## Canonical GitHub Environment and inputs

The workflow uses the GitHub Actions Environment **`android-production-signing`**. Configure it with:

- Deployment restriction to **`main` only** (either protected branches where `main` is protected, or a custom deployment policy containing exactly `main`).
- Do not require an independent Environment reviewer. This repository is operated by a single maintainer; each signing attempt must be explicitly initiated by the owner through `workflow_dispatch` with `confirm_signing=true`. The Environment remains restricted to `main`.

Configure these Environment secrets:

| Name | Purpose |
| --- | --- |
| `ANDROID_RELEASE_KEYSTORE_BASE64` | Base64-encoded production keystore bytes |
| `ANDROID_RELEASE_STORE_PASSWORD` | Keystore password |
| `ANDROID_RELEASE_KEY_ALIAS` | Signing key alias |
| `ANDROID_RELEASE_KEY_PASSWORD` | Private-key password |

Configure this Environment variable (not a secret):

| Name | Purpose |
| --- | --- |
| `ANDROID_RELEASE_CERT_SHA256` | Independently verified SHA-256 fingerprint of the expected signing certificate |

The workflow maps those values to Gradle's `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`, and `EXPECTED_SIGNING_CERT_SHA256`. The keystore path is a temporary runner-local path, not a secret.

Never put key material in repository files, committed Gradle properties, workflow literals, caches, artifacts, issue comments, or logs. Do not send secret values through chat or GitHub issues.

## Internal signing workflow

The manual workflow `.github/workflows/production-signed-apk.yml` is deliberately separate from public release publication:

1. It runs only for `workflow_dispatch` on `main` with `confirm_signing=true`.
2. A preflight job checks the **latest** `Android CI / Required checks` result for the exact dispatch SHA. Missing, queued, in-progress, cancelled, failed, or stale results fail closed.
3. The preflight also verifies that `android-production-signing` exists and restricts deployment to protected branches or a custom policy containing only `main`. The explicit owner-triggered `confirm_signing=true` dispatch is the approval gate; no independent Environment reviewer is required.
4. Only after preflight succeeds does the signing job enter the main-restricted Environment and receive its secrets. No separate reviewer pause is expected.
5. The signing job checks out the exact validated `github.sha`, decodes the keystore into a unique `$RUNNER_TEMP` file with mode `0600`, and builds `:app:assembleRelease`.
6. `scripts/verify-apk-signature.sh` requires valid APK Signature Scheme v2 and v3 signatures and an exact match to `ANDROID_RELEASE_CERT_SHA256`.
7. The workflow generates a SHA-256 checksum and uploads only the verified signed APK plus checksum as a seven-day internal Actions artifact. It does not create a tag, GitHub Release, or public download.

The preflight job has only `contents: read`, `checks: read`, and `deployments: read`. The signing job has only `contents: read`; it has no release or contents-write permission. The workflow does not expose signing secrets to the preflight job.

## Fail-closed conditions

The workflow must stop if:

- The exact dispatch SHA lacks a successful latest `Android CI / Required checks` result.
- The signing Environment is absent or is not restricted to main/protected branches.
- Any signing secret or the expected certificate fingerprint is missing.
- Keystore decoding, key alias lookup, signing, or signature verification fails.
- The observed certificate fingerprint differs from the independently approved fingerprint.

Never silently fall back to a debug key, generate a production key in CI, skip certificate comparison, or upload an unsigned APK.

## Public distribution boundary

The internal artifact workflow is not a public beta or release. **Do not distribute an app APK** until Issue #3 has accepted physical-device evidence for the exact device/build/carrier/SIM/route/backend combinations and the owner has explicitly approved distribution. The SDK AAR release path remains separate and retains its own manual approval boundary.

## Owner activation checklist

- [ ] Create/configure `android-production-signing` with a main-only deployment policy; do not require an independent reviewer. Each signing attempt must be explicitly owner-triggered with `confirm_signing=true`.
- [ ] Generate and back up the production key outside CI using the approved key-custody process.
- [ ] Independently verify the certificate SHA-256 fingerprint.
- [ ] Configure the four Environment secrets and `ANDROID_RELEASE_CERT_SHA256` Environment variable.
- [ ] Verify Environment protection and secret names without exposing secret values.
- [ ] After the required CI check is green on the exact main SHA, manually dispatch the workflow with `confirm_signing=true`.
- [ ] Inspect the signed artifact and checksum; do not publish or distribute without the separate physical-device and owner approval gates.

No signing secret, keystore, Environment protection, or fingerprint is claimed as configured by this repository change. No signed APK was built, downloaded, tagged, published, or distributed during this work.

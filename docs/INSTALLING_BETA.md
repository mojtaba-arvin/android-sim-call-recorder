# Beta installation status

**Public Debug/Test prerelease available:** [SIM Call Recorder 0.1.0-beta.4 (versionCode 6)](https://github.com/mojtaba-arvin/android-sim-call-recorder/releases/tag/app-debug-v0.1.0-beta.4-code.6).

- Release tag: `app-debug-v0.1.0-beta.4-code.6` (immutable; source commit `9cd680e3bfd71de09c70b60523bd69e6a319b6af`).
- APK asset: `app-standalone-debug.apk`; variant `standaloneDebug`; application ID `com.mojtaba.simcallrecorder`; minSdk 24.
- Release assets: APK, `provenance.json`, `release-manifest.json`, `RELEASE-NOTES.md`, and `SHA256SUMS.txt`.
- The APK is signed with the Android debug certificate. It is a public test prerelease, not production-signed, not Play Store-ready, and not suitable for production distribution.
- The exact packaged APK passed the repository's Emulator API 24 install/launch smoke test. This does not establish physical-device cellular uplink/downlink intelligibility or universal OEM/carrier compatibility.

Download all five assets from the Release page. Verify the four payload files against the included checksum list before installation:

```bash
# Linux
sha256sum --check SHA256SUMS.txt
# macOS
shasum -a 256 -c SHA256SUMS.txt
# Install after all checksum entries pass
adb install -r app-standalone-debug.apk
```

Physical-device call-audio acceptance and production APK signing remain separate workstreams; neither is claimed by this Debug/Test release.

For internal development only, build a debug APK locally:

```bash
./gradlew --no-daemon :app:assembleStandaloneDebug
```

The output is `app/build/outputs/apk/standalone/debug/app-standalone-debug.apk`. Install it with:

```bash
adb install -r app/build/outputs/apk/standalone/debug/app-standalone-debug.apk
```

This local debug build is for development and controlled testing only. It is not the immutable public Release artifact, does not establish device compatibility, and must not be redistributed as a production release. CI APK artifacts are ephemeral test outputs and are distinct from the published beta.4 Release.

## Download an ephemeral CI candidate (internal verification)

After a successful push to `main`, open the repository's **Actions** tab, select the successful **Android CI** run for the current main commit, and download the artifact named `standalone-debug-apk-<commit-sha>-attempt-<run-attempt>`. The ZIP contains:

- `app-standalone-debug.apk` — the standalone debug build;
- `provenance.json` — repository, exact source commit, workflow run/attempt, build time, variant, application ID, version and APK SHA-256;
- `SHA256SUMS.txt` — checksum for the APK.

Verify the checksum before installation:

```bash
unzip standalone-debug-apk-<commit-sha>-attempt-<run-attempt>.zip -d standalone-debug-apk
cd standalone-debug-apk
# Linux
sha256sum --check SHA256SUMS.txt
# macOS
shasum -a 256 -c SHA256SUMS.txt
adb install -r app-standalone-debug.apk
```

The CI artifact is retained for 30 days and is available according to the repository's GitHub Actions artifact access permissions. It is generated only after the complete main-branch Android CI workflow succeeds. Pull-request builds do not publish tester artifacts. This ephemeral CI artifact is debug-signed and is not a production release; use the immutable beta.4 GitHub Release above for the public Debug/Test prerelease. Neither artifact proves physical-device cellular call-audio compatibility.

The app and SDK currently declare `minSdk 24` (Android 7.0) as an experimental software-installation floor. Shizuku `VOICE_CALL` selection is separately gated to API 26+ and requires an already-running, authorized UserService; Wireless Debugging startup is available on Android 11+, while Android 8–10 require root or computer-based ADB setup. The API 24 floor is not yet a full compatibility sign-off. Shizuku capture remains device/OEM/carrier dependent and is not a universal two-way recording guarantee. Speakerphone + MIC is acoustic capture and requires speakerphone; remote-party audibility is not guaranteed.

## Shizuku setup for internal testing

1. Install and start Shizuku separately.
2. On Android 11+, use Wireless debugging; on Android 10 and below, start it with a computer and USB ADB unless rooted.
3. Open SIM Call Recorder and select **Connect / authorize Shizuku**.
4. Approve the Shizuku request.
5. Arm automatic recording only after confirming authorization and all required participant consent.

## Validate a real call

Make a short test call with the other participant informed. Speak distinct phrases from both sides, stop the recording, and play it back. Confirm both phrases are audible before treating that exact device/firmware/carrier/route/backend combination as compatible. Emulator and Robolectric tests cannot validate cellular audio routing.

Follow the [physical-device acceptance protocol](PHYSICAL_DEVICE_ACCEPTANCE.md) for the required incoming/outgoing call count and independent Near-end/Far-end scoring.

For integration through the public `SimCallRecorderSdk` facade, see [SDK integration](SDK_INTEGRATION.md).

## Install, upgrade and downgrade behavior

The standalone internal candidate keeps one application ID and one debug-signing certificate. Candidate `versionCode` values must increase monotonically.

- A fresh install installs the lower candidate version.
- `adb install -r` with the higher `versionCode` performs an in-place upgrade and must preserve app-private data.
- A normal `adb install -r` attempt with a lower `versionCode` must be rejected by Package Manager with `INSTALL_FAILED_VERSION_DOWNGRADE`; the higher version and its app data must remain installed. The test does not use `adb install -d` to bypass this protection.
- Uninstalling and then installing the lower candidate is accepted, but app-private data is reset.

The Android CI matrix exercises these transitions on emulator API 24, 26 and 35. The preflight `upgrade-test-manifest.json` records the exact source commit, package identity, both APK version codes/names, APK SHA-256 digests and signing-certificate digest. Each per-API `compose-instrumented-test-reports-api-<api>` artifact includes `upgrade-test-result.json`, which records the same source commit, the emulator API level, each transition result and the APK digests; `SHA256SUMS.txt` covers the result manifest. These per-API evidence artifacts are retained for 7 days.

This is emulator evidence for Package Manager and app-data lifecycle behavior only. It is not physical-device acceptance or cellular audio compatibility evidence, and it does not replace the exact-source public debug release workflow.

## Public standalone debug/test release channel

The current public release is [`app-debug-v0.1.0-beta.4-code.6`](https://github.com/mojtaba-arvin/android-sim-call-recorder/releases/tag/app-debug-v0.1.0-beta.4-code.6). Download `app-standalone-debug.apk`, `provenance.json`, `release-manifest.json`, `RELEASE-NOTES.md`, and `SHA256SUMS.txt` from that page. The checksum list covers the four payload files; after downloading all five assets, verify them with `sha256sum --check SHA256SUMS.txt` on Linux or `shasum -a 256 -c SHA256SUMS.txt` on macOS before installing. The manifest records versionCode 6, minSdk 24 and the `standaloneDebug` variant. The release is debug-signed and not for production.

The standalone tester channel uses `app-debug-v<semver>-code.<versionCode>` tags. The `versionCode` must increase monotonically across public debug release tags and remains independent of the SDK SemVer and Ghif APK sequence.

The owner-triggered **Build standalone Android debug candidate** workflow validates an existing immutable tag reachable from `main`, the exact source SHA, package identity, dedicated `app-debug/VERSION` and `app-debug/VERSION_CODE`, dedicated `app-debug/CHANGELOG.md`, common release manifest and SHA-256 checksums. The verified workflow artifact is then eligible for an explicit Gateway publication action. A public debug/test Release must say DEBUG / TEST — NOT FOR PRODUCTION and disclose the debug signing certificate. It is not production-signed or Play Store-ready and makes no physical cellular/two-way compatibility claim. Production APK publication remains a separate owner-controlled path requiring the protected signing Environment, certificate verification and its own approval gates.

A public debug release tag must point to a commit in protected `main` history. Its `versionCode` must be greater than the internal baseline `2` and strictly increase across public debug release tags, allowing upgrades within the standalone app channel without conflating the app stream with SDK or Ghif versions.

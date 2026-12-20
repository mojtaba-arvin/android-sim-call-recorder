# Beta installation status

**No public beta APK is currently available.** The project has not published a GitHub Release. Physical-device call-audio acceptance, independent review, and production APK signing are still incomplete.

For internal development only, build a debug APK locally:

```bash
./gradlew --no-daemon :app:assembleStandaloneDebug
```

The output is `app/build/outputs/apk/standalone/debug/app-standalone-debug.apk`. Install it with:

```bash
adb install -r app/build/outputs/apk/standalone/debug/app-standalone-debug.apk
```

This debug build is for development and controlled testing only. It is not a signed public beta, does not establish device compatibility, and must not be redistributed as a production release. CI APK artifacts are likewise test outputs, not published releases.

## Download the latest eligible debug tester artifact

After a successful push to `main`, open the repository's **Actions** tab, select the successful **Android CI** run for the current main commit, and download the artifact named `standalone-debug-apk-<commit-sha>-attempt-<run-attempt>`. The ZIP contains:

- `app-standalone-debug.apk` — the standalone debug build;
- `provenance.json` — repository, exact source commit, workflow run/attempt, build time, variant, application ID, version and APK SHA-256;
- `SHA256SUMS.txt` — checksum for the APK.

Verify the checksum before installation:

```bash
unzip standalone-debug-apk-<commit-sha>-attempt-<run-attempt>.zip -d standalone-debug-apk
cd standalone-debug-apk
sha256sum --check SHA256SUMS.txt
adb install -r app-standalone-debug.apk
```

The artifact is retained for 30 days and is available according to the repository's GitHub Actions artifact access permissions. It is generated only after the complete main-branch Android CI workflow succeeds. Pull-request builds do not publish tester artifacts. The APK is debug-signed, is not a production or public beta release, and must not be used to claim cellular call-audio compatibility.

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

## Versioned debug/test candidates

The standalone app keeps its independent `app-debug-v<semver>-code.<versionCode>` candidate namespace. The versionCode must increase across candidate tags and remains independent of the SDK SemVer and Ghif APK sequence.

The owner-triggered **Build standalone Android debug candidate** workflow validates an existing immutable tag, exact protected-main ancestry, package identity, version metadata, source SHA, common release manifest and SHA-256 checksums. It uploads a short-lived Actions artifact (7-day retention) for controlled internal inspection. It does **not** create a tag, GitHub Release, public download or durable distribution channel.

The APK is debug-signed, is not production-signed, is not Play Store-ready and must not be used to claim cellular call-audio compatibility. A debug-signed APK must never be attached to a public release. Public APK distribution remains a separate owner-controlled path requiring production signing, artifact inspection and the physical-device/owner gates in [Production APK signing](PRODUCTION_APK_SIGNING.md) and [physical-device acceptance](PHYSICAL_DEVICE_ACCEPTANCE.md).

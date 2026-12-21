# Standalone Android Debug/Test Changelog

## [0.1.0-beta.4] - 2026-12-21

### Added
- Publish the standalone debug/test APK through the Gateway-controlled immutable tag-push release pipeline.
- Include the dedicated versionCode, source provenance, release manifest and SHA-256 checksums in the public prerelease.

### Notes
- Signed with the Android debug certificate; this is not a production signature and is not Play Store-ready.
- This release makes no claim of cellular uplink/downlink or universal device/carrier compatibility.

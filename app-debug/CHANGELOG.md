# Standalone Android Debug/Test Changelog

## [0.1.0-beta.3] - 2026-12-21

### Added
- Establish a public, explicitly labelled standalone debug/test release channel, separate from production distribution.
- Publish the standalone debug APK with its own immutable versionCode, source provenance, release manifest and SHA-256 checksums.

### Notes
- Signed with the Android debug certificate; this is not a production signature and is not Play Store-ready.
- A public debug release does not claim cellular uplink/downlink or universal device/carrier compatibility.

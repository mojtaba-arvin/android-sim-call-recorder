# Standalone Android Debug/Test Changelog

## [0.1.0-beta.4] - 2026-12-23

### Added
- Replace the standalone debug home with a minimal Recordings screen and one Automatic recording switch.
- Show a clear recording state, then list local recordings newest first.
- Add direct Play and confirmed Delete actions for each completed recording.
- Move Diagnostics, Settings and Imported audio under the secondary More menu.

### Notes
- Existing permission and participant-consent requirements remain mandatory; Shizuku authorization and capture integrity checks are unchanged.
- Signed with the Android debug certificate; this is not a production signature and is not Play Store-ready.
- Emulator/UI tests do not establish physical-device cellular two-way audio intelligibility or universal OEM/carrier compatibility.

## [0.1.0-beta.3] - 2026-12-21

### Added
- Establish a public, explicitly labelled standalone debug/test release channel, separate from production distribution.
- Publish the standalone debug APK with its own immutable versionCode, source provenance, release manifest and SHA-256 checksums.

### Notes
- Signed with the Android debug certificate; this is not a production signature and is not Play Store-ready.
- A public debug release does not claim cellular uplink/downlink or universal device/carrier compatibility.

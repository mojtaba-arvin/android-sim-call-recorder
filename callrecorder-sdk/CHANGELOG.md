# Call Recorder SDK Changelog

The immutable `sdk-v...` Git tag is the authoritative SDK version identity. `callrecorder-sdk/VERSION` is a mirrored marker used for exact-tag release verification and must match the tag's SemVer.

## [0.1.0-beta.1] - 2026-12-22

### Added
- Provider-neutral Core AAR for integrating the Call Recorder SDK without depending on the standalone application.
- Separately packaged optional Shizuku AAR with an explicit dependency on the matching Core AAR.
- Versioned SDK artifact metadata, release manifest, SHA-256 checksums, and source/workflow provenance.
- Independent external consumer verification for Core-only and Core-plus-Shizuku integration.

### Changed
- The SDK public facade and API/ABI checks define the supported consumer boundary; implementation and app-domain internals remain outside that boundary.

### Known limitations
- This is a pre-release; the public API and behavior may change before the first stable 1.0.0 release.
- No Maven registry or Maven coordinates are published; distribution is through GitHub Release AAR assets.
- CI and emulator evidence do not establish physical-device two-way cellular call-audio compatibility.

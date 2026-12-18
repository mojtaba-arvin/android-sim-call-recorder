# Host application integration test matrix

The machine-readable traceability source is [`config/host-integration-test-matrix.json`](../config/host-integration-test-matrix.json). CI checks that every claimed test symbol exists in the exact repository tree.

## Coverage summary

| Contract | Evidence layer | Status |
|---|---|---|
| Production Hilt SDK entry point | Android instrumentation | Covered |
| Permission purpose and revocation | Robolectric + instrumentation | Covered |
| Foreground service ownership, Activity recreation and service-destroy finalization | Android instrumentation | Covered |
| Duplicate start/stop and teardown races | Unit tests | Covered |
| Shizuku binder death and cleanup | Optional-module unit tests | Covered |
| Explicit acoustic fallback and reason labeling | Selector unit tests + instrumentation | Covered |
| WAV/Room integrity and storage policy | Robolectric | Covered |
| Process-death recovery | Robolectric + emulator shell crash harness | Covered |
| Playback/export/import/delete | Compose instrumentation + JVM tests | Covered |
| Standalone offline/dependency boundary | Build/dependency contract tests | Covered |
| Background-restricted foreground-service start denial | API 31+ emulator shell harness | Covered |
| Notification permission denial during automatic-monitoring start | API 33+ emulator shell harness | Covered |

## Interpretation

- A passing instrumentation test validates the Android framework behavior exercised on the listed emulator API, not physical cellular audio.
- The OFFHOOK events in lifecycle tests are synthetic and captured PCM is from the emulator microphone.
- Shizuku binder-death tests use a deterministic fake/transport boundary; they do not prove every OEM/Shizuku server combination.
- The debug emulator shell harness explicitly exercises notification-permission denial on API 33+ and background foreground-service denial on API 31+. CI's API 35 lane covers both gates; API 24/26 lanes skip them by platform condition.
- Physical handset/modem/OEM two-sided call-audio validation remains a separate hardware acceptance activity, not a software CI requirement.

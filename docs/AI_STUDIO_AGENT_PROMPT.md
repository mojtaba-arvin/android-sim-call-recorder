# AI Studio prompts — existing Android repository

## Compatibility gate — use before any import

```text
This repository is an existing native Android multi-module Gradle project, not a web app.

Do not use the generic GitHub-import workflow if it invokes github_import_rewrite, converts the project to React/Vite, removes Gradle files, or replaces the module graph. Do not edit or sync anything to GitHub.

Only proceed if this workspace is explicitly in native Android Build mode and can preserve the existing root settings.gradle.kts, Gradle Wrapper, :app, :callrecorder-sdk, :callrecorder-sdk-shizuku and both sdk-consumer-smoke modules without rewriting them.

If the product only offers new-app generation or generic web GitHub import, stop and report that this existing repository is not supported by this import path. Do not scaffold a substitute app.
```

## Prompt 1 — read-only native launch (only after compatibility gate passes)

```text
You are in a verified native Android workspace containing the unchanged canonical repository mojtaba-arvin/android-sim-call-recorder.

First task: build and launch the real existing :app so the owner can inspect it. Do not redesign or edit files.

1. Verify the root settings.gradle.kts, Gradle Wrapper, app/build.gradle.kts and complete module graph are present and unchanged.
2. Sync the root Gradle project and build :app:assembleDebug.
3. Install and launch the actual :app debug package in the Android emulator.
4. If successful, capture screenshots of the real app and stop. Report the exact Gradle task, package/application label, emulator/API details and limitations.
5. If any module is rewritten, omitted, or cannot be built, stop and report the first actionable error. Do not make speculative compatibility edits.

No source edits, Gradle/toolchain/dependency/manifest/permission/signing changes, backend/Firebase additions, recordings, or GitHub sync/push. Do not fabricate SIM, Shizuku, recording or call-audio capability.
```

## Prompt 2 — visual audit only

```text
The owner has inspected the unchanged real app. Audit the running app without editing files. Capture actual emulator screenshots for Recordings, Imported audio, Player, Settings and Diagnostics where reachable. Report concrete layout, hierarchy, spacing, typography, contrast, navigation, accessibility and empty/loading/error-state findings. Separate emulator limitations from product defects. Return a prioritized proposal and wait for owner approval.
```

## Prompt 3 — owner-approved UI-only change

```text
Implement only the visual change explicitly approved by the owner. Prefer app/src/main/java/com/mojtaba/simcallrecorder/ui/** and app/src/main/res/**. MainActivity.kt includes permission, SDK, lifecycle, import/export and capture orchestration; do not refactor that behavior for convenience.

Preserve standalone identity, SDK/provider contracts, Shizuku isolation, recording consent/disclosure, foreground notification, local-only storage and privacy boundaries. No backend, Firebase, OTP, sessions, telemetry, push or Remote Vault. Do not change Gradle/toolchain/dependencies/manifests/permissions/signing unless a separate issue explicitly approves it.

Add focused UI tests, show the full diff, use a compliant issue-linked branch and PR, and require exact-head CI. Never push directly to main.
```

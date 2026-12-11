# AI Studio agent prompts — canonical Android app

Use these prompts in order. The first prompt is intentionally read-only: the owner wants to see the real current app before asking for design changes.

## Prompt 1 — import, build, launch, and stop

```text
You are working in the canonical repository mojtaba-arvin/android-sim-call-recorder. This is the real multi-module Android product, not a sample project.

FIRST TASK: make the existing Android app launch in the AI Studio emulator so the owner can inspect it. Do not redesign or edit source files yet.

1. Inspect the repository root, settings.gradle.kts, Gradle Wrapper, app/build.gradle.kts, and module graph.
2. Identify the existing :app application module and its debug variant. Preserve the root multi-module build.
3. Sync Gradle and build :app:assembleDebug (or the exact equivalent supported by this environment).
4. Install and launch the existing :app debug app in the Android emulator.
5. If it launches, stop. Show the actual current UI and capture screenshots of the initial screen and the available navigation/screens. Report the exact build task, result, application ID/label, emulator/API if available, and any runtime limitations.
6. If it fails, stop at the first actionable failure and report the exact error, module/task and dependency/plugin involved. Do not make speculative edits.

STRICT RULES:
- No file edits in this first task.
- Do not create another app/module/repository or copy UI into a mock project.
- Do not change settings.gradle.kts, Gradle/AGP/Kotlin versions, dependencies, manifests, application ID, namespace, CI, or signing.
- Do not add Firebase, Authentication, Firestore, Firebase AI Logic, a backend, OTP, sessions, device registry, telemetry, push, or Remote Vault.
- Do not start a recording, request call permissions, access call content, or claim emulator support for real call audio.
- Treat missing SIM hardware, Shizuku service, permissions, and recordings as unavailable states; never fabricate successful device capability.
- Do not push or sync any changes to GitHub or main.

Read docs/AI_STUDIO.md before proceeding. The owner wants to inspect the existing app first; do not continue to visual redesign until explicitly asked.
```

## Prompt 2 — visual audit only

```text
The owner has now seen the existing app. Do a visual audit of the actual running application, not a redesign. Capture emulator screenshots for Recordings, Imported audio, Player, Settings and Diagnostics where reachable. List concrete issues in visual hierarchy, spacing, typography, contrast, navigation, accessibility and empty/loading/error states. Distinguish UI defects from emulator/device capability limitations. Do not edit files yet; return a prioritized, evidence-linked proposal for the owner to approve.
```

## Prompt 3 — implement an owner-approved UI change

```text
Implement only the visual change the owner explicitly approved. Read docs/AI_STUDIO.md and keep the diff focused. Prefer app/src/main/java/com/mojtaba/simcallrecorder/ui/** and app/src/main/res/**. MainActivity.kt contains permission, SDK, lifecycle, import/export and capture orchestration; do not refactor that logic for convenience.

Preserve standalone identity, app behavior, public SDK contracts, Shizuku isolation, recording consent/disclosure, foreground notification, local-only storage and privacy boundaries. Do not add a backend, Firebase, OTP, sessions, telemetry, push, or Remote Vault. Do not change Gradle/toolchain/dependencies/manifests/permissions/signing unless a separate issue explicitly approves it.

Add or update focused UI tests. Show the complete diff and explain why each changed file is UI-only. Do not push to main. Use a compliant issue-linked branch and PR, then require the repository's normal exact-head CI checks before merge.
```

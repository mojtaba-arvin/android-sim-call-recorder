# Google AI Studio workflow

**Purpose:** import this canonical repository into Google AI Studio, build and launch the real Android application in the browser emulator, inspect its current UI, and only then make narrowly scoped visual changes.

**Reviewed:** 2026-12-11. AI Studio capabilities change quickly; recheck the linked official documentation before changing the workflow.

## Source of truth

Use this repository: `mojtaba-arvin/android-sim-call-recorder`.

- Default branch: `main`.
- Android application entry point: `:app`.
- Gradle root: repository root (`settings.gradle.kts`).
- This is the real multi-module product, not a visual mock:
  - `:app` — Compose application, host-app UI, permissions, playback, diagnostics and app integration.
  - `:callrecorder-sdk` — reusable, provider-neutral recording engine and public SDK.
  - `:callrecorder-sdk-shizuku` — optional privileged Shizuku provider.
  - `:sdk-consumer-smoke` and `:sdk-consumer-smoke-shizuku` — independent consumer compile checks.
- The checked-in Wrapper, version catalog, CI and module graph remain authoritative. Do not replace them with a simplified one-module project.

Google documents native Android Build mode using Kotlin/Jetpack Compose, a browser-based emulator, multi-file agent edits, GitHub import, and two-way GitHub sync. The Android CLI integration announced in November 2026 is intended to improve Gradle project setup and support more complex Android projects. None of this is a guarantee that every Gradle plugin or dependency in this repository is supported by every AI Studio account or rollout.

Official references:
- [AI Studio Build mode](https://ai.google.dev/gemini-api/docs/aistudio-build-mode)
- [Build full-stack Android apps with Gemini in AI Studio (17 Nov 2026)](https://developers.googleblog.com/en/build-full-stack-android-apps-with-gemini-in-google-ai-studio/)

## Import and first launch — do not edit yet

1. Open [Google AI Studio Build](https://aistudio.google.com/apps).
2. Select the native Android build experience/platform.
3. Choose **Add files (+) → Import from GitHub** and select `mojtaba-arvin/android-sim-call-recorder`.
4. Import the canonical repository's default branch (`main`). Do not change the repository default branch to expose a task branch.
5. Give AI Studio the **First-launch prompt** in [AI_STUDIO_AGENT_PROMPT.md](AI_STUDIO_AGENT_PROMPT.md).
6. Ask it to sync Gradle, build `:app:assembleDebug`, install/launch the existing app in its emulator, and stop before editing source files.
7. Inspect the actual current app screens and capture emulator screenshots. If the build or launch fails, collect the first actionable error and stop; do not make speculative toolchain or architecture changes.

The documented GitHub import flow does not promise arbitrary branch selection. GitHub two-way sync is documented, but branch-target behavior may vary by current UI/rollout. During the first import and visual review, do not push or sync generated edits to `main`. Before any write-back, confirm the selected target branch in the UI and use a compliant task branch plus PR. If a safe branch target cannot be selected, keep the AI Studio session read-only for this phase and export/review changes through the normal PR workflow rather than writing to the default branch.

## What AI Studio should work on

### Phase 0 — prove the real app launches

- Resolve and build the existing root Gradle project.
- Select the existing `:app` application module and its `debug` variant.
- Install and launch the app in the browser emulator.
- Report the exact Gradle task, build result, launched package/application label, emulator/API details if shown, startup exceptions, and screenshots.
- Do not edit source, Gradle files, manifests, dependencies, application ID, package namespace, or CI during this phase.

The existing project already defines `:app:assembleDebug` as a CI build target and runs Compose UI instrumentation on API 24, 26, and 35. This is the repository's baseline, not proof that AI Studio has successfully imported or launched it. The production `release` build is intentionally fail-closed on signing inputs; use `debug` only. Never request, generate, or embed production signing material.

### Phase 1 — visual inspection with the owner

Inspect the app as it exists before proposing changes:

- Recordings: empty state, list layout, search/filter/sort controls.
- Imported audio: local import/library state and empty state.
- Player: playback UI and unavailable/empty states.
- Settings: capture strategy, permissions, Shizuku state, storage settings.
- Diagnostics: SIM slots, call-state, audio routes, and Shizuku status.

Some screens or controls may depend on Android permissions, telephony/SIM hardware, an installed Shizuku service, or real recordings. In the emulator these may be unavailable. Show accurate unavailable/empty states; do not invent successful device capability, real call records, or capture results. Do not trigger recording during visual review.

Provide screenshots and a concise visual audit (layout, hierarchy, contrast, typography, spacing, navigation, accessibility, loading/empty/error states). Wait for the owner to choose the changes before implementing visual redesign.

### Phase 2 — bounded visual iteration

After the owner approves a visual change, prefer changes in:
- `app/src/main/java/com/mojtaba/simcallrecorder/ui/**`
- `app/src/main/res/**`
- narrowly scoped UI tests and debug-only preview fixtures, when necessary.

The current `MainActivity.kt` also coordinates permissions, SDK state, imports/exports, lifecycle and capture actions. Treat it as integration/business logic, not a free-form design file. Do not refactor it just to make AI Studio edits easier. Extract UI only with a focused issue, tests, and review of the affected behavior.

If deterministic sample content is needed for a screenshot, keep it debug-only, visibly identify it as demo data, avoid persisting it, and ensure it cannot invoke recording, telephony, Shizuku, export, or network operations. Prefer the actual empty state for the first review.

## Protected architecture and explicit non-goals

AI Studio is a UI implementation assistant here, not the owner of the product architecture.

Never:
- create a second repository, parallel application, or duplicate mock UI;
- replace the root multi-module Gradle project with a single-module projection;
- add Firebase, Firebase Authentication, Firestore, Firebase AI Logic, a new backend, or automatic cloud provisioning;
- add OTP, account/session, device-registry, telemetry, push, or Remote Vault implementations;
- modify `:callrecorder-sdk`, `:callrecorder-sdk-shizuku`, their public APIs, provider selection, capture lifecycle, or Shizuku privilege behavior for visual convenience;
- change recording consent, visible disclosure, foreground notification, app-private storage, privacy/data-minimization, or fail-closed capture behavior;
- add permissions, change the application ID/namespace, or change signing/release settings without a dedicated reviewed issue;
- claim emulator UI, mocked state, a generated WAV, or a successful build proves cellular call-audio capture or physical-device compatibility;
- push directly to `main`, bypass CI, weaken tests, or accept an unreviewed bulk sync.

### White-label boundary

Issue [#242](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/242) defines the planned `standalone` and `ghif` variants. Until that implementation is complete and verified:
- preserve the existing standalone package identity, label, icon, resources and behavior;
- do not create an AI-Studio-only Ghif identity or change production branding;
- keep Ghif-specific host adapters separate from the provider-neutral SDK and Shizuku provider;
- do not package secrets. Public configuration is not a credential.

## Failure handling and compatibility changes

If AI Studio cannot import, sync, build, install or launch the real project:

1. Report the exact failing stage and first actionable error, with the affected Gradle module/task and plugin/dependency version.
2. Distinguish an AI Studio environment limitation from a repository defect.
3. Compare against the existing Gradle Wrapper, JDK/Android SDK requirements and successful GitHub CI evidence.
4. Do not downgrade AGP/Kotlin/Gradle, remove modules, substitute dependencies, disable lint/tests, remove Shizuku, or rewrite `settings.gradle.kts` merely to make the preview start.
5. Propose the smallest reversible compatibility change and its regression checks in a separate PR. Preserve the normal developer/CI build path.

## Validation and evidence boundaries

A successful AI Studio session may establish:
- the repository imported;
- Gradle sync and `:app:assembleDebug` succeeded in that environment;
- the app installed and launched in that emulator;
- the visible UI at the recorded emulator/API configuration.

It does **not** establish:
- Shizuku availability or shell/root attribution on a physical device;
- telephony/SIM callback behavior on a real modem;
- microphone or two-way cellular audio capture;
- consent/legal compliance in a real call;
- production signing, release readiness, or Play Store eligibility.

For code changes, use the repository's normal PR, branch naming, review and exact-head CI process. The existing CI already covers app debug assembly and multiple Compose emulator API lanes; do not add a duplicate expensive emulator lane unless a concrete gap is demonstrated.

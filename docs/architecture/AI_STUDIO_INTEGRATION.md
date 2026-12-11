# ADR: Google AI Studio as an optional Android UI tool

- Status: **Provisional — native import of this existing repository is not yet verified**
- Date: 2026-12-11
- Scope: developer workflow only; no production runtime dependency

## Context

The repository is a native multi-module Android Gradle project. Its root project currently includes:

- `:app`
- `:callrecorder-sdk`
- `:callrecorder-sdk-shizuku`
- `:sdk-consumer-smoke`
- `:sdk-consumer-smoke-shizuku`

The production app uses Kotlin and Jetpack Compose. The current UI is not an independent library: `:app` owns Compose presentation, while `MainActivity` also coordinates permissions, consent, SDK and Shizuku state, import/export, lifecycle, and capture actions. The app depends on both SDK artifacts and Hilt. These facts make a speculative UI-only host or duplicated Compose implementation an architectural change, not a harmless preview scaffold.

## Current Google documentation (reviewed 2026-12-11)

1. [Google AI Studio Build mode documentation](https://ai.google.dev/gemini-api/docs/aistudio-build-mode) describes native Android app creation with Kotlin and Jetpack Compose, Android preview/emulator, multi-file editing, importing existing code from GitHub, and two-way GitHub sync.
2. [Google Developers — Build native Android apps in Google AI Studio (2026-05-19)](https://android-developers.googleblog.com/2026/05/build-android-apps-google-ai-studio.html) describes browser-based Android Emulator/ADB, ZIP handoff, and GitHub export.
3. [Android Developers — Android Studio project structure](https://developer.android.com/studio/projects) confirms that Android/Gradle projects can contain multiple modules and that modules can depend on one another.

The AI Studio documentation does **not** define a compatibility contract for importing an arbitrary existing multi-module Gradle repository: it does not specify whether all modules, plugins, version catalogs, build logic, variants, custom repositories, wrapper settings, and CI-only modules are preserved. It also does not say that multi-module projects are categorically unsupported. Therefore neither compatibility nor incompatibility can be inferred from the public docs alone.

## Repository-specific observed evidence

The owner's earlier import attempt entered a workspace whose active instruction was `github_import_rewrite`; that workspace was converted to React/Vite and its Android Gradle files disappeared from that workspace. A subsequent prompt correctly stopped when the native Gradle project and emulator were absent.

This establishes that the **specific generic/web import route used in that session was unsafe for this repository**. It does not establish that the native Android Build workflow, entered explicitly as Android, has the same behavior. The canonical GitHub repository was separately verified to retain its Gradle project and modules.

## Decision

1. Keep the existing multi-module Gradle project and production Compose UI as the only source of truth.
2. Treat AI Studio as an optional development tool. No AI Studio SDK, runtime service, secret, generated backend, or production dependency is permitted.
3. Do not merge Gradle modules, create a second repository, create a parallel single-module product, or duplicate the UI merely to satisfy an assumed limitation.
4. Do not extract a shared UI module or create a preview host yet. The current code has meaningful host orchestration in `MainActivity`; the real Compose UI is already under `app/src/main/java/com/mojtaba/simcallrecorder/ui`. Refactor only if a verified compatibility constraint and a concrete reuse boundary justify it.
5. Native Android Build mode and the previously used generic/web import route must be treated as distinct until proven otherwise. The previous React/Vite workspace must never be synced to GitHub.
6. If a safe native import is demonstrated, AI Studio may edit focused Compose UI files on a task branch; the canonical Gradle build, tests, privacy boundaries, and PR review remain authoritative.
7. If native import cannot preserve/build the real module graph, stop and capture evidence. Revisit architecture only then, comparing a source-sharing Gradle module/host approach against a file-level editing workflow. Any fallback must avoid long-lived duplicated UI and must be removable without affecting Production.

## Compatibility experiment — required before enabling sync

This experiment requires an authenticated AI Studio session; repository automation cannot prove the behavior of Google's hosted workspace.

1. Preserve the current source snapshot and use a non-default task branch if AI Studio exposes branch selection. Never use `main` as a write target.
2. Explicitly enter/select the native Android Build experience before attempting any import. Do not proceed if the workspace identifies itself as a web/React project or activates `github_import_rewrite`.
3. Before allowing edits or GitHub sync, verify that `settings.gradle.kts`, `gradlew`, the root build files, version catalog, all five modules, module build files, manifests, and Compose source paths are present.
4. Ask for a read-only Gradle sync/build of the real `:app:assembleDebug` target. Verify that the command uses the repository Wrapper and resolves the full module graph.
5. Verify the actual app package launches in the native Android emulator. A generated substitute, web preview, mock screen, or newly scaffolded app does not pass.
6. Compare the imported workspace file inventory with the source branch. Stop immediately on file deletion, project conversion, module omission, unexpected generated replacement, or a request to change production build/security boundaries.
7. Only after all checks pass, test a UI-only edit on the task branch and inspect the exact diff before any GitHub write. Never sync to the default branch.

If AI Studio cannot select a non-default branch or the import cannot be safely isolated from canonical history, do not connect it for write access. Report the exact limitation; do not rename the repository, change its default branch, or create a second repository as a workaround.

## Consequences

- Production builds and UI maintenance remain fully supported through the existing Gradle/Android Studio workflow even if AI Studio is never used.
- Removing AI Studio later requires no production code or build changes.
- A native import success would enable AI-assisted UI iteration without a second UI implementation.
- A failed experiment is a tool/workspace compatibility result, not a reason to weaken the product architecture.
- Screenshots and emulator results do not prove physical telephony, Shizuku, or two-way call-audio behavior.

## Evidence references

- [Issue #245 — safe AI Studio integration boundary](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/245)
- [Google AI Studio Build mode](https://ai.google.dev/gemini-api/docs/aistudio-build-mode)
- [Google native Android announcement](https://android-developers.googleblog.com/2026/05/build-android-apps-google-ai-studio.html)
- [Android project structure](https://developer.android.com/studio/projects)

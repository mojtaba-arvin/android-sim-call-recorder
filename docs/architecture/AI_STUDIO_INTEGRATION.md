# ADR: Google AI Studio as an optional Android UI tool

- Status: **Provisional — native Android GitHub Import of this five-module Gradle project is awaiting owner-session verification**
- Date: 2026-12-11
- Scope: developer workflow only; no production runtime dependency

## Context

The repository is a native multi-module Android Gradle project. Its root project includes:

- `:app`
- `:callrecorder-sdk`
- `:callrecorder-sdk-shizuku`
- `:sdk-consumer-smoke`
- `:sdk-consumer-smoke-shizuku`

The production app uses Kotlin and Jetpack Compose. The UI is owned by `:app`; `MainActivity` also coordinates permissions, consent, SDK/Shizuku state, import/export, lifecycle, and capture actions. It is not a standalone UI module.

## Google documentation and support evidence (reviewed 2026-12-11)

1. [Google AI Studio Build mode documentation](https://ai.google.dev/gemini-api/docs/aistudio-build-mode) describes importing existing code from GitHub and supports native Kotlin/Jetpack Compose Android projects. It also describes generic Build-mode GitHub sync.
2. [Google Developers — Build native Android apps in Google AI Studio (2026-05-19)](https://android-developers.googleblog.com/2026/05/build-android-apps-google-ai-studio.html) describes native Android Build mode, browser-based Android Emulator/ADB, and project handoff.
3. [Google AI Developers Forum — Android Build support response (2026-11-14)](https://discuss.ai.google.dev/t/skypulse-android-app-opens-but-build-mode-chat-fails-with-an-internal-error/200502) contains a Google support response explicitly stating: **"GitHub sync isn't supported for Android"** and recommending ZIP export. Treat this as dated Android-specific operational guidance, not a permanent API contract.
4. [Android Developers — Android Studio project structure](https://developer.android.com/studio/projects) documents multi-module Android/Gradle projects.

### Interpretation

The documentation supports two separate claims:

- **Initial GitHub Import:** Build mode documents importing existing code from GitHub, and AI Studio supports native Android projects. The docs do not specify whether GitHub Import can select and preserve an arbitrary existing multi-module Gradle project like this one. This remains an empirical compatibility question.
- **Ongoing GitHub Sync:** Generic Build-mode sync documentation must not be applied to Android. The Android-specific Google support response says GitHub Sync is unsupported for Android. Do not rely on two-way sync or assume an imported Android workspace can write changes back to GitHub.

The sync limitation does not prove initial GitHub Import is impossible. Conversely, generic GitHub Import documentation does not prove this repository's module graph is supported.

## Repository-specific evidence

An earlier owner-reported import attempt entered a workspace whose active instruction was `github_import_rewrite`; that workspace was converted to React/Vite and its Android Gradle files disappeared. This establishes that the **specific generic/web route used in that attempt is unsafe**. It does not prove that an explicitly selected Native Android Build workspace importing a dedicated GitHub branch has the same behavior.

The canonical repository was inspected at `a0d157deae06314c54f56d6dec0d8852827bdb61`: the Gradle Wrapper, version catalog, root build files, five module build files, and Compose sources are present. No tracked files matched common local signing/secret filename patterns. This inspection does not cover untracked files on a developer machine.

## Decision

1. Keep the existing multi-module Gradle project and production Compose UI as the only source of truth.
2. Treat AI Studio as an optional development tool. No AI Studio SDK, runtime service, secret, generated backend, or production dependency is permitted.
3. **Test initial GitHub Import first**, but only in an explicitly selected Native Android/Kotlin/Compose workspace and only from the isolated branch `chore/issue-251-ai-studio-import-readiness`. Record the exact branch HEAD SHA before import.
4. If the import UI cannot target that branch, stop before importing. Do not import `main` for this experiment.
5. The first import pass is read-only: verify project type, all five modules, Gradle Wrapper/configuration, manifests, and existing Compose source paths. Do not edit UI or build files until preservation and the real Gradle build are demonstrated.
6. Do not rely on Android GitHub Sync. If initial GitHub Import is unavailable or fails the preservation/build checks, record the exact failure. Only then consider Google's documented ZIP handoff as a fallback experiment; ZIP compatibility with this project is also unverified.
7. Do not merge Gradle modules, create a second repository, create a parallel single-module product, or duplicate the UI merely to satisfy an assumed limitation.
8. Do not extract a shared UI module or create a preview host yet. Refactor only if a verified compatibility constraint and concrete reuse boundary justify it.
9. Treat any AI Studio export as an untrusted candidate patch, never an authoritative repository snapshot. Review file-by-file, apply only intended UI/resource changes to a compliant task branch, run canonical Gradle checks, and use a PR. Never write directly to `main`.

## Import experiment

The detailed, read-only checklist and prompt are in [AI Studio GitHub import experiment](../AI_STUDIO_IMPORT_EXPERIMENT.md). The experiment must:

1. Import the dedicated branch, not the default branch.
2. Confirm Native Android/Kotlin/Compose mode; stop if the workspace is Web/React/Vite or runs a generic rewrite.
3. Verify `settings.gradle.kts`, root build files, Wrapper scripts/JAR/properties, version catalog, all five module build files, app manifest, and production Compose sources.
4. Verify that no project, module, plugin, dependency, repository, signing, permission, or source file was transformed or omitted.
5. Run the actual repository Wrapper target `:app:assembleDebug` if supported, and report the exact command and outcome. A generated preview or replacement app is not a pass.
6. Make no code/UI edits in the initial import-integrity experiment.
7. Stop immediately on any missing module, unexpected rewrite, altered build/security configuration, inability to run the real target, or inability to prove the imported ref.

This experiment requires the owner's authenticated AI Studio session; repository automation cannot prove hosted workspace behavior.

## Fallback: ZIP handoff

If initial GitHub Import cannot target the dedicated branch or fails the preservation/build checks, ZIP handoff may be evaluated as a separate fallback. It must use a clean, reviewed branch snapshot; exclude secrets, signing material, local properties, generated outputs, and local state; verify the archive contents; and never overlay the ZIP wholesale. Follow the Google support guidance and inspect the extracted configuration. ZIP compatibility with this five-module project is not assumed.

## Consequences

- Production builds and UI maintenance remain supported through the existing Gradle/Android Studio workflow regardless of AI Studio.
- Removing AI Studio later requires no production code or build changes.
- Native Android GitHub Import is the first experiment, not an established supported integration.
- Android GitHub Sync is not part of the accepted workflow under the current Android-specific support guidance.
- No production architecture changes are justified until the owner-session experiment produces concrete compatibility evidence.
- Screenshots and emulator results do not prove physical telephony, Shizuku, or two-way call-audio behavior.

## Evidence references

- [Issue #245 — initial AI Studio integration boundary](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/245)
- [Issue #249 — Android ZIP workflow correction](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/249)
- [Issue #251 — isolated GitHub Import experiment](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/251)
- [AI Studio GitHub import experiment](../AI_STUDIO_IMPORT_EXPERIMENT.md)
- [Google AI Studio Build mode](https://ai.google.dev/gemini-api/docs/aistudio-build-mode)
- [Google native Android announcement](https://android-developers.googleblog.com/2026/05/build-android-apps-google-ai-studio.html)
- [Google Android Build support response: GitHub Sync not supported](https://discuss.ai.google.dev/t/skypulse-android-app-opens-but-build-mode-chat-fails-with-an-internal-error/200502)
- [Android project structure](https://developer.android.com/studio/projects)

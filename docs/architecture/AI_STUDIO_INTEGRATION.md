# ADR: Google AI Studio as an optional Android UI tool

- Status: **Provisional — native Android GitHub Import of this five-module Gradle project is awaiting owner-session verification**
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

## Google documentation and support evidence (reviewed 2026-12-11)

1. [Google AI Studio Build mode documentation](https://ai.google.dev/gemini-api/docs/aistudio-build-mode) describes Build-mode project import from GitHub, Kotlin/Jetpack Compose Android projects, multi-file editing, Android preview, and generic two-way GitHub sync.
2. [Google Developers — Build native Android apps in Google AI Studio (2026-05-19)](https://android-developers.googleblog.com/2026/05/build-android-apps-google-ai-studio.html) describes browser-based Android Emulator/ADB and handoff through ZIP export or GitHub export.
3. [Google AI Developers Forum — Android Build support response (2026-11-14)](https://discuss.ai.google.dev/t/skypulse-android-app-opens-but-build-mode-chat-fails-with-an-internal-error/200502) contains a Google support response explicitly stating: **"GitHub sync isn't supported for Android"** and recommending Export > Download as ZIP. The response also says the export excludes `.env` files, build outputs, and signing keys, while advising users to inspect extracted configuration files before sharing.
4. [Android Developers — Android Studio project structure](https://developer.android.com/studio/projects) confirms that Android/Gradle projects can contain multiple modules and that modules can depend on one another.

### Interpretation

The general Build-mode GitHub documentation describes capabilities across Build-mode app types. It must not be read as proof that Android Build projects support GitHub Sync. For Android, the more specific Google support response says GitHub Sync is not supported and points to ZIP handoff. Treat this forum support answer as dated operational guidance, not a permanent API contract; re-check official guidance before future workflow changes.

Google documents native Kotlin/Compose Android creation and preview, but neither the Android announcement nor the support response establishes that an arbitrary existing multi-module Gradle ZIP can be imported and built intact. In particular, compatibility of all modules, plugins, version catalogs, build logic, variants, custom repositories, wrapper settings, and CI-only modules remains unknown.

## Repository-specific observed evidence

The owner's earlier import attempt entered a workspace whose active instruction was `github_import_rewrite`; that workspace was converted to React/Vite and its Android Gradle files disappeared from that workspace. A subsequent prompt correctly stopped when the native Gradle project and emulator were absent.

This establishes that the **specific generic/web import route used in that session was unsafe for this repository**. It does not establish that the native Android Build + ZIP upload route has the same behavior. The canonical GitHub repository was separately verified to retain its Gradle project and modules.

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
5. Run the actual repository Wrapper target `:app:assembleStandaloneDebug` if supported, and report the exact command and outcome. A generated preview or replacement app is not a pass.
6. Make no code/UI edits in the initial import-integrity experiment.
7. Stop immediately on any missing module, unexpected rewrite, altered build/security configuration, inability to run the real target, or inability to prove the imported ref.

This experiment requires the owner's authenticated AI Studio session; repository automation cannot prove hosted workspace behavior.

## Fallback: ZIP handoff

If initial GitHub Import cannot target the dedicated branch or fails the preservation/build checks, ZIP handoff may be evaluated as a separate fallback. It must use a clean, reviewed branch snapshot; exclude secrets, signing material, local properties, generated outputs, and local state; verify the archive contents; and never overlay the ZIP wholesale. Follow the Google support guidance and inspect the extracted configuration. ZIP compatibility with this five-module project is not assumed.

## Consequences

- Production builds and UI maintenance remain fully supported through the existing Gradle/Android Studio workflow even if AI Studio is never used.
- Removing AI Studio later requires no production code or build changes.
- Android GitHub Sync is not part of the accepted workflow based on Google's current Android-specific support guidance.
- ZIP handoff may enable AI-assisted UI iteration, but compatibility with this multi-module project remains unverified until the owner-session experiment passes.
- AI Studio exports are untrusted candidate patches; source branch history and canonical Gradle checks remain authoritative.
- Screenshots and emulator results do not prove physical telephony, Shizuku, or two-way call-audio behavior.

## Evidence references

- [Issue #245 — initial AI Studio integration boundary](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/245)
- [Issue #249 — Android ZIP workflow correction](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/249)
- [Google AI Studio Build mode](https://ai.google.dev/gemini-api/docs/aistudio-build-mode)
- [Google native Android announcement](https://android-developers.googleblog.com/2026/05/build-android-apps-google-ai-studio.html)
- [Google Android Build support response: GitHub Sync not supported](https://discuss.ai.google.dev/t/skypulse-android-app-opens-but-build-mode-chat-fails-with-an-internal-error/200502)
- [Android project structure](https://developer.android.com/studio/projects)

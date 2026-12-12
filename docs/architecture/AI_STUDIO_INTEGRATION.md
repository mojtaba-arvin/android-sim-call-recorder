# ADR: Google AI Studio as an optional Android UI tool

- Status: **Provisional — importing and building this repository's multi-module Gradle project in AI Studio is not yet verified**
- Date: 2026-12-11 (revised after Android-specific Google support guidance)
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
3. Do not rely on GitHub Sync for Android Build. Use a controlled ZIP handoff as the candidate integration path until Google documents otherwise and the exact behavior is verified.
4. Do not merge Gradle modules, create a second repository, create a parallel single-module product, or duplicate the UI merely to satisfy an assumed limitation.
5. Do not extract a shared UI module or create a preview host yet. The current code has meaningful host orchestration in `MainActivity`; the real Compose UI is already under `app/src/main/java/com/mojtaba/simcallrecorder/ui`. Refactor only if a verified compatibility constraint and a concrete reuse boundary justify it.
6. Keep the canonical GitHub repository and its task branch as the source of truth. AI Studio ZIP exports are untrusted candidate patches, not authoritative repository snapshots. Never replace the repository tree wholesale with an AI Studio export.
7. If a safe native Android ZIP import is demonstrated, AI Studio may edit focused Compose UI files. Changes return through a manually reviewed task branch and PR; the canonical Gradle build, tests, privacy boundaries, and PR review remain authoritative.
8. If native ZIP import cannot preserve/build the real module graph, stop and capture evidence. Revisit architecture only then, comparing a source-sharing Gradle module/host approach against a file-level editing workflow. Any fallback must avoid long-lived duplicated UI and must be removable without affecting Production.

## Candidate ZIP handoff — no GitHub Sync

This is the safe candidate process, subject to the compatibility experiment below:

1. Start from a reviewed, clean, non-default task branch. Record the exact source commit SHA and preserve the branch as the recovery point.
2. Create a source ZIP from that exact branch. Do not include local secrets, signing material, keystores, tokens, private configuration, generated build outputs, or local machine state.
3. Upload the ZIP into a **new native Android Build workspace** using the documented ZIP upload path. Do not use the generic/web GitHub import route that previously activated `github_import_rewrite`.
4. Before prompting for edits, inspect the workspace file tree. Confirm that the root Gradle project and all five modules are present. If the workspace is converted to React/Vite, any module is missing, or project/build files are rewritten, stop immediately.
5. Request a read-only Gradle sync and build of the actual `:app:assembleStandaloneDebug` target. Verify that the real Gradle Wrapper and full module graph are used. A generated Compose preview or replacement app is not a pass.
6. Make one narrowly scoped UI-only edit after the project passes the compatibility gate. Export the resulting Android project as ZIP.
7. Inspect the exported archive before using it. Google says Android ZIP export excludes `.env`, build outputs, and signing keys, but this is not a substitute for inspection. Reject credentials, signing files, local config, unexpected generated files, deleted modules, or unrelated build changes.
8. Compare the export against the recorded source branch. Accept only the intended UI/resource changes. Do not overlay the archive wholesale onto the repository.
9. Apply the reviewed patch to a compliant task branch, run the full relevant Gradle checks in the canonical repository, inspect the complete diff, and open a PR. Never write directly to `main`.
10. Do not use AI Studio's GitHub Sync for Android. Do not create a second repository to work around that limitation.

## Compatibility experiment — required before adopting ZIP handoff

This experiment requires an authenticated AI Studio session; repository automation cannot prove the behavior of Google's hosted workspace.

1. Preserve the current source snapshot and record the exact branch SHA.
2. Explicitly create/select a native Android Build workspace and upload the source ZIP. Do not proceed if the workspace identifies itself as a web/React project or activates `github_import_rewrite`.
3. Before allowing edits, verify that `settings.gradle.kts`, `gradlew`, root build files, version catalog, all five modules, module build files, manifests, and Compose source paths are present and unchanged.
4. Ask for a read-only Gradle sync/build of the real `:app:assembleStandaloneDebug` target. Verify that the repository Wrapper is used and all five modules resolve.
5. Verify the actual app package launches in the native Android emulator. A generated substitute, web preview, mock screen, or newly scaffolded app does not pass.
6. Make one harmless, isolated UI-only edit, export ZIP, and compare the export with the source snapshot. Confirm that the change can be applied without losing files, modules, or project configuration.
7. Stop immediately on project conversion, file deletion, module omission, unexpected build/security changes, missing Gradle execution, or inability to launch the real app.
8. Do not attempt GitHub Sync. Deliver candidate changes only through ZIP review and a manually created PR.

If AI Studio cannot import/build the exact project, do not immediately create a duplicate UI or restructure production. Record the exact failure and decide whether a minimal shared-source extraction is technically possible without duplicated ownership.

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

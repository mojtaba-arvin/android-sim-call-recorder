# AI Studio GitHub import experiment

This document defines a **read-only compatibility check** for importing this repository through Google AI Studio's GitHub Import UI. It is not permission to change application code or build configuration.

## Isolated source

- Repository: `mojtaba-arvin/android-sim-call-recorder`
- Intended import branch: `chore/issue-251-ai-studio-import-readiness`
- Tracking issue: [#251](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/251)
- Default branch: `main` — **do not import or modify it for this experiment**.
- Before importing, record the exact HEAD commit SHA shown by GitHub for the intended branch.

If AI Studio's import UI does not let you select the intended branch (or otherwise prove which branch/ref it will import), **stop before importing**. Do not substitute `main`.

## What must be preserved

This is an existing native Android Gradle project, not a web app. Its root Gradle project includes exactly these modules:

- `:app`
- `:callrecorder-sdk`
- `:callrecorder-sdk-shizuku`
- `:sdk-consumer-smoke`
- `:sdk-consumer-smoke-shizuku`

Verify that the imported workspace contains, without conversion or deletion:

- `settings.gradle.kts` and `build.gradle.kts`
- `gradlew`, `gradlew.bat`
- `gradle/wrapper/gradle-wrapper.jar` and `gradle/wrapper/gradle-wrapper.properties`
- `gradle/libs.versions.toml`
- Each of the five module directories and its `build.gradle.kts`
- `app/src/main/AndroidManifest.xml`
- Existing production Kotlin and Compose sources, including `app/src/main/java/com/mojtaba/simcallrecorder/ui/`

The existing Compose UI belongs to `:app`. `MainActivity` also coordinates app lifecycle, permissions, consent, SDK/Shizuku state, import/export, and capture actions. Do not assume it is a standalone UI module.

## Read-only verification sequence

1. Confirm AI Studio identifies the workspace as a **native Android / Kotlin / Jetpack Compose** project, not Web, React, or Vite.
2. Inspect the file tree and verify every item in the preservation list above.
3. Confirm the five modules are still included in `settings.gradle.kts` and their Gradle build files are present.
4. Inspect the imported Gradle configuration for unexpected rewrites. Do not accept generated replacement build files.
5. If the environment supports running the repository's actual Gradle Wrapper, request a read-only sync/build of `:app:assembleStandaloneDebug` using `./gradlew`. Report the exact command and result. Do not substitute a generated sample app or preview.
6. Verify that the real application package is the project being built/launched. A generic preview or replacement app is not evidence of compatibility.
7. Make **no code or UI edits** during this first experiment.

## Stop conditions

Stop immediately and do not export, sync, or copy anything back if:

- The import UI cannot target the dedicated branch.
- The workspace is Web/React/Vite or activates a generic rewrite workflow.
- Any Gradle file, module, manifest, Kotlin source, or Compose source is missing or rewritten.
- Gradle settings, plugins, dependency versions, repositories, wrapper configuration, manifests, signing configuration, or permissions are unexpectedly changed.
- The actual `:app:assembleStandaloneDebug` task cannot be run against the imported project.
- The environment offers only a generated replacement project rather than the repository's existing Android project.

Do not attempt Android GitHub Sync: Google's Android-specific support guidance currently says it is unsupported. This is separate from the question of whether initial GitHub Import works.

## Sensitive data boundary

The tracked repository tree was inspected at preparation time and contained no files matching common local signing/secret filenames (for example `.env`, `local.properties`, `*.jks`, `*.keystore`, or `secrets.properties`). This is not a guarantee about untracked/local files or future commits.

Never add or upload local properties, keystores, signing material, access tokens, private credentials, personal recordings, generated build outputs, or local machine state. Do not reveal secret values in prompts, logs, screenshots, or reports.

## Read-only prompt for AI Studio

Paste this only after selecting the dedicated branch and confirming the workspace is Native Android:

```text
This is an existing native Android Kotlin/Jetpack Compose multi-module Gradle repository. Perform a READ-ONLY import integrity inspection only. Do not edit, create, delete, rename, reformat, or rewrite any file. Do not convert the project to Web, React, Vite, or another project type. Do not generate a replacement app, preview host, duplicate UI, or new Gradle project.

Report:
1. The repository and branch/ref you imported, and the source commit SHA if available.
2. Whether the workspace is Native Android (Kotlin/Jetpack Compose), not Web/React/Vite.
3. Whether settings.gradle.kts, build.gradle.kts, gradlew, gradlew.bat, both Gradle Wrapper files, and gradle/libs.versions.toml are present.
4. Whether all five modules are present and included: :app, :callrecorder-sdk, :callrecorder-sdk-shizuku, :sdk-consumer-smoke, :sdk-consumer-smoke-shizuku.
5. Whether app/src/main/AndroidManifest.xml and the existing app/src/main/java/com/mojtaba/simcallrecorder/ui/ Compose sources are present.
6. Whether any source, module, manifest, Gradle, plugin, dependency, repository, signing, or permission configuration was transformed or omitted.
7. Whether the real repository Gradle Wrapper can run :app:assembleStandaloneDebug. If you cannot run that exact task, say so; do not substitute another build.
8. Whether the actual app can be launched, separately from any generated preview.

Do not make any changes even if you find problems. If the workspace is not an intact import of the existing project, stop and report the mismatch. Do not sync, export, publish, or write back to GitHub.
```

## Reporting back

Return the branch/ref and SHA, project type, module/file-preservation results, any detected changes, exact Gradle command/output summary, and whether the real app launched. A screenshot alone is insufficient. Do not claim compatibility unless the actual project and its full module graph were preserved and the real Gradle target was built.

## Evidence and decision boundary

Google's general Build-mode documentation describes GitHub import and native Android creation, but does not guarantee compatibility with this exact multi-module project. Google's Android-specific support response says GitHub Sync is unsupported; it does not prove that initial GitHub Import is unsupported. See [the architecture decision](architecture/AI_STUDIO_INTEGRATION.md) and [Issue #249](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/249).

# Google AI Studio compatibility boundary

**Status: existing-repository import is not validated and must not be attempted through the generic GitHub-import flow.**

This repository is a native, multi-module Android Gradle project. The goal is to inspect and improve the real app, not to create a parallel prototype or let an import wizard rewrite the repository as a web application.

## Important distinction between AI Studio workflows

Google AI Studio currently documents two relevant capabilities:

1. **Android Build mode** creates native Kotlin/Jetpack Compose Android apps and provides an Android emulator. Google's November 17, 2026 announcement also describes Android CLI integration, Gradle builds, emulator screenshots and support for more complex multi-screen projects.
2. **Generic GitHub import / web Build workflow** can apply an environment-specific repository rewrite. In the observed attempt for this repository, the workspace executed `/skills/system_skills/github_import_rewrite/SKILL.md`, converted the workspace to React/Vite, and removed Android Gradle project files from that workspace.

These are not interchangeable. The observed generic GitHub import path is **not a safe or verified way to open this existing Android repository**. Do not repeat that import flow and do not accept its React/Vite rewrite as an Android preview.

Official references:
- [Google AI Studio Build mode](https://ai.google.dev/gemini-api/docs/aistudio-build-mode)
- [Build full-stack Android apps with Gemini in AI Studio (17 Nov 2026)](https://developers.googleblog.com/en/build-full-stack-android-apps-with-gemini-in-google-ai-studio/)

The Google announcement documents native Android app creation and Android CLI-backed Gradle builds; it does not establish that the generic GitHub import path can faithfully import this existing multi-module Gradle repository. Until Google documents or exposes a verified native Android project-import workflow, treat that capability as unsupported/unverified.

## Canonical repository and source of truth

Repository: `mojtaba-arvin/android-sim-call-recorder`, default branch `main`.

- `:app` — actual Compose application.
- `:callrecorder-sdk` — reusable provider-neutral SDK.
- `:callrecorder-sdk-shizuku` — optional Shizuku provider.
- `:sdk-consumer-smoke` and `:sdk-consumer-smoke-shizuku` — independent consumer checks.
- Root `settings.gradle.kts`, Gradle Wrapper, version catalog, CI and module graph are authoritative.

The generic GitHub-import attempt's `/app/applet` workspace is not the GitHub repository. A rewrite in that ephemeral workspace does not prove that the remote repository changed. The canonical GitHub files were independently checked after the reported attempt: `settings.gradle.kts`, `gradlew`, `app/build.gradle.kts`, `callrecorder-sdk/build.gradle.kts` and this document still exist on GitHub. Never sync or push the React/Vite workspace back to this repository.

## Safe AI Studio usage

Use AI Studio's **native Android Build mode** for new Android-native projects or isolated experiments only. Do not select generic GitHub import for this existing repository. Do not connect its GitHub sync to the canonical repository unless Google provides a documented native Gradle-project import path and we verify it on a disposable, non-writing session first.

For this existing app, a valid workflow must satisfy all of these conditions before it is considered supported:

1. Preserve the root Gradle project and every existing module.
2. Build the actual `:app:assembleDebug` target with the checked-in Wrapper.
3. Install and launch the actual app in an Android emulator.
4. Capture screenshots from the running app.
5. Make no changes to source, Gradle, manifests, dependencies, application ID, namespace, CI or signing during the initial visual inspection.
6. Keep any later code changes on an issue-linked task branch and merge only through reviewed PRs and exact-head CI.

If AI Studio cannot meet these conditions without a rewrite, stop. Do not create a single-module replacement, React/Vite shell, mock application, or second repository to work around the limitation.

## What the real-app visual review must cover

Once a compatible native Gradle workspace/emulator is available, first launch the unchanged app and inspect:

- Recordings: empty state, list, search/filter/sort.
- Imported audio: local library and empty state.
- Player: playback and unavailable states.
- Settings: capture strategy, permissions, Shizuku and storage.
- Diagnostics: SIM slots, call state, audio routes and Shizuku status.

Emulator limitations must be shown as unavailable states, not fabricated capabilities. Do not start recordings or infer real cellular audio support from an emulator screenshot.

## AI Studio's intended role after compatibility is proven

AI Studio may assist with:
- Compose layout and component iteration;
- typography, spacing, color, accessibility and navigation polish;
- visual review using screenshots from the running app;
- focused UI tests and small UI-only changes.

It must not own or casually rewrite:
- recording engine or SDK/provider contracts;
- Shizuku integration or privilege boundaries;
- permissions, consent, disclosure, foreground service or capture lifecycle;
- local data/privacy behavior;
- standalone/Ghif product identity, signing or release configuration;
- backend, OTP, sessions, device registry, telemetry, push or Remote Vault architecture.

Prefer `app/src/main/java/com/mojtaba/simcallrecorder/ui/**` and `app/src/main/res/**` for approved UI-only work. `MainActivity.kt` also coordinates permissions, SDK state, imports/exports, lifecycle and capture actions; do not refactor it for agent convenience.

## Safe route to first visual evidence

Until a native AI Studio import path is verified, use the repository's existing Gradle/Android CI as the trustworthy build baseline. A future screenshot workflow should run the real app on an Android emulator, capture screenshots from the actual installed package, publish them as CI artifacts, and avoid changing product source. Do not claim that such screenshots exist until the workflow has produced and attached them.

A successful CI build/emulator test is software evidence only. It does not prove physical-device telephony, Shizuku availability, call-audio capture, legal consent, production signing or release readiness.

## Prohibited recovery actions

Never:
- sync the React/Vite rewrite to GitHub;
- delete or replace Gradle files to satisfy generic GitHub import;
- downgrade Gradle, AGP, Kotlin or dependencies without a demonstrated compatibility defect and reviewed PR;
- remove modules, SDK/provider functionality, Shizuku or tests;
- add Firebase, Auth, Firestore, Firebase AI Logic or a new backend merely because AI Studio offers those integrations;
- change the canonical default branch or create a second repository for this preview;
- claim AI Studio launched this app until the actual native app is observed running.

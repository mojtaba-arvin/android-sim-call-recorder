# Architecture decision: Google AI Studio is not approved

- Status: **Accepted**
- Date: 2026-12-17
- Scope: all development, import, editing, build, preview, export, and repository-integration workflows for this project

## Decision

Do not use Google AI Studio for this repository. It is not an approved development tool or compatibility target. Do not import this repository into AI Studio, upload project archives to it, ask it to edit project files, build or preview the application there, or export/synchronize generated changes back to GitHub.

The canonical product remains the existing native Android application built with Kotlin, Jetpack Compose, and the multi-module Gradle project. The checked-in Gradle Wrapper, module graph, native source, tests, and CI are the authoritative development and verification environment.

## Evidence

The owner-reported attempt against this repository entered a generic/web import workflow that rewrote its workspace as React/Vite and removed the Android/Gradle project files. That output was not a valid native Android build and did not implement cellular SIM-call recording or Shizuku integration. It demonstrated that this attempted workflow is unsafe for this project.

The canonical GitHub repository was independently inspected after that attempt. Its native Gradle project remains intact. The previous AI Studio import experiment was closed without merging, and its isolated branch was retired. The React/Vite rewrite was confined to the external AI Studio workspace; it was not merged into this repository.

## Required engineering rules

1. Do not introduce AI Studio-specific compatibility layers, preview hosts, duplicate UIs, adapters, build variants, scripts, dependencies, or workflow steps.
2. Do not change the Gradle module graph, production Compose UI, manifests, dependencies, permissions, SDK boundaries, or runtime behavior to accommodate AI Studio.
3. Do not create a second web application or convert any part of the native product to React/Vite for this purpose.
4. Remove any remaining repository content whose sole purpose is AI Studio import, editing, preview, build, ZIP handoff, or synchronization.
5. Preserve independent product capabilities and normal Android tooling. Kotlin, Compose, Gradle, SDK, Shizuku, Ghif, tests, and GitHub Actions remain governed by their own product requirements.
6. All future implementation work must use the canonical repository, a task branch, the checked-in Gradle Wrapper, required CI, and reviewed pull requests.

## Reconsideration

This decision may be changed only by a new explicit maintainer decision supported by demonstrated, repository-specific evidence that a different workflow preserves and builds the complete native project without compatibility modifications. No such experiment or exception is currently authorized.

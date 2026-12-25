# Android CI policy

## Required check

The stable branch-protection status check is **Android CI / Required checks** (job ID: `required`, job name: `Required checks`).

Do not make the conditional `verify` or `instrumented` jobs individually required: documentation-only changes intentionally skip those jobs. The `required` aggregator handles both cases and fails closed if change detection or any required code job fails.

The active `Protect main` ruleset (ID `27531148`) was reverified on 2026-11-25 to require pull requests and this stable status check. It also prevents branch deletion and non-fast-forward updates. Required approving reviews are 0, `require_last_push_approval=false`, `require_code_owner_review=false`, `required_review_thread_resolution=true`, strict/up-to-date checks are disabled, and no bypass actors are configured. `require_extra_approval_for_unattributed_changes=false` is also disabled in the live ruleset. Routine own-PR merges are therefore evidence-gated by exact-head CI and resolved review threads, not a separate human approval. These are observed live settings, not inferred from this document. Issue #8 is closed as completed: docs-only skip, deliberate-failure propagation, superseded-run cancellation, and the zero-required-approval, exact-head-check policy are all explicitly decided and evidenced.

## Change classification

The `changes` job runs the path classifier unit tests on every workflow invocation, then classifies the PR base/head or push before/after diff. Unknown paths fail safe to the full Android pipeline.

The classifier skips Android build/emulator lanes only for known non-Android paths:
- Markdown, `docs/`, `agent-system/`, `schemas/`, `AGENTS.md`, `DECISIONS.md`, `.editorconfig`, `.gitignore`, and `LICENSE`.
- Issue/PR templates, Dependabot configuration, and the dedicated agent-system / physical-device-evidence / SDK-release workflow files.
- The standalone agent-system and physical-device report validators, branch-name and commit-identity validators with their fixture tests, the branch-name policy workflow, the dedicated Python tests for validation/classification, and the classifier itself. Both branch-name and commit-identity checks run in the `changes` job before path classification; the stable Required-check aggregator fails closed if either validation fails.

There is deliberately no blanket `scripts/tests/*` exclusion. Emulator ADB/logcat harness tests, SDK release-asset verifier tests, and any other unclassified script/test path trigger the full Android pipeline. Shizuku UserService source/tests additionally trigger the API 36 Shell permission probe. Mixed documentation + code changes trigger full CI. Manual workflow dispatch always triggers full CI.

The stable Required-check aggregator still runs for documentation-only changes, so skipped Android jobs do not leave the required check pending.

## Full code pipeline

The workflow `.github/workflows/android-ci.yml` currently performs. Its `pull_request.branches` filter includes both `main` and the temporary `bootstrap/native-android-foundation` base so stacked PRs can receive independent CI before the foundation is accepted; after stack acceptance, dependent PRs are retargeted to `main`:

1. SDK boundary guard.
2. SDK and app JUnit/Robolectric unit tests.
3. SDK and app Android Lint.
4. Android instrumentation-test compilation occurs as part of `:app:connectedStandaloneDebugAndroidTest` on each emulator lane; do not compile the same test sources again in the unit/build lane.
5. SDK release AAR and app debug APK assembly, with artifacts/reports uploaded.
6. Compose UI instrumentation on Android emulator API 24, API 26 and API 35. Each API lane runs Standalone and Ghif Local through separate fresh emulator-runner invocations; the runner tears down the first AVD before creating the second, preventing installed-package and UTP state from leaking between flavors. Standalone retains its process-death suite and bounded post-instrumentation ADB recovery. The Ghif Local session emits its own suite-scoped reports and runs the standalone install/upgrade/downgrade fixture verifier before that emulator is torn down. Logcat, service, and audio diagnostics are collected even after test failure.
7. A final `Required checks` aggregator that fails unless change detection, verification, and all three emulator API lanes have the required result.

The configured toolchain is Ubuntu 24.04, JDK 21, and Gradle 9.9.4 (from the checked-in Wrapper). The workflow installs Android SDK Platform 37.2 and Build Tools 37.0.0. Emulator Quick Boot is enabled; do not force cold boots without a reproducible reason.

## Performance controls

- `gradle/actions/setup-gradle@v5` restores/saves Gradle User Home state; `org.gradle.caching=true` enables task-output caching and `org.gradle.parallel=true` enables parallel task execution. Preserve read-only cache behavior for fork PRs.
- Keep the existing Google-hosted Maven Central mirror only for the already-pinned JUnit groups; do not add unverified third-party mirrors, rewrite dependency coordinates, or introduce mirror-first fallback behavior. The bounded retry helper handles transient Maven Central HTTP 429 responses without `--refresh-dependencies`.
- SDK unit tests run once per verification job through the complete `:callrecorder-sdk:testDebugUnitTest` task. Test-level progress logging and the bounded watchdog/thread dump retain failure diagnostics; do not add overlapping filtered invocations before the full suite unless a separately justified diagnostic mode is needed. The complete task remains required and is not sharded away.
- Maven Central rate limiting uses `scripts/ci/gradle-maven-retry.sh`: at most five retries after the initial attempt, with linear backoff of 30, 60, 90, 120 and 150 seconds. Retry only explicit HTTP 429/Too Many Requests responses, or a plugin/dependency marker miss after a 429 was observed earlier in the same invocation. Timeouts, compilation errors, test assertions and unrelated resolution failures are terminal; never use `--refresh-dependencies` as a retry shortcut.
- Negative SDK and Shizuku ABI-drift checks run in detached temporary Git worktrees. They mutate only the isolated baseline, assert the exact expected API-check failure, restore the baseline, rerun the clean API check, and verify that the primary checkout remains unchanged.
- Baseline measurement on main SHA `3dcb5e5d289ace18a5066621742cee5b72d9061b`, run [#45846481275](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/45846481275): workflow wall time 10m45s and approximately 14m29s summed job runner time. Job durations: change detection 8s, SDK/app verification 119s, API 24 emulator 198s, API 26 emulator 309s, API 35 emulator 232s, Required aggregator 3s. This is the comparison baseline for Issue #82; post-change savings must be measured on exact-head CI and must not be inferred from this baseline.
- The emulator job explicitly grants the runner user access to `/dev/kvm` using the documented udev rule and asserts the device is readable/writable before launching the AVD. Without this, the emulator action auto-detected no KVM access and launched with `-accel off`. On the first KVM-enabled run, API 26 boot fell from 132.601 s to 19.469 s and the job from 858.591 s to 269.116 s; API 35 boot fell from 720.172 s to 30.163 s and the job from 1566.208 s to 336.797 s. This is measured evidence from run #44532876770 vs prior Foundation run #44512168015.
- AVD snapshot caching was experimentally evaluated and removed. It restored roughly 1 GB per API and still required SDK system-image installation; API 26 job time was 205.6 s on cache miss vs 207.9 s on cache hit, and API 35 was 202.6 s vs 191.2 s. The small/inconsistent gain did not justify cache restore, quota use, and snapshot complexity. KVM remains the primary performance win.
- Pin `android-emulator-runner` v2.38.0 to immutable commit `a421e43855164a8197daf9d8d40fe71c6996bb0d`.
- End-to-end critical path: previous Foundation run #44512168015 took 1,658.393 s (27m38.4s) from first job start to last completion; KVM + parallel run #44532876770 took 350.482 s (5m50.5s), a 4.73x improvement. AVD cache-miss run #44534029954 passed both API levels and Required checks after a failed API 35 dependency-resolution attempt was retried; both API snapshots were saved.
- The three emulator API lanes start only after change detection and successful SDK/app verification, then run with `max-parallel: 1` to avoid concurrent AVD and dependency-resolution pressure. Within each lane, the two flavor-specific emulator-runner actions are sequential but each uses `force-avd-creation: true`, so the second flavor receives a new AVD/UTP lifecycle rather than reusing the first flavor's device state. This is a reliability isolation measure, not a claimed speed optimization; it intentionally incurs a second emulator boot. The verification job warms the Gradle cache first; fork PRs use read-only cache access. `Required checks` still depends on all jobs and remains fail-closed. API-level and test coverage are unchanged.
- The standalone APK install/launch smoke runs after the instrumented matrix on main pushes, rather than competing for an emulator concurrently. Its current API 24-only scope remains tracked under the standalone release acceptance issue.
- `:app:compileStandaloneDebugAndroidTestKotlin` is not separately invoked in the verify job because each emulator lane compiles the instrumentation APK as part of `:app:connectedStandaloneDebugAndroidTest`; the previous separate compile was redundant work.
- Measure wall-clock duration and cache hit/reuse evidence on multiple exact-head runs before quantifying improvement. A single run or a runner-side emulator boot stall is not a valid performance benchmark.


## Concurrency and permissions

- One concurrency group per PR, or per branch for pushes/manual runs.
- Pull-request runs use `cancel-in-progress: true`: a new commit supersedes the older PR validation run for the same PR concurrency group. This prevents stale emulator/ABI runs from consuming capacity after the head changes.
- Protected-main push runs use `cancel-in-progress: false`: an active main validation run is never cancelled by a newer main push.
- A cancelled/superseded historical run is neither a pass nor a product failure. Only the latest PR head is authoritative; retry a cancelled job only if it belongs to the current head and no newer run supersedes it.
- Do not include the commit SHA in the concurrency group; doing so would allow overlapping runs for every commit. Release, deploy, migration, and publication workflows must use separate non-cancelling concurrency controls.
- Repository token permission is read-only (`contents: read`).
- Keep PR checks independent of secrets and safe for forked contributions.

## What CI does not prove

- Emulator success does not prove cellular modem audio access.
- An initialized `AudioRecord` or a non-empty/non-silent WAV does not prove that both call participants are audible.
- Shizuku eligibility is not a device compatibility result.
- Physical-device validation must separately record device/build, Android API, carrier/network, SIM slot, route, actual capture backend/source, and intelligibility of both directions.


## API 36 Shell permission probe

The change classifier emits an `audio` flag for the optional `callrecorder-sdk-shizuku` module, its AIDL/UserService/tests, and the core privileged transport. Those changes trigger an API 36 emulator probe, which verifies the shell UID is 2000, records both protected permission results, and requires both `CALL_AUDIO_INTERCEPTION` and `CAPTURE_AUDIO_OUTPUT` to be granted on the stock AOSP API 36 emulator. The UserService itself remains compatible with either grant on OEM/product builds. The stable Required checks aggregator requires this probe when `audio=true`; it is skipped for unrelated code and documentation-only changes. The workflow also assembles a core-only AAR consumer and a separate consumer of both core and optional Shizuku AARs, then verifies that only the optional AAR contributes the Shizuku provider manifest and runtime dependency.


## Emulator ADB/logcat preflight

Each flavor-specific emulator session starts and verifies the ADB server, waits for exactly one online emulator and Android boot completion, and only then clears logcat. `scripts/ci/run-emulator-tests.sh` accepts `EMULATOR_TEST_SUITE=standalone` (the default) or `EMULATOR_TEST_SUITE=ghif-local`; it invokes only the selected Gradle connected-test task and writes logs, diagnostics summaries, and completion markers under `app/build/reports/emulator/<suite>/`. Standalone-only process-death and post-test ADB recovery remain in the Standalone session. The standalone install/upgrade/downgrade fixture verifier runs after Ghif Local instrumentation while the second emulator is still live. If the default clear fails, the harness retries with an explicit all-buffer clear. If both fail, it restarts the ADB server once, re-verifies the online emulator, then performs up to three bounded clear attempts (10-second command timeout, two-second backoff). If logcat still cannot be cleared, it stops before Gradle instrumentation and does not continue with ambiguous pre-test logs. The process-death phase repeats the same fail-closed rule after its own ADB wait. Stubbed shell regression tests cover both delayed recovery and persistent failure.

Definition of Done: ADB server/device/boot checks are explicit and bounded; transient post-restart logcat failures receive only the bounded retries; persistent failure emits diagnostics and exits non-zero; instrumentation is never run after a failed preflight.
## SDK release asset integrity

The manual SDK release workflow creates a SHA-256 manifest for the single Release AAR and verifies the manifest before uploading the build artifact. The isolated publish job verifies the downloaded AAR and manifest again before invoking the GitHub Release action. The verifier rejects missing or multiple AARs, empty or symlinked AARs, symlinked manifests, mismatched or malformed checksum entries, and unexpected top-level files. Its shell regression suite runs in Android CI; it validates packaging integrity only and does not sign an APK or publish a release.

Definition of Done: the verifier accepts an unchanged one-AAR bundle and rejects tampering, duplicate AARs, extra files, missing manifests, malformed manifest paths, empty AARs, and symlinked assets. The publish job cannot reach the release action unless post-download verification succeeds.


## Exact-head CI validation — 2026-11-26

Current PR #65 source head: `8ca35979ef153e4e3d122fc7f8a0f0ab2b060ef0`.

- Android CI [run #45808314726](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/45808314726): all seven jobs passed — SDK/app tests, lint, SDK Release AAR, consumer smoke, diagnostic debug APK assembly, API 24/26/35 emulator instrumentation, API 36 Shell permission probe, and `Android CI / Required checks`.
- Agent System Contracts [run #45808314740](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/45808314740): success on the same exact source head.
- The Maven retry regression test verifies the five-retry/30-second linear budget, 429-follow-up marker handling, and that an uncorrelated plugin-marker miss or application/test assertion failure is not retried.
- The API 35 process-death/recovery markers and API 36 Shell permission probe are emulator/platform software evidence only; they do not prove physical cellular near/far audio.
- The Protect main ruleset does not require approval of the most recent reviewable push (`require_last_push_approval=false`) and requires zero approving reviews. It still requires pull requests, the stable `Android CI / Required checks` status, and resolution of review threads; it prevents deletion and non-fast-forward updates, and has no bypass actors. Keep those controls intact.

Issue #3 physical-device acceptance and Issue #38 production signing remain separate release/distribution gates. Merge of the source integration does not authorize APK distribution, tagging, or publication.

## Commit message validation

The canonical subject and PR-title contract is defined only in `docs/commit-message-policy.md`. The existing Android CI workflow adds a dedicated `Validate PR title and all commit messages` job for pull requests. It validates the title and every commit subject using the GitHub PR commits API with complete Link-header pagination; malformed responses, pagination gaps, missing commit data, API errors, and invalid messages fail closed. The job runs on PR open, synchronize, reopen, and edit events so title edits are rechecked.

The existing `Android CI / Required checks` aggregator depends on this job and explicitly fails when its result is not `success` for a pull request, including documentation-only PRs. The repository's active `Protect main` ruleset (ID `27531148`) was read live during Issue #87: it requires the exact aggregate context `Android CI / Required checks`; no new required context or ruleset change is needed. The ruleset allows merge, squash, and rebase, so both PR titles and every individual commit subject are checked. The local `.githooks/commit-msg` hook is advisory and is installed per clone with `sh scripts/install-commit-hook.sh`; it is not the server-side merge control.

The commit-message job has only `contents: read` and `pull-requests: read`. It checks out the exact PR head with persisted credentials disabled and receives the read-only workflow token only in the validation step. The CI job does not prevent arbitrary branch/ref creation. Required-at-merge enforcement is provided by the already-required aggregate status context, not by the standalone job alone.


## Commit identity enforcement

The commit author/committer policy is defined in `COMMIT_IDENTITY.md` and validated by `scripts/check_commit_identity.py`. Its fixture self-tests and exact pull-request commit metadata check run in the existing Android CI `changes` job after branch-name validation. Because `Android CI / Required checks` fails closed when `changes` fails, commit identity is part of the already-required aggregate; it is not a separate optional status context and no ruleset mutation is required. The validator uses only read-only `contents` and `pull-requests` permissions, never `pull_request_target`, and does not rewrite history. Git metadata is attribution evidence, not proof of who physically typed code.

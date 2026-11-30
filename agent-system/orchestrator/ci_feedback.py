"""Exact-SHA CI evidence inspection and conservative failure classification."""
from __future__ import annotations

import re
from dataclasses import asdict, dataclass
from typing import Any, Mapping, Sequence

SHA40 = re.compile(r"^[0-9a-f]{40}$")
REQUIRED_CHECK = "Android CI / Required checks"
TRANSIENT_DEPENDENCY_MARKERS = (
    "http 429", "status code 429", "too many requests", "http 502", "http 503",
    "http 504", "temporary failure in name resolution", "connection reset by peer",
    "read timed out", "connection timed out",
)
DEPENDENCY_CONTEXT_MARKERS = ("could not resolve", "could not get", "maven central", "dependency")
RUNNER_MARKERS = (
    "runner lost communication", "hosted runner lost communication",
    "runner image provisioning failed", "runner received a shutdown signal",
)
SOURCE_MARKERS = (
    "assertionerror", "test failed", "tests failed", "compilation error",
    "unresolved reference", "type mismatch", "lint failed", "detekt",
)


@dataclass(frozen=True)
class JobFinding:
    job_id: int
    name: str
    conclusion: str
    classification: str
    retry_eligible: bool
    rationale: str
    log_excerpt: str = ""


@dataclass(frozen=True)
class CIFeedbackReport:
    expected_head_sha: str
    current_head_sha: str
    state: str
    required_check: str
    required_check_state: str
    workflow_run_ids: tuple[int, ...]
    jobs: tuple[JobFinding, ...]
    artifact_names: tuple[str, ...]
    retry_job_ids: tuple[int, ...]
    stop_reason: str

    def to_dict(self) -> dict[str, Any]:
        payload = asdict(self)
        payload["workflow_run_ids"] = list(self.workflow_run_ids)
        payload["jobs"] = [asdict(item) for item in self.jobs]
        payload["artifact_names"] = list(self.artifact_names)
        payload["retry_job_ids"] = list(self.retry_job_ids)
        return payload


def _excerpt(value: str, limit: int = 1200) -> str:
    lines = [line.strip() for line in value.splitlines() if line.strip()]
    excerpt = "\n".join(lines[-12:])[-limit:]
    excerpt = re.sub(r"(?i)(authorization\\s*[:=]\\s*bearer\\s+)[^\\s]+", r"\\1[REDACTED]", excerpt)
    excerpt = re.sub(r"\\b(?:gh[pousr]_[A-Za-z0-9_]{20,}|github_pat_[A-Za-z0-9_]{20,})\\b", "[REDACTED_TOKEN]", excerpt)
    excerpt = re.sub(r"(?i)\\b(phone|iccid|imsi|imei|subscription(?:_id)?|token|password|secret|keystore(?:_password)?)\\s*[:=]\\s*['\\"]?[^,\\s;'\" ]+", r"\\1=[REDACTED]", excerpt)
    excerpt = re.sub(r"\\b[\\w.+-]+@[\\w.-]+\\.[A-Za-z]{2,}\\b", "[REDACTED_EMAIL]", excerpt)
    return excerpt


def classify_failure(log_text: str) -> tuple[str, str]:
    """Classify only strong, explicit infrastructure signatures as transient."""
    text = (log_text or "").casefold()
    if not text.strip():
        return "unknown", "No job log evidence was available; do not retry automatically."
    if any(marker in text for marker in SOURCE_MARKERS):
        return "source_or_test", "The log contains a source, assertion, compilation, or lint failure."
    if any(marker in text for marker in RUNNER_MARKERS):
        return "runner_infrastructure", "The log identifies a hosted-runner infrastructure failure."
    if (
        any(marker in text for marker in TRANSIENT_DEPENDENCY_MARKERS)
        and any(marker in text for marker in DEPENDENCY_CONTEXT_MARKERS)
    ):
        return "transient_dependency", "The dependency failure includes an explicit transient network/service signature."
    return "unknown", "The failure signature is not on the conservative transient allowlist."


def _latest_workflow_runs(runs: Sequence[Mapping[str, Any]]) -> list[Mapping[str, Any]]:
    """Keep only the latest attempt for each workflow so old failures cannot trigger retries."""
    latest: dict[str, Mapping[str, Any]] = {}
    for run in runs:
        workflow_key = str(run.get("workflow_id") or run.get("name") or run.get("id") or "")
        if not workflow_key:
            continue
        current = latest.get(workflow_key)
        candidate_key = (int(run.get("run_attempt") or 0), str(run.get("created_at") or ""))
        current_key = (int(current.get("run_attempt") or 0), str(current.get("created_at") or "")) if current else (-1, "")
        if current is None or candidate_key > current_key:
            latest[workflow_key] = run
    return list(latest.values())


def analyze_ci_snapshot(
    *,
    expected_head_sha: str,
    current_head_sha: str,
    check_runs: Sequence[Mapping[str, Any]],
    workflow_runs: Sequence[Mapping[str, Any]],
    jobs_by_run: Mapping[int, Sequence[Mapping[str, Any]]],
    logs_by_job: Mapping[int, str],
    artifacts_by_run: Mapping[int, Sequence[Mapping[str, Any]]],
    required_check: str = REQUIRED_CHECK,
) -> CIFeedbackReport:
    if not SHA40.fullmatch(expected_head_sha) or not SHA40.fullmatch(current_head_sha):
        raise ValueError("expected and current heads must be full lowercase commit SHAs")
    run_ids: list[int] = []
    job_findings: list[JobFinding] = []
    artifact_names: list[str] = []
    retry_ids: list[int] = []
    stop_reasons: list[str] = []

    if expected_head_sha != current_head_sha:
        return CIFeedbackReport(
            expected_head_sha, current_head_sha, "stale", required_check, "stale",
            (), (), (), (), "PR head and current branch head differ; refresh context and checks.",
        )

    required_matches = [
        item for item in check_runs
        if item.get("name") == required_check and item.get("head_sha") == expected_head_sha
    ]
    required_matches.sort(key=lambda item: str(item.get("completed_at") or item.get("started_at") or item.get("created_at") or ""))
    if not required_matches:
        required_state = "missing"
    else:
        latest = required_matches[-1]
        if latest.get("status") != "completed":
            required_state = "pending"
        elif latest.get("conclusion") == "success":
            required_state = "success"
        elif latest.get("conclusion") in ("failure", "timed_out", "action_required"):
            required_state = "failure"
        else:
            required_state = "non_success"

    for run in _latest_workflow_runs(workflow_runs):
        run_sha = run.get("head_sha")
        if run_sha != expected_head_sha:
            stop_reasons.append(f"Workflow run {run.get('id')} is attached to a different SHA.")
            continue
        run_id = run.get("id")
        if not isinstance(run_id, int) or isinstance(run_id, bool):
            stop_reasons.append("A workflow run has no valid numeric ID.")
            continue
        run_ids.append(run_id)
        for artifact in artifacts_by_run.get(run_id, ()):
            name = artifact.get("name")
            if isinstance(name, str) and name:
                artifact_names.append(f"{run_id}:{name}")
        run_is_failed = run.get("status") == "completed" and run.get("conclusion") == "failure"
        for job in jobs_by_run.get(run_id, ()):
            job_id = job.get("id")
            if not isinstance(job_id, int) or isinstance(job_id, bool):
                continue
            name = str(job.get("name") or f"job-{job_id}")
            status = str(job.get("status") or "unknown")
            conclusion = str(job.get("conclusion") or "")
            if not run_is_failed or status != "completed" or conclusion in ("success", "skipped"):
                classification = "pending" if status != "completed" or run.get("status") != "completed" else "not_failed"
                rationale = "The latest workflow attempt is not a failed run/job; no retry is indicated."
                excerpt = ""
                retry = False
            elif conclusion == "cancelled":
                classification = "cancelled"
                rationale = "Cancelled jobs are not acceptance evidence and are not retried as product failures."
                excerpt = _excerpt(logs_by_job.get(job_id, ""))
                retry = False
            else:
                log = logs_by_job.get(job_id, "")
                classification, rationale = classify_failure(log)
                excerpt = _excerpt(log)
                retry = classification in ("transient_dependency", "runner_infrastructure")
                if retry:
                    retry_ids.append(job_id)
                else:
                    stop_reasons.append(f"Job {job_id} ({name}) requires diagnosis; classification={classification}.")
            job_findings.append(JobFinding(job_id, name, conclusion or status, classification, retry, rationale, excerpt))

    if required_state != "success":
        stop_reasons.append(f"Required check {required_check!r} is {required_state}, not success.")
    if not workflow_runs:
        stop_reasons.append("No workflow runs were returned for the exact head SHA.")
    state = "success" if required_state == "success" and not stop_reasons else "needs_attention"
    if retry_ids:
        state = "retry_eligible"
    return CIFeedbackReport(
        expected_head_sha, current_head_sha, state, required_check, required_state,
        tuple(sorted(set(run_ids))), tuple(job_findings), tuple(sorted(set(artifact_names))),
        tuple(sorted(set(retry_ids))), " ".join(stop_reasons) if stop_reasons else "All exact-head evidence gates passed.",
    )


def retry_is_allowed(
    *,
    expected_head_sha: str,
    current_head_sha: str,
    run_head_sha: str,
    job_conclusion: str,
    classification: str,
) -> bool:
    """Guard a single failed-job retry; never dispatch workflows or retry source defects."""
    return (
        bool(SHA40.fullmatch(expected_head_sha))
        and expected_head_sha == current_head_sha == run_head_sha
        and job_conclusion == "failure"
        and classification in ("transient_dependency", "runner_infrastructure")
    )


class CIFeedbackService:
    """Read-only exact-head inspection plus an explicit, guarded failed-job retry step."""

    def __init__(self, port: Any, required_check: str = REQUIRED_CHECK) -> None:
        self.port = port
        self.required_check = required_check

    @staticmethod
    def _collect(fetch_page: Any, max_pages: int = 100) -> list[Mapping[str, Any]]:
        items: list[Mapping[str, Any]] = []
        cursor = None
        seen = set()
        for _ in range(max_pages):
            page = fetch_page(cursor)
            items.extend(page.items)
            if not page.next_url:
                return items
            if page.next_url in seen:
                raise RuntimeError("CI evidence pagination loop detected")
            seen.add(page.next_url)
            cursor = page.next_url
        raise RuntimeError("CI evidence pagination exceeded its safety limit")

    def inspect_branch(self, branch: str, expected_head_sha: str) -> CIFeedbackReport:
        current_sha = self.port.get_branch_sha(branch) or ""
        if not SHA40.fullmatch(current_sha):
            raise ValueError("Current branch head could not be established")
        checks = self._collect(lambda cursor: self.port.list_check_runs(expected_head_sha, cursor))
        runs = self._collect(lambda cursor: self.port.list_workflow_runs_for_commit(expected_head_sha, cursor))
        jobs_by_run: dict[int, Sequence[Mapping[str, Any]]] = {}
        artifacts_by_run: dict[int, Sequence[Mapping[str, Any]]] = {}
        logs_by_job: dict[int, str] = {}
        for run in runs:
            run_id = run.get("id")
            if not isinstance(run_id, int) or isinstance(run_id, bool) or run.get("head_sha") != expected_head_sha:
                continue
            jobs = self._collect(lambda cursor, selected=run_id: self.port.list_workflow_jobs(selected, cursor))
            artifacts = self._collect(lambda cursor, selected=run_id: self.port.list_workflow_artifacts(selected, cursor))
            jobs_by_run[run_id] = jobs
            artifacts_by_run[run_id] = artifacts
            for job in jobs:
                job_id = job.get("id")
                if isinstance(job_id, int) and not isinstance(job_id, bool) and job.get("status") == "completed" and job.get("conclusion") == "failure":
                    try:
                        logs_by_job[job_id] = self.port.get_workflow_job_logs(job_id)
                    except Exception:
                        logs_by_job[job_id] = ""
        return analyze_ci_snapshot(
            expected_head_sha=expected_head_sha,
            current_head_sha=current_sha,
            check_runs=checks,
            workflow_runs=runs,
            jobs_by_run=jobs_by_run,
            logs_by_job=logs_by_job,
            artifacts_by_run=artifacts_by_run,
            required_check=self.required_check,
        )

    def retry_transient_failures(self, branch: str, report: CIFeedbackReport) -> tuple[int, ...]:
        """Retry only allowlisted failures after re-reading the branch's exact current head."""
        if report.state != "retry_eligible" or not report.retry_job_ids:
            return ()
        current_sha = self.port.get_branch_sha(branch) or ""
        if current_sha != report.expected_head_sha or current_sha != report.current_head_sha:
            raise ValueError("Branch head changed after inspection; refusing stale CI retry")
        retried = []
        findings = {item.job_id: item for item in report.jobs}
        for job_id in report.retry_job_ids:
            finding = findings[job_id]
            self.port.rerun_failed_job(
                job_id,
                expected_head_sha=report.expected_head_sha,
                current_head_sha=current_sha,
                run_head_sha=report.expected_head_sha,
                job_conclusion=finding.conclusion,
                classification=finding.classification,
            )
            retried.append(job_id)
        return tuple(retried)

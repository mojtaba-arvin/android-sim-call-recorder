"""Deterministic dependency-aware planner for session-sized R&D tasks."""

from __future__ import annotations

import re
from dataclasses import dataclass
from typing import Any, Mapping, Sequence

from .github_sync import ToolGrantPolicy, UnauthorizedActionError


class PlannerError(ValueError):
    """Raised when a plan is ambiguous, cyclic, unsafe, or not session-sized."""


@dataclass(frozen=True)
class AcceptanceCriterion:
    criterion_id: str
    description: str
    verification: str
    evidence_required: tuple[str, ...] = ()


@dataclass(frozen=True)
class PlanStep:
    step_id: str
    description: str
    estimate_minutes: int
    depends_on: tuple[str, ...] = ()

    def __post_init__(self) -> None:
        if not self.step_id.strip() or not self.description.strip():
            raise PlannerError("Plan steps require a stable ID and description")
        if any(not isinstance(item, str) or not item.strip() for item in self.depends_on):
            raise PlannerError("Plan step dependencies must be non-empty IDs")
        if len(set(self.depends_on)) != len(self.depends_on):
            raise PlannerError("Plan step dependencies must be unique")
        if isinstance(self.estimate_minutes, bool) or not isinstance(self.estimate_minutes, int):
            raise PlannerError("Plan step estimate must be an integer")
        if not 5 <= self.estimate_minutes <= 120:
            raise PlannerError("Each plan step must fit a 5–120 minute session")


@dataclass(frozen=True)
class IssueCandidate:
    number: int
    url: str
    title: str
    objective: str
    state: str
    priority: int
    risk: str
    dependencies: tuple[int, ...]
    scope: tuple[str, ...]
    non_goals: tuple[str, ...]
    acceptance_criteria: tuple[AcceptanceCriterion, ...]
    steps: tuple[PlanStep, ...]
    tool_grants: tuple[str, ...]
    approval_gates: tuple[Mapping[str, str], ...]
    verification_checks: tuple[str, ...]
    negative_cases: tuple[str, ...]
    privacy_review_required: bool
    context_snapshot: Mapping[str, Any]

    def __post_init__(self) -> None:
        if (
            isinstance(self.number, bool)
            or not isinstance(self.number, int)
            or self.number < 1
            or not self.url.startswith("https://")
        ):
            raise PlannerError("Issue candidates require a positive issue number and URL")
        if not self.title.strip() or not self.objective.strip():
            raise PlannerError("Issue candidates require a title and observable objective")
        if isinstance(self.priority, bool) or not isinstance(self.priority, int):
            raise PlannerError("Priority must be an integer; lower values are higher priority")
        if self.state not in {"open", "closed"}:
            raise PlannerError(f"Unsupported issue state: {self.state!r}")
        if self.risk not in {"low", "medium", "high", "critical"}:
            raise PlannerError(f"Unsupported risk level: {self.risk!r}")
        if len(set(self.dependencies)) != len(self.dependencies) or any(
            isinstance(item, bool) or not isinstance(item, int) or item < 1
            for item in self.dependencies
        ):
            raise PlannerError("Issue dependencies must be unique positive issue numbers")
        if not self.scope or not self.non_goals or any(
            not isinstance(item, str) or not item.strip() for item in (*self.scope, *self.non_goals)
        ):
            raise PlannerError("Executable tasks require explicit non-empty scope and non-goals")
        if not self.verification_checks or not self.negative_cases:
            raise PlannerError("Executable tasks require checks and negative cases")
        if any(
            not isinstance(item, str) or not item.strip()
            for item in (*self.verification_checks, *self.negative_cases)
        ):
            raise PlannerError("Verification checks and negative cases cannot be empty strings")
        if len(set(self.tool_grants)) != len(self.tool_grants):
            raise PlannerError("Tool grants must be unique")
        if not self.acceptance_criteria:
            raise PlannerError("An executable issue requires acceptance criteria")
        criterion_ids = [item.criterion_id for item in self.acceptance_criteria]
        if len(set(criterion_ids)) != len(criterion_ids):
            raise PlannerError("Acceptance criterion IDs must be unique")
        verification_methods = {
            "automated_test", "ci_check", "manual_review", "official_source",
            "physical_device", "owner_approval",
        }
        if any(
            not re.fullmatch(r"[A-Z0-9][A-Z0-9._-]+", item.criterion_id)
            or not item.description.strip()
            or item.verification not in verification_methods
            for item in self.acceptance_criteria
        ):
            raise PlannerError("Acceptance criteria require schema-valid IDs, descriptions, and verification methods")
        if not self.steps:
            raise PlannerError("An executable issue requires at least one session-sized plan step")
        step_ids = {step.step_id for step in self.steps}
        if len(step_ids) != len(self.steps):
            raise PlannerError("Plan step IDs must be unique")
        for step in self.steps:
            unknown = set(step.depends_on) - step_ids
            if unknown:
                raise PlannerError(f"Step {step.step_id!r} depends on unknown steps: {sorted(unknown)}")
        _validate_step_graph(self.steps)
        try:
            ToolGrantPolicy(self.tool_grants)
        except UnauthorizedActionError as error:
            raise PlannerError(str(error)) from error
        approval_statuses = {"not_required", "requested", "approved", "denied", "blocked"}
        for gate in self.approval_gates:
            if (
                not gate.get("action")
                or not gate.get("reason")
                or gate.get("status") not in approval_statuses
            ):
                raise PlannerError("Approval gates require action, reason, and a schema-valid status")
        _validate_context(self.context_snapshot)


@dataclass(frozen=True)
class PlannedIssue:
    candidate: IssueCandidate
    wave_number: int

    def to_contract(self) -> dict[str, Any]:
        candidate = self.candidate
        return {
            "schema_version": "1.0.0",
            "task_id": f"issue-{candidate.number}-wave-{self.wave_number}",
            "issue": {"number": candidate.number, "url": candidate.url},
            "repository": "mojtaba-arvin/android-sim-call-recorder",
            "context_snapshot": dict(candidate.context_snapshot),
            "objective": candidate.objective,
            "scope": list(candidate.scope),
            "non_goals": list(candidate.non_goals),
            "risk": candidate.risk,
            "dependencies": [
                {
                    "number": dependency,
                    "url": f"https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/{dependency}",
                }
                for dependency in candidate.dependencies
            ],
            "acceptance_criteria": [
                {
                    "id": item.criterion_id,
                    "description": item.description,
                    "verification": item.verification,
                    "evidence_required": list(item.evidence_required),
                    "status": "pending",
                }
                for item in candidate.acceptance_criteria
            ],
            "tool_grants": list(candidate.tool_grants),
            "forbidden_actions": [
                "write_default_branch",
                "merge_pull_request",
                "enable_auto_merge",
                "bypass_ruleset",
                "change_branch_protection",
                "change_repository_permissions",
                "read_or_write_secrets",
                "publish_release",
                "create_release_tag",
                "publish_apk_or_aar",
                "change_consent_policy",
                "change_privacy_policy",
                "accept_external_license",
                "claim_unverified_device_support",
                "upload_call_audio",
            ],
            "approval_gates": [dict(item) for item in candidate.approval_gates],
            "plan": [
                {
                    "step_id": step.step_id,
                    "description": step.description,
                    "estimate_minutes": step.estimate_minutes,
                    "depends_on": list(step.depends_on),
                }
                for step in candidate.steps
            ],
            "verification": {
                "checks": list(candidate.verification_checks),
                "negative_cases": list(candidate.negative_cases),
                "privacy_review_required": candidate.privacy_review_required,
            },
            "state": "ready",
        }


@dataclass(frozen=True)
class BlockedIssue:
    issue_number: int
    reason: str


@dataclass(frozen=True)
class PlannerResult:
    waves: tuple[tuple[PlannedIssue, ...], ...]
    blocked: tuple[BlockedIssue, ...]

    @property
    def next_wave(self) -> tuple[PlannedIssue, ...]:
        return self.waves[0] if self.waves else ()


def _validate_context(context: Mapping[str, Any]) -> None:
    required = {"captured_at", "base_sha", "branch", "active_pr", "ci_runs"}
    if not required.issubset(context):
        raise PlannerError(f"Context snapshot is missing fields: {sorted(required - set(context))}")
    if not re.fullmatch(r"[0-9a-f]{40}", str(context.get("base_sha") or "")):
        raise PlannerError("Context snapshot base_sha must be an exact 40-character SHA")
    if not str(context.get("captured_at") or "").strip() or not str(context.get("branch") or "").strip():
        raise PlannerError("Context snapshot requires capture time and branch")
    if context.get("active_pr") is not None and (
        isinstance(context.get("active_pr"), bool) or not isinstance(context.get("active_pr"), int)
    ):
        raise PlannerError("Context snapshot active_pr must be an integer or null")
    if not isinstance(context.get("ci_runs"), list):
        raise PlannerError("Context snapshot ci_runs must be a list")
    for run in context["ci_runs"]:
        if (
            not isinstance(run, Mapping)
            or isinstance(run.get("run_id"), bool)
            or not isinstance(run.get("run_id"), int)
            or run["run_id"] < 1
            or not re.fullmatch(r"[0-9a-f]{40}", str(run.get("head_sha") or ""))
            or run.get("status") not in {"queued", "in_progress", "completed", "unknown"}
            or (
                "conclusion" in run
                and run.get("conclusion") not in {
                    "success", "failure", "cancelled", "skipped", "timed_out",
                    "action_required", "neutral", "unknown", None,
                }
            )
        ):
            raise PlannerError("Every CI context entry requires run_id, exact head_sha, and valid status")


def _validate_step_graph(steps: Sequence[PlanStep]) -> None:
    by_id = {step.step_id: step for step in steps}
    visiting: set[str] = set()
    visited: set[str] = set()

    def visit(step_id: str) -> None:
        if step_id in visiting:
            raise PlannerError(f"Plan step dependency cycle detected at {step_id!r}")
        if step_id in visited:
            return
        visiting.add(step_id)
        for dependency in by_id[step_id].depends_on:
            visit(dependency)
        visiting.remove(step_id)
        visited.add(step_id)

    for step_id in by_id:
        visit(step_id)


def _paths_overlap(left: Sequence[str], right: Sequence[str]) -> bool:
    for first in left:
        normalized_first = first.strip("/").casefold()
        for second in right:
            normalized_second = second.strip("/").casefold()
            if (
                normalized_first == normalized_second
                or normalized_first.startswith(normalized_second + "/")
                or normalized_second.startswith(normalized_first + "/")
            ):
                return True
    return False


class DependencyAwarePlanner:
    """Produces deterministic independent waves; it never executes or closes tasks."""

    def plan(
        self,
        candidates: Sequence[IssueCandidate],
        completed_issue_numbers: Sequence[int] = (),
        max_parallel: int = 3,
    ) -> PlannerResult:
        if not 1 <= max_parallel <= 10:
            raise PlannerError("max_parallel must be between 1 and 10")
        by_number: dict[int, IssueCandidate] = {}
        for candidate in candidates:
            if candidate.number in by_number:
                raise PlannerError(f"Duplicate issue candidate #{candidate.number}")
            by_number[candidate.number] = candidate

        completed = set(completed_issue_numbers)
        completed.update(
            candidate.number for candidate in candidates if candidate.state == "closed"
        )
        blocked: list[BlockedIssue] = []
        remaining: dict[int, IssueCandidate] = {}

        for candidate in candidates:
            if candidate.state == "closed" or candidate.number in completed:
                continue
            missing = [
                dependency
                for dependency in candidate.dependencies
                if dependency not in completed and dependency not in by_number
            ]
            if missing:
                blocked.append(
                    BlockedIssue(candidate.number, f"Missing or untracked dependencies: {missing}")
                )
                continue
            if not candidate.acceptance_criteria or not candidate.steps:
                blocked.append(BlockedIssue(candidate.number, "Acceptance criteria or plan steps are missing"))
                continue
            remaining[candidate.number] = candidate

        waves: list[tuple[PlannedIssue, ...]] = []
        while remaining:
            ready = [
                candidate
                for candidate in remaining.values()
                if all(dependency in completed for dependency in candidate.dependencies)
            ]
            if not ready:
                cycle_numbers = sorted(remaining)
                blocked.extend(
                    BlockedIssue(number, "Dependency cycle or dependency blocked by another unresolved issue")
                    for number in cycle_numbers
                )
                break

            ready.sort(key=lambda item: (item.priority, item.number))
            selected: list[IssueCandidate] = []
            for candidate in ready:
                if len(selected) >= max_parallel:
                    break
                if any(_paths_overlap(candidate.scope, existing.scope) for existing in selected):
                    continue
                selected.append(candidate)

            if not selected:
                selected.append(ready[0])

            wave_number = len(waves) + 1
            waves.append(tuple(PlannedIssue(item, wave_number) for item in selected))
            for item in selected:
                completed.add(item.number)
                remaining.pop(item.number, None)

        return PlannerResult(
            waves=tuple(waves),
            blocked=tuple(sorted(blocked, key=lambda item: item.issue_number)),
        )

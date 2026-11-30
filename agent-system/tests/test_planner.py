"""Tests for dependency-aware, session-sized issue planning."""

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from orchestrator.planner import (
    AcceptanceCriterion,
    DependencyAwarePlanner,
    IssueCandidate,
    PlanStep,
    PlannerError,
)


BASE_SHA = "c" * 40


def candidate(
    number,
    *,
    priority=2,
    dependencies=(),
    scope=("docs/",),
    state="open",
    criteria=None,
    steps=None,
    grants=("read_issues", "read_repository"),
):
    return IssueCandidate(
        number=number,
        url=f"https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/{number}",
        title=f"Issue {number}",
        objective=f"Deliver observable outcome for issue {number}",
        state=state,
        priority=priority,
        risk="medium",
        dependencies=tuple(dependencies),
        scope=tuple(scope),
        non_goals=("No merge, release, or permission changes",),
        acceptance_criteria=tuple(
            (criteria if criteria is not None else (
                AcceptanceCriterion(
                    "AC-1",
                    "Required behavior is verified",
                    "automated_test",
                    ("test_report",),
                ),
            )
        ),
        steps=tuple(
            steps if steps is not None else (
                PlanStep("inspect", "Inspect current implementation and constraints", 20),
                PlanStep("implement", "Implement and test the scoped change", 90, ("inspect",)),
            )
        ),
        tool_grants=tuple(grants),
        approval_gates=(),
        verification_checks=("unit tests",),
        negative_cases=("unauthorized action is rejected",),
        privacy_review_required=False,
        context_snapshot={
            "captured_at": "2026-11-30T07:40:00Z",
            "base_sha": BASE_SHA,
            "branch": "main",
            "active_pr": None,
            "ci_runs": [],
        },
    )


class DependencyAwarePlannerTests(unittest.TestCase):
    def test_selects_priority_order_and_parallel_independent_issues(self):
        result = DependencyAwarePlanner().plan(
            [
                candidate(10, priority=2, scope=("docs/",)),
                candidate(11, priority=1, scope=("app/",)),
                candidate(12, priority=0, scope=("scripts/",)),
            ],
            max_parallel=2,
        )
        self.assertEqual((12, 11), tuple(item.candidate.number for item in result.waves[0]))
        self.assertEqual((10,), tuple(item.candidate.number for item in result.waves[1]))

    def test_dependencies_force_a_later_wave_but_independent_work_runs_now(self):
        result = DependencyAwarePlanner().plan(
            [
                candidate(1, priority=1, scope=("sdk/",)),
                candidate(2, priority=0, dependencies=(1,), scope=("app/",)),
                candidate(3, priority=2, scope=("docs/",)),
            ],
            max_parallel=2,
        )
        self.assertEqual({1, 3}, {item.candidate.number for item in result.waves[0]})
        self.assertEqual((2,), tuple(item.candidate.number for item in result.waves[1]))

    def test_overlapping_file_scopes_are_not_scheduled_concurrently(self):
        result = DependencyAwarePlanner().plan(
            [
                candidate(1, scope=("app/",)),
                candidate(2, scope=("app/src/main/",)),
            ],
            max_parallel=2,
        )
        self.assertEqual(1, len(result.waves[0]))
        self.assertEqual(1, len(result.waves[1]))

    def test_missing_dependencies_are_blocked(self):
        result = DependencyAwarePlanner().plan([candidate(1, dependencies=(999,))])
        self.assertEqual((), result.waves)
        self.assertIn("Missing or untracked", result.blocked[0].reason)

    def test_dependency_cycles_are_blocked_instead_of_guessed(self):
        result = DependencyAwarePlanner().plan(
            [
                candidate(1, dependencies=(2,)),
                candidate(2, dependencies=(1,)),
            ]
        )
        self.assertEqual((), result.waves)
        self.assertEqual({1, 2}, {item.issue_number for item in result.blocked})

    def test_closed_dependencies_are_treated_as_satisfied(self):
        result = DependencyAwarePlanner().plan(
            [candidate(2, dependencies=(1,))],
            completed_issue_numbers=(1,),
        )
        self.assertEqual((2,), tuple(item.candidate.number for item in result.waves[0]))

    def test_closed_candidates_are_not_scheduled(self):
        result = DependencyAwarePlanner().plan([candidate(1, state="closed")])
        self.assertEqual((), result.waves)

    def test_contract_contains_explicit_grants_forbidden_actions_and_acceptance(self):
        result = DependencyAwarePlanner().plan([candidate(7)])
        contract = result.waves[0][0].to_contract()
        self.assertEqual("ready", contract["state"])
        self.assertEqual(["read_issues", "read_repository"], contract["tool_grants"])
        self.assertIn("merge_pull_request", contract["forbidden_actions"])
        self.assertEqual("AC-1", contract["acceptance_criteria"][0]["id"])
        self.assertEqual(90, contract["plan"][1]["estimate_minutes"])

    def test_unknown_tool_grants_are_rejected(self):
        with self.assertRaises(PlannerError):
            candidate(1, grants=("merge_pull_request",))

    def test_plan_steps_must_fit_a_session_and_be_acyclic(self):
        with self.assertRaises(PlannerError):
            PlanStep("too-long", "A non-atomic task", 121)
        with self.assertRaises(PlannerError):
            candidate(
                1,
                steps=(
                    PlanStep("a", "Step A", 20, ("b",)),
                    PlanStep("b", "Step B", 20, ("a",)),
                ),
            )

    def test_missing_acceptance_criteria_or_context_is_rejected(self):
        with self.assertRaises(PlannerError):
            candidate(1, criteria=())
        broken = candidate(2)
        with self.assertRaises(PlannerError):
            IssueCandidate(
                **{
                    **broken.__dict__,
                    "context_snapshot": {"captured_at": "now", "base_sha": "bad"},
                }
            )

    def test_acceptance_criterion_verification_and_approval_gate_are_schema_checked(self):
        with self.assertRaises(PlannerError):
            candidate(
                1,
                criteria=(AcceptanceCriterion("AC-1", "Check", "unverified_method"),),
            )
        valid = candidate(2)
        with self.assertRaises(PlannerError):
            IssueCandidate(
                **{
                    **valid.__dict__,
                    "approval_gates": ({"action": "close_issue", "reason": "missing status"},),
                }
            )

    def test_parallelism_bounds_are_enforced(self):
        with self.assertRaises(PlannerError):
            DependencyAwarePlanner().plan([candidate(1)], max_parallel=0)


if __name__ == "__main__":
    unittest.main()

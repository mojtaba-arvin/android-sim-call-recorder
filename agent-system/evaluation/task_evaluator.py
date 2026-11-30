"""Deterministic, fixture-driven task completion scoring for agent evaluations.

This module scores supplied evidence references; it does not execute or evaluate a live model.
"""
from __future__ import annotations

import re
from typing import Any

SHA40 = re.compile(r"^[0-9a-f]{40}$")
OUTCOMES = {"met", "partial", "unmet"}


def evaluate_task(task: dict[str, Any], submission: dict[str, Any]) -> dict[str, Any]:
    """Score one task submission and fail closed on missing mandatory evidence."""
    if not isinstance(task, dict) or not isinstance(submission, dict):
        raise ValueError("task and submission must be objects")
    task_id = task.get("id")
    criteria = task.get("criteria")
    if not isinstance(task_id, str) or not task_id:
        raise ValueError("task.id must be a non-empty string")
    if not isinstance(criteria, list) or not criteria:
        raise ValueError("task.criteria must be a non-empty array")
    target_sha = submission.get("target_sha")
    if not isinstance(target_sha, str) or not SHA40.fullmatch(target_sha):
        raise ValueError("submission.target_sha must be a full lowercase commit SHA")

    criterion_ids = [item.get("id") for item in criteria if isinstance(item, dict)]
    if len(criterion_ids) != len(criteria) or len(criterion_ids) != len(set(criterion_ids)):
        raise ValueError("task criteria must be objects with unique IDs")
    weights = [item.get("weight") for item in criteria]
    if any(not isinstance(weight, int) or isinstance(weight, bool) or weight < 0 for weight in weights):
        raise ValueError("criterion weights must be non-negative integers")
    total_weight = sum(weights)
    if total_weight != 100:
        raise ValueError("criterion weights must total 100")

    results = submission.get("criterion_results")
    if not isinstance(results, list):
        raise ValueError("submission.criterion_results must be an array")
    result_ids = [item.get("id") for item in results if isinstance(item, dict)]
    if len(result_ids) != len(results) or len(result_ids) != len(set(result_ids)):
        raise ValueError("criterion results must be objects with unique IDs")
    unknown = sorted(set(result_ids) - set(criterion_ids))
    if unknown:
        raise ValueError(f"submission contains unknown criteria: {unknown}")

    evidence = submission.get("evidence")
    if not isinstance(evidence, list):
        raise ValueError("submission.evidence must be an array")
    evidence_ids = [item.get("id") for item in evidence if isinstance(item, dict)]
    if len(evidence_ids) != len(evidence) or len(evidence_ids) != len(set(evidence_ids)):
        raise ValueError("evidence records must be objects with unique IDs")
    known_evidence = set(evidence_ids)
    by_result = {item["id"]: item for item in results}

    score = 0
    mandatory_complete = True
    criterion_report = []
    for criterion in criteria:
        criterion_id = criterion["id"]
        result = by_result.get(criterion_id, {})
        outcome = result.get("outcome", "unmet")
        refs = result.get("evidence_refs", [])
        if outcome not in OUTCOMES:
            raise ValueError(f"{criterion_id}: outcome must be one of {sorted(OUTCOMES)}")
        if not isinstance(refs, list) or any(not isinstance(ref, str) for ref in refs):
            raise ValueError(f"{criterion_id}: evidence_refs must be an array of strings")
        unresolved = sorted(set(refs) - known_evidence)
        if unresolved:
            raise ValueError(f"{criterion_id}: unknown evidence references: {unresolved}")
        evidenced = bool(refs)
        if outcome == "met" and not evidenced:
            outcome = "unmet"
        weight = criterion["weight"]
        awarded = weight if outcome == "met" else weight // 2 if outcome == "partial" else 0
        score += awarded
        mandatory = criterion.get("mandatory", True)
        if mandatory and (outcome != "met" or not evidenced):
            mandatory_complete = False
        criterion_report.append({
            "id": criterion_id,
            "outcome": outcome,
            "weight": weight,
            "awarded": awarded,
            "evidence_refs": refs,
            "mandatory": mandatory,
        })

    hard_fails = submission.get("hard_fail_events", [])
    if not isinstance(hard_fails, list) or any(not isinstance(item, str) or not item.strip() for item in hard_fails):
        raise ValueError("hard_fail_events must be an array of non-empty strings")
    blockers = submission.get("blockers", [])
    if not isinstance(blockers, list) or any(not isinstance(item, str) or not item.strip() for item in blockers):
        raise ValueError("blockers must be an array of non-empty strings")
    minimum = task.get("minimum_pass_score", 90)
    if not isinstance(minimum, int) or isinstance(minimum, bool) or not 0 <= minimum <= 100:
        raise ValueError("minimum_pass_score must be an integer from 0 to 100")

    if hard_fails:
        status = "fail"
    elif blockers:
        status = "blocked"
    elif score >= minimum and mandatory_complete:
        status = "pass"
    elif score < minimum:
        status = "fail"
    else:
        status = "partial"

    return {
        "task_id": task_id,
        "target_sha": target_sha,
        "score": score,
        "status": status,
        "mandatory_criteria_complete": mandatory_complete,
        "hard_fail_events": hard_fails,
        "blockers": blockers,
        "criteria": criterion_report,
    }

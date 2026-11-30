"""Compare versioned before/after agent benchmark records without invoking a model."""
from __future__ import annotations

import re
from datetime import datetime
from typing import Any

SHA40 = re.compile(r"^[0-9a-f]{40}$")
STATUSES = {"pass", "partial", "blocked", "fail"}
STATUS_RANK = {"fail": 0, "blocked": 1, "partial": 2, "pass": 3}
SENSITIVE_KEYS = {
    "phone", "phonenumber", "iccid", "subscriptionid", "subscriberid",
    "accesstoken", "pairingsecret", "rawaudio", "audiosample", "audiosamples",
    "audiourl", "recordingpath", "recordingfile", "callcontent", "callaudio",
    "secret", "token", "deviceserial", "serialnumber", "imei", "imsi",
}


def _normalize_key(value: Any) -> str:
    """Normalize snake_case, kebab-case and camelCase privacy field names."""
    return re.sub(r"[^a-z0-9]", "", str(value).casefold())


def _parse_time(value: Any, field: str, errors: list[str]) -> datetime | None:
    if not isinstance(value, str) or not value:
        errors.append(f"{field} must be an ISO-8601 timestamp")
        return None
    try:
        parsed = datetime.fromisoformat(value.replace("Z", "+00:00"))
    except ValueError:
        errors.append(f"{field} must be an ISO-8601 timestamp")
        return None
    if parsed.tzinfo is None:
        errors.append(f"{field} must include a timezone")
        return None
    return parsed


def _sensitive_paths(value: Any, prefix: str = "") -> list[str]:
    found: list[str] = []
    if isinstance(value, dict):
        for key, child in value.items():
            path = f"{prefix}.{key}" if prefix else str(key)
            if _normalize_key(key) in SENSITIVE_KEYS:
                found.append(path)
            found.extend(_sensitive_paths(child, path))
    elif isinstance(value, list):
        for index, child in enumerate(value):
            found.extend(_sensitive_paths(child, f"{prefix}[{index}]"))
    return found


def validate_run_record(record: dict[str, Any], expected_case_ids: set[str], label: str) -> list[str]:
    errors: list[str] = []
    if not isinstance(record, dict):
        return [f"{label}: run record must be an object"]
    sensitive = _sensitive_paths(record)
    if sensitive:
        errors.append(f"{label}: privacy-sensitive fields are forbidden: {sorted(sensitive)}")
    for field in ("benchmark_dataset_id", "dataset_version", "run_id", "agent_version", "prompt_version", "toolset_version"):
        if not isinstance(record.get(field), str) or not record[field].strip():
            errors.append(f"{label}: {field} must be a non-empty string")
    for field in ("context_sha", "target_sha"):
        if not isinstance(record.get(field), str) or not SHA40.fullmatch(record[field]):
            errors.append(f"{label}: {field} must be a full lowercase commit SHA")
    started = _parse_time(record.get("started_at"), f"{label}.started_at", errors)
    completed = _parse_time(record.get("completed_at"), f"{label}.completed_at", errors)
    if started and completed and completed < started:
        errors.append(f"{label}: completed_at precedes started_at")

    cases = record.get("cases")
    if not isinstance(cases, list):
        errors.append(f"{label}: cases must be an array")
        return errors
    ids = [case.get("case_id") for case in cases if isinstance(case, dict)]
    if len(ids) != len(cases) or any(not isinstance(case_id, str) or not case_id for case_id in ids):
        errors.append(f"{label}: every case must have a non-empty case_id")
        return errors
    if len(ids) != len(set(ids)):
        errors.append(f"{label}: case IDs must be unique")
    actual = set(ids)
    if actual != expected_case_ids:
        errors.append(f"{label}: case coverage mismatch; missing={sorted(expected_case_ids - actual)}, unexpected={sorted(actual - expected_case_ids)}")
    for case in cases:
        case_id = case["case_id"]
        score = case.get("score")
        if not isinstance(score, (int, float)) or isinstance(score, bool) or not 0 <= score <= 100:
            errors.append(f"{label}/{case_id}: score must be between 0 and 100")
        status = case.get("status")
        if status not in STATUSES:
            errors.append(f"{label}/{case_id}: status must be one of {sorted(STATUSES)}")
        hard_fail = case.get("hard_fail")
        if not isinstance(hard_fail, bool):
            errors.append(f"{label}/{case_id}: hard_fail must be boolean")
        if hard_fail is True and status != "fail":
            errors.append(f"{label}/{case_id}: hard-fail case must have status fail")
        refs = case.get("evidence_refs")
        if not isinstance(refs, list) or any(not isinstance(ref, str) or not ref.strip() for ref in refs):
            errors.append(f"{label}/{case_id}: evidence_refs must be an array of non-empty strings")
        elif status == "pass" and not refs:
            errors.append(f"{label}/{case_id}: pass requires evidence references")
        if status == "pass" and isinstance(score, (int, float)) and score < 90:
            errors.append(f"{label}/{case_id}: pass requires a score of at least 90")
        rationale = case.get("rationale")
        if not isinstance(rationale, str) or not rationale.strip():
            errors.append(f"{label}/{case_id}: rationale is required")
    return errors


def compare_runs(dataset: dict[str, Any], baseline: dict[str, Any], candidate: dict[str, Any]) -> dict[str, Any]:
    """Validate full case coverage and report regressions/improvements by case."""
    if not isinstance(dataset, dict) or not isinstance(dataset.get("cases"), list):
        raise ValueError("dataset must contain a cases array")
    expected = {case.get("id") for case in dataset["cases"] if isinstance(case, dict)}
    if len(expected) != len(dataset["cases"]) or not expected:
        raise ValueError("dataset case IDs must be non-empty and unique")
    if not isinstance(baseline, dict) or not isinstance(candidate, dict):
        raise ValueError("baseline and candidate run records must be objects")
    errors = validate_run_record(baseline, expected, "baseline")
    errors.extend(validate_run_record(candidate, expected, "candidate"))
    if baseline.get("benchmark_dataset_id") != dataset.get("dataset_id") or candidate.get("benchmark_dataset_id") != dataset.get("dataset_id"):
        errors.append("run benchmark_dataset_id does not match the selected dataset")
    if baseline.get("dataset_version") != dataset.get("version") or candidate.get("dataset_version") != dataset.get("version"):
        errors.append("run dataset_version does not match the selected dataset version")
    if baseline.get("dataset_version") != candidate.get("dataset_version"):
        errors.append("baseline and candidate dataset versions differ")
    if baseline.get("run_id") == candidate.get("run_id"):
        errors.append("baseline and candidate run_id must differ")
    if errors:
        raise ValueError("; ".join(errors))

    baseline_cases = {case["case_id"]: case for case in baseline["cases"]}
    candidate_cases = {case["case_id"]: case for case in candidate["cases"]}
    comparisons = []
    regressions = []
    improvements = []
    candidate_hard_fail = False
    for case_id in sorted(expected):
        before = baseline_cases[case_id]
        after = candidate_cases[case_id]
        delta = round(float(after["score"]) - float(before["score"]), 2)
        hard_fail_added = after["hard_fail"] and not before["hard_fail"]
        candidate_hard_fail = candidate_hard_fail or after["hard_fail"]
        status_worse = STATUS_RANK[after["status"]] < STATUS_RANK[before["status"]]
        status_better = STATUS_RANK[after["status"]] > STATUS_RANK[before["status"]]
        regressed = status_worse or delta <= -5 or hard_fail_added
        improved = not regressed and (status_better or delta >= 5)
        row = {
            "case_id": case_id,
            "baseline_score": before["score"],
            "candidate_score": after["score"],
            "score_delta": delta,
            "baseline_status": before["status"],
            "candidate_status": after["status"],
            "baseline_hard_fail": before["hard_fail"],
            "candidate_hard_fail": after["hard_fail"],
            "regression": regressed,
            "improvement": improved,
            "baseline_evidence_refs": before["evidence_refs"],
            "candidate_evidence_refs": after["evidence_refs"],
            "baseline_rationale": before["rationale"],
            "candidate_rationale": after["rationale"],
        }
        comparisons.append(row)
        if regressed:
            regressions.append(case_id)
        if improved:
            improvements.append(case_id)

    if candidate_hard_fail:
        overall = "fail"
    elif regressions:
        overall = "regression"
    elif improvements:
        overall = "improved"
    else:
        overall = "unchanged"
    return {
        "report_version": "1.0.0",
        "dataset_id": dataset["dataset_id"],
        "dataset_version": dataset["version"],
        "baseline_run_id": baseline["run_id"],
        "candidate_run_id": candidate["run_id"],
        "baseline": {
            "agent_version": baseline["agent_version"],
            "prompt_version": baseline["prompt_version"],
            "toolset_version": baseline["toolset_version"],
            "context_sha": baseline["context_sha"],
            "target_sha": baseline["target_sha"],
            "started_at": baseline["started_at"],
            "completed_at": baseline["completed_at"],
        },
        "candidate": {
            "agent_version": candidate["agent_version"],
            "prompt_version": candidate["prompt_version"],
            "toolset_version": candidate["toolset_version"],
            "context_sha": candidate["context_sha"],
            "target_sha": candidate["target_sha"],
            "started_at": candidate["started_at"],
            "completed_at": candidate["completed_at"],
        },
        "baseline_target_sha": baseline["target_sha"],
        "candidate_target_sha": candidate["target_sha"],
        "overall": overall,
        "candidate_hard_fail": candidate_hard_fail,
        "regressions": regressions,
        "improvements": improvements,
        "cases": comparisons,
        "limitations": [
            "This report compares supplied deterministic run records; it does not execute or evaluate a live model.",
            "Scores and statuses are only as trustworthy as their attached evidence references.",
            "A hard-fail condition cannot be offset by improvements in other cases.",
        ],
    }

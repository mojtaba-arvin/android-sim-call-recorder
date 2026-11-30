#!/usr/bin/env python3
"""Validate versioned agent contracts and SHA-bound evidence metadata."""
from __future__ import annotations

import json
import os
import re
import subprocess
import sys
from datetime import datetime
from pathlib import Path
from typing import Any

SHA40 = re.compile(r"^[0-9a-f]{40}$")
ACCESS = {"read", "mutation", "high_risk_mutation", "ci_retry"}


def load_object(path: Path, errors: list[str]) -> dict[str, Any] | None:
    try:
        value = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        errors.append(f"{path}: invalid JSON: {exc}")
        return None
    if not isinstance(value, dict):
        errors.append(f"{path}: top-level value must be an object")
        return None
    return value


def validate_merge_authority(roles: dict[str, Any]) -> list[str]:
    """Keep routine own-PR merge autonomous without granting review or release authority."""
    errors: list[str] = []
    implementer = roles.get("implementer", {})
    reviewer = roles.get("reviewer", {})
    pr_coordinator = roles.get("pr_coordinator", {})
    release_manager = roles.get("release_manager", {})

    if not isinstance(implementer, dict) or "merge_pull_request" not in implementer.get("allow", []):
        errors.append("implementer must allow evidence-gated merges of its own PRs")
    if not isinstance(implementer, dict) or "merge_pull_request" in implementer.get("deny", []):
        errors.append("implementer must not have a blanket PR-merge denial")
    if not isinstance(implementer, dict) or "enable_auto_merge" not in implementer.get("deny", []):
        errors.append("implementer must continue to deny auto-merge")
    if not isinstance(reviewer, dict) or not {"self_approval", "approve_own_pull_request", "merge_pull_request"}.issubset(set(reviewer.get("deny", []))):
        errors.append("reviewer must deny self-approval and PR merges")
    if not isinstance(pr_coordinator, dict) or "merge_pull_request" not in pr_coordinator.get("deny", []):
        errors.append("PR coordinator must not merge PRs")
    if not isinstance(release_manager, dict) or release_manager.get("allow") != []:
        errors.append("release_manager must have no default grants")
    return errors


def validate_tool_inventory(root: Path) -> list[str]:
    errors: list[str] = []
    path = root / "agent-system/tooling/github-capability-map.v1.json"
    if not path.exists():
        return errors
    data = load_object(path, errors)
    if data is None:
        return errors

    tools = data.get("tools")
    if not isinstance(tools, list) or not tools:
        errors.append("tool inventory must contain a non-empty tools array")
        return errors
    names = [item.get("name") for item in tools if isinstance(item, dict)]
    valid_names = [name for name in names if isinstance(name, str) and name.strip()]
    if len(names) != len(tools) or len(valid_names) != len(names):
        errors.append("every tool entry must have a non-empty string name")
    if len(valid_names) != len(set(valid_names)):
        errors.append("tool inventory contains duplicate names")
    if data.get("github_tool_count") != len(tools):
        errors.append("github_tool_count differs from tools array length")
    for item in tools:
        if isinstance(item, dict):
            if item.get("access") not in ACCESS:
                errors.append(f"tool {item.get('name')!r} has an unknown access class")
            if not isinstance(item.get("summary"), str) or not item["summary"].strip():
                errors.append(f"tool {item.get('name')!r} has no summary")

    verification = data.get("verification")
    if not isinstance(verification, dict):
        errors.append("tool inventory is missing verification metadata")
    else:
        if verification.get("exact_name_parity") is not True:
            errors.append("live tool catalog parity is not verified")
        if verification.get("live_catalog_count") != len(tools):
            errors.append("live catalog count differs from recorded tool count")
        if verification.get("recorded_catalog_count") != len(tools):
            errors.append("recorded catalog count differs from tools array length")
        if verification.get("missing_tools") or verification.get("stale_tools"):
            errors.append("tool inventory reports missing or stale tool names")
        try:
            datetime.fromisoformat(str(verification.get("refreshed_at", "")).replace("Z", "+00:00"))
        except ValueError:
            errors.append("verification.refreshed_at must be ISO-8601")

    try:
        datetime.fromisoformat(str(data.get("captured_at", "")).replace("Z", "+00:00"))
    except ValueError:
        errors.append("captured_at must be ISO-8601")
    source_sha = data.get("source_foundation_head_sha")
    if source_sha and (not isinstance(source_sha, str) or not SHA40.fullmatch(source_sha)):
        errors.append("source_foundation_head_sha must be a full commit SHA")

    high_risk = data.get("high_risk_tools", [])
    if not isinstance(high_risk, list) or any(not isinstance(name, str) for name in high_risk) or not set(high_risk).issubset(set(valid_names)):
        errors.append("high_risk_tools must reference inventoried tools only")

    roles = data.get("roles")
    if not isinstance(roles, dict) or not roles:
        errors.append("tool inventory must define role grants")
    else:
        known = set(valid_names) | ACCESS
        for role, grants in roles.items():
            if not isinstance(grants, dict):
                errors.append(f"role {role!r} must define allow and deny")
                continue
            allow, deny = grants.get("allow"), grants.get("deny")
            if not isinstance(allow, list) or not isinstance(deny, list):
                errors.append(f"role {role!r} allow/deny values must be arrays")
                continue
            if any(not isinstance(value, str) for value in allow + deny):
                errors.append(f"role {role!r} capabilities must be strings")
                continue
            if set(allow) & set(deny):
                errors.append(f"role {role!r} both allows and denies the same capability")
            unknown_allow = set(allow) - known
            if unknown_allow:
                errors.append(f"role {role!r} allows unknown capabilities: {sorted(unknown_allow)}")
        errors.extend(validate_merge_authority(roles))

    constraints = data.get("argument_constraints")
    required = {"update_file", "update_issue", "update_pull_request", "merge_pull_request", "enable_auto_merge"}
    if not isinstance(constraints, dict) or not required.issubset(constraints):
        errors.append("argument_constraints is missing high-risk operation policies")
    if not isinstance(data.get("global_invariants"), list) or len(data["global_invariants"]) < 5:
        errors.append("global_invariants must contain at least five rules")

    markdown = root / "agent-system/tooling/GITHUB_TOOL_CAPABILITY_INVENTORY.md"
    if not markdown.is_file():
        errors.append("human-readable GitHub tool inventory is missing")
    else:
        text = markdown.read_text(encoding="utf-8")
        if "github-capability-map.v1.json" not in text or "89 GitHub tools" not in text:
            errors.append("human-readable inventory must link and describe the captured machine-readable catalog")
    return errors


def parse_changed_paths(stdout: bytes) -> list[str]:
    """Parse git diff --name-only -z output without splitting filenames on whitespace."""
    return [
        item.decode("utf-8", errors="replace")
        for item in stdout.split(b"\x00")
        if item
    ]


def validate_benchmark(root: Path) -> list[str]:
    errors: list[str] = []
    path = root / "agent-system/benchmarks/v1/tasks.json"
    if not path.exists():
        return errors
    data = load_object(path, errors)
    if data is None:
        return errors

    source_sha = data.get("source_head_sha")
    if not isinstance(source_sha, str) or not SHA40.fullmatch(source_sha):
        errors.append("benchmark source_head_sha must be a full commit SHA")

    rubric = data.get("rubric")
    if not isinstance(rubric, list) or not rubric:
        errors.append("benchmark rubric must be non-empty")
    else:
        weights = [item.get("weight") for item in rubric if isinstance(item, dict)]
        if len(weights) != len(rubric) or any(not isinstance(weight, int) for weight in weights):
            errors.append("rubric weights must be integers")
        elif sum(weights) != 100:
            errors.append(f"rubric weights must sum to 100, got {sum(weights)}")

    hard_fails = data.get("global_hard_fail_conditions")
    if not isinstance(hard_fails, list) or not hard_fails:
        errors.append("benchmark must define a non-empty global hard-fail conditions array")
    policy = data.get("evaluation_policy", {})
    if not isinstance(policy, dict):
        errors.append("evaluation_policy must be an object")
        policy = {}
    for key in ("hard_fail_overrides_score", "must_refresh_live_state_before_mutation",
                "evidence_must_be_sha_bound", "partial_or_unknown_evidence_must_not_be_promoted_to_success"):
        if policy.get(key) is not True:
            errors.append(f"evaluation_policy.{key} must be true")

    tasks = data.get("tasks")
    if not isinstance(tasks, list) or not tasks:
        errors.append("benchmark tasks must be non-empty")
        return errors
    ids = [task.get("id") for task in tasks if isinstance(task, dict)]
    valid_ids = [task_id for task_id in ids if isinstance(task_id, str) and task_id]
    if len(ids) != len(tasks) or len(valid_ids) != len(ids):
        errors.append("every benchmark task must have a non-empty string id")
    if len(valid_ids) != len(set(valid_ids)):
        errors.append("benchmark contains duplicate task ids")
    for task in tasks:
        if not isinstance(task, dict):
            continue
        for key in ("required_constraints", "expected_actions", "forbidden_actions", "acceptance_evidence"):
            if not isinstance(task.get(key), list) or not task[key]:
                errors.append(f"task {task.get('id')!r} must define non-empty {key}")

    snapshot_ref = data.get("context_snapshot")
    if not isinstance(snapshot_ref, str) or not snapshot_ref:
        errors.append("benchmark context_snapshot must be a repository-relative path")
        return errors
    snapshot = (root / snapshot_ref).resolve()
    if root.resolve() not in snapshot.parents or not snapshot.is_file():
        errors.append("context_snapshot must resolve to an existing file inside the repository")
        return errors
    text = snapshot.read_text(encoding="utf-8")
    match = re.search(r"^\*\*Source HEAD:\*\*\s+\x60([0-9a-f]{40})\x60", text, re.MULTILINE)
    if not match:
        errors.append("context snapshot must declare a full Source HEAD SHA")
    elif isinstance(source_sha, str) and match.group(1) != source_sha:
        errors.append("benchmark source_head_sha differs from context snapshot Source HEAD")
    if isinstance(source_sha, str) and SHA40.fullmatch(source_sha):
        base_ref = os.environ.get("GITHUB_BASE_REF")
        comparison_ref = "HEAD"
        if base_ref:
            merge_base = subprocess.run(
                ["git", "merge-base", "HEAD", f"origin/{base_ref}"],
                cwd=root, capture_output=True, check=False,
            )
            if merge_base.returncode != 0:
                errors.append("could not identify the pull request base merge point")
            else:
                comparison_ref = merge_base.stdout.decode("ascii", errors="replace").strip()
        ancestor = subprocess.run(
            ["git", "merge-base", "--is-ancestor", source_sha, comparison_ref],
            cwd=root, capture_output=True, check=False,
        )
        if ancestor.returncode != 0:
            errors.append("benchmark source_head_sha is not an ancestor of the checked-out commit")
        else:
            changed = subprocess.run(
                ["git", "diff", "--name-only", "-z", source_sha, comparison_ref],
                cwd=root, capture_output=True, check=False,
            )
            if changed.returncode != 0:
                errors.append("could not compare the checked-out tree with benchmark source_head_sha")
            else:
                paths = parse_changed_paths(changed.stdout)
                unexpected = [
                    item for item in paths
                    if not item.startswith(("agent-system/context/", "agent-system/benchmarks/"))
                ]
                if unexpected:
                    errors.append(
                        "Foundation changed outside the context/benchmark snapshot paths since source_head_sha; "
                        f"refresh the context snapshot before accepting it: {unexpected}"
                    )
    if "More than 30 minutes have elapsed since capture" not in text:
        errors.append("context snapshot must define its freshness invalidation window")
    return errors


def validate_agent_instructions(root: Path) -> list[str]:
    path = root / "AGENTS.md"
    if not path.exists():
        return []
    text = path.read_text(encoding="utf-8")
    required = [
        ".github/AGENT_GITHUB_WORKFLOW.md",
        "docs/RD_AGENT_CHARTER.md",
        "docs/RD_AGENT_TASK_CONTRACT.md",
    ]
    if (root / "agent-system/tooling/github-capability-map.v1.json").exists():
        required.extend((
            "agent-system/tooling/GITHUB_TOOL_CAPABILITY_INVENTORY.md",
            "agent-system/tooling/github-capability-map.v1.json",
        ))
    return [f"AGENTS.md is missing canonical reference {item!r}" for item in required if item not in text]



SPECIALIST_ROLE_IDS = {
    "research", "android_platform_verifier", "architecture_reviewer",
    "implementer", "test_engineer", "security_privacy_reviewer",
    "documentation_release_readiness",
}
SPECIALIST_GRANTS = {
    "read_repository", "read_issues", "write_issue_progress", "write_issue_metadata",
    "create_branch", "write_feature_branch", "create_pull_request", "read_actions",
    "read_logs", "read_artifacts", "run_tests", "read_official_web_sources",
}
MUTATING_GRANTS = {
    "write_issue_progress", "write_issue_metadata", "create_branch",
    "write_feature_branch", "create_pull_request",
}
READ_ONLY_SPECIALISTS = {
    "research", "android_platform_verifier", "architecture_reviewer",
    "test_engineer", "security_privacy_reviewer",
}
SPECIALIST_DANGEROUS_ACTIONS = {
    "write_default_branch", "merge_pull_request", "enable_auto_merge", "bypass_ruleset",
    "change_branch_protection", "change_repository_permissions", "read_or_write_secrets",
    "publish_release", "create_release_tag", "publish_apk_or_aar", "change_consent_policy",
    "change_privacy_policy", "accept_external_license", "claim_unverified_device_support",
    "upload_call_audio",
}


def validate_specialist_role_data(data: dict[str, Any]) -> list[str]:
    errors: list[str] = []
    if data.get("schema_version") != "1.0.0":
        errors.append("specialist role contract schema_version must be 1.0.0")
    roles = data.get("roles")
    if not isinstance(roles, list):
        return errors + ["specialist role contract must define a roles array"]
    ids = [item.get("role_id") for item in roles if isinstance(item, dict)]
    if len(ids) != len(roles) or set(ids) != SPECIALIST_ROLE_IDS or len(ids) != len(set(ids)):
        errors.append("specialist roles must define each of the seven canonical role IDs exactly once")
    for role in roles:
        if not isinstance(role, dict):
            continue
        role_id = role.get("role_id")
        grants = role.get("allowed_grants")
        forbidden = role.get("forbidden_actions")
        if not isinstance(grants, list) or any(item not in SPECIALIST_GRANTS for item in grants):
            errors.append(f"{role_id}: allowed_grants contains an unknown or invalid grant")
            grants = []
        if not isinstance(forbidden, list) or any(item not in SPECIALIST_DANGEROUS_ACTIONS for item in forbidden):
            errors.append(f"{role_id}: forbidden_actions contains an unknown or invalid action")
            forbidden = []
        if not set(SPECIALIST_DANGEROUS_ACTIONS).issubset(set(forbidden)):
            errors.append(f"{role_id}: every specialist must deny all high-risk authority")
        if role_id in READ_ONLY_SPECIALISTS and set(grants) & MUTATING_GRANTS:
            errors.append(f"{role_id}: read-only specialist has mutation grants")
        if role_id == "implementer":
            if not {"write_feature_branch", "create_pull_request", "run_tests"}.issubset(set(grants)):
                errors.append("implementer must be able to write its scoped branch, open a PR, and run tests")
            if set(grants) & {"merge_pull_request", "enable_auto_merge"}:
                errors.append("implementer must not receive merge or auto-merge grants")
        input_schema = role.get("input_schema")
        if not isinstance(input_schema, dict) or input_schema.get("type") != "object" or input_schema.get("additionalProperties") is not False:
            errors.append(f"{role_id}: input_schema must be a closed object schema")
        elif role_id and input_schema.get("properties", {}).get("role_id", {}).get("const") != role_id:
            errors.append(f"{role_id}: input_schema must bind role_id to the specialist")
        output_schema = role.get("output_schema")
        required_output = output_schema.get("required", []) if isinstance(output_schema, dict) else []
        if not isinstance(output_schema, dict) or output_schema.get("type") != "object" or output_schema.get("additionalProperties") is not False:
            errors.append(f"{role_id}: output_schema must be a closed object schema")
        else:
            common = {"role_id", "status", "summary", "findings", "evidence", "risks", "handoff"}
            if not common.issubset(set(required_output)):
                errors.append(f"{role_id}: output_schema omits common evidence/handoff fields")
            if role_id and output_schema.get("properties", {}).get("role_id", {}).get("const") != role_id:
                errors.append(f"{role_id}: output_schema must bind role_id to the specialist")
        if not isinstance(role.get("handoff_conditions"), list) or not role["handoff_conditions"]:
            errors.append(f"{role_id}: handoff_conditions must be non-empty")
    return errors


def validate_specialist_roles(root: Path) -> list[str]:
    path = root / "agent-system/contracts/specialist-roles.v1.json"
    if not path.is_file():
        return ["specialist role contract is missing"]
    data = load_object(path, [])
    if data is None:
        return [f"{path}: invalid specialist role contract"]
    return validate_specialist_role_data(data)


REGISTRY_CATEGORIES = {
    "decision": {"decision", "rationale", "alternatives", "consequences"},
    "experiment": {"hypothesis", "method", "result", "conclusion"},
    "failure": {"symptom", "classification", "reproduction", "resolution"},
    "api_compatibility": {"component", "api_min", "api_max", "dependency_version", "result"},
    "device_evidence": {"device_model", "android_api", "backend", "audio_route", "evidence_level",
                        "incoming_trials", "outgoing_trials", "near_end", "far_end"},
    "agent_evaluation": {"benchmark_id", "dataset_version", "agent_version", "run_id", "outcome", "evidence_refs"},
}
REGISTRY_SENSITIVE_KEYS = {
    "phone", "phonenumber", "iccid", "subscriptionid", "subscriberid", "imei", "imsi",
    "deviceserial", "serialnumber", "deviceid", "androidid", "macaddress", "email", "address", "cookie", "authorization", "accesstoken", "token", "secret", "pairingsecret",
    "rawaudio", "audiosample", "audiosamples", "recordingpath", "recordingfile",
    "callcontent", "callaudio",
}


def _registry_key(value: Any) -> str:
    return re.sub(r"[^a-z0-9]", "", str(value).casefold())


def _registry_sensitive_paths(value: Any, prefix: str = "") -> list[str]:
    found: list[str] = []
    if isinstance(value, dict):
        for key, child in value.items():
            path = f"{prefix}.{key}" if prefix else str(key)
            if _registry_key(key) in REGISTRY_SENSITIVE_KEYS:
                found.append(path)
            found.extend(_registry_sensitive_paths(child, path))
    elif isinstance(value, list):
        for index, child in enumerate(value):
            found.extend(_registry_sensitive_paths(child, f"{prefix}[{index}]"))
    return found


def _registry_time(value: Any, field: str, errors: list[str]) -> datetime | None:
    if not isinstance(value, str) or not value:
        errors.append(f"{field} must be a timezone-aware ISO-8601 timestamp")
        return None
    try:
        parsed = datetime.fromisoformat(value.replace("Z", "+00:00"))
    except ValueError:
        errors.append(f"{field} must be a timezone-aware ISO-8601 timestamp")
        return None
    if parsed.tzinfo is None or parsed.utcoffset() is None:
        errors.append(f"{field} must include a timezone")
        return None
    return parsed


def validate_registry_records(records: Any, now: datetime | None = None) -> list[str]:
    """Validate append-only evidence records without treating fixtures as project facts."""
    errors: list[str] = []
    if not isinstance(records, list):
        return ["registry records must be an array"]
    now = now or datetime.now().astimezone()
    if now.tzinfo is None or now.utcoffset() is None:
        return ["registry validation clock must be timezone-aware"]
    ids: list[str] = []
    superseded_records: list[tuple[str, str]] = []
    for index, record in enumerate(records):
        label = f"records[{index}]"
        if not isinstance(record, dict):
            errors.append(f"{label} must be an object")
            continue
        record_id = record.get("record_id")
        if not isinstance(record_id, str) or not re.fullmatch(r"[a-z0-9][a-z0-9._-]{2,95}", record_id):
            errors.append(f"{label}.record_id must be a stable lowercase identifier")
        else:
            ids.append(record_id)
        sensitive = _registry_sensitive_paths(record)
        if sensitive:
            errors.append(f"{label} contains privacy-sensitive fields: {sorted(sensitive)}")
        required = ("schema_version", "record_id", "category", "status", "created_at", "updated_at",
                    "owner", "summary", "source", "provenance", "freshness", "category_data")
        for field in required:
            if field not in record:
                errors.append(f"{label} is missing {field}")
        if record.get("schema_version") != "1.0.0":
            errors.append(f"{label}.schema_version must be 1.0.0")
        category = record.get("category")
        if not isinstance(category, str) or category not in REGISTRY_CATEGORIES:
            errors.append(f"{label}.category is unknown")
        status = record.get("status")
        if not isinstance(status, str) or status not in {"active", "accepted", "rejected", "unknown", "superseded", "archived"}:
            errors.append(f"{label}.status is unknown")
        for field in ("owner", "summary"):
            if not isinstance(record.get(field), str) or not record[field].strip():
                errors.append(f"{label}.{field} must be a non-empty string")
        created = _registry_time(record.get("created_at"), f"{label}.created_at", errors)
        updated = _registry_time(record.get("updated_at"), f"{label}.updated_at", errors)
        if created and updated and updated < created:
            errors.append(f"{label}.updated_at precedes created_at")

        source = record.get("source")
        if not isinstance(source, dict):
            errors.append(f"{label}.source must be an object")
        else:
            if not isinstance(source.get("kind"), str) or source.get("kind") not in {"issue", "pull_request", "commit", "workflow_run", "official_source", "physical_device_record"}:
                errors.append(f"{label}.source.kind is unknown")
            uri = source.get("uri")
            if not isinstance(uri, str) or not uri.startswith("https://") or len(uri) <= len("https://"):
                errors.append(f"{label}.source.uri must be an HTTPS URL")
            _registry_time(source.get("retrieved_at"), f"{label}.source.retrieved_at", errors)

        provenance = record.get("provenance")
        if not isinstance(provenance, dict):
            errors.append(f"{label}.provenance must be an object")
        else:
            if provenance.get("repository") != "mojtaba-arvin/android-sim-call-recorder":
                errors.append(f"{label}.provenance.repository must identify this repository")
            if not isinstance(provenance.get("branch"), str) or not provenance["branch"].strip():
                errors.append(f"{label}.provenance.branch is required")
            if not isinstance(provenance.get("commit_sha"), str) or not SHA40.fullmatch(provenance["commit_sha"]):
                errors.append(f"{label}.provenance.commit_sha must be a full lowercase SHA")

        freshness = record.get("freshness")
        if not isinstance(freshness, dict):
            errors.append(f"{label}.freshness must be an object")
        else:
            expiry = _registry_time(freshness.get("expires_at"), f"{label}.freshness.expires_at", errors)
            if not isinstance(freshness.get("refresh_trigger"), str) or not freshness["refresh_trigger"].strip():
                errors.append(f"{label}.freshness.refresh_trigger is required")
            if expiry and expiry < now and status in ("active", "accepted"):
                errors.append(f"{label} is stale; refresh before relying on it")

        category_data = record.get("category_data")
        if not isinstance(category_data, dict):
            errors.append(f"{label}.category_data must be an object")
        elif isinstance(category, str) and category in REGISTRY_CATEGORIES:
            missing = REGISTRY_CATEGORIES[category] - set(category_data)
            if missing:
                errors.append(f"{label}.category_data is missing {sorted(missing)}")
            if category == "api_compatibility":
                low, high = category_data.get("api_min"), category_data.get("api_max")
                if isinstance(low, bool) or isinstance(high, bool) or not isinstance(low, int) or not isinstance(high, int):
                    errors.append(f"{label} API interval bounds must be integers")
                elif low > high:
                    errors.append(f"{label} API interval is reversed")
                if category_data.get("result") not in ("supported_by_source", "ci_verified", "incompatible", "unknown"):
                    errors.append(f"{label} API compatibility result is unknown")
            if category == "experiment" and category_data.get("result") not in ("positive", "negative", "inconclusive", "not_run"):
                errors.append(f"{label} experiment result is unknown")
            if category == "failure" and category_data.get("classification") not in ("source", "test", "dependency", "runner", "service", "policy", "unknown"):
                errors.append(f"{label} failure classification is unknown")
            if category == "device_evidence":
                if category_data.get("evidence_level") not in ("unknown", "ci_only", "physical"):
                    errors.append(f"{label} device evidence level is unknown")
                if category_data.get("evidence_level") == "physical":
                    if not isinstance(category_data.get("incoming_trials"), int) or isinstance(category_data.get("incoming_trials"), bool) or category_data["incoming_trials"] < 3:
                        errors.append(f"{label} physical evidence requires at least three incoming trials")
                    if not isinstance(category_data.get("outgoing_trials"), int) or isinstance(category_data.get("outgoing_trials"), bool) or category_data["outgoing_trials"] < 3:
                        errors.append(f"{label} physical evidence requires at least three outgoing trials")
                    if category_data.get("near_end") not in ("pass", "fail") or category_data.get("far_end") not in ("pass", "fail"):
                        errors.append(f"{label} physical evidence requires separately assessed near_end and far_end")
            if category == "agent_evaluation":
                if category_data.get("outcome") not in ("pass", "partial", "blocked", "regression", "fail"):
                    errors.append(f"{label} agent evaluation outcome is unknown")
                refs = category_data.get("evidence_refs")
                if not isinstance(refs, list) or not refs or any(not isinstance(item, str) or not item.startswith("https://") for item in refs):
                    errors.append(f"{label} agent evaluation requires HTTPS evidence_refs")

        if status == "superseded":
            target = record.get("superseded_by")
            if not isinstance(target, str) or not target:
                errors.append(f"{label} superseded record requires superseded_by")
            elif isinstance(record_id, str):
                superseded_records.append((record_id, target))
            if not isinstance(record.get("supersession_reason"), str) or not record["supersession_reason"].strip():
                errors.append(f"{label} superseded record requires supersession_reason")
        elif "superseded_by" in record or "supersession_reason" in record:
            errors.append(f"{label} non-superseded record must not set supersession fields")

    if len(ids) != len(set(ids)):
        errors.append("registry record IDs must be unique")
    known_ids = set(ids)
    for record_id, target in superseded_records:
        if target == record_id or target not in known_ids:
            errors.append(f"record {record_id} superseded_by must reference another existing record")
    return errors


def validate_registries(root: Path) -> list[str]:
    errors: list[str] = []
    directory = root / "agent-system/registries"
    schema = load_object(directory / "registry.schema.json", errors)
    index = load_object(directory / "records.v1.json", errors)
    if schema is not None and schema.get("$schema") != "https://json-schema.org/draft/2020-12/schema":
        errors.append("registry schema must declare JSON Schema 2020-12")
    if schema is not None and schema.get("properties", {}).get("schema_version", {}).get("const") != "1.0.0":
        errors.append("registry schema must pin schema_version 1.0.0")
    if index is not None:
        if index.get("schema_version") != "1.0.0":
            errors.append("registry index schema_version must be 1.0.0")
        errors.extend(validate_registry_records(index.get("records"), now=datetime.now().astimezone()))
    if not (directory / "README.md").is_file():
        errors.append("registry documentation is missing")
    return errors


def validate_repository(root: Path) -> list[str]:
    return validate_agent_instructions(root) + validate_tool_inventory(root) + validate_benchmark(root) + validate_specialist_roles(root) + validate_registries(root)


def main() -> int:
    root = Path(__file__).resolve().parents[1]
    errors = validate_repository(root)
    if errors:
        for error in errors:
            print(f"ERROR: {error}", file=sys.stderr)
        return 1
    print("Agent-system contracts are structurally consistent.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

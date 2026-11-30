#!/usr/bin/env python3
"""Fail-closed validator for the user-facing capture support matrix."""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path
from typing import Any

REPOSITORY = "mojtaba-arvin/android-sim-call-recorder"
SHA40 = re.compile(r"^[0-9a-f]{40}$")
STATUSES = {"implemented_unverified", "ci_only", "physical_verified", "unknown"}
EVIDENCE_LEVELS = {"source_audit", "source_and_ci", "ci_emulator", "physical_device", "none"}
DIRECTIONS = {"INCOMING", "OUTGOING"}
SENSITIVE_KEYS = {
    "phone", "phonenumber", "msisdn", "iccid", "imsi", "imei", "subscriberid",
    "subscriptionid", "serial", "serialnumber", "deviceid", "androidid",
    "password", "token", "secret", "privatekey", "rawaudio", "recordingpath",
    "transcript", "callcontent",
}


def _load(path: Path, label: str, errors: list[str]) -> Any:
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        errors.append(f"{label}: cannot load valid JSON ({type(exc).__name__})")
        return None


def _sensitive_paths(value: Any, prefix: str = "") -> list[str]:
    found: list[str] = []
    if isinstance(value, dict):
        for key, child in value.items():
            normalized = re.sub(r"[^a-z0-9]", "", str(key).casefold())
            path = f"{prefix}.{key}" if prefix else str(key)
            if normalized in SENSITIVE_KEYS:
                found.append(path)
            found.extend(_sensitive_paths(child, path))
    elif isinstance(value, list):
        for index, child in enumerate(value):
            found.extend(_sensitive_paths(child, f"{prefix}[{index}]"))
    return found


def _source_refs(root: Path, row: dict[str, Any], label: str, errors: list[str]) -> None:
    refs = row.get("source_refs")
    if not isinstance(refs, list) or not refs:
        errors.append(f"{label}.source_refs: at least one source reference is required")
        return
    for index, ref in enumerate(refs):
        item_label = f"{label}.source_refs[{index}]"
        if not isinstance(ref, str) or not ref.strip():
            errors.append(f"{item_label}: reference must be a non-empty string")
        elif ref.startswith("https://"):
            continue
        elif ref.startswith("/") or ".." in Path(ref).parts or not (root / ref).is_file():
            errors.append(f"{item_label}: internal source must resolve to a repository file")


def _ci_refs(row: dict[str, Any], label: str, errors: list[str]) -> None:
    refs = row.get("ci_refs", [])
    if not isinstance(refs, list):
        errors.append(f"{label}.ci_refs: must be an array")
        return
    for index, ref in enumerate(refs):
        item_label = f"{label}.ci_refs[{index}]"
        if not isinstance(ref, dict):
            errors.append(f"{item_label}: must be an object")
            continue
        if not isinstance(ref.get("workflow"), str) or not ref["workflow"].strip():
            errors.append(f"{item_label}.workflow: required")
        if not isinstance(ref.get("run_url"), str) or not ref["run_url"].startswith("https://github.com/"):
            errors.append(f"{item_label}.run_url: an HTTPS GitHub Actions run URL is required")
        if not isinstance(ref.get("head_sha"), str) or not SHA40.fullmatch(ref["head_sha"]):
            errors.append(f"{item_label}.head_sha: full 40-character commit SHA required")
        if ref.get("conclusion") != "success":
            errors.append(f"{item_label}.conclusion: only successful exact-head runs are evidence")


def _registry_record(
    records: list[Any],
    record_id: str,
    row: dict[str, Any],
    label: str,
    errors: list[str],
) -> None:
    matches = [
        item for item in records
        if isinstance(item, dict) and item.get("record_id") == record_id
    ]
    if len(matches) != 1:
        errors.append(f"{label}.physical_evidence_ref: must resolve to exactly one registry record")
        return
    record = matches[0]
    data = record.get("category_data")
    if record.get("category") != "device_evidence" or record.get("status") != "accepted":
        errors.append(f"{label}.physical_evidence_ref: record must be accepted device_evidence")
        return
    source = record.get("source")
    if not isinstance(source, dict) or source.get("kind") != "physical_device_record" or not str(source.get("uri", "")).startswith("https://"):
        errors.append(f"{label}.physical_evidence_ref: an HTTPS physical_device_record source is required")
    provenance = record.get("provenance")
    if not isinstance(provenance, dict) or not SHA40.fullmatch(str(provenance.get("commit_sha", ""))):
        errors.append(f"{label}.physical_evidence_ref: full commit provenance is required")
    if not isinstance(data, dict):
        errors.append(f"{label}.physical_evidence_ref: category_data is required")
        return
    if data.get("evidence_level") != "physical":
        errors.append(f"{label}.physical_evidence_ref: evidence_level must be physical")
    if not isinstance(data.get("incoming_trials"), int) or data["incoming_trials"] < 3:
        errors.append(f"{label}.physical_evidence_ref: at least three incoming trials are required")
    if not isinstance(data.get("outgoing_trials"), int) or data["outgoing_trials"] < 3:
        errors.append(f"{label}.physical_evidence_ref: at least three outgoing trials are required")
    if data.get("near_end") != "pass" or data.get("far_end") != "pass":
        errors.append(f"{label}.physical_evidence_ref: separate near-end and far-end intelligibility must both pass")
    api = row.get("android_api")
    if not isinstance(api, dict) or api.get("min") != data.get("android_api") or api.get("max") != data.get("android_api"):
        errors.append(f"{label}.physical_evidence_ref: row API scope must match the exact tested device API")
    if row.get("backend") != data.get("backend"):
        errors.append(f"{label}.physical_evidence_ref: backend does not match the accepted device record")
    routes = row.get("route_scope")
    if not isinstance(routes, list) or data.get("audio_route") not in routes:
        errors.append(f"{label}.physical_evidence_ref: tested route is outside this row's route scope")


def validate_matrix(root: Path) -> list[str]:
    errors: list[str] = []
    matrix_path = root / "docs/capture-support-matrix.v1.json"
    registry_path = root / "agent-system/registries/records.v1.json"
    matrix = _load(matrix_path, "support matrix", errors)
    registry = _load(registry_path, "evidence registry", errors)
    if not isinstance(matrix, dict):
        return errors
    if not isinstance(registry, dict) or not isinstance(registry.get("records"), list):
        errors.append("evidence registry must contain a records array")
        records: list[Any] = []
    else:
        records = registry["records"]

    if matrix.get("matrix_version") != "1.0.0":
        errors.append("matrix_version must be 1.0.0")
    if matrix.get("repository") != REPOSITORY:
        errors.append("repository must identify this project")
    if not isinstance(matrix.get("source_commit_sha"), str) or not SHA40.fullmatch(matrix["source_commit_sha"]):
        errors.append("source_commit_sha must be a full 40-character commit SHA")

    sensitive = _sensitive_paths(matrix)
    if sensitive:
        errors.append(f"matrix contains privacy-sensitive fields: {sorted(sensitive)}")

    rows = matrix.get("rows")
    if not isinstance(rows, list) or not rows:
        errors.append("rows must be a non-empty array")
        rows = []
    seen_ids: set[str] = set()
    required = {
        "id", "backend", "android_api", "prerequisites", "call_directions",
        "route_scope", "evidence_level", "status", "source_refs", "ci_refs", "limitations",
    }
    for index, row in enumerate(rows):
        label = f"rows[{index}]"
        if not isinstance(row, dict):
            errors.append(f"{label}: must be an object")
            continue
        missing = required - set(row)
        if missing:
            errors.append(f"{label}: missing required fields {sorted(missing)}")
            continue
        row_id = row.get("id")
        if not isinstance(row_id, str) or not row_id.strip():
            errors.append(f"{label}.id: required")
        elif row_id in seen_ids:
            errors.append(f"{label}.id: duplicate row identifier")
        else:
            seen_ids.add(row_id)
        if not isinstance(row.get("backend"), str) or not row["backend"].strip():
            errors.append(f"{label}.backend: required")
        api = row.get("android_api")
        if not isinstance(api, dict) or not isinstance(api.get("min"), int) or api["min"] < 1:
            errors.append(f"{label}.android_api.min: positive API level required")
        elif api.get("max") is not None and (not isinstance(api.get("max"), int) or api["max"] < api["min"]):
            errors.append(f"{label}.android_api.max: must be null or greater than/equal to min")
        prerequisites = row.get("prerequisites")
        if not isinstance(prerequisites, list) or not prerequisites or any(not isinstance(x, str) or not x.strip() for x in prerequisites):
            errors.append(f"{label}.prerequisites: non-empty descriptions are required")
        directions = row.get("call_directions")
        if not isinstance(directions, list) or not directions or any(not isinstance(x, str) or x not in DIRECTIONS for x in directions):
            errors.append(f"{label}.call_directions: use INCOMING and/or OUTGOING")
        routes = row.get("route_scope")
        if not isinstance(routes, list) or not routes or any(not isinstance(x, str) or not x.strip() for x in routes):
            errors.append(f"{label}.route_scope: explicit route scope is required")
        status = row.get("status")
        evidence = row.get("evidence_level")
        if not isinstance(status, str) or status not in STATUSES:
            errors.append(f"{label}.status: unsupported status")
        if not isinstance(evidence, str) or evidence not in EVIDENCE_LEVELS:
            errors.append(f"{label}.evidence_level: unsupported evidence level")
        _source_refs(root, row, label, errors)
        _ci_refs(row, label, errors)
        ci_refs = row.get("ci_refs", [])
        if status == "ci_only":
            if evidence != "ci_emulator" or not ci_refs:
                errors.append(f"{label}: ci_only requires ci_emulator evidence and exact successful CI references")
        elif status == "implemented_unverified":
            if evidence not in {"source_audit", "source_and_ci"}:
                errors.append(f"{label}: implemented_unverified requires source audit evidence")
            if row.get("physical_evidence_ref") is not None:
                errors.append(f"{label}: unverified row cannot claim a physical evidence reference")
        elif status == "unknown":
            if evidence != "none":
                errors.append(f"{label}: unknown status must use evidence_level none")
        elif status == "physical_verified":
            if evidence != "physical_device":
                errors.append(f"{label}: physical_verified requires physical_device evidence")
            record_id = row.get("physical_evidence_ref")
            if not isinstance(record_id, str) or not record_id.strip():
                errors.append(f"{label}: physical_verified requires physical_evidence_ref")
            else:
                _registry_record(records, record_id, row, label, errors)
            source_refs = row.get("source_refs")
            if not isinstance(source_refs, list) or not any(ref.startswith("https://github.com/") for ref in source_refs if isinstance(ref, str)):
                errors.append(f"{label}: physical verification must link its GitHub evidence record")

    software = matrix.get("software_compatibility")
    if not isinstance(software, list) or not software:
        errors.append("software_compatibility must be a non-empty array")
        software = []
    seen_api: set[int] = set()
    for index, item in enumerate(software):
        label = f"software_compatibility[{index}]"
        if not isinstance(item, dict):
            errors.append(f"{label}: must be an object")
            continue
        api = item.get("api_level")
        if not isinstance(api, int) or api < 1 or api in seen_api:
            errors.append(f"{label}.api_level: unique positive API level required")
        else:
            seen_api.add(api)
        if item.get("status") != "ci_only" or item.get("evidence_level") != "ci_emulator":
            errors.append(f"{label}: software compatibility must remain explicitly ci_only")
        _source_refs(root, item, label, errors)
        _ci_refs(item, label, errors)
        if not item.get("ci_refs"):
            errors.append(f"{label}: ci_only software row requires exact successful CI evidence")

    return errors


def main() -> int:
    errors = validate_matrix(Path.cwd())
    if errors:
        print("Capture support matrix validation failed:")
        for error in errors:
            print(f"- {error}")
        return 1
    print("Capture support matrix validated; no unsupported physical-support claims found.")
    return 0


if __name__ == "__main__":
    sys.exit(main())

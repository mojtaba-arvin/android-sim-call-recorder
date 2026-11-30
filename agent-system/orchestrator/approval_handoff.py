"""Fail-closed owner approval handoff validation; this module never executes actions."""
from __future__ import annotations

import hashlib
import json
import re
from datetime import datetime, timezone
from typing import Any

SHA40 = re.compile(r"^[0-9a-f]{40}$")
SHA256 = re.compile(r"^[0-9a-f]{64}$")
ALLOWED_ACTIONS = {
    "configure_production_signing", "grant_privileged_permission", "accept_dependency_license",
    "change_ruleset", "change_repository_permission", "create_release_tag", "publish_release",
    "publish_apk", "accept_physical_device_evidence",
}
SENSITIVE_KEYS = {
    "password", "secret", "token", "accesstoken", "apitoken", "privatekey", "keystore",
    "keystorepassword", "phone", "phonenumber", "iccid", "subscriptionid",
    "subscriberid", "imei", "imsi", "rawaudio", "recordingpath", "callcontent",
}


def _parse_time(value: Any, field: str, errors: list[str]) -> datetime | None:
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
    return parsed.astimezone(timezone.utc)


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


def approval_binding(request: dict[str, Any]) -> str:
    """Bind approval to request ID, exact source SHA, permission, and exact action scope."""
    payload = {
        "request_id": request["request_id"],
        "source_sha": request["source_sha"],
        "required_permission": request["required_permission"],
        "reason": request["reason"],
        "expected_impact": request["expected_impact"],
        "risk_class": request["risk_class"],
        "preconditions": request["preconditions"],
        "rollback_plan": request["rollback_plan"],
        "safe_resume_state": request["safe_resume_state"],
        "expires_at": request["expires_at"],
        "action": request["action"],
    }
    encoded = json.dumps(payload, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
    return hashlib.sha256(encoded).hexdigest()


def validate_handoff(
    request: Any,
    *,
    current_source_sha: str | None = None,
    now: datetime | None = None,
) -> list[str]:
    errors: list[str] = []
    if not isinstance(request, dict):
        return ["approval handoff must be an object"]
    sensitive = _sensitive_paths(request)
    if sensitive:
        errors.append(f"approval handoff contains forbidden sensitive fields: {sorted(sensitive)}")

    required = (
        "schema_version", "request_id", "status", "action", "required_permission", "reason",
        "expected_impact", "risk_class", "source_sha", "preconditions", "rollback_plan",
        "safe_resume_state", "requested_at", "expires_at",
    )
    for field in required:
        if field not in request:
            errors.append(f"approval handoff is missing {field}")
    if request.get("schema_version") != "1.0.0":
        errors.append("schema_version must be 1.0.0")
    request_id = request.get("request_id")
    if not isinstance(request_id, str) or not re.fullmatch(r"[a-z0-9][a-z0-9._-]{2,95}", request_id):
        errors.append("request_id must be a stable lowercase identifier")
    status = request.get("status")
    if not isinstance(status, str) or status not in {"pending", "approved", "rejected", "expired", "executed"}:
        errors.append("status is unknown")
    source_sha = request.get("source_sha")
    if not isinstance(source_sha, str) or not SHA40.fullmatch(source_sha):
        errors.append("source_sha must be a full lowercase commit SHA")
    if current_source_sha is not None and source_sha != current_source_sha:
        errors.append("approval request source SHA is stale or does not match the current source")

    action = request.get("action")
    if not isinstance(action, dict):
        errors.append("action must be an object")
    else:
        if set(action) != {"name", "target", "arguments_sha256"}:
            errors.append("action must contain only name, target, and arguments_sha256")
        if not isinstance(action.get("name"), str) or action.get("name") not in ALLOWED_ACTIONS:
            errors.append("action.name is not an allowlisted owner-gated operation")
        if not isinstance(action.get("target"), str) or not action["target"].strip():
            errors.append("action.target is required")
        if not isinstance(action.get("arguments_sha256"), str) or not SHA256.fullmatch(action["arguments_sha256"]):
            errors.append("action.arguments_sha256 must be a full lowercase SHA-256 digest")

    for field in ("required_permission", "reason", "expected_impact", "rollback_plan", "safe_resume_state"):
        if not isinstance(request.get(field), str) or not request[field].strip():
            errors.append(f"{field} is required")
    if not isinstance(request.get("risk_class"), str) or request.get("risk_class") not in (
        "security", "privacy", "licensing", "production_signing", "release_publication",
        "repository_governance", "physical_device_acceptance",
    ):
        errors.append("risk_class is unknown")
    preconditions = request.get("preconditions")
    if not isinstance(preconditions, list) or not preconditions or any(not isinstance(item, str) or not item.strip() for item in preconditions):
        errors.append("preconditions must be a non-empty array of descriptions")

    requested = _parse_time(request.get("requested_at"), "requested_at", errors)
    expires = _parse_time(request.get("expires_at"), "expires_at", errors)
    now = (now or datetime.now(timezone.utc)).astimezone(timezone.utc)
    if requested and expires and expires <= requested:
        errors.append("expires_at must be later than requested_at")

    approval = request.get("approval")
    rejection = request.get("rejection")
    execution = request.get("execution")
    if status in ("pending", "rejected", "expired") and approval is not None:
        errors.append(f"{status} request must not contain approval")
    if status != "rejected" and rejection is not None:
        errors.append("only rejected requests may contain rejection")
    if status != "executed" and execution is not None:
        errors.append("only executed requests may contain execution")
    if status in ("pending", "approved") and expires and expires <= now:
        errors.append("approval request has expired; transition it to expired before use")
    if status == "expired" and (not expires or expires > now):
        errors.append("expired status requires an elapsed expiry timestamp")

    if status in ("approved", "executed"):
        if not isinstance(approval, dict):
            errors.append("approved/executed request requires an approval record")
        else:
            approver = approval.get("approved_by")
            if not isinstance(approver, str) or not approver.strip():
                errors.append("approval.approved_by must identify the real approver")
            approved_at = _parse_time(approval.get("approved_at"), "approval.approved_at", errors)
            if approval.get("source_sha") != source_sha:
                errors.append("approval source SHA must match the request source SHA")
            if isinstance(request_id, str) and isinstance(source_sha, str) and isinstance(action, dict) and isinstance(request.get("required_permission"), str):
                if approval.get("binding_sha256") != approval_binding(request):
                    errors.append("approval binding does not match the exact action scope; possible replay or scope expansion")
            if requested and approved_at and approved_at < requested:
                errors.append("approval cannot predate the request")
            if expires and approved_at and approved_at >= expires:
                errors.append("approval occurred after request expiry")
    if status == "rejected":
        if not isinstance(rejection, dict):
            errors.append("rejected request requires a rejection record")
        else:
            if not isinstance(rejection.get("rejected_by"), str) or not rejection["rejected_by"].strip():
                errors.append("rejection.rejected_by must identify the real decision maker")
            rejected_at = _parse_time(rejection.get("rejected_at"), "rejection.rejected_at", errors)
            if not isinstance(rejection.get("reason"), str) or not rejection["reason"].strip():
                errors.append("rejection.reason is required")
            if requested and rejected_at and rejected_at < requested:
                errors.append("rejection cannot predate the request")
    if status == "executed":
        if not isinstance(execution, dict):
            errors.append("executed request requires execution evidence")
        else:
            executed_at = _parse_time(execution.get("executed_at"), "execution.executed_at", errors)
            if execution.get("source_sha") != source_sha:
                errors.append("execution source SHA must match the approved source SHA")
            if not isinstance(execution.get("evidence_uri"), str) or not execution["evidence_uri"].startswith("https://"):
                errors.append("execution.evidence_uri must be an HTTPS evidence link")
            approved_at = _parse_time(approval.get("approved_at"), "approval.approved_at", []) if isinstance(approval, dict) else None
            if approved_at and executed_at and executed_at < approved_at:
                errors.append("execution cannot predate approval")
            if expires and executed_at and executed_at >= expires:
                errors.append("execution occurred after approval expiry")
    return errors


def validate_handoffs(requests: Any, *, current_source_sha: str | None = None, now: datetime | None = None) -> list[str]:
    if not isinstance(requests, list):
        return ["approval handoffs must be an array"]
    errors: list[str] = []
    ids = []
    for index, request in enumerate(requests):
        errors.extend(f"requests[{index}]: {error}" for error in validate_handoff(
            request, current_source_sha=current_source_sha, now=now
        ))
        if isinstance(request, dict) and isinstance(request.get("request_id"), str):
            ids.append(request["request_id"])
    if len(ids) != len(set(ids)):
        errors.append("approval request IDs must be unique; duplicate IDs may indicate replay")
    return errors

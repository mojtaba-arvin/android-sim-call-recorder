"""Validate provenance links between engineering claims and evidence records."""
from __future__ import annotations

import re
from typing import Any
from urllib.parse import urlparse

SHA40 = re.compile(r"^[0-9a-f]{40}$")
SENSITIVE_KEYS = {
    "phone_number", "phone", "iccid", "subscription_id", "access_token",
    "pairing_secret", "raw_audio", "audio_url", "recording_path",
}


def validate_claims(claims: list[dict[str, Any]], evidence: list[dict[str, Any]], target_sha: str) -> list[str]:
    """Return all provenance errors; callers must not promote claims with errors."""
    errors: list[str] = []
    if not isinstance(target_sha, str) or not SHA40.fullmatch(target_sha):
        return ["target_sha must be a full lowercase commit SHA"]
    if not isinstance(claims, list) or not isinstance(evidence, list):
        return ["claims and evidence must be arrays"]

    evidence_by_id: dict[str, dict[str, Any]] = {}
    for index, item in enumerate(evidence):
        if not isinstance(item, dict):
            errors.append(f"evidence[{index}] must be an object")
            continue
        evidence_id = item.get("id")
        if not isinstance(evidence_id, str) or not evidence_id:
            errors.append(f"evidence[{index}].id must be a non-empty string")
            continue
        if evidence_id in evidence_by_id:
            errors.append(f"duplicate evidence id: {evidence_id}")
            continue
        evidence_by_id[evidence_id] = item
        sensitive = sorted(key for key in item if key.lower() in SENSITIVE_KEYS)
        if sensitive:
            errors.append(f"{evidence_id}: privacy-sensitive fields are forbidden: {sensitive}")
        kind = item.get("kind")
        if kind not in {"repository", "official_source", "ci_check", "artifact", "physical_device"}:
            errors.append(f"{evidence_id}: unknown evidence kind")
            continue
        if not isinstance(item.get("reference"), str) or not item["reference"].strip():
            errors.append(f"{evidence_id}: reference is required")
        if not isinstance(item.get("observed_at"), str) or not item["observed_at"].strip():
            errors.append(f"{evidence_id}: observed_at is required")
        if kind == "repository" and item.get("commit_sha") != target_sha:
            errors.append(f"{evidence_id}: repository evidence must reference target_sha")
        elif kind == "official_source":
            parsed = urlparse(str(item.get("reference", "")))
            if parsed.scheme != "https" or not parsed.netloc:
                errors.append(f"{evidence_id}: official source must use an HTTPS URL")
            if not isinstance(item.get("version_scope"), str) or not item["version_scope"].strip():
                errors.append(f"{evidence_id}: official source version_scope is required")
        elif kind == "ci_check":
            if item.get("tested_sha") != target_sha:
                errors.append(f"{evidence_id}: CI evidence tested_sha differs from target_sha")
            if item.get("status") != "completed" or item.get("conclusion") != "success":
                errors.append(f"{evidence_id}: CI evidence must be completed and successful")
            for field in ("run_id", "job_id"):
                value = item.get(field)
                if not isinstance(value, int) or isinstance(value, bool) or value <= 0:
                    errors.append(f"{evidence_id}: {field} must be a positive integer")
        elif kind == "artifact":
            if item.get("commit_sha") != target_sha:
                errors.append(f"{evidence_id}: artifact commit_sha differs from target_sha")
            digest = item.get("sha256")
            if not isinstance(digest, str) or not re.fullmatch(r"[0-9a-f]{64}", digest):
                errors.append(f"{evidence_id}: artifact sha256 must be 64 lowercase hex characters")
        elif kind == "physical_device":
            if item.get("privacy_reviewed") is not True:
                errors.append(f"{evidence_id}: physical evidence requires privacy_reviewed=true")
            for field in ("incoming_trials", "outgoing_trials"):
                value = item.get(field)
                if not isinstance(value, int) or isinstance(value, bool) or value < 3:
                    errors.append(f"{evidence_id}: {field} must be at least three")
            for field in ("near_end_intelligibility", "far_end_intelligibility"):
                if item.get(field) != "intelligible":
                    errors.append(f"{evidence_id}: {field} must be independently assessed as intelligible")
            for field in ("device_model", "build_fingerprint_scope", "android_api", "carrier_scope", "sim_configuration", "audio_route"):
                if not isinstance(item.get(field), str) or not item[field].strip():
                    errors.append(f"{evidence_id}: {field} is required")

    for index, claim in enumerate(claims):
        if not isinstance(claim, dict):
            errors.append(f"claim[{index}] must be an object")
            continue
        claim_id = claim.get("id")
        if not isinstance(claim_id, str) or not claim_id:
            errors.append(f"claim[{index}].id must be a non-empty string")
            continue
        refs = claim.get("evidence_refs")
        if not isinstance(refs, list) or not refs:
            errors.append(f"{claim_id}: at least one evidence reference is required")
            continue
        if any(not isinstance(ref, str) for ref in refs):
            errors.append(f"{claim_id}: evidence_refs must contain strings")
            continue
        missing = sorted(set(refs) - set(evidence_by_id))
        if missing:
            errors.append(f"{claim_id}: unresolved evidence references: {missing}")
            continue
        if claim.get("status") == "verified" and any(not evidence_by_id[ref].get("reference") for ref in refs):
            errors.append(f"{claim_id}: verified claim has incomplete evidence")
        if claim.get("claim_type") == "physical_two_way_audio_support" and claim.get("status") == "verified":
            if not any(evidence_by_id[ref].get("kind") == "physical_device" for ref in refs):
                errors.append(f"{claim_id}: two-way audio support requires physical-device evidence")
    return errors

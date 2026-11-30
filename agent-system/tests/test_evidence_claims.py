import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from evaluation.evidence_claims import validate_claims


SHA = "b" * 40


def ci_evidence():
    return {
        "id": "ci-1", "kind": "ci_check", "reference": "https://github.com/o/r/actions/runs/123",
        "observed_at": "2026-11-30T11:00:00Z", "tested_sha": SHA,
        "status": "completed", "conclusion": "success", "run_id": 123, "job_id": 456,
    }


def physical_evidence():
    return {
        "id": "device-1", "kind": "physical_device", "reference": "docs/device-evidence/record-001.json",
        "observed_at": "2026-11-30T11:00:00Z", "privacy_reviewed": True,
        "incoming_trials": 3, "outgoing_trials": 3,
        "near_end_intelligibility": "intelligible", "far_end_intelligibility": "intelligible",
        "device_model": "Example handset", "build_fingerprint_scope": "redacted test build",
        "android_api": "35", "carrier_scope": "test carrier", "sim_configuration": "single SIM",
        "audio_route": "earpiece",
    }


class EvidenceClaimValidatorTests(unittest.TestCase):
    def test_exact_sha_successful_ci_evidence_is_accepted(self):
        claims = [{"id": "build-passes", "status": "verified", "evidence_refs": ["ci-1"]}]
        self.assertEqual([], validate_claims(claims, [ci_evidence()], SHA))

    def test_stale_sha_and_non_successful_ci_are_rejected(self):
        item = ci_evidence()
        item["tested_sha"] = "c" * 40
        item["conclusion"] = "cancelled"
        errors = validate_claims([{"id": "ci", "status": "verified", "evidence_refs": ["ci-1"]}], [item], SHA)
        self.assertTrue(any("tested_sha differs" in error for error in errors))
        self.assertTrue(any("completed and successful" in error for error in errors))

    def test_missing_and_unknown_evidence_references_are_rejected(self):
        errors = validate_claims([{"id": "claim", "status": "verified", "evidence_refs": ["missing"]}], [], SHA)
        self.assertTrue(any("unresolved evidence" in error for error in errors))
        errors = validate_claims([{"id": "claim", "status": "verified", "evidence_refs": []}], [], SHA)
        self.assertTrue(any("at least one evidence" in error for error in errors))

    def test_physical_support_requires_repeated_two_direction_intelligibility(self):
        claim = {"id": "audio-support", "claim_type": "physical_two_way_audio_support", "status": "verified", "evidence_refs": ["device-1"]}
        self.assertEqual([], validate_claims([claim], [physical_evidence()], SHA))
        item = physical_evidence()
        item["outgoing_trials"] = 1
        item["far_end_intelligibility"] = "unknown"
        errors = validate_claims([claim], [item], SHA)
        self.assertTrue(any("outgoing_trials" in error for error in errors))
        self.assertTrue(any("far_end_intelligibility" in error for error in errors))

    def test_ci_cannot_substitute_for_physical_device_evidence(self):
        claim = {"id": "audio-support", "claim_type": "physical_two_way_audio_support", "status": "verified", "evidence_refs": ["ci-1"]}
        errors = validate_claims([claim], [ci_evidence()], SHA)
        self.assertTrue(any("requires physical-device evidence" in error for error in errors))

    def test_sensitive_data_fields_are_rejected(self):
        item = ci_evidence()
        item["phone_number"] = "+15555550123"
        errors = validate_claims([{"id": "ci", "status": "verified", "evidence_refs": ["ci-1"]}], [item], SHA)
        self.assertTrue(any("privacy-sensitive fields" in error for error in errors))

    def test_official_source_requires_https_and_version_scope(self):
        source = {"id": "src", "kind": "official_source", "reference": "http://example.com", "observed_at": "today"}
        errors = validate_claims([{"id": "api", "status": "verified", "evidence_refs": ["src"]}], [source], SHA)
        self.assertTrue(any("HTTPS URL" in error for error in errors))
        self.assertTrue(any("version_scope" in error for error in errors))

    def test_invalid_target_sha_is_rejected(self):
        self.assertTrue(validate_claims([], [], "not-a-sha"))


if __name__ == "__main__":
    unittest.main()

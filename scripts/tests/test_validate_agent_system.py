import unittest

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from validate_agent_system import parse_changed_paths, validate_merge_authority, validate_specialist_role_data, validate_registry_records


class ParseChangedPathsTest(unittest.TestCase):
    def test_splits_nul_delimited_paths_without_merging_entries(self):
        output = (
            b".github/workflows/android-ci.yml\x00"
            b"agent-system/context/REPOSITORY_CONTEXT_SNAPSHOT.md\x00"
            b"scripts/tests/test_validate_agent_system.py\x00"
        )
        self.assertEqual(
            [
                ".github/workflows/android-ci.yml",
                "agent-system/context/REPOSITORY_CONTEXT_SNAPSHOT.md",
                "scripts/tests/test_validate_agent_system.py",
            ],
            parse_changed_paths(output),
        )

    def test_empty_output_returns_no_paths(self):
        self.assertEqual([], parse_changed_paths(b""))

    def test_trailing_nul_does_not_create_an_empty_path(self):
        self.assertEqual(["README.md"], parse_changed_paths(b"README.md\x00"))



class MergeAuthorityPolicyTest(unittest.TestCase):
    def valid_roles(self):
        return {
            "implementer": {"allow": ["merge_pull_request"], "deny": ["enable_auto_merge", "delete_file", "update_ref", "release_or_publish"]},
            "reviewer": {"allow": ["read"], "deny": ["self_approval", "approve_own_pull_request", "merge_pull_request"]},
            "pr_coordinator": {"allow": ["create_pull_request"], "deny": ["merge_pull_request"]},
            "release_manager": {"allow": [], "deny": ["merge", "release", "publish"]},
        }

    def test_allows_evidence_gated_implementer_merge_without_self_approval(self):
        self.assertEqual([], validate_merge_authority(self.valid_roles()))

    def test_rejects_reintroduced_blanket_implementer_merge_denial(self):
        roles = self.valid_roles()
        roles["implementer"]["deny"].append("merge_pull_request")
        self.assertIn("implementer must not have a blanket PR-merge denial", validate_merge_authority(roles))

    def test_keeps_auto_merge_denied_to_implementer(self):
        roles = self.valid_roles()
        roles["implementer"]["deny"].remove("enable_auto_merge")
        self.assertIn("implementer must continue to deny auto-merge", validate_merge_authority(roles))

    def test_reviewer_and_pr_coordinator_cannot_merge_or_self_approve(self):
        roles = self.valid_roles()
        roles["reviewer"]["deny"].remove("self_approval")
        roles["pr_coordinator"]["deny"].remove("merge_pull_request")
        errors = validate_merge_authority(roles)
        self.assertIn("reviewer must deny self-approval and PR merges", errors)
        self.assertIn("PR coordinator must not merge PRs", errors)


if __name__ == "__main__":
    unittest.main()

class SpecialistRoleContractTests(unittest.TestCase):
    def setUp(self):
        import json
        self.root = Path(__file__).resolve().parents[2]
        self.contract = json.loads((self.root / "agent-system/contracts/specialist-roles.v1.json").read_text())

    def test_all_seven_specialists_have_closed_input_and_output_schemas(self):
        self.assertEqual([], validate_specialist_role_data(self.contract))
        self.assertEqual(7, len(self.contract["roles"]))

    def test_read_only_specialists_cannot_receive_mutation_grants(self):
        role = next(item for item in self.contract["roles"] if item["role_id"] == "research")
        role["allowed_grants"].append("write_feature_branch")
        self.assertTrue(any("read-only specialist has mutation grants" in error for error in validate_specialist_role_data(self.contract)))

    def test_implementer_cannot_receive_merge_or_release_authority(self):
        role = next(item for item in self.contract["roles"] if item["role_id"] == "implementer")
        role["allowed_grants"].append("merge_pull_request")
        self.assertTrue(any("unknown or invalid grant" in error for error in validate_specialist_role_data(self.contract)))

    def test_every_role_must_deny_all_high_risk_actions(self):
        role = next(item for item in self.contract["roles"] if item["role_id"] == "documentation_release_readiness")
        role["forbidden_actions"].remove("publish_apk_or_aar")
        self.assertTrue(any("deny all high-risk authority" in error for error in validate_specialist_role_data(self.contract)))


class EvidenceRegistryTests(unittest.TestCase):
    def record(self, category="decision", category_data=None, **overrides):
        from copy import deepcopy
        value = {
            "schema_version": "1.0.0",
            "record_id": "decision-001",
            "category": category,
            "status": "active",
            "created_at": "2026-11-30T12:00:00Z",
            "updated_at": "2026-11-30T12:00:00Z",
            "owner": "repository-maintainer",
            "summary": "Synthetic validator fixture; not project evidence.",
            "source": {"kind": "issue", "uri": "https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/122", "retrieved_at": "2026-11-30T12:00:00Z"},
            "provenance": {"repository": "mojtaba-arvin/android-sim-call-recorder", "branch": "main", "commit_sha": "a" * 40},
            "freshness": {"expires_at": "2030-01-01T00:00:00Z", "refresh_trigger": "A relevant platform or product change"},
            "category_data": category_data or {"decision": "defer", "rationale": "Await evidence", "alternatives": ["adopt", "reject"], "consequences": ["No behavior change"]},
        }
        value.update(overrides)
        return value

    def test_valid_record_passes(self):
        from datetime import datetime, timezone
        self.assertEqual([], validate_registry_records([self.record()], now=datetime(2026, 11, 30, tzinfo=timezone.utc)))

    def test_all_six_categories_have_required_payloads(self):
        from datetime import datetime, timezone
        samples = [
            self.record("decision"),
            self.record("experiment", {"hypothesis": "H", "method": "M", "result": "not_run", "conclusion": "Pending"}),
            self.record("failure", {"symptom": "S", "classification": "unknown", "reproduction": "R", "resolution": "Pending"}),
            self.record("api_compatibility", {"component": "Android API", "api_min": 24, "api_max": 37, "dependency_version": "1.0", "result": "unknown"}),
            self.record("device_evidence", {"device_model": "unidentified test handset", "android_api": 35, "backend": "unknown", "audio_route": "unknown", "evidence_level": "unknown", "incoming_trials": 0, "outgoing_trials": 0, "near_end": "not_assessed", "far_end": "not_assessed"}),
            self.record("agent_evaluation", {"benchmark_id": "benchmark-v1", "dataset_version": "1.0", "agent_version": "fixture-agent", "run_id": "fixture-run", "outcome": "blocked", "evidence_refs": ["https://example.invalid/evidence"]}),
        ]
        for index, item in enumerate(samples):
            item["record_id"] = f"record-{index:03d}"
        self.assertEqual([], validate_registry_records(samples, now=datetime(2026, 11, 30, tzinfo=timezone.utc)))

    def test_rejects_missing_provenance_and_naive_timestamps(self):
        item = self.record()
        item["provenance"]["commit_sha"] = "short"
        item["created_at"] = "2026-11-30T12:00:00"
        errors = validate_registry_records([item])
        self.assertTrue(any("full lowercase SHA" in error for error in errors))
        self.assertTrue(any("include a timezone" in error for error in errors))

    def test_rejects_expired_active_records(self):
        from datetime import datetime, timezone
        item = self.record(freshness={"expires_at": "2026-01-01T00:00:00Z", "refresh_trigger": "new release"})
        errors = validate_registry_records([item], now=datetime(2026, 11, 30, tzinfo=timezone.utc))
        self.assertTrue(any("is stale" in error for error in errors))

    def test_rejects_duplicate_ids_and_broken_supersession(self):
        first = self.record(status="superseded", superseded_by="missing-record", supersession_reason="Decision changed")
        second = self.record()
        second["record_id"] = "decision-002"
        errors = validate_registry_records([first, second])
        self.assertTrue(any("IDs must be unique" in error for error in errors))
        self.assertTrue(any("superseded_by must reference another existing record" in error for error in errors))

    def test_rejects_sensitive_keys_recursively(self):
        item = self.record(category_data={"decision": "defer", "rationale": "No data", "alternatives": [], "consequences": [], "metadata": {"subscriptionId": "redacted"}})
        errors = validate_registry_records([item])
        self.assertTrue(any("privacy-sensitive fields" in error for error in errors))

    def test_physical_evidence_requires_repeated_two_sided_trials(self):
        item = self.record("device_evidence", {"device_model": "test handset", "android_api": 35, "backend": "Shizuku", "audio_route": "speaker", "evidence_level": "physical", "incoming_trials": 1, "outgoing_trials": 3, "near_end": "pass", "far_end": "not_assessed"})
        errors = validate_registry_records([item])
        self.assertTrue(any("three incoming trials" in error for error in errors))
        self.assertTrue(any("separately assessed" in error for error in errors))

    def test_api_compatibility_interval_must_be_ordered(self):
        item = self.record("api_compatibility", {"component": "framework", "api_min": 37, "api_max": 24, "dependency_version": "n/a", "result": "unknown"})
        self.assertTrue(any("interval is reversed" in error for error in validate_registry_records([item])))

    def test_malformed_enum_values_fail_closed_without_crashing(self):
        item = self.record(category=["unexpected"], status=["unexpected"])
        errors = validate_registry_records([item])
        self.assertTrue(any("category is unknown" in error for error in errors))
        self.assertTrue(any("status is unknown" in error for error in errors))

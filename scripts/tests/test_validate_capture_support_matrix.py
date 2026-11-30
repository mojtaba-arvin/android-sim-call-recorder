import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from validate_capture_support_matrix import validate_matrix


SHA = "a" * 40
RUN = {
    "workflow": "Android CI",
    "run_url": "https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/1",
    "head_sha": SHA,
    "conclusion": "success",
}


def base_row():
    return {
        "id": "shizuku-api-26",
        "backend": "SHIZUKU_VOICE_CALL",
        "android_api": {"min": 26, "max": None},
        "prerequisites": ["Authorized Shizuku UserService and protected call-audio permission"],
        "call_directions": ["INCOMING", "OUTGOING"],
        "route_scope": ["earpiece", "speakerphone"],
        "evidence_level": "source_and_ci",
        "status": "implemented_unverified",
        "source_refs": ["docs/COMPATIBILITY_MATRIX.md"],
        "ci_refs": [dict(RUN)],
        "limitations": "No physical two-way evidence.",
    }


def base_matrix():
    return {
        "matrix_version": "1.0.0",
        "repository": "mojtaba-arvin/android-sim-call-recorder",
        "source_commit_sha": SHA,
        "rows": [base_row()],
        "software_compatibility": [{
            "api_level": 24,
            "backend": "app-and-sdk-software-floor",
            "status": "ci_only",
            "evidence_level": "ci_emulator",
            "source_refs": ["docs/COMPATIBILITY_MATRIX.md"],
            "ci_refs": [dict(RUN)],
        }],
    }


def accepted_device_record(**overrides):
    data = {
        "device_model": "Test handset",
        "android_api": 26,
        "backend": "SHIZUKU_VOICE_CALL",
        "audio_route": "speakerphone",
        "evidence_level": "physical",
        "incoming_trials": 3,
        "outgoing_trials": 3,
        "near_end": "pass",
        "far_end": "pass",
    }
    data.update(overrides)
    return {
        "record_id": "device-evidence-001",
        "category": "device_evidence",
        "status": "accepted",
        "source": {
            "kind": "physical_device_record",
            "uri": "https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/3",
            "retrieved_at": "2026-11-30T12:00:00Z",
        },
        "provenance": {
            "repository": "mojtaba-arvin/android-sim-call-recorder",
            "branch": "main",
            "commit_sha": SHA,
        },
        "category_data": data,
    }


class CaptureSupportMatrixTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        (self.root / "docs").mkdir()
        (self.root / "agent-system/registries").mkdir(parents=True)
        (self.root / "docs/COMPATIBILITY_MATRIX.md").write_text("# source\n", encoding="utf-8")
        self.write_matrix(base_matrix())
        self.write_registry([])

    def tearDown(self):
        self.temp.cleanup()

    def write_matrix(self, matrix):
        (self.root / "docs/capture-support-matrix.v1.json").write_text(
            json.dumps(matrix), encoding="utf-8"
        )

    def write_registry(self, records):
        (self.root / "agent-system/registries/records.v1.json").write_text(
            json.dumps({"schema_version": "1.0.0", "records": records}), encoding="utf-8"
        )

    def test_valid_unverified_and_ci_only_rows_pass(self):
        self.assertEqual([], validate_matrix(self.root))

    def test_missing_source_provenance_fails(self):
        matrix = base_matrix()
        matrix["rows"][0]["source_refs"] = []
        self.write_matrix(matrix)
        self.assertTrue(any("source_refs" in error for error in validate_matrix(self.root)))

    def test_ci_only_without_exact_successful_run_fails(self):
        matrix = base_matrix()
        matrix["software_compatibility"][0]["ci_refs"] = []
        self.write_matrix(matrix)
        self.assertTrue(any("exact successful CI" in error or "requires exact successful CI" in error for error in validate_matrix(self.root)))

    def test_non_success_or_malformed_sha_ci_reference_fails(self):
        matrix = base_matrix()
        matrix["rows"][0]["ci_refs"][0]["head_sha"] = "short"
        matrix["rows"][0]["ci_refs"][0]["conclusion"] = "failure"
        self.write_matrix(matrix)
        errors = validate_matrix(self.root)
        self.assertTrue(any("head_sha" in error for error in errors))
        self.assertTrue(any("conclusion" in error for error in errors))

    def test_physical_verified_without_registry_record_fails(self):
        matrix = base_matrix()
        row = matrix["rows"][0]
        row["status"] = "physical_verified"
        row["evidence_level"] = "physical_device"
        row["android_api"] = {"min": 26, "max": 26}
        row["physical_evidence_ref"] = "device-evidence-001"
        self.write_matrix(matrix)
        self.assertTrue(any("exactly one registry record" in error for error in validate_matrix(self.root)))

    def test_physical_verified_requires_accepted_repeated_two_way_record(self):
        matrix = base_matrix()
        row = matrix["rows"][0]
        row["status"] = "physical_verified"
        row["evidence_level"] = "physical_device"
        row["android_api"] = {"min": 26, "max": 26}
        row["physical_evidence_ref"] = "device-evidence-001"
        self.write_matrix(matrix)
        self.write_registry([accepted_device_record(incoming_trials=2, far_end="not_assessed")])
        errors = validate_matrix(self.root)
        self.assertTrue(any("three incoming trials" in error for error in errors))
        self.assertTrue(any("near-end and far-end" in error for error in errors))

    def test_matching_accepted_physical_evidence_passes(self):
        matrix = base_matrix()
        row = matrix["rows"][0]
        row["status"] = "physical_verified"
        row["evidence_level"] = "physical_device"
        row["android_api"] = {"min": 26, "max": 26}
        row["physical_evidence_ref"] = "device-evidence-001"
        row["source_refs"].append("https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/3")
        self.write_matrix(matrix)
        self.write_registry([accepted_device_record()])
        self.assertEqual([], validate_matrix(self.root))

    def test_privacy_sensitive_fields_are_rejected(self):
        matrix = base_matrix()
        matrix["rows"][0]["limitations"] = "No phone number is stored."
        matrix["rows"][0]["phoneNumber"] = "must-not-exist"
        self.write_matrix(matrix)
        self.assertTrue(any("privacy-sensitive" in error for error in validate_matrix(self.root)))

    def test_duplicate_row_ids_and_unscoped_routes_fail(self):
        matrix = base_matrix()
        duplicate = dict(matrix["rows"][0])
        duplicate["route_scope"] = []
        matrix["rows"].append(duplicate)
        self.write_matrix(matrix)
        errors = validate_matrix(self.root)
        self.assertTrue(any("duplicate row identifier" in error for error in errors))
        self.assertTrue(any("route_scope" in error for error in errors))


if __name__ == "__main__":
    unittest.main()

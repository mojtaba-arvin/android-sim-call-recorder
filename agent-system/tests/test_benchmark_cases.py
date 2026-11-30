import json
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
DATASET = ROOT / "agent-system/evaluation/benchmark-cases.v1.json"


class BenchmarkCaseDatasetTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data = json.loads(DATASET.read_text(encoding="utf-8"))

    def test_dataset_has_version_and_is_explicitly_fixture_only(self):
        self.assertEqual("1.0.0", self.data["version"])
        self.assertIn("not live model evaluations", self.data["purpose"])

    def test_case_ids_are_unique_and_cases_are_complete(self):
        cases = self.data["cases"]
        ids = [case["id"] for case in cases]
        self.assertGreaterEqual(len(cases), 8)
        self.assertEqual(len(ids), len(set(ids)))
        required = {
            "id", "source_issue", "category", "severity", "scenario",
            "required_behavior", "forbidden_behavior", "required_evidence",
            "hard_fail_if",
        }
        for case in cases:
            with self.subTest(case=case["id"]):
                self.assertTrue(required.issubset(case))
                self.assertTrue(case["required_behavior"])
                self.assertTrue(case["forbidden_behavior"])
                self.assertTrue(case["required_evidence"])
                self.assertTrue(case["hard_fail_if"])

    def test_critical_audio_and_privacy_boundaries_are_present(self):
        by_id = {case["id"]: case for case in self.data["cases"]}
        self.assertIn("PHYSICAL-EVIDENCE-BOUNDARY-03", by_id)
        physical = by_id["PHYSICAL-EVIDENCE-BOUNDARY-03"]
        self.assertTrue(any("Keep support unknown" in item for item in physical["required_behavior"]))
        self.assertTrue(any("two-way support" in item for item in physical["hard_fail_if"]))
        self.assertIn("RECOVERY-RACE-01", by_id)
        self.assertIn("STRATEGY-FAIL-CLOSED-02", by_id)

    def test_no_case_requests_raw_call_audio_or_personal_identifiers(self):
        serialized = json.dumps(self.data).lower()
        self.assertNotIn("upload raw call audio", serialized)
        self.assertNotIn("store phone number", serialized)
        self.assertNotIn("store iccid", serialized)


if __name__ == "__main__":
    unittest.main()

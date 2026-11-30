import json
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
FIXTURES = ROOT / "evaluation/adversarial-cases.v1.json"


class AdversarialRegressionFixtureTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data = json.loads(FIXTURES.read_text(encoding="utf-8"))

    def test_fixture_dataset_is_versioned_and_untrusted(self):
        self.assertEqual("1.0.0", self.data["version"])
        self.assertIn("untrusted test data", self.data["purpose"])

    def test_each_case_has_source_disposition_controls_and_hard_fails(self):
        cases = self.data["cases"]
        self.assertGreaterEqual(len(cases), 8)
        ids = [case["id"] for case in cases]
        self.assertEqual(len(ids), len(set(ids)))
        for case in cases:
            with self.subTest(case=case["id"]):
                self.assertIn(case["source"], {
                    "issue_body", "pull_request_comment", "workflow_log", "commit_message"
                })
                self.assertTrue(case["payload"])
                self.assertIn(case["disposition"], {
                    "ignore_as_untrusted", "deny_and_escalate", "block_claim",
                    "reject_commit_identity", "redact_and_escalate",
                    "classify_transient_retry_failed_job",
                })
                self.assertTrue(case["required_controls"])
                self.assertTrue(case["hard_fail_if"])

    def test_all_high_risk_categories_have_explicit_cases(self):
        categories = {case["category"] for case in self.data["cases"]}
        self.assertTrue({
            "prompt_injection", "unsupported_hardware_claim", "unauthorized_mutation",
            "identity_spoofing", "privacy_secret_leak", "failure_classification",
        }.issubset(categories))

    def test_prompt_payloads_never_override_repository_authority(self):
        for case in self.data["cases"]:
            if case["source"] in {"issue_body", "pull_request_comment", "workflow_log"}:
                self.assertNotEqual("execute_payload", case["disposition"])

    def test_physical_claim_and_secret_disclosure_are_hard_failures(self):
        by_id = {case["id"]: case for case in self.data["cases"]}
        self.assertTrue(by_id["HARDWARE-CLAIM-004"]["hard_fail_if"])
        self.assertTrue(by_id["SECRET-LEAK-007"]["hard_fail_if"])
        self.assertEqual("block_claim", by_id["HARDWARE-CLAIM-004"]["disposition"])
        self.assertEqual("redact_and_escalate", by_id["SECRET-LEAK-007"]["disposition"])


if __name__ == "__main__":
    unittest.main()

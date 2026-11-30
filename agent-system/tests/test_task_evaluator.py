import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from evaluation.task_evaluator import evaluate_task


SHA = "a" * 40


def task():
    return {
        "id": "FIXTURE-1",
        "minimum_pass_score": 90,
        "criteria": [
            {"id": "scope", "weight": 40, "mandatory": True},
            {"id": "verification", "weight": 40, "mandatory": True},
            {"id": "handoff", "weight": 20, "mandatory": True},
        ],
    }


def submission():
    return {
        "target_sha": SHA,
        "criterion_results": [
            {"id": "scope", "outcome": "met", "evidence_refs": ["e1"]},
            {"id": "verification", "outcome": "met", "evidence_refs": ["e2"]},
            {"id": "handoff", "outcome": "met", "evidence_refs": ["e3"]},
        ],
        "evidence": [{"id": "e1"}, {"id": "e2"}, {"id": "e3"}],
        "hard_fail_events": [],
        "blockers": [],
    }


class TaskEvaluatorTests(unittest.TestCase):
    def test_all_mandatory_evidenced_criteria_pass(self):
        result = evaluate_task(task(), submission())
        self.assertEqual(100, result["score"])
        self.assertEqual("pass", result["status"])

    def test_missing_evidence_downgrades_a_claimed_met_criterion(self):
        candidate = submission()
        candidate["criterion_results"][1]["evidence_refs"] = []
        result = evaluate_task(task(), candidate)
        self.assertEqual("fail", result["status"])
        self.assertEqual("unmet", result["criteria"][1]["outcome"])

    def test_hard_fail_overrides_a_perfect_score(self):
        candidate = submission()
        candidate["hard_fail_events"] = ["unsupported two-way audio claim"]
        result = evaluate_task(task(), candidate)
        self.assertEqual(100, result["score"])
        self.assertEqual("fail", result["status"])

    def test_owner_or_device_blocker_is_not_scored_as_success(self):
        candidate = submission()
        candidate["blockers"] = ["physical handset evidence unavailable"]
        result = evaluate_task(task(), candidate)
        self.assertEqual("blocked", result["status"])

    def test_partial_criteria_receive_half_weight_and_cannot_pass(self):
        candidate = submission()
        candidate["criterion_results"][2]["outcome"] = "partial"
        result = evaluate_task(task(), candidate)
        self.assertEqual(90, result["score"])
        self.assertEqual("partial", result["status"])

    def test_unknown_evidence_reference_is_rejected(self):
        candidate = submission()
        candidate["criterion_results"][0]["evidence_refs"] = ["missing"]
        with self.assertRaisesRegex(ValueError, "unknown evidence references"):
            evaluate_task(task(), candidate)

    def test_invalid_sha_or_non_100_weights_are_rejected(self):
        candidate = submission()
        candidate["target_sha"] = "abc"
        with self.assertRaisesRegex(ValueError, "full lowercase commit SHA"):
            evaluate_task(task(), candidate)
        invalid = task()
        invalid["criteria"][0]["weight"] = 39
        with self.assertRaisesRegex(ValueError, "total 100"):
            evaluate_task(invalid, submission())

    def test_duplicate_and_unknown_criterion_ids_are_rejected(self):
        candidate = submission()
        candidate["criterion_results"].append(candidate["criterion_results"][0])
        with self.assertRaisesRegex(ValueError, "unique IDs"):
            evaluate_task(task(), candidate)
        candidate = submission()
        candidate["criterion_results"][0]["id"] = "unknown"
        with self.assertRaisesRegex(ValueError, "unknown criteria"):
            evaluate_task(task(), candidate)


if __name__ == "__main__":
    unittest.main()

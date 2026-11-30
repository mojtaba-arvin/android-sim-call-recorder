import json
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
REGISTRY = ROOT / "evaluation/operational-metrics.v1.json"


class OperationalMetricsContractTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data = json.loads(REGISTRY.read_text(encoding="utf-8"))

    def test_all_required_metrics_are_defined_once(self):
        metrics = self.data["metrics"]
        ids = [item["id"] for item in metrics]
        self.assertEqual(len(ids), len(set(ids)))
        self.assertTrue({
            "task_success_rate", "escaped_defect_rate", "ci_retry_rate",
            "unsupported_claim_rate", "human_intervention_rate",
            "median_time_to_pr", "runner_minutes_per_accepted_task",
        }.issubset(set(ids)))

    def test_every_metric_has_formula_sample_and_guardrails(self):
        for metric in self.data["metrics"]:
            with self.subTest(metric=metric["id"]):
                self.assertTrue(metric["unit"])
                self.assertTrue(metric["numerator"])
                self.assertTrue(metric["denominator"])
                self.assertGreater(metric["minimum_sample_size"], 0)
                self.assertIn("operator", metric["target"])
                self.assertIn("operator", metric["warning"])
                self.assertTrue(metric["anti_gaming"])

    def test_human_intervention_is_report_only_not_a_optimization_target(self):
        metric = next(item for item in self.data["metrics"] if item["id"] == "human_intervention_rate")
        self.assertEqual("report_only", metric["target"]["operator"])
        self.assertIn("Do not optimize it downward", metric["interpretation"])

    def test_no_live_baseline_is_claimed_and_privacy_is_explicit(self):
        self.assertEqual("definitions_only_baseline_pending", self.data["status"])
        self.assertTrue(any("raw call audio" in item for item in self.data["privacy_rules"]))
        self.assertTrue(any("thresholds are initial operating guardrails" in item for item in self.data["aggregation_rules"]))

    def test_resource_cost_uses_runner_minutes_not_paid_model_usage(self):
        metric = next(item for item in self.data["metrics"] if item["id"] == "runner_minutes_per_accepted_task")
        self.assertEqual("runner_minutes_per_task", metric["unit"])
        self.assertIn("No paid API/model usage", metric["interpretation"])


if __name__ == "__main__":
    unittest.main()

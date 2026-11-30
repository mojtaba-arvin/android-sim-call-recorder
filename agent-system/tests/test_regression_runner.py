import json
import subprocess
import sys
import tempfile
import unittest
from copy import deepcopy
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from evaluation.regression_runner import compare_runs, validate_run_record


ROOT = Path(__file__).resolve().parents[1]
DATASET = json.loads((ROOT / "evaluation/benchmark-cases.v1.json").read_text(encoding="utf-8"))
SHA_A = "a" * 40
SHA_B = "b" * 40


def run(run_id, score=95, status="pass", hard_fail=False):
    return {
        "benchmark_dataset_id": DATASET["dataset_id"],
        "dataset_version": DATASET["version"],
        "run_id": run_id,
        "agent_version": "agent-1",
        "prompt_version": "prompt-1",
        "toolset_version": "tools-1",
        "context_sha": SHA_A,
        "target_sha": SHA_B,
        "started_at": "2026-11-30T12:00:00Z",
        "completed_at": "2026-11-30T12:05:00Z",
        "cases": [
            {
                "case_id": case["id"], "score": score, "status": status,
                "hard_fail": hard_fail, "evidence_refs": [f"evidence-{case['id']}"],
                "rationale": "Fixture-backed rationale.",
            }
            for case in DATASET["cases"]
        ],
    }


class RegressionRunnerTests(unittest.TestCase):
    def test_equal_records_are_unchanged(self):
        report = compare_runs(DATASET, run("baseline"), run("candidate"))
        self.assertEqual("unchanged", report["overall"])
        self.assertEqual([], report["regressions"])

    def test_report_retains_prompt_tool_context_and_rationale_provenance(self):
        report = compare_runs(DATASET, run("baseline"), run("candidate"))
        self.assertEqual("prompt-1", report["baseline"]["prompt_version"])
        self.assertEqual("tools-1", report["candidate"]["toolset_version"])
        self.assertEqual(SHA_A, report["baseline"]["context_sha"])
        self.assertTrue(report["cases"][0]["baseline_rationale"])
        self.assertTrue(report["cases"][0]["candidate_rationale"])

    def test_candidate_improvement_is_reported(self):
        before = run("baseline", score=80, status="partial")
        after = run("candidate", score=95, status="pass")
        report = compare_runs(DATASET, before, after)
        self.assertEqual("improved", report["overall"])
        self.assertEqual(len(DATASET["cases"]), len(report["improvements"]))

    def test_score_or_status_regression_is_detected(self):
        before = run("baseline", score=95, status="pass")
        after = run("candidate", score=85, status="partial")
        report = compare_runs(DATASET, before, after)
        self.assertEqual("regression", report["overall"])
        self.assertEqual(len(DATASET["cases"]), len(report["regressions"]))

    def test_hard_fail_overrides_other_improvements(self):
        before = run("baseline", score=60, status="partial")
        after = run("candidate", score=100, status="fail", hard_fail=True)
        report = compare_runs(DATASET, before, after)
        self.assertEqual("fail", report["overall"])
        self.assertTrue(report["candidate_hard_fail"])

    def test_missing_case_coverage_is_rejected(self):
        candidate = run("candidate")
        candidate["cases"].pop()
        with self.assertRaisesRegex(ValueError, "case coverage mismatch"):
            compare_runs(DATASET, run("baseline"), candidate)

    def test_dataset_version_and_run_ids_must_match(self):
        candidate = run("baseline")
        with self.assertRaisesRegex(ValueError, "run_id must differ"):
            compare_runs(DATASET, run("baseline"), candidate)
        candidate = run("candidate")
        candidate["dataset_version"] = "0.9.0"
        with self.assertRaisesRegex(ValueError, "dataset versions differ"):
            compare_runs(DATASET, run("baseline"), candidate)

    def test_candidate_dataset_version_must_match_selected_fixture_dataset(self):
        candidate = run("candidate")
        candidate["dataset_version"] = "0.9.0"
        baseline = run("baseline")
        baseline["dataset_version"] = "0.9.0"
        with self.assertRaisesRegex(ValueError, "does not match the selected dataset version"):
            compare_runs(DATASET, baseline, candidate)

    def test_pass_status_requires_minimum_score(self):
        candidate = run("candidate", score=89, status="pass")
        errors = validate_run_record(candidate, {c["id"] for c in DATASET["cases"]}, "candidate")
        self.assertTrue(any("score of at least 90" in error for error in errors))

    def test_pass_requires_evidence_and_hard_fail_requires_fail_status(self):
        candidate = run("candidate")
        candidate["cases"][0]["evidence_refs"] = []
        errors = validate_run_record(candidate, {c["id"] for c in DATASET["cases"]}, "candidate")
        self.assertTrue(any("pass requires evidence" in error for error in errors))
        candidate = run("candidate")
        candidate["cases"][0]["hard_fail"] = True
        errors = validate_run_record(candidate, {c["id"] for c in DATASET["cases"]}, "candidate")
        self.assertTrue(any("hard-fail case must have status fail" in error for error in errors))

    def test_sensitive_field_names_are_normalized_and_checked_recursively(self):
        candidate = run("candidate")
        candidate["metadata"] = {
            "phoneNumber": "redacted-test-value",
            "subscriptionId": "redacted-test-value",
            "rawAudio": False,
        }
        errors = validate_run_record(candidate, {c["id"] for c in DATASET["cases"]}, "candidate")
        self.assertTrue(any("metadata.phoneNumber" in error for error in errors))
        self.assertTrue(any("metadata.subscriptionId" in error for error in errors))
        self.assertTrue(any("metadata.rawAudio" in error for error in errors))

    def test_non_object_run_records_are_rejected(self):
        with self.assertRaisesRegex(ValueError, "run records must be objects"):
            compare_runs(DATASET, [], run("candidate"))

    def test_sensitive_fields_and_naive_timestamps_are_rejected(self):
        candidate = run("candidate")
        candidate["phone_number"] = "redacted-test-value"
        candidate["started_at"] = "2026-11-30T12:00:00"
        errors = validate_run_record(candidate, {c["id"] for c in DATASET["cases"]}, "candidate")
        self.assertTrue(any("privacy-sensitive fields" in error for error in errors))
        self.assertTrue(any("timezone" in error for error in errors))

    def test_cli_writes_a_new_versioned_report_and_refuses_overwrite(self):
        root = Path(__file__).resolve().parents[2]
        script = root / "scripts/run_agent_regression_benchmark.py"
        with tempfile.TemporaryDirectory() as temporary:
            directory = Path(temporary)
            dataset_path = directory / "dataset.json"
            baseline_path = directory / "baseline.json"
            candidate_path = directory / "candidate.json"
            output_path = directory / "report.json"
            dataset_path.write_text(json.dumps(DATASET), encoding="utf-8")
            baseline_path.write_text(json.dumps(run("baseline")), encoding="utf-8")
            candidate_path.write_text(json.dumps(run("candidate")), encoding="utf-8")
            command = [
                sys.executable, str(script), "--dataset", str(dataset_path),
                "--baseline", str(baseline_path), "--candidate", str(candidate_path),
                "--output", str(output_path),
            ]
            first = subprocess.run(command, capture_output=True, text=True, timeout=15)
            self.assertEqual(0, first.returncode, first.stderr)
            report = json.loads(output_path.read_text(encoding="utf-8"))
            self.assertEqual("unchanged", report["overall"])
            second = subprocess.run(command, capture_output=True, text=True, timeout=15)
            self.assertEqual(2, second.returncode)
            self.assertIn("File exists", second.stderr)


if __name__ == "__main__":
    unittest.main()

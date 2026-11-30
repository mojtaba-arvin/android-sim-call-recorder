import unittest

from orchestrator.ci_feedback import (
    REQUIRED_CHECK,
    analyze_ci_snapshot,
    classify_failure,
    retry_is_allowed,
)

SHA = "a" * 40


def snapshot(**overrides):
    values = {
        "expected_head_sha": SHA,
        "current_head_sha": SHA,
        "check_runs": [{"name": REQUIRED_CHECK, "head_sha": SHA, "status": "completed", "conclusion": "success"}],
        "workflow_runs": [{"id": 10, "head_sha": SHA}],
        "jobs_by_run": {10: [{"id": 20, "name": "Unit tests", "status": "completed", "conclusion": "success"}]},
        "logs_by_job": {},
        "artifacts_by_run": {10: [{"name": "test-reports"}]},
    }
    values.update(overrides)
    return values


class CIFeedbackTests(unittest.TestCase):
    def test_exact_head_green_pipeline_is_success(self):
        report = analyze_ci_snapshot(**snapshot())
        self.assertEqual("success", report.state)
        self.assertEqual("success", report.required_check_state)
        self.assertEqual(("10",) if False else (10,), report.workflow_run_ids)
        self.assertEqual(("10:test-reports",), report.artifact_names)

    def test_stale_branch_head_invalidates_all_old_green_evidence(self):
        report = analyze_ci_snapshot(**snapshot(current_head_sha="b" * 40))
        self.assertEqual("stale", report.state)
        self.assertEqual("stale", report.required_check_state)

    def test_queued_required_check_is_pending_not_success(self):
        checks = [{"name": REQUIRED_CHECK, "head_sha": SHA, "status": "in_progress", "conclusion": None}]
        report = analyze_ci_snapshot(**snapshot(check_runs=checks))
        self.assertEqual("pending", report.required_check_state)
        self.assertNotEqual("success", report.state)

    def test_transient_dependency_failure_is_retry_eligible(self):
        jobs = {10: [{"id": 21, "name": "Resolve dependencies", "status": "completed", "conclusion": "failure"}]}
        logs = {21: "Could not GET Maven Central: HTTP 429 Too Many Requests"}
        report = analyze_ci_snapshot(**snapshot(jobs_by_run=jobs, logs_by_job=logs))
        self.assertEqual("retry_eligible", report.state)
        self.assertEqual((21,), report.retry_job_ids)
        self.assertEqual("transient_dependency", report.jobs[0].classification)

    def test_runner_infrastructure_failure_is_retry_eligible(self):
        jobs = {10: [{"id": 22, "name": "Emulator", "status": "completed", "conclusion": "failure"}]}
        logs = {22: "The hosted runner lost communication with the server."}
        report = analyze_ci_snapshot(**snapshot(jobs_by_run=jobs, logs_by_job=logs))
        self.assertEqual((22,), report.retry_job_ids)
        self.assertEqual("runner_infrastructure", report.jobs[0].classification)

    def test_assertion_failure_is_never_retry_eligible(self):
        jobs = {10: [{"id": 23, "name": "Tests", "status": "completed", "conclusion": "failure"}]}
        logs = {23: "AssertionError: expected 2 but was 1"}
        report = analyze_ci_snapshot(**snapshot(jobs_by_run=jobs, logs_by_job=logs))
        self.assertEqual((), report.retry_job_ids)
        self.assertEqual("source_or_test", report.jobs[0].classification)

    def test_missing_logs_are_unknown_and_not_retried(self):
        jobs = {10: [{"id": 24, "name": "Build", "status": "completed", "conclusion": "failure"}]}
        report = analyze_ci_snapshot(**snapshot(jobs_by_run=jobs, logs_by_job={}))
        self.assertEqual("unknown", report.jobs[0].classification)
        self.assertEqual((), report.retry_job_ids)

    def test_cancelled_and_queued_jobs_are_not_retried(self):
        jobs = {10: [
            {"id": 25, "name": "Old", "status": "completed", "conclusion": "cancelled"},
            {"id": 26, "name": "Queued", "status": "queued", "conclusion": None},
        ]}
        report = analyze_ci_snapshot(**snapshot(jobs_by_run=jobs, logs_by_job={25: "HTTP 429"}))
        self.assertEqual((), report.retry_job_ids)
        self.assertEqual({"cancelled", "pending"}, {item.classification for item in report.jobs})

    def test_workflow_run_on_other_sha_is_not_counted(self):
        report = analyze_ci_snapshot(**snapshot(workflow_runs=[{"id": 11, "head_sha": "b" * 40}]))
        self.assertEqual((), report.workflow_run_ids)
        self.assertTrue(any("different SHA" in report.stop_reason for _ in [0]))

    def test_retry_guard_requires_same_exact_sha_and_transient_classification(self):
        self.assertTrue(retry_is_allowed(expected_head_sha=SHA, current_head_sha=SHA, run_head_sha=SHA, job_conclusion="failure", classification="transient_dependency"))
        self.assertFalse(retry_is_allowed(expected_head_sha=SHA, current_head_sha="b" * 40, run_head_sha=SHA, job_conclusion="failure", classification="transient_dependency"))
        self.assertFalse(retry_is_allowed(expected_head_sha=SHA, current_head_sha=SHA, run_head_sha=SHA, job_conclusion="failure", classification="source_or_test"))

    def test_unknown_failure_signature_is_not_assumed_transient(self):
        classification, _ = classify_failure("Build failed with an unexplained non-zero exit code.")
        self.assertEqual("unknown", classification)


if __name__ == "__main__":
    unittest.main()

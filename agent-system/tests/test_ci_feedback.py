import unittest
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from orchestrator.ci_feedback import (
    REQUIRED_CHECK,
    CIFeedbackService,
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
        "workflow_runs": [{"id": 10, "head_sha": SHA, "status": "completed", "conclusion": "success"}],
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
        self.assertEqual((10,), report.workflow_run_ids)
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
        runs = [{"id": 10, "head_sha": SHA, "status": "completed", "conclusion": "failure"}]
        logs = {21: "Could not GET Maven Central: HTTP 429 Too Many Requests"}
        report = analyze_ci_snapshot(**snapshot(workflow_runs=runs, jobs_by_run=jobs, logs_by_job=logs))
        self.assertEqual("retry_eligible", report.state)
        self.assertEqual((21,), report.retry_job_ids)
        self.assertEqual("transient_dependency", report.jobs[0].classification)

    def test_runner_infrastructure_failure_is_retry_eligible(self):
        jobs = {10: [{"id": 22, "name": "Emulator", "status": "completed", "conclusion": "failure"}]}
        runs = [{"id": 10, "head_sha": SHA, "status": "completed", "conclusion": "failure"}]
        logs = {22: "The hosted runner lost communication with the server."}
        report = analyze_ci_snapshot(**snapshot(workflow_runs=runs, jobs_by_run=jobs, logs_by_job=logs))
        self.assertEqual((22,), report.retry_job_ids)
        self.assertEqual("runner_infrastructure", report.jobs[0].classification)

    def test_assertion_failure_is_never_retry_eligible(self):
        jobs = {10: [{"id": 23, "name": "Tests", "status": "completed", "conclusion": "failure"}]}
        runs = [{"id": 10, "head_sha": SHA, "status": "completed", "conclusion": "failure"}]
        logs = {23: "AssertionError: expected 2 but was 1"}
        report = analyze_ci_snapshot(**snapshot(workflow_runs=runs, jobs_by_run=jobs, logs_by_job=logs))
        self.assertEqual((), report.retry_job_ids)
        self.assertEqual("source_or_test", report.jobs[0].classification)

    def test_missing_logs_are_unknown_and_not_retried(self):
        jobs = {10: [{"id": 24, "name": "Build", "status": "completed", "conclusion": "failure"}]}
        runs = [{"id": 10, "head_sha": SHA, "status": "completed", "conclusion": "failure"}]
        report = analyze_ci_snapshot(**snapshot(workflow_runs=runs, jobs_by_run=jobs, logs_by_job={}))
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
        self.assertIn("different SHA", report.stop_reason)

    def test_retry_guard_requires_same_exact_sha_and_transient_classification(self):
        self.assertTrue(retry_is_allowed(expected_head_sha=SHA, current_head_sha=SHA, run_head_sha=SHA, job_conclusion="failure", classification="transient_dependency"))
        self.assertFalse(retry_is_allowed(expected_head_sha=SHA, current_head_sha="b" * 40, run_head_sha=SHA, job_conclusion="failure", classification="transient_dependency"))
        self.assertFalse(retry_is_allowed(expected_head_sha=SHA, current_head_sha=SHA, run_head_sha=SHA, job_conclusion="failure", classification="source_or_test"))

    def test_unknown_failure_signature_is_not_assumed_transient(self):
        classification, _ = classify_failure("Build failed with an unexplained non-zero exit code.")
        self.assertEqual("unknown", classification)


if __name__ == "__main__":
    unittest.main()


class CIFeedbackServiceTests(unittest.TestCase):
    class FakePage:
        def __init__(self, items, next_url=None):
            self.items = tuple(items)
            self.next_url = next_url

    class FakePort:
        def __init__(self):
            self.head = SHA
            self.retried = []
            self.logs = {31: "Could not GET Maven Central: HTTP 429 Too Many Requests"}
        def get_branch_sha(self, branch):
            return self.head
        def list_check_runs(self, sha, cursor=None):
            return CIFeedbackServiceTests.FakePage([{"name": REQUIRED_CHECK, "head_sha": sha, "status": "completed", "conclusion": "failure"}])
        def list_workflow_runs_for_commit(self, sha, cursor=None):
            return CIFeedbackServiceTests.FakePage([{"id": 40, "head_sha": sha, "status": "completed", "conclusion": "failure"}])
        def list_workflow_jobs(self, run_id, cursor=None):
            return CIFeedbackServiceTests.FakePage([{"id": 31, "name": "Dependencies", "status": "completed", "conclusion": "failure"}])
        def list_workflow_artifacts(self, run_id, cursor=None):
            return CIFeedbackServiceTests.FakePage([{"name": "reports"}])
        def get_workflow_job_logs(self, job_id):
            return self.logs[job_id]
        def rerun_failed_job(self, job_id, **kwargs):
            self.retried.append((job_id, kwargs))

    def test_service_reads_exact_sha_jobs_logs_artifacts_and_retries_only_transient(self):
        port = self.FakePort()
        service = CIFeedbackService(port)
        report = service.inspect_branch("feat/issue-123-exact-sha-ci-feedback-loop", SHA)
        self.assertEqual("retry_eligible", report.state)
        self.assertEqual(("40:reports",), report.artifact_names)
        self.assertEqual((31,), service.retry_transient_failures("feat/issue-123-exact-sha-ci-feedback-loop", report))
        self.assertEqual([31], [item[0] for item in port.retried])

    def test_service_refuses_retry_after_branch_head_changes(self):
        port = self.FakePort()
        service = CIFeedbackService(port)
        report = service.inspect_branch("feature", SHA)
        port.head = "b" * 40
        with self.assertRaisesRegex(ValueError, "changed"):
            service.retry_transient_failures("feature", report)

    def test_old_failed_workflow_attempt_is_ignored_when_latest_attempt_passed(self):
        runs = [
            {"id": 10, "workflow_id": 7, "run_attempt": 1, "created_at": "2026-11-30T12:00:00Z", "head_sha": SHA, "status": "completed", "conclusion": "failure"},
            {"id": 11, "workflow_id": 7, "run_attempt": 2, "created_at": "2026-11-30T12:30:00Z", "head_sha": SHA, "status": "completed", "conclusion": "success"},
        ]
        jobs = {
            10: [{"id": 31, "name": "Dependencies", "status": "completed", "conclusion": "failure"}],
            11: [{"id": 32, "name": "Dependencies", "status": "completed", "conclusion": "success"}],
        }
        report = analyze_ci_snapshot(**snapshot(workflow_runs=runs, jobs_by_run=jobs, logs_by_job={31: "Could not GET Maven Central: HTTP 429"}))
        self.assertEqual((11,), report.workflow_run_ids)
        self.assertEqual((), report.retry_job_ids)
        self.assertEqual("success", report.state)

    def test_log_excerpt_redacts_tokens_secrets_and_contact_identifiers(self):
        from orchestrator.ci_feedback import _excerpt
        excerpt = _excerpt("Authorization: Bearer abcdef123\nphone=+96812345678 email=user@example.com ghp_123456789012345678901234")
        self.assertNotIn("abcdef123", excerpt)
        self.assertNotIn("+96812345678", excerpt)
        self.assertNotIn("user@example.com", excerpt)
        self.assertNotIn("ghp_123456789012345678901234", excerpt)
        self.assertIn("[REDACTED]", excerpt)


class GitHubActionsAdapterTests(unittest.TestCase):
    class FakeTransport:
        def __init__(self, response):
            self.response = response
            self.calls = []
        def request(self, method, url, headers, body=None):
            self.calls.append((method, url, headers, body))
            return self.response

    def test_workflow_run_lookup_requires_read_actions_and_uses_full_sha(self):
        import json
        from orchestrator.github_sync import GitHubRESTPort, HttpResponse, UnauthorizedActionError
        transport = self.FakeTransport(HttpResponse(200, {}, json.dumps({"workflow_runs": [{"id": 9}]}).encode()))
        port = GitHubRESTPort("mojtaba-arvin", "android-sim-call-recorder", "token", grants=["read_actions"], transport=transport)
        page = port.list_workflow_runs_for_commit(SHA)
        self.assertEqual(9, page.items[0]["id"])
        self.assertIn(f"head_sha={SHA}", transport.calls[0][1])
        denied = GitHubRESTPort("mojtaba-arvin", "android-sim-call-recorder", "token", transport=transport)
        with self.assertRaises(UnauthorizedActionError):
            denied.list_workflow_runs_for_commit(SHA)

    def test_job_log_download_is_bounded_zip_and_requires_read_logs(self):
        import io
        import zipfile
        from orchestrator.github_sync import GitHubRESTPort, HttpResponse, UnauthorizedActionError
        archive = io.BytesIO()
        with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED) as bundle:
            bundle.writestr("step.txt", "dependency request failed with HTTP 503")
        transport = self.FakeTransport(HttpResponse(200, {}, archive.getvalue()))
        port = GitHubRESTPort("mojtaba-arvin", "android-sim-call-recorder", "token", grants=["read_logs"], transport=transport)
        self.assertIn("HTTP 503", port.get_workflow_job_logs(55))
        denied = GitHubRESTPort("mojtaba-arvin", "android-sim-call-recorder", "token", transport=transport)
        with self.assertRaises(UnauthorizedActionError):
            denied.get_workflow_job_logs(55)

    def test_failed_job_retry_requires_transient_classification_exact_sha_and_run_tests_grant(self):
        from orchestrator.github_sync import GitHubRESTPort, HttpResponse, UnauthorizedActionError
        transport = self.FakeTransport(HttpResponse(201, {}, b""))
        port = GitHubRESTPort("mojtaba-arvin", "android-sim-call-recorder", "token", grants=["run_tests"], transport=transport)
        port.rerun_failed_job(55, expected_head_sha=SHA, current_head_sha=SHA, run_head_sha=SHA, job_conclusion="failure", classification="transient_dependency")
        self.assertEqual("POST", transport.calls[0][0])
        self.assertTrue(transport.calls[0][1].endswith("/actions/jobs/55/rerun"))
        with self.assertRaises(UnauthorizedActionError):
            port.rerun_failed_job(56, expected_head_sha=SHA, current_head_sha="b" * 40, run_head_sha=SHA, job_conclusion="failure", classification="transient_dependency")
        with self.assertRaises(UnauthorizedActionError):
            port.rerun_failed_job(57, expected_head_sha=SHA, current_head_sha=SHA, run_head_sha=SHA, job_conclusion="failure", classification="source_or_test")

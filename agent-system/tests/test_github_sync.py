"""Tests for paginated GitHub synchronization and guarded mutations."""

import json
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from orchestrator.github_sync import (
    GitHubAPIError,
    GitHubRESTPort,
    GitHubSyncService,
    HttpResponse,
    Page,
    StaleHeadError,
    UnauthorizedActionError,
    EvidenceGateError,
    _collect,
)


SHA_A = "a" * 40
SHA_B = "b" * 40


class FakePort:
    def __init__(self):
        self.issues = [
            {"number": 1, "title": "Capture strategy", "state": "open", "body": "Depends on #2", "updated_at": "2026-11-30T00:00:00Z"},
            {"number": 2, "title": "Base coordinator", "state": "closed", "body": "", "updated_at": "2026-11-29T00:00:00Z"},
            {"number": 3, "title": "Capture strategy", "state": "open", "body": "", "updated_at": "2026-11-30T00:00:00Z"},
        ]
        self.pull_requests = [
            {
                "number": 100,
                "title": "Capture strategy",
                "state": "open",
                "body": "Closes #1",
                "head": {"ref": "feature/issue-1-capture", "sha": SHA_A},
                "base": {"ref": "main"},
                "merged_at": None,
                "mergeable": True,
            }
        ]
        self.branches = {"feature/issue-1-capture": SHA_A}
        self.checks = {
            SHA_A: [
                {
                    "name": "Android CI / Required checks",
                    "head_sha": SHA_A,
                    "status": "completed",
                    "conclusion": "success",
                    "started_at": "2026-11-30T01:00:00Z",
                    "created_at": "2026-11-30T00:59:00Z",
                }
            ]
        }
        self.comments = {}
        self.closed_issues = []

    def list_issues(self, cursor=None):
        return Page(tuple(self.issues))

    def list_pull_requests(self, cursor=None):
        return Page(tuple(self.pull_requests))

    def get_issue(self, issue_number):
        return next(item for item in self.issues if item["number"] == issue_number)

    def get_branch_sha(self, branch):
        return self.branches.get(branch)

    def list_check_runs(self, sha, cursor=None):
        return Page(tuple(self.checks.get(sha, [])))

    def list_issue_comments(self, issue_number, cursor=None):
        return Page(tuple(self.comments.get(issue_number, [])))

    def create_issue_comment(self, issue_number, body):
        self.comments.setdefault(issue_number, []).append({"body": body})

    def close_issue(self, issue_number, approval_gate):
        self.closed_issues.append((issue_number, dict(approval_gate)))
        self.get_issue(issue_number)["state"] = "closed"


class FailingLedger:
    def __init__(self):
        self.failed = False
        self.events = []

    def append(self, event):
        if not self.failed:
            self.failed = True
            raise RuntimeError("simulated interruption after remote comment creation")
        self.events.append(dict(event))


class FakeTransport:
    def __init__(self, responses):
        self.responses = list(responses)
        self.calls = []

    def request(self, method, url, headers, body=None):
        self.calls.append((method, url, dict(headers), body))
        if not self.responses:
            raise AssertionError("Unexpected HTTP request")
        return self.responses.pop(0)


class GitHubSyncTests(unittest.TestCase):
    def test_sync_detects_dependencies_duplicates_and_exact_required_check(self):
        port = FakePort()
        service = GitHubSyncService(
            port,
            grants=("read_issues", "read_repository", "read_actions"),
        )

        report = service.sync()

        self.assertEqual((), report.issue(1).blocked_by)
        self.assertEqual((2,), report.issue(1).dependencies)
        self.assertEqual((1, 3), report.duplicate_groups[0])
        self.assertEqual("success", report.pull_requests[0].required_check_state)
        self.assertFalse(report.pull_requests[0].stale)
        self.assertEqual((100,), report.issue(1).linked_pr_numbers)

    def test_dependency_parser_accepts_markdown_bullets_and_colons(self):
        port = FakePort()
        port.issues[0]["body"] = "- Depends on: #2\n- Blocked by #4"
        port.issues.append(
            {"number": 4, "title": "External dependency", "state": "open", "body": "", "updated_at": "2026-11-30T00:00:00Z"}
        )
        service = GitHubSyncService(
            port,
            grants=("read_issues", "read_repository", "read_actions"),
        )
        issue = service.sync().issue(1)
        self.assertEqual((2, 4), issue.dependencies)
        self.assertEqual((4,), issue.blocked_by)

    def test_pagination_collects_every_page_and_detects_loops(self):
        class PaginatedPort(FakePort):
            def list_issues(self, cursor=None):
                if cursor is None:
                    return Page(({"number": 1},), "https://api.github.com/page/2")
                return Page(({"number": 2},), None)

        port = PaginatedPort()
        rows = _collect(port.list_issues)
        self.assertEqual([1, 2], [item["number"] for item in rows])

        class LoopPort(FakePort):
            def list_issues(self, cursor=None):
                return Page(({"number": 1},), "https://api.github.com/repeat")

        with self.assertRaisesRegex(Exception, "Pagination loop"):
            _collect(LoopPort().list_issues)

    def test_stale_branch_sha_is_reported_and_blocks_progress(self):
        port = FakePort()
        port.branches["feature/issue-1-capture"] = SHA_B
        service = GitHubSyncService(
            port,
            grants=("read_issues", "read_repository", "read_actions", "write_issue_progress"),
        )
        report = service.sync()
        self.assertTrue(report.pull_requests[0].stale)
        with self.assertRaises(StaleHeadError):
            service.post_progress_comment(1, "Progress", "feature/issue-1-capture", SHA_A)
        self.assertEqual([], port.comments.get(1, []))

    def test_cancelled_required_check_is_not_success(self):
        port = FakePort()
        port.checks[SHA_A][0]["conclusion"] = "cancelled"
        service = GitHubSyncService(
            port,
            grants=("read_issues", "read_repository", "read_actions"),
        )
        self.assertEqual("failed", service.sync().pull_requests[0].required_check_state)

    def test_progress_comment_is_idempotent(self):
        port = FakePort()
        service = GitHubSyncService(
            port,
            grants=("read_issues", "read_repository", "write_issue_progress"),
        )
        first = service.post_progress_comment(1, "Validated exact head.", "feature/issue-1-capture", SHA_A)
        second = service.post_progress_comment(1, "Validated exact head.", "feature/issue-1-capture", SHA_A)
        self.assertTrue(first)
        self.assertFalse(second)
        self.assertEqual(1, len(port.comments[1]))

    def test_interrupted_progress_post_does_not_duplicate_remote_comment(self):
        port = FakePort()
        ledger = FailingLedger()
        service = GitHubSyncService(
            port,
            grants=("read_issues", "read_repository", "write_issue_progress"),
            ledger=ledger,
        )
        with self.assertRaisesRegex(RuntimeError, "simulated interruption"):
            service.post_progress_comment(1, "Progress survives restart.", "feature/issue-1-capture", SHA_A)
        self.assertEqual(1, len(port.comments[1]))
        self.assertFalse(
            service.post_progress_comment(1, "Progress survives restart.", "feature/issue-1-capture", SHA_A)
        )
        self.assertEqual(1, len(port.comments[1]))

    def test_unauthorized_writes_and_merge_are_denied(self):
        service = GitHubSyncService(FakePort())
        with self.assertRaises(UnauthorizedActionError):
            service.post_progress_comment(1, "No grant", "feature/issue-1-capture", SHA_A)
        with self.assertRaises(UnauthorizedActionError):
            service.authorize_action("merge_pull_request")
        with self.assertRaises(UnauthorizedActionError):
            GitHubSyncService(FakePort(), grants=("merge_pull_request",))

    def test_evidence_backed_closure_requires_gate_all_criteria_and_merged_pr(self):
        port = FakePort()
        port.pull_requests[0]["state"] = "closed"
        port.pull_requests[0]["merged_at"] = "2026-11-30T02:00:00Z"
        port.branches.clear()  # merged branches may be auto-deleted
        service = GitHubSyncService(
            port,
            grants=("read_issues", "read_actions", "write_issue_metadata"),
        )
        criteria = [
            {"id": "A1", "status": "met", "evidence_required": ["workflow_run"]},
        ]
        evidence = {
            "A1": [
                {
                    "kind": "workflow_run",
                    "reference": "https://github.com/example/repo/actions/runs/1",
                    "head_sha": SHA_A,
                    "claim": "Required Android CI passed on the merged PR head.",
                }
            ]
        }
        gate = {"action": "close_issue", "reason": "All acceptance criteria are met with exact-head evidence.", "status": "approved"}
        self.assertTrue(
            service.close_issue_with_evidence(
                1, None, SHA_A, criteria, evidence, gate
            )
        )
        self.assertEqual("closed", port.get_issue(1)["state"])
        self.assertEqual(1, len(port.closed_issues))

    def test_closure_rejects_missing_criterion_evidence_and_unapproved_gate(self):
        port = FakePort()
        service = GitHubSyncService(
            port,
            grants=("read_issues", "read_repository", "read_actions", "write_issue_metadata"),
        )
        criteria = [{"id": "A1", "status": "met", "evidence_required": ["workflow_run"]}]
        with self.assertRaises(EvidenceGateError):
            service.close_issue_with_evidence(
                1,
                "feature/issue-1-capture",
                SHA_A,
                criteria,
                {},
                {"action": "close_issue", "reason": "All acceptance criteria are met with exact-head evidence.", "status": "approved"},
            )
        with self.assertRaises(UnauthorizedActionError):
            service.close_issue_with_evidence(
                1,
                "feature/issue-1-capture",
                SHA_A,
                criteria,
                {"A1": [{"kind": "workflow_run", "reference": "run/1", "head_sha": SHA_A, "claim": "passed"}]},
                {"action": "close_issue", "reason": "Awaiting owner approval.", "status": "pending"},
            )

    def test_closure_requires_every_declared_evidence_kind(self):
        port = FakePort()
        service = GitHubSyncService(
            port,
            grants=("read_issues", "read_repository", "read_actions", "write_issue_metadata"),
        )
        criteria = [{"id": "A1", "status": "met", "evidence_required": ["workflow_run", "artifact"]}]
        evidence = {
            "A1": [{"kind": "workflow_run", "reference": "run/1", "head_sha": SHA_A, "claim": "passed"}]
        }
        with self.assertRaises(EvidenceGateError):
            service.close_issue_with_evidence(
                1, "feature/issue-1-capture", SHA_A, criteria, evidence,
                {"action": "close_issue", "reason": "All acceptance criteria are met with exact-head evidence.", "status": "approved"},
            )

    def test_closure_rejects_issue_changed_after_sync_snapshot(self):
        class StaleIssuePort(FakePort):
            def get_issue(self, issue_number):
                current = dict(super().get_issue(issue_number))
                current["updated_at"] = "2026-11-30T03:00:00Z"
                return current

        port = StaleIssuePort()
        port.pull_requests[0]["state"] = "closed"
        port.pull_requests[0]["merged_at"] = "2026-11-30T02:00:00Z"
        port.branches.clear()
        service = GitHubSyncService(
            port,
            grants=("read_issues", "read_actions", "write_issue_metadata"),
        )
        criteria = [{"id": "A1", "status": "met", "evidence_required": ["workflow_run"]}]
        evidence = {"A1": [{"kind": "workflow_run", "reference": "run/1", "head_sha": SHA_A, "claim": "passed"}]}
        with self.assertRaises(StaleHeadError):
            service.close_issue_with_evidence(
                1, None, SHA_A, criteria, evidence,
                {"action": "close_issue", "reason": "All acceptance criteria are met with exact-head evidence.", "status": "approved"},
            )

    def test_closure_rejects_cancelled_ci_even_with_otherwise_valid_evidence(self):
        port = FakePort()
        port.pull_requests[0]["state"] = "closed"
        port.pull_requests[0]["merged_at"] = "2026-11-30T02:00:00Z"
        port.branches.clear()
        port.checks[SHA_A][0]["conclusion"] = "cancelled"
        service = GitHubSyncService(
            port,
            grants=("read_issues", "read_actions", "write_issue_metadata"),
        )
        criteria = [{"id": "A1", "status": "met", "evidence_required": ["workflow_run"]}]
        evidence = {"A1": [{"kind": "workflow_run", "reference": "run/1", "head_sha": SHA_A, "claim": "claimed"}]}
        with self.assertRaises(EvidenceGateError):
            service.close_issue_with_evidence(
                1, None, SHA_A, criteria, evidence,
                {"action": "close_issue", "reason": "All acceptance criteria are met with exact-head evidence.", "status": "approved"},
            )


class GitHubRESTPortTests(unittest.TestCase):
    def test_rest_pagination_uses_link_header(self):
        first = HttpResponse(
            200,
            {"Link": '<https://api.github.com/repos/o/r/issues?page=2>; rel="next"'},
            json.dumps([{"number": 1}]).encode(),
        )
        second = HttpResponse(200, {}, json.dumps([{"number": 2}]).encode())
        transport = FakeTransport([first, second])
        port = GitHubRESTPort("o", "r", "token", grants=("read_issues",), transport=transport)
        page1 = port.list_issues()
        page2 = port.list_issues(page1.next_url)
        self.assertEqual([1], [item["number"] for item in page1.items])
        self.assertEqual([2], [item["number"] for item in page2.items])
        self.assertIsNone(page2.next_url)

    def test_rate_limit_retries_only_with_retry_after(self):
        transport = FakeTransport(
            [
                HttpResponse(429, {"Retry-After": "0"}, b'{"message":"rate limited"}'),
                HttpResponse(200, {}, b"[]"),
            ]
        )
        sleeps = []
        port = GitHubRESTPort(
            "o", "r", "token", grants=("read_issues",), transport=transport,
            max_retries=1, sleeper=sleeps.append,
        )
        self.assertEqual((), port.list_issues().items)
        self.assertEqual(2, len(transport.calls))
        self.assertEqual([0.0], sleeps)

    def test_permission_error_fails_without_retry(self):
        transport = FakeTransport([HttpResponse(403, {}, b'{"message":"forbidden"}')])
        port = GitHubRESTPort(
            "o", "r", "token", grants=("read_issues",), transport=transport,
            max_retries=3, sleeper=lambda _: None,
        )
        with self.assertRaises(GitHubAPIError) as raised:
            port.list_issues()
        self.assertEqual(403, raised.exception.status_code)
        self.assertEqual(1, len(transport.calls))

    def test_write_endpoint_is_denied_before_http_without_grant(self):
        transport = FakeTransport([])
        port = GitHubRESTPort("o", "r", "token", transport=transport)
        with self.assertRaises(UnauthorizedActionError):
            port.create_issue_comment(1, "not authorized")
        self.assertEqual([], transport.calls)


if __name__ == "__main__":
    unittest.main()

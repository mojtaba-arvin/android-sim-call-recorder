"""Default-deny GitHub synchronization with explicit, narrow write gates."""

from __future__ import annotations

import hashlib
import io
import json
import re
import time
import unicodedata
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from dataclasses import dataclass
from typing import Any, Callable, Mapping, Protocol, Sequence

from .execution_ledger import ExecutionLedger


_ALLOWED_GRANTS = frozenset(
    {
        "read_repository",
        "read_issues",
        "write_issue_progress",
        "write_issue_metadata",
        "create_branch",
        "write_feature_branch",
        "create_pull_request",
        "read_actions",
        "read_logs",
        "read_artifacts",
        "run_tests",
        "read_official_web_sources",
    }
)
_FORBIDDEN_ACTIONS = frozenset(
    {
        "merge_pull_request",
        "enable_auto_merge",
        "bypass_ruleset",
        "change_branch_protection",
        "change_repository_permissions",
        "read_or_write_secrets",
        "publish_release",
        "create_release_tag",
        "publish_apk_or_aar",
        "workflow_dispatch",
        "workflow_cancel",
        "delete_branch",
        "force_push",
    }
)


class SyncError(RuntimeError):
    """Base class for synchronization failures."""


class UnauthorizedActionError(SyncError):
    """Raised when a task requests an action outside its explicit grants."""


class StaleHeadError(SyncError):
    """Raised when the expected branch/PR SHA is no longer current."""


class EvidenceGateError(SyncError):
    """Raised when issue closure lacks complete, current acceptance evidence."""


class GitHubAPIError(SyncError):
    def __init__(
        self,
        status_code: int,
        message: str,
        retry_after: float | None = None,
    ) -> None:
        super().__init__(f"GitHub API {status_code}: {message}")
        self.status_code = status_code
        self.retry_after = retry_after


class ToolGrantPolicy:
    """An exact task-scoped allow-list. Empty grants deny all operations."""

    def __init__(self, grants: Sequence[str] = ()) -> None:
        if len(set(grants)) != len(grants):
            raise UnauthorizedActionError("Duplicate tool grants are denied")
        unknown = set(grants) - _ALLOWED_GRANTS
        if unknown:
            raise UnauthorizedActionError(f"Unknown tool grants are denied: {sorted(unknown)}")
        self.grants = frozenset(grants)

    def require(self, grant: str) -> None:
        if grant not in _ALLOWED_GRANTS or grant not in self.grants:
            raise UnauthorizedActionError(f"Task does not grant {grant!r}")

    @staticmethod
    def deny_forbidden(action: str) -> None:
        if action in _FORBIDDEN_ACTIONS:
            raise UnauthorizedActionError(f"Orchestrator action is permanently denied: {action}")


@dataclass(frozen=True)
class HttpResponse:
    status: int
    headers: Mapping[str, str]
    body: bytes


class HttpTransport(Protocol):
    def request(
        self,
        method: str,
        url: str,
        headers: Mapping[str, str],
        body: bytes | None = None,
    ) -> HttpResponse: ...


class UrllibTransport:
    """Small standard-library transport; HTTP errors are returned for classification."""

    def request(
        self,
        method: str,
        url: str,
        headers: Mapping[str, str],
        body: bytes | None = None,
    ) -> HttpResponse:
        request = urllib.request.Request(url, data=body, headers=dict(headers), method=method)
        try:
            with urllib.request.urlopen(request, timeout=20) as response:
                return HttpResponse(
                    status=response.status,
                    headers=dict(response.headers.items()),
                    body=response.read(),
                )
        except urllib.error.HTTPError as error:
            return HttpResponse(
                status=error.code,
                headers=dict(error.headers.items()) if error.headers else {},
                body=error.read(),
            )
        except urllib.error.URLError as error:
            raise SyncError(f"GitHub transport failure: {error.reason}") from error


@dataclass(frozen=True)
class Page:
    items: tuple[Mapping[str, Any], ...]
    next_url: str | None = None


@dataclass(frozen=True)
class IssueRecord:
    number: int
    title: str
    state: str
    body: str
    updated_at: str
    dependencies: tuple[int, ...]
    blocked_by: tuple[int, ...] = ()
    linked_pr_numbers: tuple[int, ...] = ()


@dataclass(frozen=True)
class CheckRecord:
    name: str
    head_sha: str
    status: str
    conclusion: str | None
    started_at: str = ""
    created_at: str = ""

    @property
    def successful(self) -> bool:
        return self.status == "completed" and self.conclusion == "success"


@dataclass(frozen=True)
class PullRequestRecord:
    number: int
    title: str
    state: str
    head_ref: str
    head_sha: str
    base_ref: str
    merged: bool
    mergeable: bool | None
    linked_issues: tuple[int, ...]
    current_branch_sha: str | None = None
    stale: bool = True
    required_check_state: str = "missing"


@dataclass(frozen=True)
class SyncReport:
    issues: tuple[IssueRecord, ...]
    pull_requests: tuple[PullRequestRecord, ...]
    duplicate_groups: tuple[tuple[int, ...], ...]

    def issue(self, number: int) -> IssueRecord:
        for item in self.issues:
            if item.number == number:
                return item
        raise SyncError(f"Issue #{number} was not present in the synchronized snapshot")


class GitHubPort(Protocol):
    def list_issues(self, cursor: str | None = None) -> Page: ...
    def list_pull_requests(self, cursor: str | None = None) -> Page: ...
    def get_issue(self, issue_number: int) -> Mapping[str, Any]: ...
    def get_branch_sha(self, branch: str) -> str | None: ...
    def list_check_runs(self, sha: str, cursor: str | None = None) -> Page: ...
    def list_workflow_runs_for_commit(self, sha: str, cursor: str | None = None) -> Page: ...
    def list_workflow_jobs(self, run_id: int, cursor: str | None = None) -> Page: ...
    def list_workflow_artifacts(self, run_id: int, cursor: str | None = None) -> Page: ...
    def get_workflow_job_logs(self, job_id: int) -> str: ...
    def rerun_failed_job(self, job_id: int, *, expected_head_sha: str, current_head_sha: str, run_head_sha: str, job_conclusion: str, classification: str) -> None: ...
    def list_issue_comments(self, issue_number: int, cursor: str | None = None) -> Page: ...
    def create_issue_comment(self, issue_number: int, body: str) -> None: ...
    def close_issue(self, issue_number: int, approval_gate: Mapping[str, str]) -> None: ...


def _next_link(headers: Mapping[str, str]) -> str | None:
    link = next((value for key, value in headers.items() if key.lower() == "link"), "")
    match = re.search(r'<([^>]+)>;\s*rel="next"', link)
    return match.group(1) if match else None


class GitHubRESTPort:
    """GitHub REST adapter. Reads and writes are independently grant-gated."""

    def __init__(
        self,
        owner: str,
        repository: str,
        token: str,
        grants: Sequence[str] = (),
        transport: HttpTransport | None = None,
        max_retries: int = 2,
        sleeper: Callable[[float], None] = time.sleep,
    ) -> None:
        if not owner.strip() or not repository.strip() or not token.strip():
            raise ValueError("owner, repository, and token are required")
        if max_retries < 0:
            raise ValueError("max_retries cannot be negative")
        self.owner = owner
        self.repository = repository
        self.token = token
        self.policy = ToolGrantPolicy(grants)
        self.transport = transport or UrllibTransport()
        self.max_retries = max_retries
        self.sleeper = sleeper
        self.api_base = "https://api.github.com"

    def _request(
        self,
        method: str,
        path_or_url: str,
        grant: str,
        payload: Mapping[str, Any] | None = None,
    ) -> tuple[Any, Mapping[str, str]]:
        self.policy.require(grant)
        url = path_or_url if path_or_url.startswith("https://") else (
            f"{self.api_base}/repos/{self.owner}/{self.repository}/{path_or_url.lstrip('/')}"
        )
        body = json.dumps(payload).encode("utf-8") if payload is not None else None
        headers = {
            "Accept": "application/vnd.github+json",
            "Authorization": f"Bearer {self.token}",
            "X-GitHub-Api-Version": "2022-11-28",
            "User-Agent": "android-sim-call-recorder-rd-orchestrator",
        }
        if body is not None:
            headers["Content-Type"] = "application/json"

        for attempt in range(self.max_retries + 1):
            response = self.transport.request(method, url, headers, body)
            if 200 <= response.status < 300:
                if not response.body:
                    return None, response.headers
                return json.loads(response.body.decode("utf-8")), response.headers

            message = response.body.decode("utf-8", errors="replace")[:1000]
            retry_after_raw = next(
                (value for key, value in response.headers.items() if key.lower() == "retry-after"),
                None,
            )
            retry_after: float | None = None
            if retry_after_raw is not None:
                try:
                    retry_after = max(0.0, float(retry_after_raw))
                except ValueError:
                    retry_after = None

            if response.status == 429 and retry_after is not None and attempt < self.max_retries:
                self.sleeper(retry_after)
                continue
            if 500 <= response.status < 600 and attempt < self.max_retries:
                self.sleeper(min(2.0**attempt, 5.0))
                continue
            raise GitHubAPIError(response.status, message, retry_after)

        raise SyncError("GitHub request exhausted its bounded retry policy")


    def _request_bytes(self, method: str, path_or_url: str, grant: str, max_bytes: int) -> bytes:
        self.policy.require(grant)
        url = path_or_url if path_or_url.startswith("https://") else (
            f"{self.api_base}/repos/{self.owner}/{self.repository}/{path_or_url.lstrip('/')}"
        )
        headers = {
            "Accept": "application/vnd.github+json",
            "Authorization": f"Bearer {self.token}",
            "X-GitHub-Api-Version": "2022-11-28",
            "User-Agent": "android-sim-call-recorder-rd-orchestrator",
        }
        for attempt in range(self.max_retries + 1):
            response = self.transport.request(method, url, headers)
            if 200 <= response.status < 300:
                if len(response.body) > max_bytes:
                    raise SyncError(f"GitHub response exceeds the {max_bytes}-byte safety limit")
                return response.body
            message = response.body.decode("utf-8", errors="replace")[:1000]
            retry_after_raw = next(
                (value for key, value in response.headers.items() if key.lower() == "retry-after"),
                None,
            )
            retry_after = None
            if retry_after_raw is not None:
                try:
                    retry_after = max(0.0, float(retry_after_raw))
                except ValueError:
                    pass
            if response.status == 429 and retry_after is not None and attempt < self.max_retries:
                self.sleeper(retry_after)
                continue
            if 500 <= response.status < 600 and attempt < self.max_retries:
                self.sleeper(min(2.0**attempt, 5.0))
                continue
            raise GitHubAPIError(response.status, message, retry_after)
        raise SyncError("GitHub binary request exhausted its bounded retry policy")

    def _page(self, path: str, cursor: str | None, collection_key: str | None, grant: str) -> Page:
        data, headers = self._request("GET", cursor or path, grant)
        if collection_key is not None:
            items = data.get(collection_key, [])
        else:
            items = data
        if not isinstance(items, list):
            raise SyncError(f"GitHub API returned a non-list collection for {path}")
        return Page(tuple(item for item in items if isinstance(item, Mapping)), _next_link(headers))

    def list_issues(self, cursor: str | None = None) -> Page:
        return self._page("issues?state=all&per_page=100", cursor, None, "read_issues")

    def list_pull_requests(self, cursor: str | None = None) -> Page:
        return self._page("pulls?state=all&per_page=100", cursor, None, "read_issues")

    def get_issue(self, issue_number: int) -> Mapping[str, Any]:
        data, _ = self._request("GET", f"issues/{issue_number}", "read_issues")
        if not isinstance(data, Mapping):
            raise SyncError(f"Issue #{issue_number} response was not an object")
        return data

    def get_branch_sha(self, branch: str) -> str | None:
        encoded = urllib.parse.quote(branch, safe="")
        try:
            data, _ = self._request("GET", f"git/ref/heads/{encoded}", "read_repository")
        except GitHubAPIError as error:
            if error.status_code == 404:
                return None
            raise
        return str(data.get("object", {}).get("sha") or "") or None

    def list_check_runs(self, sha: str, cursor: str | None = None) -> Page:
        path = f"commits/{sha}/check-runs?per_page=100"
        return self._page(path, cursor, "check_runs", "read_actions")


    def list_workflow_runs_for_commit(self, sha: str, cursor: str | None = None) -> Page:
        if not re.fullmatch(r"[0-9a-f]{40}", sha):
            raise ValueError("workflow run lookup requires a full lowercase commit SHA")
        path = f"actions/runs?head_sha={sha}&per_page=100"
        return self._page(path, cursor, "workflow_runs", "read_actions")

    def list_workflow_jobs(self, run_id: int, cursor: str | None = None) -> Page:
        if isinstance(run_id, bool) or not isinstance(run_id, int) or run_id < 1:
            raise ValueError("workflow run ID must be a positive integer")
        path = f"actions/runs/{run_id}/jobs?per_page=100"
        return self._page(path, cursor, "jobs", "read_actions")

    def list_workflow_artifacts(self, run_id: int, cursor: str | None = None) -> Page:
        if isinstance(run_id, bool) or not isinstance(run_id, int) or run_id < 1:
            raise ValueError("workflow run ID must be a positive integer")
        path = f"actions/runs/{run_id}/artifacts?per_page=100"
        return self._page(path, cursor, "artifacts", "read_artifacts")

    def get_workflow_job_logs(self, job_id: int) -> str:
        if isinstance(job_id, bool) or not isinstance(job_id, int) or job_id < 1:
            raise ValueError("workflow job ID must be a positive integer")
        payload = self._request_bytes("GET", f"actions/jobs/{job_id}/logs", "read_logs", 5 * 1024 * 1024)
        try:
            with zipfile.ZipFile(io.BytesIO(payload)) as archive:
                entries = archive.infolist()
                if len(entries) > 30 or sum(item.file_size for item in entries) > 10 * 1024 * 1024:
                    raise SyncError("Workflow log archive exceeds the expanded-size safety limit")
                chunks = []
                for item in entries:
                    if item.is_dir():
                        continue
                    if item.file_size > 2 * 1024 * 1024:
                        raise SyncError("A workflow log file exceeds the per-file safety limit")
                    chunks.append(archive.read(item).decode("utf-8", errors="replace"))
                return "\n".join(chunks)[-1_000_000:]
        except zipfile.BadZipFile:
            return payload.decode("utf-8", errors="replace")[-1_000_000:]

    def rerun_failed_job(
        self,
        job_id: int,
        *,
        expected_head_sha: str,
        current_head_sha: str,
        run_head_sha: str,
        job_conclusion: str,
        classification: str,
    ) -> None:
        from .ci_feedback import retry_is_allowed

        if isinstance(job_id, bool) or not isinstance(job_id, int) or job_id < 1:
            raise ValueError("workflow job ID must be a positive integer")
        if not retry_is_allowed(
            expected_head_sha=expected_head_sha,
            current_head_sha=current_head_sha,
            run_head_sha=run_head_sha,
            job_conclusion=job_conclusion,
            classification=classification,
        ):
            raise UnauthorizedActionError("Only a confirmed transient failed job on the current exact SHA may be retried")
        self._request("POST", f"actions/jobs/{job_id}/rerun", "run_tests")

    def list_issue_comments(self, issue_number: int, cursor: str | None = None) -> Page:
        path = f"issues/{issue_number}/comments?per_page=100"
        return self._page(path, cursor, None, "read_issues")

    def create_issue_comment(self, issue_number: int, body: str) -> None:
        if issue_number < 1 or not body.strip():
            raise ValueError("A positive issue number and non-empty comment body are required")
        self._request(
            "POST",
            f"issues/{issue_number}/comments",
            "write_issue_progress",
            {"body": body},
        )

    def close_issue(self, issue_number: int, approval_gate: Mapping[str, str]) -> None:
        if issue_number < 1:
            raise ValueError("Issue number must be positive")
        if (
            approval_gate.get("action") != "close_issue"
            or approval_gate.get("status") != "approved"
            or not str(approval_gate.get("reason") or "").strip()
        ):
            raise UnauthorizedActionError("Closing an issue requires an approved close_issue gate with a reason")
        self._request(
            "PATCH",
            f"issues/{issue_number}",
            "write_issue_metadata",
            {"state": "closed"},
        )


def _collect(fetch_page: Callable[[str | None], Page], max_pages: int = 100) -> list[Mapping[str, Any]]:
    items: list[Mapping[str, Any]] = []
    cursor: str | None = None
    seen: set[str] = set()
    for _ in range(max_pages):
        page = fetch_page(cursor)
        items.extend(page.items)
        if not page.next_url:
            return items
        if page.next_url in seen:
            raise SyncError("Pagination loop detected; refusing incomplete synchronization")
        seen.add(page.next_url)
        cursor = page.next_url
    raise SyncError(f"Pagination exceeded the safety limit of {max_pages} pages")


def _issue_dependencies(body: str) -> tuple[int, ...]:
    matches = re.findall(
        r"(?im)^\s*(?:[-*]\s*)?(?:depends on|blocked by)\s*:?\s*#(\d+)\b",
        body or "",
    )
    return tuple(sorted({int(item) for item in matches}))


def _linked_issues(body: str) -> tuple[int, ...]:
    matches = re.findall(r"(?i)\b(?:closes|fixes|resolves)\s+#(\d+)\b", body or "")
    return tuple(sorted({int(item) for item in matches}))


def _normalize_title(title: str) -> str:
    normalized = unicodedata.normalize("NFKC", title).casefold()
    return " ".join(re.findall(r"[a-z0-9]+", normalized))


class GitHubSyncService:
    def __init__(
        self,
        port: GitHubPort,
        grants: Sequence[str] = (),
        ledger: ExecutionLedger | None = None,
        task_id: str = "github-sync",
        required_check_context: str = "Android CI / Required checks",
    ) -> None:
        self.port = port
        self.policy = ToolGrantPolicy(grants)
        self.ledger = ledger
        self.task_id = task_id
        self.required_check_context = required_check_context

    def _record(self, action: str, **fields: Any) -> None:
        if self.ledger is not None:
            self.ledger.append({"task_id": self.task_id, "action": action, **fields})

    def sync(self) -> SyncReport:
        self.policy.require("read_issues")
        raw_issues = _collect(self.port.list_issues)
        raw_issues = [item for item in raw_issues if "pull_request" not in item]
        raw_prs = _collect(self.port.list_pull_requests)

        issue_states = {
            int(item["number"]): str(item.get("state", "open"))
            for item in raw_issues
            if item.get("number") is not None
        }
        issues: list[IssueRecord] = []
        for raw in raw_issues:
            number = int(raw["number"])
            dependencies = _issue_dependencies(str(raw.get("body") or ""))
            blocked_by = tuple(
                dependency
                for dependency in dependencies
                if issue_states.get(dependency) != "closed"
            )
            issues.append(
                IssueRecord(
                    number=number,
                    title=str(raw.get("title") or ""),
                    state=str(raw.get("state") or "open"),
                    body=str(raw.get("body") or ""),
                    updated_at=str(raw.get("updated_at") or ""),
                    dependencies=dependencies,
                    blocked_by=blocked_by,
                )
            )

        pull_requests: list[PullRequestRecord] = []
        linked_by_issue: dict[int, list[int]] = {}
        for raw in raw_prs:
            number = int(raw["number"])
            head = raw.get("head") or {}
            base = raw.get("base") or {}
            head_ref = str(head.get("ref") or "")
            head_sha = str(head.get("sha") or "")
            linked = _linked_issues(str(raw.get("body") or ""))
            for issue_number in linked:
                linked_by_issue.setdefault(issue_number, []).append(number)

            current_sha: str | None = None
            merged = bool(raw.get("merged_at"))
            stale = not merged
            check_state = "missing"
            if head_ref and head_sha and not merged:
                self.policy.require("read_repository")
                current_sha = self.port.get_branch_sha(head_ref)
                stale = current_sha != head_sha
            if head_ref and head_sha:
                self.policy.require("read_actions")
                raw_checks = _collect(lambda cursor, sha=head_sha: self.port.list_check_runs(sha, cursor))
                matching = [
                    CheckRecord(
                        name=str(item.get("name") or ""),
                        head_sha=str(item.get("head_sha") or ""),
                        status=str(item.get("status") or "unknown"),
                        conclusion=item.get("conclusion"),
                        started_at=str(item.get("started_at") or ""),
                        created_at=str(item.get("created_at") or ""),
                    )
                    for item in raw_checks
                    if str(item.get("name") or "") == self.required_check_context
                ]
                if matching:
                    matching.sort(key=lambda item: item.started_at or item.created_at)
                    latest = matching[-1]
                    check_state = "success" if latest.successful and latest.head_sha == head_sha else (
                        "pending" if latest.status != "completed" else "failed"
                    )

            pull_requests.append(
                PullRequestRecord(
                    number=number,
                    title=str(raw.get("title") or ""),
                    state=str(raw.get("state") or "open"),
                    head_ref=head_ref,
                    head_sha=head_sha,
                    base_ref=str(base.get("ref") or ""),
                    merged=merged,
                    mergeable=raw.get("mergeable"),
                    linked_issues=linked,
                    current_branch_sha=current_sha,
                    stale=stale,
                    required_check_state=check_state,
                )
            )

        duplicate_map: dict[str, list[int]] = {}
        for issue in issues:
            key = _normalize_title(issue.title)
            if key:
                duplicate_map.setdefault(key, []).append(issue.number)
        duplicates = tuple(
            tuple(sorted(numbers))
            for numbers in duplicate_map.values()
            if len(numbers) > 1
        )

        issues = [
            IssueRecord(
                number=item.number,
                title=item.title,
                state=item.state,
                body=item.body,
                updated_at=item.updated_at,
                dependencies=item.dependencies,
                blocked_by=item.blocked_by,
                linked_pr_numbers=tuple(sorted(linked_by_issue.get(item.number, []))),
            )
            for item in issues
        ]
        report = SyncReport(
            issues=tuple(sorted(issues, key=lambda item: item.number)),
            pull_requests=tuple(sorted(pull_requests, key=lambda item: item.number)),
            duplicate_groups=tuple(sorted(duplicates)),
        )
        self._record(
            "github_sync_completed",
            issue_count=len(report.issues),
            pull_request_count=len(report.pull_requests),
            duplicate_group_count=len(report.duplicate_groups),
            blocked_issue_count=sum(bool(item.blocked_by) for item in report.issues),
        )
        return report

    def post_progress_comment(
        self,
        issue_number: int,
        body: str,
        head_ref: str,
        expected_head_sha: str,
    ) -> bool:
        self.policy.require("write_issue_progress")
        self.policy.require("read_issues")
        self.policy.require("read_repository")
        if issue_number < 1 or not isinstance(body, str) or not body.strip() or not head_ref.strip():
            raise ValueError("A positive issue number and non-empty progress body are required")
        if not re.fullmatch(r"[0-9a-f]{40}", expected_head_sha):
            raise StaleHeadError("Progress comments require an exact 40-character head SHA")
        issue = self.port.get_issue(issue_number)
        if str(issue.get("state") or "open") != "open":
            raise SyncError(f"Issue #{issue_number} is not open")
        current_sha = self.port.get_branch_sha(head_ref)
        if current_sha != expected_head_sha:
            raise StaleHeadError(
                f"Branch {head_ref!r} is at {current_sha!r}, expected {expected_head_sha!r}"
            )
        key = hashlib.sha256(
            f"{issue_number}:{expected_head_sha}:{body}".encode("utf-8")
        ).hexdigest()
        marker = f"<!-- rdagent-progress:{key} -->"
        comments = _collect(
            lambda cursor: self.port.list_issue_comments(issue_number, cursor)
        )
        if any(marker in str(comment.get("body") or "") for comment in comments):
            self._record(
                "github_progress_comment_deduplicated",
                issue_number=issue_number,
                head_sha=expected_head_sha,
                idempotency_key=key,
            )
            return False
        self.port.create_issue_comment(issue_number, f"{body.rstrip()}\n\n{marker}")
        self._record(
            "github_progress_comment_created",
            issue_number=issue_number,
            head_sha=expected_head_sha,
            idempotency_key=key,
            body_sha256=hashlib.sha256(body.encode("utf-8")).hexdigest(),
        )
        return True

    def close_issue_with_evidence(
        self,
        issue_number: int,
        head_ref: str | None,
        expected_head_sha: str,
        acceptance_criteria: Sequence[Mapping[str, Any]],
        evidence_by_criterion: Mapping[str, Sequence[Mapping[str, Any]]],
        approval_gate: Mapping[str, str],
    ) -> bool:
        self.policy.require("write_issue_metadata")
        self.policy.require("read_issues")
        self.policy.require("read_actions")
        if head_ref:
            self.policy.require("read_repository")
        if (
            approval_gate.get("action") != "close_issue"
            or approval_gate.get("status") != "approved"
            or not str(approval_gate.get("reason") or "").strip()
        ):
            raise UnauthorizedActionError("Issue closure requires an approved close_issue gate with a reason")
        if issue_number < 1:
            raise ValueError("Issue number must be positive")
        if not re.fullmatch(r"[0-9a-f]{40}", expected_head_sha):
            raise StaleHeadError("Issue closure requires an exact 40-character head SHA")
        if not acceptance_criteria or any(item.get("status") != "met" for item in acceptance_criteria):
            raise EvidenceGateError("Every mandatory acceptance criterion must be marked met")

        required_ids = {str(item.get("id") or "") for item in acceptance_criteria}
        if "" in required_ids or set(evidence_by_criterion) != required_ids:
            raise EvidenceGateError("Evidence must be mapped to every acceptance criterion exactly")
        allowed_evidence_kinds = {
            "source_file",
            "official_documentation",
            "test_report",
            "workflow_run",
            "workflow_job",
            "artifact",
            "review_comment",
            "physical_device_record",
            "owner_approval",
        }
        evidence_count = 0
        for criterion in acceptance_criteria:
            criterion_id = str(criterion["id"])
            records = tuple(evidence_by_criterion.get(criterion_id, ()))
            if not records:
                raise EvidenceGateError(f"Acceptance criterion {criterion_id!r} has no evidence")
            required_kinds = set(criterion.get("evidence_required") or [])
            available_kinds = {item.get("kind") for item in records}
            if not required_kinds.issubset(available_kinds):
                raise EvidenceGateError(
                    f"Acceptance criterion {criterion_id!r} lacks required evidence kinds {sorted(required_kinds - available_kinds)}"
                )
            for item in records:
                evidence_count += 1
                kind = item.get("kind")
                if kind not in allowed_evidence_kinds:
                    raise EvidenceGateError(f"Unsupported evidence kind {kind!r}")
                evidence_sha = item.get("head_sha")
                if not item.get("reference") or not item.get("claim"):
                    raise EvidenceGateError("Evidence records require a reference and a claim")
                if evidence_sha != expected_head_sha and not (
                    evidence_sha is None and kind == "physical_device_record"
                ):
                    raise StaleHeadError(
                        f"Evidence for criterion {criterion_id!r} is not tied to the expected SHA or a physical-device record"
                    )

        current_sha: str | None = None
        if head_ref:
            current_sha = self.port.get_branch_sha(head_ref)
            if current_sha is not None and current_sha != expected_head_sha:
                raise StaleHeadError(
                    f"Branch {head_ref!r} is at {current_sha!r}, expected {expected_head_sha!r}"
                )

        report = self.sync()
        issue = report.issue(issue_number)
        if issue.state != "open":
            return False
        if issue.blocked_by:
            raise EvidenceGateError(f"Issue #{issue_number} is blocked by {issue.blocked_by}")
        linked_prs = [
            pr for pr in report.pull_requests if issue_number in pr.linked_issues
        ]
        if current_sha is None and not any(
            pr.merged and pr.head_sha == expected_head_sha for pr in linked_prs
        ):
            raise StaleHeadError(
                "The branch is absent; closure requires a merged linked PR on the expected SHA"
            )
        for pr in linked_prs:
            if not pr.merged:
                raise EvidenceGateError(f"Linked PR #{pr.number} is not merged")
            if pr.head_sha != expected_head_sha:
                raise StaleHeadError(f"Linked PR #{pr.number} does not match the expected SHA")
            if pr.required_check_state != "success":
                raise EvidenceGateError(
                    f"Linked PR #{pr.number} required check is {pr.required_check_state}"
                )

        current_issue = self.port.get_issue(issue_number)
        if str(current_issue.get("state") or "open") != "open":
            return False
        if str(current_issue.get("updated_at") or "") != issue.updated_at:
            raise StaleHeadError(f"Issue #{issue_number} changed during closure preflight")

        self.port.close_issue(issue_number, approval_gate)
        self._record(
            "github_issue_closed_with_evidence",
            issue_number=issue_number,
            head_sha=expected_head_sha,
            evidence_count=evidence_count,
            linked_pr_count=len(linked_prs),
        )
        return True

    @staticmethod
    def authorize_action(action: str) -> None:
        ToolGrantPolicy.deny_forbidden(action)
        raise UnauthorizedActionError(
            f"Action {action!r} is not implemented by the local orchestrator; use the approved human workflow"
        )

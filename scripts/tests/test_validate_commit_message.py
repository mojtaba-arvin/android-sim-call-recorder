import json
import sys
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from validate_commit_message import (  # noqa: E402
    ValidationError,
    fetch_pr_commits,
    validate_message,
    validate_pull_request,
)


class CommitMessageValidationTests(unittest.TestCase):
    def test_accepts_repository_types_and_optional_scope(self):
        for kind in (
            "build", "chore", "ci", "compat", "db", "docs", "feat", "fix", "deprecate",
            "perf", "probe", "refactor", "release", "revert", "security",
            "style", "test", "ui",
        ):
            with self.subTest(kind=kind):
                validate_message(f"{kind}(audio-capture): preserve call state")
        validate_message("docs: clarify the experimental API floor")

    def test_rejects_malformed_headers_and_unknown_types(self):
        for message in (
            "Update docs",
            "unknown(scope): update docs",
            "Feat(audio): preserve call state",
            "fix(Audio): preserve call state",
            "fix(audio_capture): preserve call state",
            "fix(audio): Preserve call state",
            "fix(audio): preserve call state.",
            "fix(audio):  preserve call state",
            " fix(audio): preserve call state",
            "fix(audio): preserve call state ",
            "fix(audio): preserve\tcall state",
        ):
            with self.subTest(message=message), self.assertRaises(ValidationError):
                validate_message(message)

    def test_enforces_subject_length(self):
        validate_message("docs: " + "a" * 93)
        with self.assertRaisesRegex(ValidationError, "maximum is 100"):
            validate_message("docs: " + "a" * 95)

    def test_empty_and_control_character_messages_fail(self):
        for message in ("", "  ", "fix(audio): bad\x00subject", "fix(audio): bad\rsubject"):
            with self.subTest(message=repr(message)), self.assertRaises(ValidationError):
                validate_message(message)

    def test_breaking_marker_requires_nonempty_footer(self):
        with self.assertRaisesRegex(ValidationError, "BREAKING CHANGE"):
            validate_message("feat(sdk)!: remove legacy facade")
        validate_message(
            "feat(sdk)!: remove legacy facade\n\n"
            "BREAKING CHANGE: clients must migrate to the new facade"
        )

    def test_generated_merge_subjects_are_narrowly_allowed(self):
        validate_message("Merge pull request #123 from owner/fix/issue-2-audio")
        validate_message("Merge branch 'main' into fix/issue-2-audio")
        with self.assertRaises(ValidationError):
            validate_message("Merge my changes")

    def test_pr_title_and_every_commit_are_checked_including_non_head(self):
        event = {
            "repository": {"full_name": "owner/repo"},
            "pull_request": {"number": 17, "title": "feat(audio): add capture guard"},
        }
        commits = [
            {"sha": "a" * 40, "commit": {"message": "feat(audio): add capture guard"}},
            {"sha": "b" * 40, "commit": {"message": "WIP"}},
        ]
        with patch("validate_commit_message.fetch_pr_commits", return_value=commits):
            errors = validate_pull_request(event, "token")
        self.assertEqual(1, len(errors))
        self.assertIn("commit 2", errors[0])
        self.assertIn("WIP", errors[0])

    def test_invalid_pr_title_fails_even_when_commits_are_valid(self):
        event = {
            "repository": {"full_name": "owner/repo"},
            "pull_request": {"number": 17, "title": "Add capture guard"},
        }
        commits = [{"sha": "a" * 40, "commit": {"message": "feat(audio): add capture guard"}}]
        with patch("validate_commit_message.fetch_pr_commits", return_value=commits):
            errors = validate_pull_request(event, "token")
        self.assertTrue(any(error.startswith("PR title:") for error in errors))

    def test_breaking_pr_title_requires_footer_in_any_commit_message(self):
        event = {
            "repository": {"full_name": "owner/repo"},
            "pull_request": {"number": 18, "title": "feat(sdk)!: remove legacy facade"},
        }
        without_footer = [
            {"sha": "a" * 40, "commit": {"message": "feat(sdk)!: remove legacy facade"}}
        ]
        with patch("validate_commit_message.fetch_pr_commits", return_value=without_footer):
            errors = validate_pull_request(event, "token")
        self.assertTrue(any("BREAKING CHANGE" in error for error in errors))

        with_footer = [
            {
                "sha": "b" * 40,
                "commit": {
                    "message": "docs(sdk): document breaking migration\n\n"
                    "BREAKING CHANGE: clients must use the replacement facade"
                },
            }
        ]
        with patch("validate_commit_message.fetch_pr_commits", return_value=with_footer):
            errors = validate_pull_request(event, "token")
        self.assertFalse(any("BREAKING CHANGE" in error for error in errors), repr(errors))

    def test_pagination_fetches_every_page_and_requires_terminal_page(self):
        class Headers(dict):
            def get(self, key, default=""):
                return super().get(key, default)

        class Response:
            def __init__(self, payload, link=""):
                self.payload = payload
                self.headers = Headers({"Link": link})

            def __enter__(self):
                return self

            def __exit__(self, *_args):
                return False

            def read(self):
                return json.dumps(self.payload).encode()

        page_one = [{"sha": f"{i:040x}", "commit": {"message": "test: cover page one"}} for i in range(100)]
        page_two = [{"sha": "b" * 40, "commit": {"message": "test: cover terminal page"}}]
        responses = [
            Response(page_one, '<https://api.github.test/page=2>; rel="next"'),
            Response(page_two),
        ]
        requested = []

        def opener(request, timeout=30):
            requested.append(request.full_url)
            return responses.pop(0)

        result = fetch_pr_commits("https://api.github.test/pulls/1", "token", opener)
        self.assertEqual(101, len(result))
        self.assertEqual(2, len(requested))
        self.assertIn("page=2", requested[1])

    def test_missing_commit_sha_fails_closed(self):
        class Headers(dict):
            def get(self, key, default=""):
                return super().get(key, default)

        class Response:
            headers = Headers()

            def __enter__(self):
                return self

            def __exit__(self, *_args):
                return False

            def read(self):
                return json.dumps([
                    {"commit": {"message": "test: message without SHA"}}
                ]).encode()

        with self.assertRaisesRegex(ValidationError, "valid full SHA"):
            fetch_pr_commits(
                "https://api.github.test/pulls/1",
                "token",
                lambda *_a, **_k: Response(),
            )

    def test_full_page_without_next_link_probes_terminal_page(self):
        class Headers(dict):
            def get(self, key, default=""):
                return super().get(key, default)

        class Response:
            def __init__(self, payload):
                self.payload = payload
                self.headers = Headers()

            def __enter__(self):
                return self

            def __exit__(self, *_args):
                return False

            def read(self):
                return json.dumps(self.payload).encode()

        full_page = [
            {"sha": f"{i:040x}", "commit": {"message": "test: cover page"}}
            for i in range(100)
        ]
        responses = [Response(full_page), Response([])]
        requested = []

        def opener(request, timeout=30):
            requested.append(request.full_url)
            return responses.pop(0)

        result = fetch_pr_commits("https://api.github.test/pulls/1", "token", opener)
        self.assertEqual(100, len(result))
        self.assertEqual(2, len(requested))
        self.assertIn("page=2", requested[1])


if __name__ == "__main__":
    unittest.main()

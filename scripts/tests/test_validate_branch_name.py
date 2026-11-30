import contextlib
import io
import sys
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from validate_branch_name import is_valid_branch_name, main


class BranchNamePolicyTest(unittest.TestCase):
    def test_accepts_main_only_as_default_branch_exception(self):
        self.assertTrue(is_valid_branch_name("main"))

    def test_accepts_every_allowed_type_with_issue_and_kebab_slug(self):
        types = (
            "feat", "fix", "test", "docs", "refactor", "perf",
            "ci", "build", "chore", "audit", "quality",
        )
        for branch_type in types:
            with self.subTest(branch_type=branch_type):
                self.assertTrue(
                    is_valid_branch_name(f"{branch_type}/issue-123-add-audio-ingestion")
                )

    def test_rejects_missing_issue_marker_or_number(self):
        for branch in ("feat/add-audio", "feat/issue-add-audio", "feat/issue-x-add-audio"):
            with self.subTest(branch=branch):
                self.assertFalse(is_valid_branch_name(branch))

    def test_rejects_missing_or_malformed_slug(self):
        for branch in (
            "feat/issue-1-", "feat/issue-1--audio", "feat/issue-1-audio-",
            "feat/issue-1-audio--capture", "feat/issue-1/_audio",
        ):
            with self.subTest(branch=branch):
                self.assertFalse(is_valid_branch_name(branch))

    def test_rejects_unsupported_and_legacy_prefixes(self):
        for branch in (
            "feature/issue-1-audio", "agent/issue-1-audio", "work/1-audio",
            "release/issue-1-audio", "hotfix/issue-1-audio", "develop",
        ):
            with self.subTest(branch=branch):
                self.assertFalse(is_valid_branch_name(branch))

    def test_rejects_uppercase_underscores_whitespace_and_extra_segments(self):
        for branch in (
            "Feat/issue-1-audio", "feat/issue-1-Add-Audio",
            "feat/issue-1-add_audio", "feat/issue-1-add audio",
            "feat/issue-1-add-audio/extra", " feat/issue-1-add-audio",
            "feat/issue-1-add-audio ",
        ):
            with self.subTest(branch=branch):
                self.assertFalse(is_valid_branch_name(branch))

    def test_bot_refs_are_not_validator_exceptions(self):
        for branch in ("dependabot/npm_and_yarn/pkg-1", "renovate/issue-1-update"):
            with self.subTest(branch=branch):
                self.assertFalse(is_valid_branch_name(branch))

    def test_rejects_newlines_and_non_strings(self):
        self.assertFalse(is_valid_branch_name("feat/issue-1-audio\n"))
        self.assertFalse(is_valid_branch_name(None))

    def test_cli_valid_and_invalid_exit_codes_and_diagnostics(self):
        stdout, stderr = io.StringIO(), io.StringIO()
        with patch("sys.stdout", stdout), patch("sys.stderr", stderr):
            self.assertEqual(0, main(["--branch", "fix/issue-42-handle-null-state"]))
        self.assertIn("Valid branch name", stdout.getvalue())

        stdout, stderr = io.StringIO(), io.StringIO()
        with patch("sys.stdout", stdout), patch("sys.stderr", stderr):
            self.assertEqual(1, main(["--branch", "fix/handle-null-state"]))
        self.assertIn("Required format", stderr.getvalue())


if __name__ == "__main__":
    unittest.main()

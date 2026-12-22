from __future__ import annotations

from pathlib import Path
import unittest

from scripts.sdk_release_notes import extract_release_notes


VERSION = "0.1.0-beta.1"
CHANGELOG = """# SDK Changelog

## [0.1.0-beta.1] - 2026-12-22

### Added
- Core AAR and optional Shizuku AAR.

### Known limitations
- This is a pre-release.

## [Unreleased]

### Changed
- Future work.
"""


class SDKReleaseNotesTests(unittest.TestCase):
    def test_extracts_only_the_exact_versioned_section(self):
        notes = extract_release_notes(VERSION, CHANGELOG)
        self.assertTrue(notes.startswith("## [0.1.0-beta.1] - 2026-12-22"))
        self.assertIn("Core AAR", notes)
        self.assertNotIn("[Unreleased]", notes)

    def test_rejects_a_missing_version_heading(self):
        with self.assertRaisesRegex(ValueError, "exactly one heading"):
            extract_release_notes("0.1.0-beta.2", CHANGELOG)

    def test_rejects_duplicate_version_headings(self):
        duplicate = CHANGELOG + "\n## [0.1.0-beta.1] - 2026-12-23\n\n### Fixed\n- Duplicate.\n"
        with self.assertRaisesRegex(ValueError, "exactly one heading"):
            extract_release_notes(VERSION, duplicate)

    def test_rejects_a_section_without_categorized_notes(self):
        empty = "# SDK Changelog\n\n## [0.1.0-beta.1] - 2026-12-22\n\n## [Unreleased]\n"
        with self.assertRaisesRegex(ValueError, "categorized release note"):
            extract_release_notes(VERSION, empty)

    def test_rejects_invalid_semver_input(self):
        with self.assertRaisesRegex(ValueError, "valid semantic version"):
            extract_release_notes("sdk-v0.1.0-beta.1", CHANGELOG)


class SDKReleaseWorkflowIntegrationTests(unittest.TestCase):
    def test_release_uses_exact_changelog_body_and_preserves_owner_gate(self):
        root = Path(__file__).resolve().parents[2]
        workflow = (root / ".github/workflows/release.yml").read_text(encoding="utf-8")
        self.assertIn("scripts/sdk_release_notes.py", workflow)
        self.assertIn("callrecorder-sdk/CHANGELOG.md", workflow)
        self.assertIn("body_path: release-notes.md", workflow)
        self.assertNotIn("generate_release_notes: true", workflow)
        self.assertNotIn("--version-file", workflow)
        self.assertIn("inputs.confirm_publish", workflow)


if __name__ == "__main__":
    unittest.main()

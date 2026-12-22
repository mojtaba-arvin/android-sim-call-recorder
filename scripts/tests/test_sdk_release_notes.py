from __future__ import annotations

from pathlib import Path
import tempfile
import unittest

from scripts.sdk_release_notes import build_release_notes, extract_release_notes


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

    def test_version_marker_must_match_tag_version(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            version_file = root / "VERSION"
            changelog_file = root / "CHANGELOG.md"
            version_file.write_text("0.1.0-beta.2\n", encoding="utf-8")
            changelog_file.write_text(CHANGELOG, encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "must exactly match"):
                build_release_notes(VERSION, version_file, changelog_file)

    def test_build_returns_notes_only_when_marker_and_changelog_match(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            version_file = root / "VERSION"
            changelog_file = root / "CHANGELOG.md"
            version_file.write_text(VERSION + "\n", encoding="utf-8")
            changelog_file.write_text(CHANGELOG, encoding="utf-8")
            notes = build_release_notes(VERSION, version_file, changelog_file)
            self.assertIn("## [0.1.0-beta.1] - 2026-12-22", notes)
            self.assertNotIn("[Unreleased]", notes)


class SDKReleaseWorkflowIntegrationTests(unittest.TestCase):
    def test_release_uses_exact_changelog_body_and_preserves_owner_gate(self):
        root = Path(__file__).resolve().parents[2]
        workflow = (root / ".github/workflows/release.yml").read_text(encoding="utf-8")
        self.assertIn("scripts/sdk_release_notes.py", workflow)
        self.assertIn("callrecorder-sdk/VERSION", workflow)
        self.assertIn("callrecorder-sdk/CHANGELOG.md", workflow)
        self.assertIn("body_path: release-notes.md", workflow)
        self.assertNotIn("generate_release_notes: true", workflow)
        self.assertIn("inputs.confirm_publish", workflow)


if __name__ == "__main__":
    unittest.main()

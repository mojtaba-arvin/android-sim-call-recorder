import unittest

from scripts.verify_release_tag_source import verify_tag_source


class ReleaseTagSourceTests(unittest.TestCase):
    def test_accepts_exact_immutable_source_match(self):
        sha = "a" * 40
        verify_tag_source(sha, sha, "android-sdk")

    def test_rejects_moved_or_mismatched_tag(self):
        with self.assertRaisesRegex(ValueError, "mismatch"):
            verify_tag_source("a" * 40, "b" * 40, "ghif-android")

    def test_rejects_short_or_uppercase_shas(self):
        for tag_sha, source_sha in (("a" * 39, "a" * 40), ("A" * 40, "A" * 40), ("a" * 40, "b" * 39)):
            with self.subTest(tag_sha=tag_sha, source_sha=source_sha), self.assertRaises(ValueError):
                verify_tag_source(tag_sha, source_sha, "android-standalone-host")


if __name__ == "__main__":
    unittest.main()

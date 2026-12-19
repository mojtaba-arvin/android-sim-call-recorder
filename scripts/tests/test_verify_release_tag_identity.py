import unittest

from scripts.verify_release_tag_identity import verify_release_tag_identity


class ReleaseTagIdentityTests(unittest.TestCase):
    def test_exact_tag_target_matches_artifact_source(self):
        sha = "a" * 40
        verify_release_tag_identity(sha, sha)

    def test_moved_tag_is_rejected(self):
        with self.assertRaisesRegex(ValueError, "RELEASE_TAG_SOURCE_MISMATCH"):
            verify_release_tag_identity("a" * 40, "b" * 40)

    def test_short_or_noncanonical_shas_are_rejected(self):
        with self.assertRaisesRegex(ValueError, "full lowercase Git commit SHAs"):
            verify_release_tag_identity("abc123", "b" * 40)
        with self.assertRaisesRegex(ValueError, "full lowercase Git commit SHAs"):
            verify_release_tag_identity("A" * 40, "b" * 40)


if __name__ == "__main__":
    unittest.main()

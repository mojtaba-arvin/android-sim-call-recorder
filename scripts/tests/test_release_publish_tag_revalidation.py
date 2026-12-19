import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]


class ReleasePublishTagRevalidationTests(unittest.TestCase):
    def workflow(self, name):
        return (ROOT / ".github" / "workflows" / name).read_text(encoding="utf-8")

    def test_sdk_publish_rechecks_remote_tag_and_uploads_common_manifest(self):
        workflow = self.workflow("release.yml")
        publish = workflow.split("  publish:", 1)[1]
        self.assertIn('git fetch --no-tags origin "refs/tags/\${RELEASE_TAG}"', publish)
        self.assertIn('REMOTE_TAG_COMMIT="$(git rev-parse "FETCH_HEAD^{commit}")"', publish)
        self.assertIn('[[ "$REMOTE_TAG_COMMIT" == "$TAG_COMMIT" ]]', publish)
        self.assertIn('verify_release_tag_source.py --product android-sdk --tag-sha "$TAG_SHA" --source-sha "$SOURCE_SHA"', publish)
        self.assertIn("release-assets/release-manifest.json", publish)
        self.assertLess(publish.index("verify_release_tag_identity.py"), publish.index("softprops/action-gh-release"))

    def test_standalone_publish_rechecks_remote_tag_against_built_source(self):
        workflow = self.workflow("standalone-debug-release.yml")
        publish = workflow.split("  publish:", 1)[1]
        self.assertIn('git fetch --no-tags origin "refs/tags/\${RELEASE_TAG}"', publish)
        self.assertIn('REMOTE_TAG_SHA="$(git rev-parse "FETCH_HEAD^{commit}")"', publish)
        self.assertIn('[[ "$REMOTE_TAG_SHA" == "$TAG_SHA" && "$TAG_SHA" == "$SOURCE_SHA" ]]', publish)
        self.assertLess(publish.index("REMOTE_TAG_SHA"), publish.index("softprops/action-gh-release"))

    def test_build_jobs_require_tag_commit_in_protected_main_history(self):
        for name in ("release.yml", "standalone-debug-release.yml", "ghif-android-release.yml"):
            workflow = self.workflow(name)
            build = workflow.split("  build:", 1)[1].split("  publish:", 1)[0]
            self.assertIn("git merge-base --is-ancestor", build, name)
            self.assertNotIn("must point to the exact current main commit", build, name)

    def test_ghif_publish_rechecks_remote_tag_without_requiring_current_main(self):
        workflow = self.workflow("ghif-android-release.yml")
        publish = workflow.split("  publish:", 1)[1]
        self.assertIn('git fetch --no-tags origin "refs/tags/\${RELEASE_TAG}"', publish)
        self.assertIn('REMOTE_TAG_SHA="$(git rev-parse "FETCH_HEAD^{commit}")"', publish)
        self.assertIn('[[ "$REMOTE_TAG_SHA" == "$TAG_SHA" ]]', publish)
        self.assertIn('verify_release_tag_source.py --product ghif-android --tag-sha "$TAG_SHA" --source-sha "$expected_android_sha"', publish)
        self.assertNotIn("MAIN_SHA", publish)
        self.assertLess(publish.index("verify_release_tag_source.py"), publish.index("softprops/action-gh-release"))


if __name__ == "__main__":
    unittest.main()

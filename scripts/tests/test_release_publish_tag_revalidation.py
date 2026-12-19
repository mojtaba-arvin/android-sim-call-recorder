import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]


class ReleasePublishTagRevalidationTests(unittest.TestCase):
    def workflow(self, name):
        return (ROOT / ".github" / "workflows" / name).read_text(encoding="utf-8")

    def assert_build_requires_main_ancestry(self, name, tag_var, main_var):
        workflow = self.workflow(name)
        build = workflow.split("  build:", 1)[1].split("  publish:", 1)[0]
        self.assertIn(f'git merge-base --is-ancestor "${tag_var}" "${main_var}"', build)
        self.assertNotIn("exact current main commit", build)

    def test_sdk_and_standalone_builds_require_main_ancestry(self):
        self.assert_build_requires_main_ancestry("release.yml", "TAG_COMMIT", "MAIN_COMMIT")
        self.assert_build_requires_main_ancestry("standalone-debug-release.yml", "TAG_COMMIT", "MAIN_COMMIT")

    def test_sdk_publish_rechecks_remote_tag_and_candidate_source(self):
        publish = self.workflow("release.yml").split("  publish:", 1)[1]
        self.assertIn('git fetch --no-tags origin "refs/tags/${RELEASE_TAG}"', publish)
        self.assertIn('REMOTE_TAG_COMMIT="$(git rev-parse "FETCH_HEAD^{commit}")"', publish)
        self.assertIn('[[ "$REMOTE_TAG_COMMIT" == "$TAG_COMMIT" ]]', publish)
        self.assertIn('verify_release_tag_identity.py --tag-commit-sha "$TAG_COMMIT" --source-sha "$SOURCE_SHA"', publish)
        self.assertLess(publish.index("verify_release_tag_identity.py"), publish.index("softprops/action-gh-release"))

    def test_standalone_publish_rechecks_remote_tag_and_candidate_source(self):
        publish = self.workflow("standalone-debug-release.yml").split("  publish:", 1)[1]
        self.assertIn('git fetch --no-tags origin "refs/tags/${RELEASE_TAG}"', publish)
        self.assertIn('REMOTE_TAG_SHA="$(git rev-parse "FETCH_HEAD^{commit}")"', publish)
        self.assertIn('[[ "$REMOTE_TAG_SHA" == "$TAG_SHA" && "$TAG_SHA" == "$SOURCE_SHA" ]]', publish)
        self.assertLess(publish.index("REMOTE_TAG_SHA"), publish.index("softprops/action-gh-release"))




if __name__ == "__main__":
    unittest.main()

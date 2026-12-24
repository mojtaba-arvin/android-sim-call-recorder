import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]


class ReleasePublishTagRevalidationTests(unittest.TestCase):
    def workflow(self, name):
        return (ROOT / ".github" / "workflows" / name).read_text(encoding="utf-8")

    def assert_build_requires_main_ancestry(self, name, tag_var, main_var):
        workflow = self.workflow(name)
        build_section = workflow.split("  build:", 1)[1]
        build = build_section.split("  publish:", 1)[0] if "  publish:" in build_section else build_section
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

    def test_standalone_candidate_uses_independent_public_debug_channel(self):
        workflow = self.workflow("standalone-debug-release.yml")
        build = workflow.split("  build:", 1)[1].split("  publish:", 1)[0]
        publish = workflow.split("  publish:", 1)[1]
        self.assertIn("confirm_publish:", workflow)
        self.assertIn("if: ${{ inputs.confirm_publish", publish)
        self.assertNotIn("contents: write", build)
        self.assertIn("permissions:\\n      contents: write", publish)
        self.assertIn("softprops/action-gh-release", publish)
        self.assertIn("overwrite_files: false", publish)
        self.assertIn("Verify the published Release and exact asset inventory", publish)
        self.assertIn("permissions: {}", workflow)
        self.assertIn("workflow_dispatch:", workflow)
        self.assertIn("actions/upload-artifact", workflow)
        self.assertIn("retention-days: 7", workflow)
        self.assertIn("debug-only-not-production-signed", workflow)
        self.assertIn("app-debug/VERSION", workflow)
        self.assertIn("app-debug/VERSION_CODE", workflow)
        self.assertIn("app-debug/CHANGELOG.md", workflow)
        self.assertIn("PUBLIC DEBUG / TEST", workflow)




if __name__ == "__main__":
    unittest.main()

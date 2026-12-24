"""Contract checks for the standalone debug release workflow."""
from pathlib import Path
import unittest


class StandaloneDebugReleaseWorkflowTests(unittest.TestCase):
    def test_candidate_publish_is_explicit_and_least_privilege(self):
        workflow = Path(__file__).resolve().parents[1] / ".github/workflows/standalone-debug-release.yml"
        content = workflow.read_text(encoding="utf-8")
        self.assertIn("confirm_publish:", content)
        self.assertIn("if: ${{ inputs.confirm_publish", content)
        self.assertIn("permissions:\n      contents: write", content)
        self.assertIn("permissions: {}", content)
        self.assertIn("actions/download-artifact@9000827ccba6bdab643e8b6fd33ac0654aef8333", content)
        self.assertIn("softprops/action-gh-release@76df9a0d4636bcedaa4271df5a97749b18adabf5", content)
        self.assertIn("overwrite_files: false", content)
        self.assertIn("sha256sum --check --strict SHA256SUMS.txt", content)
        self.assertIn("gh release view", content)
        self.assertIn("Verify the published Release and exact asset inventory", content)

    def test_debug_candidate_never_claims_production_signing(self):
        workflow = Path(__file__).resolve().parents[1] / ".github/workflows/standalone-debug-release.yml"
        content = workflow.read_text(encoding="utf-8")
        self.assertIn("debug-only-not-production-signed", content)
        self.assertIn("prerelease: true", content)
        self.assertIn("Not production-signed", content)


if __name__ == "__main__":
    unittest.main()

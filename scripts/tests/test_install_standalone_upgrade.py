from __future__ import annotations

import hashlib
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "ci"))
from install_standalone_upgrade import (
    APP_ID,
    UpgradeSmokeError,
    parse_aapt_badging,
    parse_certificate_sha256,
    validate_pair,
    write_emulator_result,
)


class StandaloneUpgradeSmokeTests(unittest.TestCase):
    def test_parses_aapt_package_and_version_metadata(self):
        value = parse_aapt_badging(
            "package: name='com.mojtaba.simcallrecorder' versionCode='3' versionName='0.1.0-beta.1'\n"
        )
        self.assertEqual(value, {
            "applicationId": APP_ID,
            "versionCode": 3,
            "versionName": "0.1.0-beta.1",
        })

    def test_parses_certificate_digest_with_or_without_colons(self):
        digest = "a" * 64
        self.assertEqual(
            parse_certificate_sha256(f"Signer #1 certificate SHA-256 digest: {digest}\n"),
            digest,
        )
        colonized = ":".join(digest[index:index + 2] for index in range(0, 64, 2))
        self.assertEqual(
            parse_certificate_sha256(f"Signer #1 certificate SHA-256 digest: {colonized}\n"),
            digest,
        )

    def test_rejects_different_signing_certificates(self):
        lower = {"applicationId": APP_ID, "versionCode": 3, "versionName": "0.1.0", "certificateSha256": "a" * 64}
        higher = {"applicationId": APP_ID, "versionCode": 4, "versionName": "0.2.0", "certificateSha256": "b" * 64}
        with self.assertRaisesRegex(UpgradeSmokeError, "same signing certificate"):
            validate_pair(lower, higher)

    def test_rejects_non_monotonic_version_codes(self):
        lower = {"applicationId": APP_ID, "versionCode": 4, "versionName": "0.2.0", "certificateSha256": "a" * 64}
        higher = {"applicationId": APP_ID, "versionCode": 4, "versionName": "0.2.1", "certificateSha256": "a" * 64}
        with self.assertRaisesRegex(UpgradeSmokeError, "strictly greater"):
            validate_pair(lower, higher)

    def test_rejects_wrong_package_identity(self):
        lower = {"applicationId": "com.example.other", "versionCode": 3, "versionName": "0.1.0", "certificateSha256": "a" * 64}
        higher = {"applicationId": APP_ID, "versionCode": 4, "versionName": "0.2.0", "certificateSha256": "a" * 64}
        with self.assertRaisesRegex(UpgradeSmokeError, "canonical standalone"):
            validate_pair(lower, higher)

    def test_documentation_separates_public_debug_channel_from_ci_artifacts(self):
        documentation = Path(__file__).resolve().parents[2] / "docs" / "INSTALLING_BETA.md"
        content = documentation.read_text(encoding="utf-8")
        section = content.split("## Public standalone debug/test release channel", 1)[1]
        self.assertIn("eligible for an explicit Gateway publication action", section)
        self.assertIn("DEBUG / TEST — NOT FOR PRODUCTION", section)
        self.assertIn("app-debug/VERSION", section)
        self.assertIn("app-debug/VERSION_CODE", section)
        self.assertIn("app-debug/CHANGELOG.md", section)
        self.assertNotIn("must never be attached to a GitHub Release", section)

    def test_writes_api_specific_result_manifest_and_self_contained_checksums(self):
        with tempfile.TemporaryDirectory() as temporary:
            artifact_dir = Path(temporary)
            manifest = {
                "sourceCommit": "b" * 40,
                "applicationId": APP_ID,
                "lower": {
                    "versionCode": 3,
                    "versionName": "0.1.0",
                    "sha256": "c" * 64,
                    "certificateSha256": "d" * 64,
                },
                "higher": {
                    "versionCode": 4,
                    "versionName": "0.2.0",
                    "sha256": "e" * 64,
                    "certificateSha256": "d" * 64,
                },
            }
            preflight_path = artifact_dir / "upgrade-test-manifest.json"
            preflight_path.write_text(json.dumps(manifest), encoding="utf-8")
            (artifact_dir / "SHA256SUMS.txt").write_text(
                f"{hashlib.sha256(preflight_path.read_bytes()).hexdigest()}  upgrade-test-manifest.json\n",
                encoding="ascii",
            )

            result = write_emulator_result(
                artifact_dir,
                manifest,
                api_level=24,
                transitions={"freshInstallLower": "passed", "inPlaceUpgrade": "passed"},
                status="passed",
            )

            result_path = artifact_dir / "upgrade-test-result.json"
            loaded = json.loads(result_path.read_text(encoding="utf-8"))
            self.assertEqual(loaded["sourceCommit"], "b" * 40)
            self.assertEqual(loaded["apiLevel"], 24)
            self.assertEqual(loaded["status"], "passed")
            self.assertEqual(loaded["transitions"]["inPlaceUpgrade"], "passed")
            self.assertEqual(result["apiLevel"], 24)
            checksum_lines = (artifact_dir / "SHA256SUMS.txt").read_text(encoding="ascii").splitlines()
            self.assertIn(
                f"{hashlib.sha256(preflight_path.read_bytes()).hexdigest()}  upgrade-test-manifest.json",
                checksum_lines,
            )
            self.assertIn(
                f"{hashlib.sha256(result_path.read_bytes()).hexdigest()}  upgrade-test-result.json",
                checksum_lines,
            )


if __name__ == "__main__":
    unittest.main()

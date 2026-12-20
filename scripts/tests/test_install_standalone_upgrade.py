from __future__ import annotations

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "ci"))
from install_standalone_upgrade import (
    APP_ID,
    UpgradeSmokeError,
    parse_aapt_badging,
    parse_certificate_sha256,
    validate_pair,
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


if __name__ == "__main__":
    unittest.main()

from __future__ import annotations

import hashlib
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "ci"))
from install_standalone_artifact import ArtifactError, verify_artifact


class StandaloneArtifactVerifierTests(unittest.TestCase):
    def setUp(self) -> None:
        self.temp_dir = tempfile.TemporaryDirectory()
        self.artifact_dir = Path(self.temp_dir.name)
        self.apk_path = self.artifact_dir / "app-standalone-debug.apk"
        self.apk_bytes = b"standalone-debug-apk-fixture"
        self.apk_path.write_bytes(self.apk_bytes)
        digest = hashlib.sha256(self.apk_bytes).hexdigest()
        self.manifest = {
            "schemaVersion": "android.debug-apk-provenance/v1",
            "repository": "mojtaba-arvin/android-sim-call-recorder",
            "sourceCommit": "a" * 40,
            "workflow": "Android CI",
            "runId": "123456789",
            "runAttempt": 2,
            "runNumber": 42,
            "variant": "standaloneDebug",
            "applicationId": "com.example.simrecorder",
            "versionCode": 12,
            "versionName": "0.1.0",
            "apk": {
                "fileName": "app-standalone-debug.apk",
                "sizeBytes": len(self.apk_bytes),
                "sha256": digest,
            },
        }
        self.write_manifest()
        self.write_checksum(digest)

    def tearDown(self) -> None:
        self.temp_dir.cleanup()

    def write_manifest(self) -> None:
        (self.artifact_dir / "provenance.json").write_text(
            json.dumps(self.manifest, sort_keys=True), encoding="utf-8"
        )

    def write_checksum(self, digest: str) -> None:
        (self.artifact_dir / "SHA256SUMS.txt").write_text(
            f"{digest}  app-standalone-debug.apk\n", encoding="utf-8"
        )

    def verify(self) -> tuple[Path, str]:
        return verify_artifact(
            self.artifact_dir,
            expected_repository="mojtaba-arvin/android-sim-call-recorder",
            expected_source_sha="a" * 40,
            expected_run_id="123456789",
            expected_run_attempt="2",
            expected_run_number="42",
        )

    def test_valid_artifact_returns_apk_and_package_id(self) -> None:
        apk_path, application_id = self.verify()
        self.assertEqual(apk_path, self.apk_path)
        self.assertEqual(application_id, "com.example.simrecorder")

    def test_tampered_apk_fails_checksum(self) -> None:
        self.apk_path.write_bytes(self.apk_bytes + b"tampered")
        with self.assertRaisesRegex(ArtifactError, "SHA256SUMS"):
            self.verify()

    def test_wrong_source_commit_fails(self) -> None:
        self.manifest["sourceCommit"] = "b" * 40
        self.write_manifest()
        with self.assertRaisesRegex(ArtifactError, "sourceCommit"):
            self.verify()

    def test_wrong_run_attempt_fails(self) -> None:
        self.manifest["runAttempt"] = 1
        self.write_manifest()
        with self.assertRaisesRegex(ArtifactError, "runAttempt"):
            self.verify()

    def test_wrong_variant_fails(self) -> None:
        self.manifest["variant"] = "ghifDebug"
        self.write_manifest()
        with self.assertRaisesRegex(ArtifactError, "standaloneDebug"):
            self.verify()

    def test_missing_manifest_fails(self) -> None:
        (self.artifact_dir / "provenance.json").unlink()
        with self.assertRaisesRegex(ArtifactError, "missing or empty"):
            self.verify()

    def test_invalid_application_id_fails(self) -> None:
        self.manifest["applicationId"] = "not-a-package"
        self.write_manifest()
        with self.assertRaisesRegex(ArtifactError, "applicationId"):
            self.verify()

    def test_manifest_digest_mismatch_fails(self) -> None:
        self.manifest["apk"]["sha256"] = "0" * 64
        self.write_manifest()
        with self.assertRaisesRegex(ArtifactError, "digest"):
            self.verify()

    def test_manifest_size_mismatch_fails(self) -> None:
        self.manifest["apk"]["sizeBytes"] += 1
        self.write_manifest()
        with self.assertRaisesRegex(ArtifactError, "size"):
            self.verify()


if __name__ == "__main__":
    unittest.main()

import argparse
import hashlib
import json
import tempfile
import unittest
from pathlib import Path

from scripts.build_standalone_release_manifest import build


class StandaloneReleaseManifestTests(unittest.TestCase):
    def make_args(self, root, verify=False):
        return argparse.Namespace(
            asset_dir=root,
            release_tag="app-debug-v0.1.0-beta.1-code.3",
            source_sha="a" * 40,
            jdk="21",
            gradle="9.9.4",
            agp="9.5.3",
            kotlin="2.5.0",
            ksp="2.3.15",
            compile_sdk="37.2",
            build_tools="37.0.0",
            verify=verify,
        )

    def make_candidate(self, root):
        apk = root / "app-standalone-debug.apk"
        apk.write_bytes(b"standalone-apk-fixture")
        data = {
            "schemaVersion": "android.standalone-debug-release/v1",
            "product": "standalone-android-host",
            "channel": "debug-test",
            "releaseTag": "app-debug-v0.1.0-beta.1-code.3",
            "sourceCommit": "a" * 40,
            "workflowRunId": "12345",
            "workflowRunAttempt": 1,
            "workflowRunNumber": 1,
            "variant": "standaloneDebug",
            "applicationId": "com.mojtaba.simcallrecorder",
            "versionName": "0.1.0-beta.1",
            "versionCode": 3,
            "signing": "debug-only-not-production-signed",
            "apk": {
                "fileName": apk.name,
                "sizeBytes": apk.stat().st_size,
                "sha256": hashlib.sha256(apk.read_bytes()).hexdigest(),
            },
        }
        (root / "provenance.json").write_text(json.dumps(data), encoding="utf-8")
        return apk

    def test_builds_and_verifies_common_envelope_for_exact_apk_bytes(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.make_candidate(root)
            manifest = build(self.make_args(root))
            self.assertEqual(manifest["productId"], "android-standalone-host")
            self.assertEqual(manifest["channel"], "debug-test")
            self.assertEqual(manifest["compatibility"]["appVersionCode"], 3)
            self.assertEqual(manifest["artifacts"][0]["role"], "standalone-debug-apk")
            verified = build(self.make_args(root, verify=True))
            self.assertEqual(verified, manifest)

    def test_rejects_tampered_apk_after_manifest_generation(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            apk = self.make_candidate(root)
            build(self.make_args(root))
            apk.write_bytes(b"tampered")
            with self.assertRaises(ValueError):
                build(self.make_args(root, verify=True))

    def test_rejects_source_or_version_mismatch(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.make_candidate(root)
            args = self.make_args(root)
            args.source_sha = "b" * 40
            with self.assertRaises(ValueError):
                build(args)


if __name__ == "__main__":
    unittest.main()

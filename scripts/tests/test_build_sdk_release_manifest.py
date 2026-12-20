import argparse
import json
import tempfile
import unittest
from pathlib import Path

from scripts.build_sdk_release_manifest import build


VERSION = "0.1.0-beta.1"
TAG = f"sdk-v{VERSION}"
SOURCE_SHA = "a" * 40


class SdkReleaseManifestTests(unittest.TestCase):
    def make_args(self, root, verify=False):
        return argparse.Namespace(
            asset_dir=root,
            release_tag=TAG,
            version=VERSION,
            source_sha=SOURCE_SHA,
            workflow_run_id=12345,
            run_attempt=1,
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
        core_name = f"callrecorder-sdk-{VERSION}.aar"
        shizuku_name = f"callrecorder-sdk-shizuku-{VERSION}.aar"
        (root / core_name).write_bytes(b"core-aar-candidate")
        (root / shizuku_name).write_bytes(b"shizuku-aar-candidate")
        metadata = {
            "schema_version": 1,
            "sdk_version": VERSION,
            "source_sha": SOURCE_SHA,
            "min_sdk": 24,
            "toolchain": {
                "jdk": "21",
                "gradle_wrapper": "9.9.4",
                "android_gradle_plugin": "9.5.3",
                "kotlin": "2.5.0",
                "ksp": "2.3.15",
                "compile_sdk": "37.2",
            },
            "artifacts": [
                {"id": "core", "module": ":callrecorder-sdk", "file": core_name, "optional": False, "requires": [], "dependencies": []},
                {"id": "shizuku", "module": ":callrecorder-sdk-shizuku", "file": shizuku_name, "optional": True, "requires": ["core"], "dependencies": []},
            ],
        }
        (root / "SDK-ARTIFACTS.json").write_text(json.dumps(metadata), encoding="utf-8")

    def test_builds_and_verifies_exact_core_and_optional_shizuku_artifacts(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.make_candidate(root)
            manifest = build(self.make_args(root))
            self.assertEqual(manifest["productId"], "android-sdk")
            self.assertEqual(manifest["channel"], "public-sdk")
            self.assertEqual({item["role"] for item in manifest["artifacts"]}, {"core-aar", "shizuku-aar"})
            self.assertEqual(manifest["source"]["androidSha"], SOURCE_SHA)
            self.assertEqual(build(self.make_args(root, verify=True)), manifest)

    def test_rejects_tampered_aar_after_manifest_generation(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.make_candidate(root)
            build(self.make_args(root))
            (root / f"callrecorder-sdk-{VERSION}.aar").write_bytes(b"tampered-core")
            with self.assertRaises(ValueError):
                build(self.make_args(root, verify=True))

    def test_rejects_duplicate_or_missing_artifact_roles(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.make_candidate(root)
            metadata_path = root / "SDK-ARTIFACTS.json"
            metadata = json.loads(metadata_path.read_text(encoding="utf-8"))
            metadata["artifacts"][1]["id"] = "core"
            metadata_path.write_text(json.dumps(metadata), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "exactly one Core and one Shizuku"):
                build(self.make_args(root))

    def test_rejects_source_sha_mismatch(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.make_candidate(root)
            args = self.make_args(root)
            args.source_sha = "b" * 40
            with self.assertRaisesRegex(ValueError, "source SHA mismatch"):
                build(args)

    def test_rejects_toolchain_metadata_mismatch(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.make_candidate(root)
            metadata_path = root / "SDK-ARTIFACTS.json"
            metadata = json.loads(metadata_path.read_text(encoding="utf-8"))
            metadata["toolchain"]["ksp"] = "0.0.0"
            metadata_path.write_text(json.dumps(metadata), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "toolchain"):
                build(self.make_args(root))


if __name__ == "__main__":
    unittest.main()

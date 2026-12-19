import argparse
import hashlib
import json
import tempfile
import unittest
from pathlib import Path

from scripts.build_ghif_release_manifest import build


ANDROID_SHA = "a" * 40
GHIF_SHA = "b" * 40
BRAND_REVISION = "2026.12.1"
CAPABILITY_REVISION = "2026.12.2"
VERSION = "0.1.0-beta.1"
VERSION_NAME = f"{VERSION}-ghif.{BRAND_REVISION}.caps.{CAPABILITY_REVISION}.a{ANDROID_SHA[:12]}.g{GHIF_SHA[:12]}"
TAG = f"ghif-android-v{VERSION}-brand.{BRAND_REVISION}-caps.{CAPABILITY_REVISION}-a{ANDROID_SHA}-g{GHIF_SHA}-code.3"


class GhifReleaseManifestTests(unittest.TestCase):
    def make_args(self, root, verify=False):
        return argparse.Namespace(
            asset_dir=root,
            release_tag=TAG,
            android_source_sha=ANDROID_SHA,
            workflow_run_id=12345,
            run_attempt=1,
            verify=verify,
        )

    def make_candidate(self, root):
        apk = root / "app-ghif-debug.apk"
        apk.write_bytes(b"ghif-apk-fixture")
        data = {
            "schemaVersion": "android.ghif-apk-provenance/v3",
            "androidSource": {
                "repository": "mojtaba-arvin/android-sim-call-recorder",
                "commit": ANDROID_SHA,
            },
            "ghifSource": {
                "repository": "mojtaba-arvin/ghif",
                "commit": GHIF_SHA,
                "profileRevision": BRAND_REVISION,
                "androidCapabilityProfile": {
                    "path": "config/android-capabilities.json",
                    "schemaVersion": "ghif.android-capabilities/v1",
                    "capabilityRevision": CAPABILITY_REVISION,
                    "brandProfileRevision": BRAND_REVISION,
                    "sha256": "c" * 64,
                },
            },
            "capabilities": {
                "coreRecording": {"packaged": True, "runtimeEnabled": "consent-permission-and-provider-gated"},
                "shizukuIntegration": {"packaged": True, "runtimeEnabled": "user-authorized"},
                "ghifIdentityDevice": {"packaged": True, "runtimeEnabled": False},
                "telemetry": {"packaged": True, "runtimeEnabled": False},
                "push": {"packaged": False, "runtimeEnabled": False},
                "remoteVault": {"packaged": False, "runtimeEnabled": False},
            },
            "variant": "ghifDebug",
            "applicationId": "com.example.ghif",
            "versionCode": 3,
            "versionName": VERSION_NAME,
            "buildIdentity": {
                "product": "ghif-android",
                "identifier": f"ghif-android-{VERSION_NAME}",
                "androidSourceSha": ANDROID_SHA,
                "ghifCommit": GHIF_SHA,
                "brandProfileRevision": BRAND_REVISION,
                "capabilityProfileRevision": CAPABILITY_REVISION,
                "versionName": VERSION_NAME,
                "versionCode": 3,
            },
            "toolchain": {
                "gradle": "9.9.4",
                "agp": "9.5.3",
                "kotlin": "2.5.0",
                "jdkMajor": "21",
                "compileSdk": "37.2",
                "androidPlatformRevision": "3",
                "androidBuildToolsRevision": "37.0.0",
            },
            "apk": {
                "fileName": apk.name,
                "sizeBytes": apk.stat().st_size,
                "sha256": hashlib.sha256(apk.read_bytes()).hexdigest(),
            },
        }
        (root / "provenance.json").write_text(json.dumps(data), encoding="utf-8")
        return apk

    def test_builds_and_verifies_composite_ghif_manifest(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.make_candidate(root)
            manifest = build(self.make_args(root))
            self.assertEqual(manifest["productId"], "ghif-android")
            self.assertEqual(manifest["source"]["androidSha"], ANDROID_SHA)
            self.assertEqual(manifest["source"]["ghifSha"], GHIF_SHA)
            self.assertEqual(manifest["compatibility"]["capabilityProfileRevision"], CAPABILITY_REVISION)
            self.assertEqual(manifest["compatibility"]["capabilities"], ["coreRecording", "shizukuIntegration"])
            self.assertEqual(manifest["artifacts"][0]["role"], "ghif-debug-apk")
            self.assertEqual(build(self.make_args(root, verify=True)), manifest)

    def test_rejects_tampered_apk_after_manifest_generation(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            apk = self.make_candidate(root)
            build(self.make_args(root))
            apk.write_bytes(b"tampered")
            with self.assertRaises(ValueError):
                build(self.make_args(root, verify=True))

    def test_rejects_mismatched_android_source_sha(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.make_candidate(root)
            args = self.make_args(root)
            args.android_source_sha = "d" * 40
            with self.assertRaises(ValueError):
                build(args)

    def test_rejects_mismatched_ghif_profile_revision(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.make_candidate(root)
            provenance = json.loads((root / "provenance.json").read_text(encoding="utf-8"))
            provenance["ghifSource"]["profileRevision"] = "2026.12.9"
            (root / "provenance.json").write_text(json.dumps(provenance), encoding="utf-8")
            with self.assertRaises(ValueError):
                build(self.make_args(root))

    def test_rejects_non_ghif_variant(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.make_candidate(root)
            provenance = json.loads((root / "provenance.json").read_text(encoding="utf-8"))
            provenance["variant"] = "standaloneDebug"
            (root / "provenance.json").write_text(json.dumps(provenance), encoding="utf-8")
            with self.assertRaises(ValueError):
                build(self.make_args(root))

    def test_rejects_cross_product_build_identity(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.make_candidate(root)
            provenance = json.loads((root / "provenance.json").read_text(encoding="utf-8"))
            provenance["buildIdentity"]["product"] = "android-standalone-host"
            (root / "provenance.json").write_text(json.dumps(provenance), encoding="utf-8")
            with self.assertRaises(ValueError):
                build(self.make_args(root))

    def test_rejects_build_identity_brand_revision_mismatch(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.make_candidate(root)
            provenance = json.loads((root / "provenance.json").read_text(encoding="utf-8"))
            provenance["buildIdentity"]["brandProfileRevision"] = "2026.12.9"
            (root / "provenance.json").write_text(json.dumps(provenance), encoding="utf-8")
            with self.assertRaises(ValueError):
                build(self.make_args(root))

    def test_rejects_build_identity_capability_revision_mismatch(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.make_candidate(root)
            provenance = json.loads((root / "provenance.json").read_text(encoding="utf-8"))
            provenance["buildIdentity"]["capabilityProfileRevision"] = "2026.12.9"
            (root / "provenance.json").write_text(json.dumps(provenance), encoding="utf-8")
            with self.assertRaises(ValueError):
                build(self.make_args(root))

    def test_rejects_capability_profile_for_another_brand_revision(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.make_candidate(root)
            provenance = json.loads((root / "provenance.json").read_text(encoding="utf-8"))
            provenance["ghifSource"]["androidCapabilityProfile"]["brandProfileRevision"] = "2026.12.9"
            (root / "provenance.json").write_text(json.dumps(provenance), encoding="utf-8")
            with self.assertRaises(ValueError):
                build(self.make_args(root))

    def test_rejects_runtime_enabled_telemetry(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.make_candidate(root)
            provenance = json.loads((root / "provenance.json").read_text(encoding="utf-8"))
            provenance["capabilities"]["telemetry"]["runtimeEnabled"] = True
            (root / "provenance.json").write_text(json.dumps(provenance), encoding="utf-8")
            with self.assertRaises(ValueError):
                build(self.make_args(root))

    def test_rejects_packaged_push_capability(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.make_candidate(root)
            provenance = json.loads((root / "provenance.json").read_text(encoding="utf-8"))
            provenance["capabilities"]["push"]["packaged"] = True
            (root / "provenance.json").write_text(json.dumps(provenance), encoding="utf-8")
            with self.assertRaises(ValueError):
                build(self.make_args(root))

    def test_rejects_packaged_remote_vault_capability(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.make_candidate(root)
            provenance = json.loads((root / "provenance.json").read_text(encoding="utf-8"))
            provenance["capabilities"]["remoteVault"]["packaged"] = True
            (root / "provenance.json").write_text(json.dumps(provenance), encoding="utf-8")
            with self.assertRaises(ValueError):
                build(self.make_args(root))

    def test_rejects_unexpected_ghif_apk_filename(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.make_candidate(root)
            provenance = json.loads((root / "provenance.json").read_text(encoding="utf-8"))
            provenance["apk"]["fileName"] = "app-standalone-debug.apk"
            (root / "provenance.json").write_text(json.dumps(provenance), encoding="utf-8")
            with self.assertRaises(ValueError):
                build(self.make_args(root))

    def test_rejects_symlinked_ghif_apk(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.make_candidate(root)
            apk = root / "app-ghif-debug.apk"
            target = root / "real.apk"
            apk.rename(target)
            apk.symlink_to(target)
            with self.assertRaises(ValueError):
                build(self.make_args(root))


if __name__ == "__main__":
    unittest.main()

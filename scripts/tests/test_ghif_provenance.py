#!/usr/bin/env python3
from __future__ import annotations

import hashlib
import json
import sys
import tempfile
import unittest
from unittest.mock import patch
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import ghif_provenance as provenance


def profile_fixture(archive: bytes) -> dict:
    return {
        "schemaVersion": "ghif.brand-profile/v1",
        "profileRevision": "2026.12.1",
        "displayName": "Ghif Test",
        "platforms": {"android": {"applicationId": "com.example.ghif"}},
        "assets": {
            "android": {
                "archivePath": "assets/android.zip",
                "sha256": hashlib.sha256(archive).hexdigest(),
            }
        },
        "features": {
            "identityDevice": True,
            "telemetry": False,
            "push": False,
            "remoteVault": {"enabled": False},
        },
    }


class GhifProvenanceTests(unittest.TestCase):
    def setUp(self) -> None:
        self.temporary = tempfile.TemporaryDirectory()
        self.root = Path(self.temporary.name)
        self.apk = self.root / "app-ghif-debug.apk"
        self.apk.write_bytes(b"deterministic test apk bytes")
        self.metadata = self.root / "output-metadata.json"
        self.metadata.write_text(
            json.dumps({
                "variantName": "ghifDebug",
                "applicationId": "com.example.ghif",
                "elements": [{
                    "outputFile": "app-ghif-debug.apk",
                    "versionCode": 12,
                    "versionName": "0.1.0-test",
                }],
            }),
            encoding="utf-8",
        )
        self.archive = b"pinned android asset archive"
        self.profile = profile_fixture(self.archive)
        self.profile_bytes = json.dumps(self.profile, sort_keys=True).encode()
        self.arguments = {
            "android_source_commit": "a" * 40,
            "ghif_repository": "mojtaba-arvin/ghif",
            "ghif_commit": "b" * 40,
            "profile_path": "docs/brand-profile.json",
            "profile_bytes": self.profile_bytes,
            "profile": self.profile,
            "archive_bytes": self.archive,
            "apk_path": self.apk,
            "output_metadata_path": self.metadata,
            "toolchain": {"agp": "9.5.3", "gradle": "9.6.0", "jdkMajor": "21", "kotlin": "2.5.0"},
        }
        self.package_metadata = {
            "applicationId": "com.example.ghif",
            "applicationLabel": "Ghif Test",
            "versionCode": "12",
            "versionName": "0.1.0-test",
        }
        self.badging_patcher = patch.object(
            provenance,
            "inspect_apk_badging",
            return_value=self.package_metadata,
        )
        self.badging_patcher.start()
        self.addCleanup(self.badging_patcher.stop)

    def tearDown(self) -> None:
        self.temporary.cleanup()

    def test_manifest_binds_immutable_inputs_and_actual_apk(self) -> None:
        manifest = provenance.build_manifest(**self.arguments)
        self.assertEqual(manifest["androidSource"]["commit"], "a" * 40)
        self.assertEqual(manifest["ghifSource"]["commit"], "b" * 40)
        self.assertEqual(manifest["ghifSource"]["profileSha256"], hashlib.sha256(self.profile_bytes).hexdigest())
        self.assertEqual(manifest["apk"]["sha256"], hashlib.sha256(self.apk.read_bytes()).hexdigest())
        self.assertEqual(manifest["capabilities"]["telemetry"]["runtimeEnabled"], False)
        self.assertEqual(manifest["capabilities"]["telemetry"]["packaged"], True)
        self.assertEqual(manifest["capabilities"]["push"]["packaged"], True)
        self.assertEqual(manifest["capabilities"]["push"]["runtimeEnabled"], False)
        self.assertEqual(manifest["capabilities"]["remoteVault"]["packaged"], False)
        self.assertNotIn(str(self.root), json.dumps(manifest))
        self.assertNotIn("token", json.dumps(manifest).lower())

    def test_aapt_badging_parser_extracts_package_label_and_version(self) -> None:
        parsed = provenance.parse_aapt_badging(
            "package: name='com.example.ghif' versionCode='12' versionName='0.1.0-test'\\n"
            "application-label:'Ghif Test'\\n"
        )
        self.assertEqual(parsed, self.package_metadata)

    def test_manifest_binds_actual_apk_label_and_is_deterministic(self) -> None:
        first = provenance.build_manifest(**self.arguments)
        second = provenance.build_manifest(**self.arguments)
        self.assertEqual(first["applicationLabel"], "Ghif Test")
        self.assertEqual(first, second)

    def test_apk_label_mismatch_is_rejected(self) -> None:
        with patch.object(
            provenance,
            "inspect_apk_badging",
            return_value={**self.package_metadata, "applicationLabel": "Wrong Brand"},
        ):
            with self.assertRaisesRegex(provenance.ProvenanceError, "application label"):
                provenance.build_manifest(**self.arguments)

    def test_archive_digest_mismatch_is_rejected(self) -> None:
        arguments = dict(self.arguments)
        arguments["archive_bytes"] = b"tampered archive"
        with self.assertRaisesRegex(provenance.ProvenanceError, "archive bytes"):
            provenance.build_manifest(**arguments)

    def test_application_id_mismatch_is_rejected(self) -> None:
        self.metadata.write_text(
            json.dumps({
                "variantName": "ghifDebug",
                "applicationId": "com.example.other",
                "elements": [{"outputFile": "app-ghif-debug.apk"}],
            }),
            encoding="utf-8",
        )
        with self.assertRaisesRegex(provenance.ProvenanceError, "application ID"):
            provenance.build_manifest(**self.arguments)

    def test_wrong_variant_or_multiple_outputs_are_rejected(self) -> None:
        self.metadata.write_text(
            json.dumps({
                "variantName": "standaloneDebug",
                "applicationId": "com.example.ghif",
                "elements": [{"outputFile": "app-ghif-debug.apk"}],
            }),
            encoding="utf-8",
        )
        with self.assertRaisesRegex(provenance.ProvenanceError, "ghifDebug"):
            provenance.build_manifest(**self.arguments)

    def test_artifact_bundle_contains_apk_manifest_and_checksum(self) -> None:
        manifest = provenance.build_manifest(**self.arguments)
        output = provenance.write_artifacts(self.root, self.apk, manifest)
        self.assertEqual((output / self.apk.name).read_bytes(), self.apk.read_bytes())
        self.assertEqual(json.loads((output / "provenance.json").read_text())["apk"], manifest["apk"])
        self.assertIn(manifest["apk"]["sha256"], (output / "SHA256SUMS.txt").read_text())


if __name__ == "__main__":
    unittest.main(verbosity=2)

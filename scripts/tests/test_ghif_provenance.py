#!/usr/bin/env python3
from __future__ import annotations

import hashlib
import json
import os
import sys
import tempfile
import unittest
from types import SimpleNamespace
from unittest.mock import patch
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import ghif_provenance as provenance


def capability_profile_fixture() -> dict:
    return {
        "schemaVersion": "ghif.android-capabilities/v1",
        "capabilityRevision": "2026.12.1",
        "brandProfileRevision": "2026.12.1",
        "brandId": "ghif",
        "capabilities": {"shizuku": {"packaged": True, "runtimeOptInRequired": True}},
    }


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
            "capability_catalog_bytes": b'{"schemaVersion":"android.capability-catalog/v1"}',
            "capability_profile_path": "docs/white-label/android-capability-profile.json",
            "capability_profile_bytes": json.dumps(capability_profile_fixture(), sort_keys=True).encode(),
            "capability_profile": capability_profile_fixture(),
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
        self.assertEqual(manifest["buildIdentity"]["product"], "ghif-android")
        self.assertEqual(manifest["buildIdentity"]["identifier"], "ghif-android-0.1.0-test")
        self.assertEqual(manifest["buildIdentity"]["androidSourceSha"], "a" * 40)
        self.assertEqual(manifest["buildIdentity"]["ghifCommit"], "b" * 40)
        self.assertEqual(manifest["buildIdentity"]["brandProfileRevision"], "2026.12.1")
        self.assertEqual(manifest["buildIdentity"]["capabilityProfileRevision"], "2026.12.1")
        self.assertEqual(manifest["buildIdentity"]["versionCode"], 12)
        self.assertEqual(manifest["ghifSource"]["profileSha256"], hashlib.sha256(self.profile_bytes).hexdigest())
        self.assertEqual(manifest["ghifSource"]["androidCapabilityProfile"]["schemaVersion"], "ghif.android-capabilities/v1")
        self.assertEqual(
            manifest["ghifSource"]["androidCapabilityProfile"]["sha256"],
            hashlib.sha256(self.arguments["capability_profile_bytes"]).hexdigest(),
        )
        self.assertEqual(manifest["capabilities"]["shizukuIntegration"]["packaged"], True)
        self.assertEqual(
            manifest["capabilityCatalog"]["sha256"],
            hashlib.sha256(self.arguments["capability_catalog_bytes"]).hexdigest(),
        )
        self.assertEqual(manifest["apk"]["sha256"], hashlib.sha256(self.apk.read_bytes()).hexdigest())
        self.assertEqual(manifest["capabilities"]["coreRecording"]["runtimeEnabled"], "consent-permission-and-provider-gated")
        self.assertEqual(manifest["capabilities"]["telemetry"]["runtimeEnabled"], False)
        self.assertEqual(manifest["capabilities"]["telemetry"]["packaged"], True)
        self.assertEqual(manifest["capabilities"]["push"]["packaged"], False)
        self.assertEqual(manifest["capabilities"]["push"]["runtimeEnabled"], False)
        self.assertEqual(manifest["capabilities"]["remoteVault"]["packaged"], False)
        self.assertNotIn(str(self.root), json.dumps(manifest))
        self.assertNotIn("token", json.dumps(manifest).lower())

    def test_toolchain_records_only_the_installed_sdk_package_revision_tokens(self) -> None:
        root = self.root / "toolchain"
        (root / "gradle/wrapper").mkdir(parents=True)
        (root / "gradle/wrapper/gradle-wrapper.properties").write_text(
            "distributionUrl=https://services.gradle.org/distributions/gradle-9.9.4-bin.zip\n",
            encoding="utf-8",
        )
        (root / "gradle/libs.versions.toml").write_text(
            '[versions]\nagp = "9.5.3"\nkotlin = "2.5.0"\n',
            encoding="utf-8",
        )
        (root / "app").mkdir()
        (root / "app/build.gradle.kts").write_text(
            "compileSdk { version = release(37) { minorApiLevel = 2 } }\n",
            encoding="utf-8",
        )
        sdk = self.root / "android-sdk"
        platform = sdk / "platforms/android-37.2"
        build_tools = sdk / "build-tools/37.0.0"
        platform.mkdir(parents=True)
        build_tools.mkdir(parents=True)
        (platform / "source.properties").write_text(
            "Pkg.Revision = 2\nAndroidVersion.ApiLevel=37.2\nAndroidVersion.ExtensionLevel=24\n",
            encoding="utf-8",
        )
        (build_tools / "source.properties").write_text("Pkg.Revision = 37.0.0\n", encoding="utf-8")
        with patch.dict(os.environ, {"ANDROID_HOME": str(sdk)}):
            with patch.object(
                provenance.subprocess,
                "run",
                return_value=SimpleNamespace(returncode=0, stderr='openjdk version "21.0.5"', stdout=""),
            ):
                toolchain = provenance.read_toolchain(root)
        self.assertEqual(toolchain["androidPlatformRevision"], "2")
        self.assertEqual(toolchain["androidBuildToolsRevision"], "37.0.0")

    def test_aapt_badging_parser_extracts_package_label_and_version(self) -> None:
        parsed = provenance.parse_aapt_badging(
            "package: name='com.example.ghif' versionCode='12' versionName='0.1.0-test'\n"
            "application-label:'Ghif Test'\n"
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

    def test_capability_profile_bytes_must_match_parsed_object(self) -> None:
        arguments = dict(self.arguments)
        arguments["capability_profile_bytes"] = b"{}"
        with self.assertRaisesRegex(provenance.ProvenanceError, "does not match the pinned profile bytes"):
            provenance.build_manifest(**arguments)

    def test_capability_profile_path_must_be_relative(self) -> None:
        arguments = dict(self.arguments)
        arguments["capability_profile_path"] = "../outside.json"
        with self.assertRaisesRegex(provenance.ProvenanceError, "repository-relative"):
            provenance.build_manifest(**arguments)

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

    def test_artifact_bundle_rejects_tampered_apk_and_checksum(self) -> None:
        manifest = provenance.build_manifest(**self.arguments)
        output = provenance.write_artifacts(self.root, self.apk, manifest)
        bundled_apk = output / self.apk.name
        bundled_apk.write_bytes(b"tampered APK")
        with self.assertRaisesRegex(provenance.ProvenanceError, "does not match"):
            provenance.verify_artifact_bundle(output)
        bundled_apk.write_bytes(self.apk.read_bytes())
        (output / "SHA256SUMS.txt").write_text("0" * 64 + "  " + self.apk.name + "\\n", encoding="ascii")
        with self.assertRaisesRegex(provenance.ProvenanceError, "checksum file"):
            provenance.verify_artifact_bundle(output)

    def test_artifact_bundle_rejects_mismatched_capability_profile_revision(self) -> None:
        manifest = provenance.build_manifest(**self.arguments)
        output = provenance.write_artifacts(self.root, self.apk, manifest)
        manifest_path = output / "provenance.json"
        tampered = json.loads(manifest_path.read_text(encoding="utf-8"))
        tampered["ghifSource"]["androidCapabilityProfile"]["brandProfileRevision"] = "2026.12.2"
        manifest_path.write_text(json.dumps(tampered, sort_keys=True, indent=2) + "\n", encoding="utf-8")
        with self.assertRaisesRegex(provenance.ProvenanceError, "capability profile binding is missing or inconsistent"):
            provenance.verify_artifact_bundle(output)

    def test_artifact_bundle_rejects_missing_or_tampered_manifest(self) -> None:
        manifest = provenance.build_manifest(**self.arguments)
        output = provenance.write_artifacts(self.root, self.apk, manifest)
        (output / "provenance.json").unlink()
        with self.assertRaisesRegex(provenance.ProvenanceError, "manifest is missing"):
            provenance.verify_artifact_bundle(output)


if __name__ == "__main__":
    unittest.main(verbosity=2)

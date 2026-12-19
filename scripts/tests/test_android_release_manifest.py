import tempfile
import unittest
from pathlib import Path

from scripts.android_release_manifest import (
    ReleaseManifestError,
    artifact_entry,
    build_release_manifest,
    validate_release_manifest,
    verify_artifact_files,
)


def valid_manifest(product="android-sdk"):
    source = {"repository": "mojtaba-arvin/android-sim-call-recorder", "androidSha": "a" * 40}
    artifacts = [
        {"role": "core-aar", "fileName": "core.aar", "mediaType": "application/java-archive", "sizeBytes": 100, "sha256": "1" * 64},
        {"role": "shizuku-aar", "fileName": "shizuku.aar", "mediaType": "application/java-archive", "sizeBytes": 200, "sha256": "2" * 64},
    ]
    channel = "public-sdk"
    version = "0.1.0-beta.1"
    tag = "sdk-v0.1.0-beta.1"
    if product == "android-standalone-host":
        channel, version, tag = "debug-test", "0.1.0-beta.1", "app-debug-v0.1.0-beta.1-code.3"
        artifacts = [{"role": "standalone-debug-apk", "fileName": "app.apk", "mediaType": "application/vnd.android.package-archive", "sizeBytes": 300, "sha256": "3" * 64}]
    elif product == "ghif-android":
        channel, version = "debug-test", "0.1.0-beta.1-ghif.2026.12.1.caps.2026.12.2.a" + "a" * 12 + ".g" + "b" * 12
        tag = "ghif-android-v0.1.0-beta.1-brand.2026.12.1-caps.2026.12.2-a" + "a" * 40 + "-g" + "b" * 40 + "-code.3"
        source.update({"ghifRepository": "mojtaba-arvin/ghif", "ghifSha": "b" * 40, "brandProfileRevision": "2026.12.1", "capabilityProfileRevision": "2026.12.2"})
        artifacts = [{"role": "ghif-debug-apk", "fileName": "ghif.apk", "mediaType": "application/vnd.android.package-archive", "sizeBytes": 400, "sha256": "4" * 64}]
    compatibility = {"minSdk": 24}
    if product == "android-sdk":
        compatibility.update({"coreSdkVersion": "0.1.0-beta.1", "shizukuSdkVersion": "0.1.0-beta.1"})
    else:
        compatibility.update({"appVersionName": version, "applicationId": "org.example.recorder", "variant": "debug", "appVersionCode": 3})
    if product == "ghif-android":
        compatibility.update({"brandProfileRevision": "2026.12.1", "capabilityProfileRevision": "2026.12.2"})
    return build_release_manifest(
        product_id=product, product_version=version, release_tag=tag, source=source,
        artifacts=artifacts,
        provenance={"workflowRunId": 123, "runAttempt": 1, "sourceRef": tag, "toolchain": {"jdk": "21"}},
        compatibility=compatibility,
    )


class AndroidReleaseManifestTests(unittest.TestCase):
    def test_published_json_schema_declares_the_shared_contract(self):
        schema_path = Path(__file__).resolve().parents[2] / "schemas" / "android-release-manifest-v1.schema.json"
        schema = __import__("json").loads(schema_path.read_text(encoding="utf-8"))
        self.assertEqual(schema["properties"]["schemaVersion"]["const"], "android.release-manifest/v1")
        self.assertEqual(
            set(schema["properties"]["productId"]["enum"]),
            {"android-sdk", "android-standalone-host", "ghif-android"},
        )
        requirements = {
            entry["if"]["properties"]["productId"]["const"]: set(
                entry["then"]["properties"]["compatibility"]["required"]
            )
            for entry in schema["allOf"]
        }
        self.assertEqual(requirements["android-sdk"], {"minSdk", "coreSdkVersion", "shizukuSdkVersion"})
        self.assertIn("appVersionName", requirements["android-standalone-host"])
        self.assertIn("brandProfileRevision", requirements["ghif-android"])
        self.assertIn("capabilityProfileRevision", requirements["ghif-android"])
    def test_builds_all_three_independent_product_envelopes(self):
        for product in ("android-sdk", "android-standalone-host", "ghif-android"):
            with self.subTest(product=product):
                manifest = valid_manifest(product)
                validate_release_manifest(manifest)
                self.assertEqual(manifest["productId"], product)

    def test_rejects_cross_product_channel_and_artifact_role(self):
        manifest = valid_manifest("android-standalone-host")
        manifest["channel"] = "public-sdk"
        with self.assertRaisesRegex(ReleaseManifestError, "channel"):
            validate_release_manifest(manifest)
        manifest = valid_manifest("android-standalone-host")
        manifest["artifacts"][0]["role"] = "core-aar"
        with self.assertRaisesRegex(ReleaseManifestError, "role"):
            validate_release_manifest(manifest)

    def test_rejects_mixed_or_unpinned_ghif_sources(self):
        manifest = valid_manifest("ghif-android")
        manifest["source"]["ghifSha"] = "mutable"
        with self.assertRaisesRegex(ReleaseManifestError, "full commit SHA"):
            validate_release_manifest(manifest)

    def test_rejects_noncanonical_source_repository_names(self):
        manifest = valid_manifest()
        manifest["source"]["repository"] = "/tmp/private-source"
        with self.assertRaisesRegex(ReleaseManifestError, "owner/repository"):
            validate_release_manifest(manifest)

    def test_rejects_duplicate_roles_missing_artifacts_and_invalid_digests(self):
        manifest = valid_manifest()
        manifest["artifacts"][1]["role"] = "core-aar"
        with self.assertRaisesRegex(ReleaseManifestError, "unique"):
            validate_release_manifest(manifest)
        manifest = valid_manifest()
        manifest["artifacts"].pop()
        with self.assertRaisesRegex(ReleaseManifestError, "incomplete"):
            validate_release_manifest(manifest)
        manifest = valid_manifest()
        manifest["artifacts"][0]["sha256"] = "bad"
        with self.assertRaisesRegex(ReleaseManifestError, "SHA-256"):
            validate_release_manifest(manifest)

    def test_artifact_entry_hashes_exact_file_bytes(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "sample.apk"
            path.write_bytes(b"verified apk bytes")
            entry = artifact_entry(path, "standalone-debug-apk", "application/vnd.android.package-archive")
            self.assertEqual(entry["sizeBytes"], len(b"verified apk bytes"))
            self.assertEqual(len(entry["sha256"]), 64)

    def test_verifies_artifact_bytes_and_rejects_tampering(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            apk = root / "app.apk"
            apk.write_bytes(b"verified apk bytes")
            manifest = valid_manifest("android-standalone-host")
            manifest["artifacts"] = [artifact_entry(apk, "standalone-debug-apk", "application/vnd.android.package-archive")]
            verify_artifact_files(manifest, root)
            apk.write_bytes(b"tampered apk bytes")
            with self.assertRaisesRegex(ReleaseManifestError, "do not match"):
                verify_artifact_files(manifest, root)

    def test_rejects_symlinked_artifacts_even_when_target_bytes_match(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            target = root / "real.apk"
            target.write_bytes(b"verified apk bytes")
            link = root / "app.apk"
            link.symlink_to(target)
            manifest = valid_manifest("android-standalone-host")
            manifest["artifacts"] = [{
                "role": "standalone-debug-apk",
                "fileName": "app.apk",
                "mediaType": "application/vnd.android.package-archive",
                "sizeBytes": len(target.read_bytes()),
                "sha256": __import__("hashlib").sha256(target.read_bytes()).hexdigest(),
            }]
            with self.assertRaisesRegex(ReleaseManifestError, "escapes the release directory"):
                verify_artifact_files(manifest, root)

    def test_rejects_unknown_top_level_fields(self):
        manifest = valid_manifest()
        manifest["privatePath"] = "/home/runner/work/secret"
        with self.assertRaisesRegex(ReleaseManifestError, "unknown top-level"):
            validate_release_manifest(manifest)

    def test_rejects_unknown_source_fields_and_unsafe_artifact_names(self):
        manifest = valid_manifest()
        manifest["source"]["accessToken"] = "must-never-be-serialized"
        with self.assertRaisesRegex(ReleaseManifestError, "source fields"):
            validate_release_manifest(manifest)
        manifest = valid_manifest()
        manifest["artifacts"][0]["fileName"] = "../secret.aar"
        with self.assertRaisesRegex(ReleaseManifestError, "filename"):
            validate_release_manifest(manifest)

    def test_rejects_sensitive_or_unknown_provenance_and_compatibility_keys(self):
        manifest = valid_manifest()
        manifest["provenance"]["toolchain"]["signingKey"] = "must-not-appear"
        with self.assertRaisesRegex(ReleaseManifestError, "unsafe fields"):
            validate_release_manifest(manifest)
        manifest = valid_manifest()
        manifest["compatibility"]["localPath"] = "/home/runner/work/private"
        with self.assertRaisesRegex(ReleaseManifestError, "unknown or unsafe"):
            validate_release_manifest(manifest)

    def test_requires_immutable_release_ref_and_complete_product_compatibility(self):
        manifest = valid_manifest()
        manifest["provenance"]["sourceRef"] = "main"
        with self.assertRaisesRegex(ReleaseManifestError, "immutable release tag"):
            validate_release_manifest(manifest)
        manifest = valid_manifest("android-standalone-host")
        del manifest["compatibility"]["appVersionCode"]
        with self.assertRaisesRegex(ReleaseManifestError, "incomplete"):
            validate_release_manifest(manifest)

    def test_rejects_boolean_in_numeric_provenance(self):
        manifest = valid_manifest()
        manifest["provenance"]["workflowRunId"] = True
        with self.assertRaisesRegex(ReleaseManifestError, "positive integer"):
            validate_release_manifest(manifest)

    def test_rejects_non_string_product_and_artifact_role_types(self):
        manifest = valid_manifest()
        manifest["productId"] = ["android-sdk"]
        with self.assertRaisesRegex(ReleaseManifestError, "Unknown Android release productId"):
            validate_release_manifest(manifest)
        manifest = valid_manifest()
        manifest["artifacts"][0]["role"] = {"role": "core-aar"}
        with self.assertRaisesRegex(ReleaseManifestError, "Artifact role"):
            validate_release_manifest(manifest)

    def test_rejects_product_version_and_source_profile_mismatches(self):
        manifest = valid_manifest("android-standalone-host")
        manifest["compatibility"]["appVersionName"] = "0.1.0"
        with self.assertRaisesRegex(ReleaseManifestError, "appVersionName"):
            validate_release_manifest(manifest)
        manifest = valid_manifest("ghif-android")
        manifest["compatibility"]["brandProfileRevision"] = "2026.12.9"
        with self.assertRaisesRegex(ReleaseManifestError, "must match its immutable source profile"):
            validate_release_manifest(manifest)


if __name__ == "__main__":
    unittest.main()

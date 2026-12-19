#!/usr/bin/env python3
from __future__ import annotations

import hashlib
import io
import json
import stat
import tempfile
import unittest
import warnings
import zipfile
from pathlib import Path

import sys
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import build_ghif_from_profile as profile


def valid_profile() -> dict:
    return {
        "schemaVersion": "ghif.brand-profile/v1",
        "profileRevision": "2026.12.1",
        "brandId": "ghif",
        "displayName": "Ghif CI",
        "platforms": {
            "android": {"applicationId": "com.example.ghif.ci"},
            "ios": {
                "bundleIdentifier": "com.example.ghif",
                "appGroupIdentifier": "group.com.example.ghif",
                "keychainService": "com.example.ghif.keychain",
                "backgroundSessionIdentifier": "com.example.ghif.background",
            },
        },
        "palette": {
            "primary": "#123456",
            "onPrimary": "#FFFFFF",
            "secondary": "#654321",
        },
        "assets": {
            "android": {
                "archivePath": "assets/android/brand-assets.zip",
                "resourceDirectory": "android/res",
                "sha256": "a" * 64,
            },
            "ios": {
                "archivePath": "assets/ios/brand-assets.zip",
                "assetCatalogPath": "ios/BrandAssets.xcassets",
                "sha256": "b" * 64,
            },
        },
        "runtime": {
            "ghifApiBaseUrl": "https://api.example.invalid",
            "ghifClientId": "public-ci-client",
        },
        "features": {
            "identityDevice": True,
            "telemetry": False,
            "push": False,
            "remoteVault": {"enabled": False},
        },
    }


def valid_capability_profile(brand_profile: dict | None = None) -> dict:
    brand_profile = brand_profile or valid_profile()
    return {
        "schemaVersion": "ghif.android-capabilities/v1",
        "capabilityRevision": "2026.12.1",
        "brandProfileRevision": brand_profile["profileRevision"],
        "brandId": "ghif",
        "capabilities": {
            "shizuku": {"packaged": True, "runtimeOptInRequired": True},
        },
    }


def make_archive(
    entries: dict[str, bytes],
    symlink_path: str | None = None,
    compression: int = zipfile.ZIP_DEFLATED,
) -> bytes:
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w") as archive:
        for name, content in sorted(entries.items(), key=lambda item: item[0].encode("utf-8")):
            info = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
            info.compress_type = compression
            mode = (stat.S_IFLNK | 0o777) if name == symlink_path else (stat.S_IFREG | 0o644)
            info.external_attr = mode << 16
            if compression == zipfile.ZIP_DEFLATED:
                archive.writestr(info, content, compress_type=compression, compresslevel=9)
            else:
                archive.writestr(info, content, compress_type=compression)
    return buffer.getvalue()


def launcher_entries() -> dict[str, bytes]:
    return {
        "android/res/drawable/ic_launcher_foreground.xml": b"<vector/>",
        "android/res/mipmap-anydpi-v26/ic_launcher.xml": (
            b'<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">'
            b'<background android:drawable="@color/ic_launcher_background"/>'
            b'<foreground android:drawable="@drawable/ic_launcher_foreground"/>'
            b"</adaptive-icon>"
        ),
        "android/res/mipmap-mdpi/ic_launcher.xml": b"<vector/>",
        "android/res/values/brand.xml": (
            b'<resources><color name="ic_launcher_background">#123456</color></resources>'
        ),
    }


class GhifBrandProfileTests(unittest.TestCase):
    def test_valid_profile_matches_published_v1_shape(self) -> None:
        parsed = profile.parse_profile(json.dumps(valid_profile()).encode("utf-8"))
        self.assertEqual(parsed["schemaVersion"], "ghif.brand-profile/v1")
        self.assertEqual(parsed["platforms"]["android"]["applicationId"], "com.example.ghif.ci")

    def test_android_capability_profile_is_bound_to_brand_revision(self) -> None:
        parsed = profile.parse_android_capability_profile(
            json.dumps(valid_capability_profile()).encode("utf-8"),
            valid_profile(),
        )
        self.assertTrue(parsed["capabilities"]["shizuku"]["packaged"])

    def test_android_capability_profile_revision_mismatch_fails_closed(self) -> None:
        candidate = valid_capability_profile()
        candidate["brandProfileRevision"] = "2026.12.2"
        with self.assertRaisesRegex(profile.ProfileError, "does not match"):
            profile.parse_android_capability_profile(json.dumps(candidate).encode("utf-8"), valid_profile())

    def test_android_capability_profile_rejects_unknown_fields(self) -> None:
        candidate = valid_capability_profile()
        candidate["capabilities"]["shizuku"]["unknown"] = True
        with self.assertRaisesRegex(profile.ProfileError, "unsupported fields"):
            profile.parse_android_capability_profile(json.dumps(candidate).encode("utf-8"), valid_profile())

    def test_android_capability_profile_rejects_unsupported_false_selection(self) -> None:
        candidate = valid_capability_profile()
        candidate["capabilities"]["shizuku"]["packaged"] = False
        with self.assertRaisesRegex(profile.ProfileError, "GHIF_SHIZUKU_PACKAGING_UNSUPPORTED"):
            profile.parse_android_capability_profile(json.dumps(candidate).encode("utf-8"), valid_profile())

    def test_android_capability_profile_keeps_runtime_opt_in_mandatory(self) -> None:
        candidate = valid_capability_profile()
        candidate["capabilities"]["shizuku"]["runtimeOptInRequired"] = False
        with self.assertRaisesRegex(profile.ProfileError, "must remain true"):
            profile.parse_android_capability_profile(json.dumps(candidate).encode("utf-8"), valid_profile())

    def test_unknown_fields_fail_closed(self) -> None:
        candidate = valid_profile()
        candidate["privateKey"] = "must-never-be-accepted"
        with self.assertRaisesRegex(profile.ProfileError, "unsupported fields"):
            profile.validate_profile(candidate)

    def test_duplicate_json_keys_fail_closed(self) -> None:
        with self.assertRaisesRegex(profile.ProfileError, "duplicate JSON key"):
            profile.parse_profile(b'{"schemaVersion":"wrong","schemaVersion":"ghif.brand-profile/v1"}')

    def test_standalone_application_id_is_rejected(self) -> None:
        candidate = valid_profile()
        candidate["platforms"]["android"]["applicationId"] = profile.STANDALONE_APPLICATION_ID
        with self.assertRaisesRegex(profile.ProfileError, "differ from the standalone"):
            profile.validate_profile(candidate)

    def test_runtime_fields_must_be_supplied_together(self) -> None:
        candidate = valid_profile()
        candidate["runtime"] = {"ghifApiBaseUrl": "https://api.example.invalid"}
        with self.assertRaisesRegex(profile.ProfileError, "supplied together"):
            profile.validate_profile(candidate)

    def test_identity_device_can_be_enabled_with_stable_contract_and_runtime(self) -> None:
        candidate = valid_profile()
        candidate["features"]["identityDevice"] = True
        parsed = profile.validate_profile(candidate)
        self.assertTrue(parsed["features"]["identityDevice"])

    def test_identity_device_requires_runtime_configuration(self) -> None:
        candidate = valid_profile()
        candidate["features"]["identityDevice"] = True
        candidate.pop("runtime")
        with self.assertRaisesRegex(profile.ProfileError, "requires runtime"):
            profile.validate_profile(candidate)

    def test_optional_runtime_properties_are_omitted_when_identity_is_disabled(self) -> None:
        candidate = valid_profile()
        candidate["features"]["identityDevice"] = False
        candidate.pop("runtime")
        parsed = profile.validate_profile(candidate)
        properties = profile.gradle_properties(
            parsed,
            Path("/tmp/ghif-brand-assets.zip"),
            Path("/tmp/ghif-brand-res"),
            valid_capability_profile(parsed),
        )
        self.assertNotIn("ghifApiBaseUrl", properties)
        self.assertNotIn("ghifClientId", properties)

    def test_disabled_identity_device_rejects_runtime_configuration(self) -> None:
        candidate = valid_profile()
        candidate["features"]["identityDevice"] = False
        with self.assertRaisesRegex(profile.ProfileError, "must not include Ghif runtime"):
            profile.validate_profile(candidate)

    def test_unqualified_telemetry_and_unsupported_push_delivery_fail_closed(self) -> None:
        cases = {
            "telemetry": "deployment-managed operator key/configuration",
            "push": "no FCM token acquisition/refresh integration or notification handling",
        }
        for feature, reason in cases.items():
            with self.subTest(feature=feature):
                candidate = valid_profile()
                candidate["features"][feature] = True
                with self.assertRaisesRegex(profile.ProfileError, reason):
                    profile.validate_profile(candidate)

    def test_remote_vault_activation_fails_closed(self) -> None:
        candidate = valid_profile()
        candidate["features"]["remoteVault"] = {
            "enabled": True,
            "baseUrl": "https://vault.example.invalid",
            "contractVersion": "1.0.0",
        }
        with self.assertRaisesRegex(profile.ProfileError, "cannot activate"):
            profile.validate_profile(candidate)

    def test_archive_url_is_bound_to_exact_commit(self) -> None:
        commit = "1" * 40
        url = profile.raw_url("mojtaba-arvin/ghif", commit, "assets/android/brand-assets.zip")
        self.assertEqual(
            url,
            f"https://raw.githubusercontent.com/mojtaba-arvin/ghif/{commit}/assets/android/brand-assets.zip",
        )
        with self.assertRaisesRegex(profile.ProfileError, "not a branch or tag"):
            profile.validate_commit("main")

    def test_profile_and_archive_paths_reject_traversal(self) -> None:
        candidate = valid_profile()
        candidate["assets"]["android"]["archivePath"] = "assets/../brand.zip"
        with self.assertRaisesRegex(profile.ProfileError, "traversal"):
            profile.validate_profile(candidate)

    def test_archive_digest_is_checked_before_extraction(self) -> None:
        archive_bytes = make_archive(launcher_entries())
        with tempfile.TemporaryDirectory() as temporary:
            destination = Path(temporary) / "extracted"
            with self.assertRaisesRegex(profile.ProfileError, "do not match"):
                profile.verify_and_extract_archive(
                    archive_bytes,
                    "0" * 64,
                    "android/res",
                    destination,
                )
            self.assertFalse(destination.exists())

    def test_verified_archive_extracts_expected_launcher_resources(self) -> None:
        archive_bytes = make_archive(launcher_entries())
        digest = hashlib.sha256(archive_bytes).hexdigest()
        with tempfile.TemporaryDirectory() as temporary:
            destination = Path(temporary) / "extracted"
            resource_root = profile.verify_and_extract_archive(
                archive_bytes,
                digest,
                "android/res",
                destination,
            )
            self.assertEqual(resource_root, destination / "android" / "res")
            self.assertTrue((resource_root / "mipmap-anydpi-v26" / "ic_launcher.xml").is_file())
            self.assertTrue((resource_root / "mipmap-mdpi" / "ic_launcher.xml").is_file())

    def test_zip_slip_path_is_rejected(self) -> None:
        entries = launcher_entries()
        entries["../escape.txt"] = b"no"
        archive_bytes = make_archive(entries)
        digest = hashlib.sha256(archive_bytes).hexdigest()
        with tempfile.TemporaryDirectory() as temporary:
            with self.assertRaisesRegex(profile.ProfileError, "unsafe or traversal"):
                profile.verify_and_extract_archive(
                    archive_bytes,
                    digest,
                    "android/res",
                    Path(temporary) / "extracted",
                )

    def test_symlink_entry_is_rejected(self) -> None:
        entries = launcher_entries()
        archive_bytes = make_archive(entries, symlink_path="android/res/drawable/ic_launcher_foreground.xml")
        digest = hashlib.sha256(archive_bytes).hexdigest()
        with tempfile.TemporaryDirectory() as temporary:
            with self.assertRaisesRegex(profile.ProfileError, "symlink, or special"):
                profile.verify_and_extract_archive(
                    archive_bytes,
                    digest,
                    "android/res",
                    Path(temporary) / "extracted",
                )

    def test_missing_unix_mode_is_rejected(self) -> None:
        buffer = io.BytesIO()
        with zipfile.ZipFile(buffer, "w") as archive:
            info = zipfile.ZipInfo(
                "android/res/mipmap-mdpi/ic_launcher.xml",
                date_time=(1980, 1, 1, 0, 0, 0),
            )
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0
            archive.writestr(info, b"<vector/>")
        archive_bytes = buffer.getvalue()
        digest = hashlib.sha256(archive_bytes).hexdigest()
        with tempfile.TemporaryDirectory() as temporary:
            with self.assertRaisesRegex(profile.ProfileError, "non-POSIX"):
                profile.verify_and_extract_archive(
                    archive_bytes,
                    digest,
                    "android/res",
                    Path(temporary) / "extracted",
                )

    def test_adaptive_background_reference_must_resolve(self) -> None:
        entries = launcher_entries()
        del entries["android/res/values/brand.xml"]
        archive_bytes = make_archive(entries)
        digest = hashlib.sha256(archive_bytes).hexdigest()
        with tempfile.TemporaryDirectory() as temporary:
            with self.assertRaisesRegex(profile.ProfileError, "background reference"):
                profile.verify_and_extract_archive(
                    archive_bytes,
                    digest,
                    "android/res",
                    Path(temporary) / "extracted",
                )

    def test_adaptive_foreground_reference_must_resolve(self) -> None:
        entries = launcher_entries()
        del entries["android/res/drawable/ic_launcher_foreground.xml"]
        archive_bytes = make_archive(entries)
        digest = hashlib.sha256(archive_bytes).hexdigest()
        with tempfile.TemporaryDirectory() as temporary:
            with self.assertRaisesRegex(profile.ProfileError, "foreground reference"):
                profile.verify_and_extract_archive(
                    archive_bytes,
                    digest,
                    "android/res",
                    Path(temporary) / "extracted",
                )

    def test_unrelated_archive_content_outside_resource_directory_is_rejected(self) -> None:
        entries = launcher_entries()
        entries["README.md"] = b"unrelated"
        archive_bytes = make_archive(entries)
        digest = hashlib.sha256(archive_bytes).hexdigest()
        with tempfile.TemporaryDirectory() as temporary:
            with self.assertRaisesRegex(profile.ProfileError, "outside assets.android.resourceDirectory"):
                profile.verify_and_extract_archive(
                    archive_bytes,
                    digest,
                    "android/res",
                    Path(temporary) / "extracted",
                )

    def test_stored_file_compression_is_rejected(self) -> None:
        archive_bytes = make_archive(launcher_entries(), compression=zipfile.ZIP_STORED)
        digest = hashlib.sha256(archive_bytes).hexdigest()
        with tempfile.TemporaryDirectory() as temporary:
            with self.assertRaisesRegex(profile.ProfileError, "must use DEFLATE"):
                profile.verify_and_extract_archive(
                    archive_bytes,
                    digest,
                    "android/res",
                    Path(temporary) / "extracted",
                )

    def test_windows_reserved_archive_path_is_rejected(self) -> None:
        entries = launcher_entries()
        entries["android/res/drawable/NUL.xml"] = b"not portable"
        archive_bytes = make_archive(entries)
        digest = hashlib.sha256(archive_bytes).hexdigest()
        with tempfile.TemporaryDirectory() as temporary:
            with self.assertRaisesRegex(profile.ProfileError, "not portable"):
                profile.verify_and_extract_archive(
                    archive_bytes,
                    digest,
                    "android/res",
                    Path(temporary) / "extracted",
                )

    def test_duplicate_normalized_paths_are_rejected(self) -> None:
        buffer = io.BytesIO()
        with warnings.catch_warnings():
            warnings.simplefilter("ignore", UserWarning)
            with zipfile.ZipFile(buffer, "w") as archive:
                for _ in range(2):
                    info = zipfile.ZipInfo(
                        "android/res/mipmap-mdpi/ic_launcher.xml",
                        date_time=(1980, 1, 1, 0, 0, 0),
                    )
                    info.compress_type = zipfile.ZIP_DEFLATED
                    info.external_attr = (stat.S_IFREG | 0o644) << 16
                    archive.writestr(info, b"<vector/>")
        archive_bytes = buffer.getvalue()
        digest = hashlib.sha256(archive_bytes).hexdigest()
        with tempfile.TemporaryDirectory() as temporary:
            with self.assertRaisesRegex(profile.ProfileError, "duplicate normalized"):
                profile.verify_and_extract_archive(
                    archive_bytes,
                    digest,
                    "android/res",
                    Path(temporary) / "extracted",
                )

    def test_gradle_properties_map_from_canonical_profile(self) -> None:
        candidate = profile.validate_profile(valid_profile())
        properties = profile.gradle_properties(
            candidate,
            Path("/tmp/ghif.zip"),
            Path("/tmp/ghif/res"),
            valid_capability_profile(candidate),
        )
        self.assertEqual(properties["ghifApplicationId"], "com.example.ghif.ci")
        self.assertEqual(properties["ghifAppName"], "Ghif CI")
        self.assertEqual(properties["ghifBrandPrimary"], "#123456")
        self.assertEqual(properties["ghifBrandResourceDirectory"], "android/res")
        self.assertEqual(properties["ghifApiBaseUrl"], "https://api.example.invalid")
        self.assertEqual(properties["ghifClientId"], "public-ci-client")
        self.assertEqual(properties["ghifShizukuPackaged"], "true")
        self.assertEqual(
            properties["ghifVersionName"],
            "0.1.0-beta.1-ghif.2026.12.1.caps.2026.12.1.a000000000000.g000000000000",
        )
        release_properties = profile.gradle_properties(
            candidate,
            Path("/tmp/ghif.zip"),
            Path("/tmp/ghif/res"),
            valid_capability_profile(candidate),
            android_source_sha="a" * 40,
            ghif_commit="b" * 40,
            app_version="1.2.3",
            ghif_version_code=17,
        )
        self.assertEqual(
            release_properties["ghifVersionName"],
            "1.2.3-ghif.2026.12.1.caps.2026.12.1.a" + "a" * 12 + ".g" + "b" * 12,
        )
        self.assertEqual(release_properties["ghifVersionCode"], "17")

    def test_profile_without_optional_runtime_omits_manifest_properties(self) -> None:
        candidate = valid_profile()
        candidate["features"]["identityDevice"] = False
        del candidate["runtime"]
        properties = profile.gradle_properties(
            profile.validate_profile(candidate),
            Path("/tmp/ghif.zip"),
            Path("/tmp/ghif/res"),
            valid_capability_profile(profile.validate_profile(candidate)),
        )
        self.assertNotIn("ghifApiBaseUrl", properties)
        self.assertNotIn("ghifClientId", properties)


if __name__ == "__main__":
    unittest.main(verbosity=2)

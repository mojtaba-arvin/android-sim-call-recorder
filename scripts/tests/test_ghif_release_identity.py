import unittest

from scripts.ghif_release_identity import parse_tag, validate_monotonic_code, verify_manifest


ANDROID = "a" * 40
GHIF = "b" * 40
TAG = (
    "ghif-android-v0.1.0-beta.1-brand.2026.12.1-caps.2026.12.2-a"
    + ANDROID
    + "-g"
    + GHIF
    + "-code.17"
)


def manifest_fixture():
    version_name = (
        "0.1.0-beta.1-ghif.2026.12.1.caps.2026.12.2.a"
        + ANDROID[:12]
        + ".g"
        + GHIF[:12]
    )
    return {
        "androidSource": {"commit": ANDROID},
        "ghifSource": {
            "commit": GHIF,
            "profileRevision": "2026.12.1",
            "androidCapabilityProfile": {"capabilityRevision": "2026.12.2"},
        },
        "versionName": version_name,
        "versionCode": 17,
        "buildIdentity": {
            "androidSourceSha": ANDROID,
            "ghifCommit": GHIF,
            "versionName": version_name,
        },
    }


class GhifReleaseIdentityTests(unittest.TestCase):
    def test_parses_full_composite_tag(self):
        identity = parse_tag(TAG)
        self.assertEqual(identity["app_version"], "0.1.0-beta.1")
        self.assertEqual(identity["brand_revision"], "2026.12.1")
        self.assertEqual(identity["capability_revision"], "2026.12.2")
        self.assertEqual(identity["android_sha"], ANDROID)
        self.assertEqual(identity["ghif_sha"], GHIF)
        self.assertEqual(identity["version_code"], 17)

    def test_rejects_missing_or_short_source_identity_and_other_products(self):
        for tag in (
            "sdk-v0.1.0",
            "app-debug-v1.0.0-code.4",
            TAG.replace(ANDROID, "a" * 12),
            TAG.replace("code.17", "code.0"),
            TAG.replace("code.17", "code.2"),
            TAG.replace("code.17", "code.2100000001"),
            TAG.replace("brand.2026.12.1", "brand.latest"),
            TAG.replace("v0.1.0-beta.1", "v0.1.0-beta..1"),
            TAG.replace("v0.1.0-beta.1", "v0.1.0-beta.01"),
        ):
            with self.subTest(tag=tag), self.assertRaises(ValueError):
                parse_tag(tag)

    def test_version_code_must_increase_across_ghif_tags(self):
        previous = TAG.replace("code.17", "code.16")
        self.assertEqual(validate_monotonic_code(TAG, [previous])["version_code"], 17)
        with self.assertRaisesRegex(ValueError, "must exceed"):
            validate_monotonic_code(previous, [TAG])

    def test_manifest_must_match_all_tagged_inputs(self):
        self.assertEqual(verify_manifest(TAG, manifest_fixture())["version_code"], 17)
        invalid = manifest_fixture()
        invalid["ghifSource"]["commit"] = "c" * 40
        with self.assertRaisesRegex(ValueError, "Ghif commit"):
            verify_manifest(TAG, invalid)

    def test_profile_only_and_source_only_changes_change_tag_identity(self):
        profile_change = TAG.replace("brand.2026.12.1", "brand.2026.12.3")
        source_change = TAG.replace("-a" + ANDROID, "-a" + "c" * 40)
        self.assertNotEqual(parse_tag(TAG), parse_tag(profile_change))
        self.assertNotEqual(parse_tag(TAG), parse_tag(source_change))


if __name__ == "__main__":
    unittest.main()

import unittest

from scripts.sdk_release_version import validate_monotonic_sdk_tag, validate_sdk_tag


class SdkReleaseVersionTests(unittest.TestCase):
    def test_accepts_stable_and_prerelease_sdk_tags(self):
        self.assertEqual(validate_sdk_tag("sdk-v0.1.0"), "0.1.0")
        self.assertEqual(validate_sdk_tag("sdk-v0.2.0-beta.1"), "0.2.0-beta.1")
        self.assertEqual(validate_sdk_tag("sdk-v1.0.0-rc.2+build.7"), "1.0.0-rc.2+build.7")

    def test_rejects_other_product_namespaces(self):
        for tag in ("v0.1.0", "app-v1.0.0", "ghif-android-v1.0.0", "SDK-v0.1.0"):
            with self.subTest(tag=tag), self.assertRaises(ValueError):
                validate_sdk_tag(tag)

    def test_rejects_invalid_semver(self):
        for tag in (
            "sdk-v",
            "sdk-v01.1.0",
            "sdk-v0.01.0",
            "sdk-v0.1.00",
            "sdk-v0.1",
            "sdk-v0.1.0-",
            "sdk-v0.1.0-beta..1",
            "sdk-v0.1.0-beta.01",
            "sdk-v0.1.0+",
        ):
            with self.subTest(tag=tag), self.assertRaises(ValueError):
                validate_sdk_tag(tag)

    def test_enforces_monotonic_semver_precedence(self):
        self.assertEqual(validate_monotonic_sdk_tag("sdk-v0.1.0-beta.1", []), "0.1.0-beta.1")
        self.assertEqual(
            validate_monotonic_sdk_tag("sdk-v0.1.0-beta.10", ["sdk-v0.1.0-beta.2"]),
            "0.1.0-beta.10",
        )
        self.assertEqual(
            validate_monotonic_sdk_tag("sdk-v0.1.0", ["sdk-v0.1.0-beta.10"]),
            "0.1.0",
        )
        with self.assertRaisesRegex(ValueError, "newer than"):
            validate_monotonic_sdk_tag("sdk-v0.1.0-beta.2", ["sdk-v0.1.0-beta.10"])
        with self.assertRaisesRegex(ValueError, "newer than"):
            validate_monotonic_sdk_tag("sdk-v0.1.0-beta.10+build.2", ["sdk-v0.1.0-beta.10+build.1"])

    def test_ignores_the_current_tag_but_rejects_malformed_prior_sdk_tags(self):
        self.assertEqual(
            validate_monotonic_sdk_tag("sdk-v0.1.0-beta.1", ["sdk-v0.1.0-beta.1"]),
            "0.1.0-beta.1",
        )
        with self.assertRaises(ValueError):
            validate_monotonic_sdk_tag("sdk-v0.2.0", ["sdk-v0.1.0", "sdk-vbad"])


if __name__ == "__main__":
    unittest.main()

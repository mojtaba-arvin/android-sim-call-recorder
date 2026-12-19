import unittest

from scripts.sdk_release_version import validate_sdk_tag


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


if __name__ == "__main__":
    unittest.main()
